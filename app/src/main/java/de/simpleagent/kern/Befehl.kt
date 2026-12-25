package de.simpleagent.kern

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Das Einzige, was ein Modell liefern darf. Ob es ausgeführt wird, entscheidet allein [Gehirn]. */
data class Befehl(val aktion: String, val zeit: String = "", val text: String = "", val wert: String = "") {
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
