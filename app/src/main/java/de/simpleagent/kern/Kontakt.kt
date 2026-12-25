package de.simpleagent.kern

/** Ein Eintrag aus dem Adressbuch. [haupt]: als Standardnummer markiert. */
data class Kontakt(val name: String, val nummer: String, val mobil: Boolean = false, val haupt: Boolean = false)

object Kontakte {
    private fun laut(w: String) = w.lowercase().replace("ph", "f").replace("th", "t").replace("y", "i").replace("ck", "k").replace("c", "k").replace("ß", "ss").filter { it.isLetterOrDigit() }
    private fun worte(t: String) = t.split(Regex("[^\\p{L}\\p{N}]+")).map(::laut).filter { it.isNotEmpty() }
    private fun gleich(a: String, b: String) = a == b || minOf(a.length, b.length) >= 5 && Weckwort.abstand(a, b) <= 1

    /** Genau eine Person, sonst ein [Hinweis]. Bei mehreren Nummern die markierte, dann die Handynummer. */
    fun finde(gesucht: String, alle: List<Kontakt>): Kontakt {
        val g = worte(gesucht.lowercase().replace(Regex("^(?:meine[nmr]?|die|den|der|dem) "), ""))
        if (g.isEmpty()) throw Hinweis("Den Namen habe ich nicht verstanden.")
        fun treffer(tu: (String, String) -> Boolean) = alle.filter { k -> val w = worte(k.name); g.all { x -> w.any { tu(it, x) } } }
        val t = treffer(String::equals).ifEmpty { treffer(::gleich) }
        val genau = t.filter { worte(it.name) == g }.ifEmpty { t }
        val namen = genau.map { it.name }.distinct()
        if (namen.isEmpty()) throw Hinweis("$gesucht finde ich nicht in deinen Kontakten.")
        if (namen.size > 1) throw Hinweis("Da gibt es mehrere: ${Merker.aufzaehlen(namen.take(4))}. Sag bitte den ganzen Namen.")
        return genau.maxBy { (if (it.haupt) 2 else 0) + if (it.mobil) 1 else 0 }
    }

    private val ARTIKEL = setOf("der", "die", "das", "den", "dem", "mein", "meine", "dein", "deine", "unser", "unsere", "sein", "seine", "ihr", "ein", "eine", "kein", "keine")
    /** Aus "dass ich später komme" wird "Ich komme später": Im Nebensatz steht das Verb hinten. */
    fun hauptsatz(t: String): String {
        val w = t.trim().split(" ")
        val n = if (w.size > 2 && w[0].lowercase() in ARTIKEL) 2 else 1
        val r = if (w.size <= n + 1) w else w.take(n) + w.last() + w.subList(n, w.size - 1)
        return r.joinToString(" ").replaceFirstChar { it.uppercase() }
    }

    /** Für WhatsApp-Links: nur Ziffern mit Landesvorwahl. */
    fun international(nummer: String): String { val z = nummer.filter { it.isDigit() || it == '+' }; return when { z.startsWith("+") -> z.drop(1); z.startsWith("00") -> z.drop(2); z.startsWith("0") -> "49" + z.drop(1); else -> z } }
}
