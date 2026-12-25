package de.simpleagent.kern

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** Harmlose Auskünfte ohne KI, Internet und Freigabe: Uhrzeit, Datum, Akku, Rechnen. Sie verändern nichts. */
object Sofort {
    const val KANN = "Ich stelle Timer und Wecker, trage Termine ein und lese sie vor, öffne Apps, starte Musik und Navigation, " +
        "schalte die Taschenlampe und die Lautstärke, rufe an, verschicke Nachrichten und führe Listen. Uhrzeit, Datum, Akku, Wetter und Rechnen gehen auch."

    /** Fragt nur, was möglich ist. Darauf folgt immer eine Auskunft und nie eine Aktion. */
    private val FAEHIG = Regex("^(?:und |sag |sag mir |erzähl |erzähl mir |zeig mir |erkläre? mir )*(?:" + listOf(
        "was (?:du )?(?:kannst|könntest|kann)(?: du| ihr| die app| der assistent| simple agent| dieser assistent)?(?: (?:denn|eigentlich|alles|so|noch|sonst|für|mich|mir|hier|überhaupt|du|auf|dem|handy|jetzt))*(?: (?:machen|tun|helfen|ausführen|erledigen|übernehmen))?",
        "was (?:kann|könnte) ich(?: (?:dich|dir|mit|alles|denn|so|hier|noch))*(?: (?:fragen|sagen|machen|tun|anstellen))",
        "(?:wobei|wie|womit|bei was) kannst du(?: (?:mir|uns|denn|alles|so))*(?: (?:helfen|behilflich sein|nützen))",
        "(?:welche|was für|was sind deine|was sind die|deine)(?: \\p{L}+)? ?(?:befehle|funktionen|fähigkeiten|kommandos|aufgaben)(?: (?:kennst|kannst|verstehst|hast|gibt|beherrschst|du|es|alles|denn|so|ausführen|machen))*",
        "was du (?:alles |so |denn |noch )*kannst", "hilfe").joinToString("|") + ")$")

    /** [akku] in Prozent, oder null wenn unbekannt. */
    fun antwort(satz: String, jetzt: LocalDateTime, akku: () -> Int?): String? {
        val t = Regeln.glatt(satz).replace(Regex("^(?:mir sagen|weißt du|sagst du mir) (?=w)"), ""); val heute = jetzt.toLocalDate()
        fun m(muster: String) = Regex("^(?:$muster)$").find(t)?.groupValues
        m("(?:sag mir )?(?:wie spät (?:ist es|es (?:jetzt |gerade )?ist|haben wir(?: es)?)|wie ?viel uhr (?:ist es|es ist|haben wir)|(?:die )?uhrzeit|wie ist die uhrzeit)(?: jetzt| gerade)?")
            ?.let { return "Es ist ${Zeit.sag(jetzt.toLocalTime())}." }
        m("(?:sag mir )?(?:welcher (?:wochen)?tag ist(?: heute)?|welche[ns] (?:tag|datum) (?:haben wir|ist)(?: heute)?|(?:das |welches )?datum(?: von)?(?: heute)?|der wievielte ist heute|den wievielten haben wir(?: heute)?|was (?:ist|haben wir)(?: heute)? für (?:ein(?:en)? tag|ein datum)(?: heute)?)")
            ?.let { return "Heute ist ${lang(heute)}." }
        m("(?:wie ?viele tage|wie lange)(?: sind es| ist es| dauert es)?(?: noch)? bis (?:zum |zur |zu )?(.+)")?.let { g ->
            fest(g[1], heute)?.let { tag ->
                val n = ChronoUnit.DAYS.between(heute, tag)
                return when (n) { 0L -> "Das ist heute."; 1L -> "Das ist morgen."; else -> "Noch $n Tage, das ist ${lang(tag)}." }
            }
        }
        m("(?:welcher (?:wochen)?tag ist|was für ein tag ist) (.+)")?.let { g -> fest(g[1], heute)?.let { return "Das ist ${lang(it)}." } }
        m("(?:wie (?:voll|leer) ist|wie steht es um) (?:der|mein|den|meinen) akku(?: noch)?|(?:mein |der )?akku(?:stand)?|wie ?viel (?:akku|prozent akku|batterie)(?: hab ich| habe ich| ist| hat das handy)?(?: noch)?(?: übrig| da)?")
            ?.let { return akku()?.let { "Der Akku hat noch $it Prozent." } ?: "Den Akkustand kann ich gerade nicht lesen." }
        // Nicht über glatt(): das streicht „kannst du“ als Höflichkeit.
        if (FAEHIG.matches(Zeit.saeubern(satz).replace(Regex("\\b(?:bitte|mal|doch|eigentlich) ?"), "").trim())) return KANN
        m("(?:welches|was für ein) jahr (?:haben wir|ist(?: es)?)(?: gerade| jetzt)?")?.let { return "Wir haben ${heute.year}." }
        m("(?:welcher|welchen|was für ein(?:en)?) monat (?:haben wir|ist(?: es)?)(?: gerade| jetzt)?")?.let { return "Es ist ${heute.month.getDisplayName(TextStyle.FULL, Locale.GERMAN)}." }
        m("wer bist du|wie heißt du|was bist du|wie ist dein name")?.let { return "Ich bin Simple-Agent, dein Assistent auf diesem Handy." }
        m("hallo|hi|hey|guten tag|servus|moin|grüß dich")?.let { return "Hallo. Was kann ich tun?" }
        m("danke(?: schön| dir)?|vielen dank|dankeschön")?.let { return "Gerne." }
        // Nicht über glatt(): das streicht "mal", und saeubern() trennt "3,5".
        val r = Zeit.saeubern(satz.replace(Regex("(\\d),(\\d)"), "$1 komma $2"))
            // „siebzehnmal sechs“ schreibt die Spracherkennung gern zusammen.
            .replace(Regex("(?<=\\p{L}{2})mal (?=[\\p{L}\\d]+$)"), " mal ")
            .replace(Regex("^(?:kannst du |sag mir )?(?:bitte )?(?:was (?:ist|sind|ergibt|macht)|wie ?viel (?:ist|sind|ergibt|macht)|rechne(?: mal| bitte| doch)*(?: aus)?|berechne|und) "), "")
        return Rechnen.rechne(r)
    }

    private fun lang(t: LocalDate) = "${t.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.GERMAN)}, der ${t.dayOfMonth}. ${t.month.getDisplayName(TextStyle.FULL, Locale.GERMAN)} ${t.year}"

    private fun fest(wort: String, heute: LocalDate): LocalDate? {
        fun naechster(tag: Int, monat: Int) = LocalDate.of(heute.year, monat, tag).let { if (it < heute) it.plusYears(1) else it }
        return when (wort) {
            "weihnachten", "heiligabend", "heilig abend" -> naechster(24, 12)
            "silvester" -> naechster(31, 12)
            "neujahr" -> naechster(1, 1)
            "nikolaus" -> naechster(6, 12)
            "halloween" -> naechster(31, 10)
            "ostern", "ostersonntag" -> ostern(heute.year).let { if (it < heute) ostern(heute.year + 1) else it }
            else -> Zeit.nurTag(wort, heute)
        }
    }

    /** Gaußsche Osterformel in der Fassung von Meeus/Jones/Butcher. */
    fun ostern(j: Int): LocalDate {
        val a = j % 19; val b = j / 100; val c = j % 100; val d = b / 4; val e = b % 4; val g = (8 * b + 13) / 25
        val h = (19 * a + b - d - g + 15) % 30; val i = c / 4; val k = c % 4; val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451; val n = h + l - 7 * m + 114
        return LocalDate.of(j, n / 31, n % 31 + 1)
    }
}

/** Grundrechenarten, Prozent und Hochzahlen aus gesprochenem Deutsch. Punkt vor Strich. */
object Rechnen {
    private val zeichen = mapOf("plus" to '+', "+" to '+', "und" to '+', "minus" to '-', "-" to '-', "weniger" to '-', "mal" to '*', "x" to '*', "*" to '*', "×" to '*',
        "durch" to '/', "geteilt" to '/', "/" to '/', "hoch" to '^')

    /** Null, wenn der Satz keine vollständige Rechnung ist. */
    fun rechne(text: String): String? {
        val w = text.replace("geteilt durch", "geteilt").replace(Regex("(?<=[\\d\\s])([+*×/-])(?=[\\d\\s])"), " $1 ").replace("%", " prozent").trim().split(Regex("\\s+"))
        val zahlen = mutableListOf<Double>(); val ops = mutableListOf<Char>()
        var i = 0
        while (true) {
            var minus = false
            if (w.getOrNull(i) == "minus") { minus = true; i++ }
            val (z, n) = zahl(w, i) ?: return null
            i += n; var x = if (minus) -z else z
            if (w.getOrNull(i) == "quadrat" ) { x *= x; i++ }
            if (w.getOrNull(i) == "prozent" && w.getOrNull(i + 1) == "von") { zahlen += x / 100; ops += '*'; i += 2; continue }
            zahlen += x
            if (i == w.size) break
            ops += zeichen[w[i]] ?: return null
            i++
        }
        if (ops.isEmpty()) return null
        for (stufe in listOf("^", "*/", "+-")) {
            var k = 0
            while (k < ops.size) if (ops[k] in stufe) {
                val a = zahlen[k]; val b = zahlen.removeAt(k + 1)
                zahlen[k] = when (ops.removeAt(k)) { '+' -> a + b; '-' -> a - b; '*' -> a * b; '^' -> Math.pow(a, b); else -> if (b == 0.0) return "Durch null kann man nicht teilen." else a / b }
            } else k++
        }
        val e = zahlen[0]
        if (e.isNaN() || e.isInfinite() || abs(e) >= 1e15) return "Das ist mir zu groß."
        val r = round(e * 1000) / 1000; val genau = abs(r - e) <= 1e-9 * maxOf(1.0, abs(e))
        val s = if (r == round(r)) "%d".format(r.toLong()) else java.math.BigDecimal.valueOf(r).stripTrailingZeros().toPlainString().replace('.', ',')
        return "Das ist ${if (genau) "" else "ungefähr "}${s.replace("-", "minus ")}."
    }

    /** Zahl ab Wort [i] und wie viele Wörter sie belegt: "drei komma fünf", "3,5", "zweitausend". */
    private fun zahl(w: List<String>, i: Int): Pair<Double, Int>? {
        val s = w.getOrNull(i) ?: return null
        val ganz = (if (Regex("\\d{1,3}(\\.\\d{3})+|\\d{1,15}").matches(s)) s.replace(".", "").toLong() else gross(s)) ?: return null
        if (w.getOrNull(i + 1) != "komma") return ganz.toDouble() to 1
        var nach = ""; var k = i + 2
        while (k < w.size) { val d = Zahlen.zahl(w[k]) ?: break; nach += d; k++ }
        return if (nach.isEmpty()) null else "$ganz.$nach".toDouble() to k - i
    }

    private fun gross(s: String): Long? {
        Zahlen.zahl(s)?.let { return it.toLong() }
        val t = s.indexOf("tausend"); if (t < 0) return null
        val vorn = if (t == 0) 1 else Zahlen.zahl(s.substring(0, t)) ?: return null
        val rest = s.substring(t + 7).removePrefix("und")
        return vorn * 1000L + if (rest.isEmpty()) 0 else Zahlen.zahl(rest)?.takeIf { it < 1000 } ?: return null
    }
}
