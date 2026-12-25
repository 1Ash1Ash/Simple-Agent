package de.simpleagent.kern

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Das Einzige, was ein Modell liefern darf. Ob es ausgeführt wird, entscheidet allein [Gehirn]. */
data class Befehl(val aktion: String, val zeit: String = "", val text: String = "", val wert: String = "") {
    /**
     * Kommt das Wesentliche im gesprochenen [satz] vor? Kleine Modelle erfinden sonst Angaben oder wiederholen ein Beispiel.
     * Der Satz muss von der Aktion handeln, siehe [Anlass]. Jede Zahl in der Zeit muss gesagt worden sein, vom Text und von der Zeit wenigstens ein Wort.
     */
    fun belegt(satz: String): Boolean {
        if (!Anlass.passt(this, satz)) return false
        fun worte(t: String) = Zeit.saeubern(t).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { w -> Zahlen.zahl(w)?.toString() ?: w }
        val da = worte(satz)
        fun drin(w: String) = da.any { it == w || w.length >= 4 && it.length >= 4 && (it.take(4) == w.take(4) || w in it || it in w) }
        val z = worte(zeit); val t = worte(text).filter { it.length >= 3 || it.all(Char::isDigit) }
        if (z.any { it[0].isDigit() && it != "0" && !drin(it) } || z.isNotEmpty() && z.none(::drin)) return false
        return t.isEmpty() || t.any(::drin) || aktion == "app_oeffnen" && text == "kamera" && da.any { it.startsWith("foto") || it == "bild" || it == "selfie" }
    }

    companion object {
        const val HILFE = "hilfe"
        val AKTIONEN = listOf(
            "timer", "wecker", "termin_neu", "termine_lesen", "app_oeffnen",
            "lampe", "lautstaerke", "musik", "navigation", "wetter", "wecker_aus", "timer_aus", "wecker_zeigen", "timer_zeigen",
            "liste_dazu", "liste_weg", "liste_lesen", "liste_leeren", "merken", "erinnern", "vergessen",
            "anrufen", "nachricht", "nachrichten_lesen",
        )

        fun ausJson(o: JSONObject) = Befehl(
            o.optString("aktion").trim(), o.optString("zeit").trim(), o.optString("text").trim(), o.optString("wert").trim(),
        )

        fun ausJson(s: String): Befehl? = try { ausJson(JSONObject(s)) } catch (_: JSONException) { null }
    }
}

/** Antwort eines Helfers (Cloud oder stärkeres Handy-Modell): etwas zum Vorlesen und/oder Befehle. */
data class Hilfe(val antwort: String, val befehle: List<Befehl>) {
    companion object {
        fun ausJson(s: String): Hilfe? = try {
            val o = JSONObject(s)
            val a = o.optJSONArray("befehle") ?: JSONArray()
            Hilfe(o.optString("antwort").trim(), (0 until a.length()).map { Befehl.ausJson(a.getJSONObject(it)) })
        } catch (_: JSONException) { null }
    }
}
