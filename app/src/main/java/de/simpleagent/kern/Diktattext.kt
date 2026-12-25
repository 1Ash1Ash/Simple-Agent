package de.simpleagent.kern

/** Macht aus Gesprochenem Geschriebenes: gesagte Satzzeichen und Zeilen, Zahlen als Ziffern. */
object Diktattext {
    /** Statt Text: Der zuletzt geschriebene Satz soll wieder weg. */
    const val LOESCHEN = "\b"

    private val WEG = Regex("(?:lösche?|streiche?|entferne) (?:das|den satz|den letzten satz|letzten satz)(?: wieder)?|(?:das|den letzten satz|letzten satz) (?:wieder )?(?:löschen|streichen)")
    // „auf den Punkt“ und „Punkt acht Uhr“ sind keine Satzzeichen.
    private const val NICHT_NACH = "(?<!\\b(?:der|den|dem|des|ein|eine|einen|einem|kein|keinen|diesen|dieser|dieses|jeder|jeden|das|erste|ersten|zweite|zweiten|dritten|letzte|letzten|nächste|nächsten|wichtige|wichtigen|guter|guten|springende|springenden|wunde|wunden|im|am|zum|vom)\\s?)"
    private val ZEICHEN = listOf("Fragezeichen" to "?", "Ausrufezeichen" to "!", "Doppelpunkt" to ":", "Semikolon" to ";", "Punkt" to ".", "Komma" to ",").map { (w, z) ->
        Regex("$NICHT_NACH[\\s,.;:?!]*(?<![\\p{L}\\d])$w(?![\\p{L}\\d])(?!\\s\\d)[,.;:?!]*", RegexOption.IGNORE_CASE) to z }
    private val ZEILE = Regex("[\\s,]*(?<!\\p{L})(neue zeile|neuer absatz|neuen absatz|absatz)(?!\\p{L})[\\s,.;:!?]*", RegexOption.IGNORE_CASE)

    fun wandle(roh: String): String {
        if (WEG.matches(Regeln.glatt(roh))) return LOESCHEN
        var t = ziffern(roh)
        t = ZEILE.replace(t) { m -> if (m.groupValues[1].equals("absatz", true) && m.range.first > 0) m.value else if (m.groupValues[1].contains("zeile", true)) "\n" else "\n\n" }
        for ((r, z) in ZEICHEN) t = r.replace(t, z)
        t = Regex("([.?!]\\s+|\\n)(\\p{Ll})").replace(t) { it.groupValues[1] + it.groupValues[2].uppercase() }
        return t.trim(' ')
    }

    /** Was zwischen [vorher] und [neu] gehört. */
    fun abstand(vorher: CharSequence?, neu: String) = if (vorher.isNullOrEmpty() || vorher.last().isWhitespace() || neu.isEmpty() || neu[0] in "\n.,;:?!") "" else " "

    /** Länge des letzten Satzes am Ende von [t], samt Abstand davor. */
    fun letzterSatz(t: String): Int {
        val ende = t.trimEnd(); if (ende.isEmpty()) return t.length
        val i = Regex("[.?!](?=\\s)|\\n").findAll(ende).lastOrNull()?.range?.last ?: return t.length
        return t.length - (i + 1)
    }

    // ---------- Zahlwörter ----------

    private val KLEIN = mapOf("null" to 0L, "ein" to 1L, "eins" to 1L, "eine" to 1L, "zwei" to 2L, "zwo" to 2L, "drei" to 3L, "vier" to 4L, "fünf" to 5L, "sechs" to 6L, "sieben" to 7L, "acht" to 8L, "neun" to 9L, "zehn" to 10L, "elf" to 11L, "zwölf" to 12L,
        "dreizehn" to 13L, "vierzehn" to 14L, "fünfzehn" to 15L, "sechzehn" to 16L, "siebzehn" to 17L, "achtzehn" to 18L, "neunzehn" to 19L,
        "zwanzig" to 20L, "dreißig" to 30L, "vierzig" to 40L, "fünfzig" to 50L, "sechzig" to 60L, "siebzig" to 70L, "achtzig" to 80L, "neunzig" to 90L)

    fun zahl(wort: String): Long? {
        val w = wort.lowercase()
        KLEIN[w]?.let { return it }
        for ((name, wert) in listOf("tausend" to 1000L, "hundert" to 100L)) {
            val i = w.indexOf(name); if (i < 0) continue
            val vorn = if (i == 0) 1 else zahl(w.take(i)) ?: return null; val r = w.drop(i + name.length).removePrefix("und")
            if (vorn >= if (wert == 100L) 20 else 1000) return null
            val hinten = if (r.isEmpty()) 0 else zahl(r) ?: return null
            return if (hinten < wert) vorn * wert + hinten else null
        }
        val u = w.indexOf("und"); if (u <= 0) return null
        val e = KLEIN[w.take(u)] ?: return null; val z = KLEIN[w.drop(u + 3)] ?: return null
        return if (e in 1..9 && z >= 20) z + e else null
    }

    private val EINHEIT = Regex("(?i)uhr|euro|cent|prozent|grad|kilometer|meter|zentimeter|millimeter|kilo|kilogramm|gramm|liter|milliliter|gigabyte|megabyte")
    private val WORT = Regex("\\p{L}+")

    /** Bis zwölf bleiben Zahlen Wörter, außer vor einer Einheit. „ein“ bleibt immer, meist ist es keine Zahl. */
    fun ziffern(t: String): String {
        var s = Regex("(\\p{L}+) Komma ((?:\\p{L}+)(?: (?:null|eins|zwei|drei|vier|fünf|sechs|sieben|acht|neun)(?!\\p{L}))*)", RegexOption.IGNORE_CASE).replace(t) { m ->
            val a = zahl(m.groupValues[1]); val b = m.groupValues[2].split(' ').map { zahl(it) }
            if (a == null || b.any { it == null }) m.value else "$a,${b.joinToString("")}" }
        val aus = StringBuilder(); var i = 0; var nachUhr = false
        for (m in WORT.findAll(s)) {
            val n = zahl(m.value); val dahinter = s.drop(m.range.last + 1).let { WORT.find(it)?.takeIf { x -> x.range.first == 1 && it[0] == ' ' }?.value }
            val alsZahl = n != null && (n >= 13 || nachUhr && n > 1 || n != 1L && dahinter != null && EINHEIT.matches(dahinter))
            aus.append(s, i, m.range.first).append(if (alsZahl) (if (n!! >= 10_000) "%,d".format(java.util.Locale.GERMANY, n) else "$n") else m.value); i = m.range.last + 1
            nachUhr = m.value.equals("uhr", true) && aus.contains(Regex("\\d+ Uhr$"))
        }
        s = aus.append(s, i, s.length).toString()
        return s
    }
}
