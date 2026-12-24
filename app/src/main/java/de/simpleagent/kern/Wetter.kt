package de.simpleagent.kern

import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** Fasst die stündliche Vorhersage (Bright Sky, Daten vom Deutschen Wetterdienst) in ein, zwei Sätze. */
object Wetter {
    private class Stunde(val uhr: Int, val grad: Double, val regen: Double, val chance: Int, val art: String, val boe: Double)

    fun sag(json: String, tag: LocalDate, heute: LocalDate, jetztStunde: Int, ort: String, zone: ZoneId): String? {
        val a = JSONObject(json).optJSONArray("weather") ?: return null
        val alle = (0 until a.length()).map(a::getJSONObject).mapNotNull { o ->
            if (o.isNull("temperature")) return@mapNotNull null
            val z = OffsetDateTime.parse(o.getString("timestamp")).atZoneSameInstant(zone)
            if (z.toLocalDate() != tag) return@mapNotNull null
            Stunde(z.hour, o.getDouble("temperature"), o.optDouble("precipitation", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                if (o.isNull("precipitation_probability")) -1 else o.optInt("precipitation_probability", -1),
                o.optString("icon"), o.optDouble("wind_gust_speed", 0.0).takeIf { !it.isNaN() } ?: 0.0)
        }
        // Heute zählt, was noch kommt. An anderen Tagen interessiert der Tag, nicht die Nacht.
        val h = if (tag == heute) alle.filter { it.uhr >= jetztStunde } else alle.filter { it.uhr in 6..22 }.ifEmpty { alle }
        if (h.isEmpty()) return null
        val nass = h.filter { it.regen >= 0.2 && it.chance.let { c -> c < 0 || c >= 30 } || it.chance >= 60 }
        val schnee = nass.count { it.art in setOf("snow", "sleet", "hail") } * 2 > nass.size
        val himmel = h.groupingBy { it.art.substringBefore("-day").substringBefore("-night") }.eachCount().maxByOrNull { it.value }?.key
        val s = StringBuilder("${Zeit.sag(tag, heute).replaceFirstChar { it.uppercase() }} in $ort: ")
        val min = h.minOf { it.grad }.roundToInt(); val max = h.maxOf { it.grad }.roundToInt()
        if (tag == heute) s.append("jetzt ${h.first().grad.roundToInt()} Grad").append(if (min == max) "" else ", später $min bis $max Grad")
        else s.append(if (min == max) "$max Grad" else "$min bis $max Grad")
        s.append(when (himmel) { "clear" -> ", klar"; "partly-cloudy" -> ", teils bewölkt"; "cloudy" -> ", bewölkt"; "fog" -> ", neblig"; else -> "" }).append(". ")
        s.append(when {
            nass.isEmpty() -> "Es bleibt trocken."
            nass.size >= h.size * 2 / 3 -> if (schnee) "Es schneit die meiste Zeit." else "Es regnet die meiste Zeit."
            else -> "${if (schnee) "Schnee" else "Regen"} ab etwa ${nass.first().uhr} Uhr möglich."
        })
        if (h.any { it.art == "thunderstorm" }) s.append(" Gewitter sind möglich.")
        h.maxOf { it.boe }.takeIf { it >= 60 }?.let { s.append(" Dazu Böen bis ${it.roundToInt()} Kilometer pro Stunde.") }
        return s.toString()
    }
}
