package de.simpleagent.kern

/** Macht aus deutschen Zahlwörtern Zahlen ("fünfundvierzig" -> 45). Reicht bis 999. */
object Zahlen {
    private val einer = mapOf(
        "null" to 0, "ein" to 1, "eins" to 1, "eine" to 1, "einen" to 1, "einer" to 1, "einem" to 1,
        "zwei" to 2, "zwo" to 2, "drei" to 3, "vier" to 4, "fünf" to 5, "sechs" to 6, "sieben" to 7,
        "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwölf" to 12, "dreizehn" to 13,
        "vierzehn" to 14, "fünfzehn" to 15, "sechzehn" to 16, "siebzehn" to 17, "achtzehn" to 18,
        "neunzehn" to 19,
    )
    private val zehner = mapOf(
        "zwanzig" to 20, "dreißig" to 30, "dreissig" to 30, "vierzig" to 40, "fünfzig" to 50,
        "sechzig" to 60, "siebzig" to 70, "achtzig" to 80, "neunzig" to 90,
    )

    fun zahl(wort: String): Int? {
        wort.toIntOrNull()?.let { return it.takeIf { n -> n in 0..9999 } }
        einer[wort]?.let { return it }
        zehner[wort]?.let { return it }
        val h = wort.indexOf("hundert")
        if (h >= 0) {
            val vorn = if (h == 0) 1 else einer[wort.substring(0, h)]?.takeIf { it in 1..9 } ?: return null
            val rest = wort.substring(h + 7).removePrefix("und")
            return vorn * 100 + (if (rest.isEmpty()) 0 else zahl(rest)?.takeIf { it < 100 } ?: return null)
        }
        val u = wort.indexOf("und")
        if (u > 0) {
            val e = einer[wort.substring(0, u)]?.takeIf { it in 1..9 } ?: return null
            return zehner[wort.substring(u + 3)]?.plus(e)
        }
        return null
    }

    private val besondere = mapOf("erst" to 1, "dritt" to 3, "siebt" to 7, "siebent" to 7, "acht" to 8)

    /** "dritten" -> 3, "einundzwanzigsten" -> 21, "3." -> 3 */
    fun ordnung(wort: String): Int? {
        if (wort.endsWith(".")) return wort.dropLast(1).toIntOrNull()?.takeIf { it in 1..31 }
        val stamm = listOf("en", "er", "e").firstOrNull { wort.endsWith(it) }?.let { wort.removeSuffix(it) } ?: return null
        besondere[stamm]?.let { return it }
        val grund = when {
            stamm.endsWith("st") -> stamm.dropLast(2)
            stamm.endsWith("t") -> stamm.dropLast(1)
            else -> return null
        }
        return zahl(grund)?.takeIf { it in 1..31 }
    }
}
