package de.simpleagent.kern

import org.json.JSONArray
import org.json.JSONObject

/** Listen und Gemerktes. Reine Daten, ohne Android. */
data class Merker(val listen: Map<String, List<String>> = emptyMap(), val gemerkt: List<String> = emptyList()) {

    fun dazu(liste: String, dinge: List<String>): Merker = copy(listen = listen + (liste to (listen[liste].orEmpty() + dinge.filter { d -> listen[liste].orEmpty().none { it.equals(d, true) } })))
    fun leere(liste: String) = copy(listen = listen - liste)
    /** Streicht, was gemeint ist: "die Milch" trifft "Milch", "Milch" auch "2 Liter Milch". */
    fun streiche(liste: String, dinge: List<String>): Merker {
        val rest = listen[liste].orEmpty().filter { da -> dinge.none { passt(da, it) } }
        return copy(listen = if (rest.isEmpty()) listen - liste else listen + (liste to rest))
    }

    /** Alles Gemerkte, in dem jedes wichtige Wort der Frage vorkommt. */
    fun suche(frage: String): List<String> {
        val w = wichtig(frage)
        return if (w.isEmpty()) emptyList() else gemerkt.filter { g -> val da = worte(g); w.all { x -> da.any { gleich(it, x) } } }
    }

    fun zuJson() = JSONObject().put("listen", JSONObject().apply { listen.forEach { (k, v) -> put(k, JSONArray(v)) } }).put("gemerkt", JSONArray(gemerkt))

    companion object {
        fun ausJson(o: JSONObject): Merker {
            fun JSONArray?.texte() = this?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
            val l = o.optJSONObject("listen") ?: JSONObject()
            return Merker(l.keys().asSequence().associateWith { l.optJSONArray(it).texte() }.filterValues { it.isNotEmpty() }, o.optJSONArray("gemerkt").texte())
        }

        private fun worte(t: String) = t.lowercase().split(Regex("[^a-zäöüß0-9]+")).filter { it.isNotEmpty() }
        private val nebensache = ("wo was wer wann wie wieviel welche welcher welches warum ist sind war steht stehen liegt liegen hat habe hab haben heißt heißen mein meine meinen meiner meinem dein deine der die das den dem " +
            "ein eine einen ich du mir mich dir dich noch mal denn eigentlich gerade jetzt nochmal bitte weißt über von vom für in im an am auf zu zum zur mit und dass es hier wohnt parkt geparkt gelegt gesagt gemerkt").split(" ").toSet()
        fun wichtig(t: String) = worte(t).filter { it !in nebensache }
        private fun gleich(a: String, b: String) = a == b || minOf(a.length, b.length) >= 4 && (a.startsWith(b) || b.startsWith(a)) && kotlin.math.abs(a.length - b.length) <= 2
        private fun passt(da: String, gesucht: String): Boolean { val g = wichtig(gesucht).ifEmpty { worte(gesucht) }; val d = worte(da); return g.isNotEmpty() && g.all { x -> d.any { gleich(it, x) } } }

        /** "milch, eier und brot" wird zu drei Einträgen. */
        fun teile(t: String) = t.split(Regex("\\s*,\\s*|\\s+und\\s+|\\s+sowie\\s+")).map { it.trim().replace(Regex("^(?:noch |bitte |auch |die |das |den |der |etwas )+"), "") }.filter { it.isNotEmpty() }.map { it.replaceFirstChar { c -> c.uppercase() } }

        /** Einheitlicher Name der Liste. */
        fun liste(t: String) = when (val n = t.lowercase().replace("-", "").replace(" ", "")) { "liste", "einkaufszettel", "einkaufsliste", "" -> "Einkaufsliste"; "todoliste" -> "Aufgabenliste"; else -> n.replaceFirstChar { it.uppercase() } }

        fun aufzaehlen(l: List<String>) = if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " und " + l.last()
    }
}
