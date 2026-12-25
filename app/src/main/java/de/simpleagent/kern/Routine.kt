package de.simpleagent.kern

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime

/** Ein Satz, der zu einer Uhrzeit läuft, als hätte ihn der Nutzer gesagt. [tage]: 1 = Montag bis 7 = Sonntag. */
data class Routine(val uhr: LocalTime, val tage: Set<Int>, val satz: String, val an: Boolean = true) {
    /** Der nächste Lauf, streng nach [ab]. */
    fun naechste(ab: LocalDateTime): LocalDateTime? = if (!an || tage.isEmpty()) null else
        (0L..7L).map { ab.toLocalDate().plusDays(it).atTime(uhr) }.firstOrNull { it > ab && it.dayOfWeek.value in tage }

    companion object {
        fun zuJson(l: List<Routine>) = JSONArray(l.map { JSONObject().put("uhr", "${it.uhr}").put("tage", JSONArray(it.tage.sorted())).put("satz", it.satz).put("an", it.an) }).toString()
        fun ausJson(t: String): List<Routine> = JSONArray(t).let { a -> (0 until a.length()).mapNotNull { i -> runCatching {
            val o = a.getJSONObject(i); val d = o.getJSONArray("tage")
            Routine(LocalTime.parse(o.getString("uhr")), (0 until d.length()).map(d::getInt).filter { it in 1..7 }.toSet(), o.getString("satz"), o.optBoolean("an", true)) }.getOrNull() } }
    }
}
