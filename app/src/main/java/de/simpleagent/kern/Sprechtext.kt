package de.simpleagent.kern

/** Schreibt aus, was die Stimmen sonst falsch lesen: Uhrzeiten, Beträge, Daten, Abkürzungen und Zahlen. */
object Sprechtext {
    private val EINER = listOf("null", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn")
    private val ZEHNER = listOf("", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig")
    private val MONATE = listOf("Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember")

    /** [vorn]: steht vor „hundert“, „tausend“ oder „Uhr“, dann „ein“ statt „eins“. */
    fun wort(n: Long, vorn: Boolean = false): String = when {
        n < 0 -> "minus " + wort(-n, vorn)
        n == 1L && vorn -> "ein"
        n < 20 -> EINER[n.toInt()]
        n < 100 -> (if (n % 10 == 0L) "" else wort(n % 10, true) + "und") + ZEHNER[(n / 10).toInt()]
        n < 1000 -> wort(n / 100, true) + "hundert" + rest(n % 100, vorn)
        n < 1_000_000 -> wort(n / 1000, true) + "tausend" + rest(n % 1000, vorn)
        n < 1_000_000_000 -> (n / 1_000_000).let { if (it == 1L) "eine Million" else wort(it) + " Millionen" } + if (n % 1_000_000 == 0L) "" else " " + wort(n % 1_000_000, vorn)
        else -> n.toString().map { EINER[it.digitToInt()] }.joinToString(" ")
    }
    private fun rest(n: Long, vorn: Boolean) = if (n == 0L) "" else wort(n, vorn)
    private fun jahr(n: Long) = if (n in 1100..1999) wort(n / 100) + "hundert" + rest(n % 100, false) else wort(n)

    fun ordnung(n: Int, endung: String): String = when (n) { 1 -> "ers"; 3 -> "drit"; 7 -> "sieb"; 8 -> "ach"; else -> wort(n.toLong()) + if (n < 20) "" else "s" } + endung
    /** Welche Endung nach dem Wort davor passt: „am vierten“, „der vierte“, sonst „vierter“. */
    private fun endung(davor: String) = when (davor.trim().lowercase()) {
        "am", "im", "vom", "zum", "zur", "beim", "dem", "den", "des", "bis", "ab" -> "ten"
        "der", "die", "das" -> "te"
        else -> "ter"
    }

    private val KURZ = listOf("z\\.\\s?B\\." to "zum Beispiel", "d\\.\\s?h\\." to "das heißt", "u\\.\\s?a\\." to "unter anderem", "bzw\\." to "beziehungsweise", "ca\\." to "circa", "usw\\." to "und so weiter",
        "etc\\." to "et cetera", "Nr\\." to "Nummer", "Dr\\." to "Doktor", "Prof\\." to "Professor", "Mio\\." to "Millionen", "Mrd\\." to "Milliarden", "inkl\\." to "inklusive", "ggf\\." to "gegebenenfalls",
        "evtl\\." to "eventuell", "Std\\." to "Stunden", "Min\\." to "Minuten", "Str\\." to "Straße").map { (a, b) -> Regex("(?<![\\p{L}])$a", RegexOption.IGNORE_CASE) to b }
    private val MASSE = listOf("km/h" to "Kilometer pro Stunde", "km" to "Kilometer", "cm" to "Zentimeter", "mm" to "Millimeter", "kg" to "Kilo", "ml" to "Milliliter", "GB" to "Gigabyte", "MB" to "Megabyte", "m²" to "Quadratmeter",
        "m" to "Meter", "g" to "Gramm", "°\\s?C" to "Grad", "°" to "Grad", "%" to "Prozent", "€" to "Euro", "\\$" to "Dollar").map { (a, b) -> Regex("(?<=\\d)\\s?$a(?![\\p{L}\\d/])") to " $b" }
    private val EIN_VOR = "(?=\\s(?:Uhr|Euro|Dollar|Grad|Prozent|Kilometer|Meter|Zentimeter|Kilo|Gramm|Liter|Komma)\\b)"

    fun glatt(text: String): String {
        var t = text.replace('\u00a0', ' ').replace(Regex("https?://(?:www\\.)?([^/\\s]+)\\S*")) { it.groupValues[1] }.replace(Regex("[*_`#]+"), "").replace(Regex("^\\s*[-•]\\s+"), "")
        for ((a, b) in KURZ) t = a.replace(t, b)
        for ((a, b) in MASSE) t = a.replace(t, b)
        t = t.replace(Regex("\\s&\\s"), " und ")
        fun zahl(s: String) = s.toLong()
        fun tag(davor: String, tag: String, monat: String, jahr: String) = davor + ordnung(tag.toInt(), endung(davor)) + " " + monat + if (jahr.isEmpty()) "" else " " + jahr(zahl(jahr))
        // Daten vor den Uhrzeiten, sonst wäre „24.12.“ eine
        t = t.replace(Regex("((?:\\p{L}+\\s)?)\\b(0?[1-9]|[12]\\d|3[01])\\.\\s?(0?[1-9]|1[0-2])\\.(\\d{4})?(?!\\d)")) { m -> tag(m.groupValues[1], m.groupValues[2], MONATE[m.groupValues[3].toInt() - 1], m.groupValues[4]) }
        t = t.replace(Regex("((?:\\p{L}+\\s)?)\\b(\\d{1,2})\\.\\s?(${MONATE.joinToString("|")})\\b(?:\\s(\\d{4}))?")) { m -> tag(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) }
        t = t.replace(Regex("\\b([01]?\\d|2[0-4])(?::([0-5]\\d)(?:\\sUhr\\b)?|\\.([0-5]\\d)\\sUhr\\b)(?![\\d:])")) { m ->
            wort(zahl(m.groupValues[1]), true) + " Uhr" + (m.groupValues[2] + m.groupValues[3]).toLong().let { if (it == 0L) "" else " " + wort(it) } }
        t = t.replace(Regex("(?<![\\d.,])\\d{1,3}(?:\\.\\d{3})+(?![\\d])")) { m -> m.value.replace(".", "").let { if (it.length > 9) it else wort(zahl(it)) } }
        t = t.replace(Regex("\\b(\\d+),(\\d{2})\\s(Euro|Dollar)\\b")) { m -> wort(zahl(m.groupValues[1]), true) + " " + m.groupValues[3] + zahl(m.groupValues[2]).let { if (it == 0L) "" else " " + wort(it) } }
        t = t.replace(Regex("(?<![\\p{L}\\d])(\\d{1,12}),(\\d+)(?![\\p{L}\\d])")) { m -> wort(zahl(m.groupValues[1])) + " Komma " + m.groupValues[2].map { wort(it.digitToInt().toLong()) }.joinToString(" ") }
        t = t.replace(Regex("(?<=\\d)\\s?[-–]\\s?(?=\\d)"), " bis ").replace(Regex("(?<=^|\\s)[-−–](?=\\d)"), "minus ")
        t = t.replace(Regex("\\b(am|im|vom|zum|zur|beim|dem|den|der|die|das)\\s(\\d{1,3})\\.(?=\\s\\p{L})", RegexOption.IGNORE_CASE)) { m -> m.groupValues[1] + " " + ordnung(m.groupValues[2].toInt(), endung(m.groupValues[1])) }
        t = t.replace(Regex("(?<![\\p{L}\\d])1$EIN_VOR"), "ein")
        return t.replace(Regex("(?<![\\p{L}\\d])\\d+(?![\\p{L}\\d])")) { m ->
            val s = m.value
            if (s.length > 9 || s.length > 1 && s[0] == '0') s.map { EINER[it.digitToInt()] }.joinToString(" ") else if (s.length == 4) jahr(zahl(s)) else wort(zahl(s)) }
    }
}
