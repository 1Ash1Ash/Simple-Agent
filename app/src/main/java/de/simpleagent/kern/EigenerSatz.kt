package de.simpleagent.kern

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Ein Schritt eines selbst angelegten Befehls. */
data class Schritt(val art: Art, val inhalt: String) {
    enum class Art(val titel: String, val hinweis: String) {
        BEFEHL("Befehl", "z. B. mach die Lampe an"),
        SAGEN("Sagen", "z. B. Gute Nacht"),
        LINK("Link", "https://… oder spotify:…"),
        WEB("Web-Aufruf", "https://… (im Hintergrund)"),
    }

    /** Setzt den für "*" gesagten Text ein. In Adressen sicher kodiert, damit er sie nicht umbauen kann. */
    fun mit(frei: String) = copy(inhalt = inhalt.replace("*",
        if (art == Art.LINK || art == Art.WEB) URLEncoder.encode(frei, "UTF-8").replace("+", "%20") else frei))
}

data class EigenerSatz(val satz: String, val schritte: List<Schritt>) {
    fun passt(gesagt: String) = EigenerBefehl("x", "", listOf(satz)).passt(gesagt)

    companion object {
        fun zuJson(l: List<EigenerSatz>): String = JSONArray(l.map { e ->
            JSONObject().put("satz", e.satz).put("schritte", JSONArray(e.schritte.map { JSONObject().put("art", it.art.name).put("inhalt", it.inhalt) }))
        }).toString()

        fun ausJson(s: String): List<EigenerSatz> {
            val a = JSONArray(s)
            return (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val z = o.getJSONArray("schritte")
                EigenerSatz(o.getString("satz"), (0 until z.length()).map {
                    val x = z.getJSONObject(it); Schritt(Schritt.Art.valueOf(x.getString("art")), x.getString("inhalt"))
                })
            }
        }
    }
}
