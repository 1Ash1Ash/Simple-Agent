package de.simpleagent

import de.simpleagent.kern.Wetter
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Ortssuche über OpenStreetMap (Nominatim), Vorhersage vom Deutschen Wetterdienst über Bright Sky. Ohne Konto, ohne Standort. */
object WetterQuelle {
    private class Ort(val name: String, val lat: String, val lon: String)
    private val orte = java.util.concurrent.ConcurrentHashMap<String, Ort>()

    fun sag(gesucht: String, tag: LocalDate): String {
        val heute = LocalDate.now(); val zone = ZoneId.systemDefault()
        if (tag > heute.plusDays(9)) return "So weit reicht die Vorhersage nicht."
        return try {
            val o = orte[gesucht.lowercase()] ?: finde(gesucht)?.also { orte[gesucht.lowercase()] = it } ?: return "Den Ort $gesucht finde ich nicht."
            val j = hole("https://api.brightsky.dev/weather?lat=${o.lat}&lon=${o.lon}&date=$tag&last_date=${tag.plusDays(1)}&tz=${URLEncoder.encode(zone.id, "UTF-8")}")
            j?.let { Wetter.sag(it, tag, heute, LocalTime.now().hour, o.name, zone) } ?: "Für ${o.name} gibt es dort gerade keine Vorhersage."
        } catch (_: IOException) { "Den Wetterdienst erreiche ich gerade nicht." }
    }

    private fun finde(s: String): Ort? {
        // Deutsche Orte zuerst, denn der Wetterdienst deckt vor allem Deutschland ab.
        for (land in listOf("&countrycodes=de", "")) {
            val a = JSONArray(hole("https://nominatim.openstreetmap.org/search?format=json&limit=1&accept-language=de&featureType=settlement$land&q=${URLEncoder.encode(s, "UTF-8")}") ?: return null)
            if (a.length() > 0) return a.getJSONObject(0).let { Ort(it.getString("name").ifEmpty { s }, it.getString("lat"), it.getString("lon")) }
        }
        return null
    }

    /** Null bei "nicht gefunden". */
    private fun hole(adresse: String): String? {
        val c = (URL(adresse).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 10_000; setRequestProperty("User-Agent", "Simple-Agent/${BuildConfig.VERSION_NAME}") }
        try {
            return when (c.responseCode) { 200 -> c.inputStream.bufferedReader().use { it.readText() }; 404 -> null; else -> throw IOException("${c.responseCode}") }
        } finally { c.disconnect() }
    }
}
