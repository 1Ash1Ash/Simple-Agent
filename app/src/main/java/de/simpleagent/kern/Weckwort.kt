package de.simpleagent.kern

/** Sucht das Weckwort im erkannten Text und verzeiht kleine Hörfehler ("Comput", "Komputer"). */
class Weckwort(wort: String) {
    private val soll = zerlege(wort).ifEmpty { listOf("computer") }

    /** Null: nicht gerufen. Sonst der Text nach dem Weckwort (leer, wenn nur gerufen wurde). */
    fun nachWeckwort(text: String): String? {
        val original = text.trim().split(Regex("\\s+"))
        val ist = original.map { klar(it) }
        // Nur am Satzanfang ("Hey Computer, ..."), sonst löst jedes Gespräch über Computer aus.
        for (start in 0..minOf(2, ist.size - soll.size)) {
            if (soll.indices.all { aehnlich(ist[start + it], soll[it]) } && ist.take(start).all { it in ANREDE })
                return original.drop(start + soll.size).joinToString(" ").trimStart(',', '.', ' ')
        }
        return null
    }

    companion object {
        /** Nimmt jeden Ruf am Anfang weg, auch doppelte: „Computer, Computer, stopp“ wird „stopp“. */
        fun ohne(text: String, rufe: Collection<String>): String {
            val w = rufe.filter { it.isNotBlank() }.map(::Weckwort); var t = text.trim()
            while (true) t = w.firstNotNullOfOrNull { it.nachWeckwort(t) } ?: return t
        }

        /**
         * Was sich aus [saetze] als Vorschlag lohnt: mindestens zweimal gesagt, das Häufigste zuerst. Ohne Weckwort, denn das kann sich ändern,
         * und ohne bloße Antworten wie „stopp“ oder „ja“.
         */
        fun vorschlaege(saetze: List<String>, rufe: Collection<String>): List<String> = saetze.map { ohne(it, rufe) }
            .filter { it.length in 3..32 && Gehirn.jaNein(it).let { j -> j == null || it.trim().split(' ').size > 2 } }.map { it.replaceFirstChar { c -> c.uppercase() } }
            .groupBy { it.lowercase().trim('.', '?', '!', ' ') }.values.filter { it.size >= 2 }.sortedByDescending { it.size }.map { it[0] }
        private val ANREDE = setOf("hey", "hei", "hallo", "ok", "okay", "he", "hi", "du", "ey", "ja").map(::klar).toSet()
        private fun klar(w: String) = w.lowercase().filter { it.isLetterOrDigit() }.replace("k", "c")
        private fun zerlege(s: String) = s.trim().split(Regex("\\s+")).map { klar(it) }.filter { it.isNotEmpty() }

        fun aehnlich(a: String, b: String): Boolean {
            if (a == b) return true
            if (b.length < 5) return false
            // Endung verschluckt
            if (a.length >= 5 && b.length - a.length in 1..3 && b.startsWith(a)) return true
            return abstand(a, b) <= if (b.length >= 7) 2 else 1
        }

        fun abstand(a: String, b: String): Int {
            var alt = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val neu = IntArray(b.length + 1); neu[0] = i
                for (j in 1..b.length) neu[j] = minOf(alt[j] + 1, neu[j - 1] + 1, alt[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                alt = neu
            }
            return alt[b.length]
        }
    }
}
