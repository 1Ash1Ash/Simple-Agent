package de.simpleagent.kern

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Ein Tag, wahlweise mit Uhrzeit. [tagGenannt] sagt, ob der Tag wirklich ausgesprochen wurde. */
data class Zeitpunkt(val tag: LocalDate, val uhr: LocalTime?, val tagGenannt: Boolean)

/**
 * Liest deutsche Zeitangaben. Bewusst fester Code statt KI: kleine Modelle verrechnen sich,
 * und ein falsch gestellter Wecker fällt erst auf, wenn es zu spät ist.
 */
object Zeit {
    private val wochentage = listOf("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag")
    private val monate = listOf(
        "januar", "februar", "märz", "april", "mai", "juni",
        "juli", "august", "september", "oktober", "november", "dezember",
    )

    fun saeubern(text: String): String = text.lowercase()
        .replace(Regex("[,;!?\"„“]"), " ")
        .replace(Regex("\\.(?=\\s*$)"), "")
        .replace("sonnabend", "samstag").replace("jänner", "januar")
        .replace(Regex("\\s+"), " ").trim()

    // ---------- Dauer ----------

    private fun einheit(w: String): Int? = when (w) {
        "sekunde", "sekunden", "sek", "s" -> 1
        "minute", "minuten", "min", "minütchen" -> 60
        "stunde", "stunden", "std", "h" -> 3600
        else -> null
    }

    /** Sekunden, oder null. Mit [streng] darf außer der Dauer nichts im Text stehen. */
    fun dauer(text: String, streng: Boolean = false): Int? {
        val w = saeubern(text).replace(Regex("(\\d)([a-z])"), "$1 $2").split(" ").filter { it.isNotEmpty() }
        val fuell = setOf("in", "und", "von", "auf", "für", "nach", "noch", "etwa", "genau", "ca", "circa")
        var summe = 0.0; var gefunden = false; var rest = false; var i = 0; var letzte = 0
        while (i < w.size) {
            val wort = w[i]; val naechstes = w.getOrNull(i + 1)
            val e = naechstes?.let(::einheit)
            val fest = when (wort) {
                "viertelstunde" -> 900; "dreiviertelstunde" -> 2700
                "halbstunde" -> 1800; else -> null
            }
            val halb = when (wort) {
                "anderthalb" -> 1.5
                "halbe", "halben", "halb" -> 0.5
                else -> if (wort.endsWith("einhalb") && wort.length > 7)
                    Zahlen.zahl(wort.dropLast(7))?.plus(0.5) else wort.replace(',', '.').takeIf { '.' in it }?.toDoubleOrNull()
            }
            val n = Zahlen.zahl(wort)
            when {
                fest != null -> { summe += fest; gefunden = true; letzte = 0; i++ }
                halb != null && e != null -> { summe += halb * e; gefunden = true; letzte = 0; i += 2 }
                n != null && e != null -> { summe += n.toDouble() * e; gefunden = true; letzte = e; i += 2 }
                // "eine viertelstunde", "eine halbe stunde"
                n == 1 && naechstes != null && (naechstes.endsWith("viertelstunde") || naechstes.startsWith("halb")) -> i++
                // "eine dreiviertel stunde"
                (wort == "dreiviertel" || wort == "viertel") && e == 3600 -> {
                    summe += if (wort == "viertel") 900 else 2700; gefunden = true; letzte = 0; i += 2
                }
                // "eine stunde dreißig"
                n != null && letzte > 1 -> { summe += n * (letzte / 60); letzte = 0; i++ }
                else -> { if (wort !in fuell) rest = true; i++ }
            }
        }
        if (!gefunden || (streng && rest)) return null
        return summe.toInt().takeIf { it in 1..86_400 }
    }

    // ---------- Uhrzeit ----------

    private const val W = "([a-zäöüß0-9]+)"

    fun uhrzeit(text: String): LocalTime? {
        val t = saeubern(text)
        val roh = uhrzeitRoh(t) ?: return null
        val nachmittag = Regex("\\b(abends?|nachmittags?)\\b").containsMatchIn(t)
        val mittag = Regex("\\bmittags?\\b").containsMatchIn(t)
        return when {
            nachmittag && roh.hour in 1..11 -> roh.plusHours(12)
            mittag && roh.hour in 1..4 -> roh.plusHours(12)
            else -> roh
        }
    }

    private fun stunde(w: String) = Zahlen.zahl(w)?.takeIf { it in 0..24 }?.rem(24)
    private fun uhr(h: Int, m: Int): LocalTime? =
        if (m in -59..59) LocalTime.of(Math.floorMod(h, 24), 0).plusMinutes(m.toLong()) else null

    private fun uhrzeitRoh(t: String): LocalTime? {
        Regex("\\b(\\d{1,2}):(\\d{2})\\b").find(t)?.let { m -> return genau(m.groupValues[1], m.groupValues[2]) }
        Regex("\\b(\\d{1,2})\\.(\\d{2}) ?uhr\\b").find(t)?.let { m -> return genau(m.groupValues[1], m.groupValues[2]) }
        Regex("\\b$W(?: minuten)? (vor|nach) halb $W").find(t)?.let { m ->
            val n = Zahlen.zahl(m.groupValues[1]); val h = stunde(m.groupValues[3])
            if (n != null && h != null) return uhr(h - 1, if (m.groupValues[2] == "vor") 30 - n else 30 + n)
        }
        Regex("\\bhalb $W").find(t)?.let { m -> stunde(m.groupValues[1])?.let { return uhr(it - 1, 30) } }
        Regex("\\bviertel (vor|nach) $W").find(t)?.let { m ->
            stunde(m.groupValues[2])?.let { return uhr(it, if (m.groupValues[1] == "vor") -15 else 15) }
        }
        Regex("\\bdrei ?viertel $W").find(t)?.let { m -> stunde(m.groupValues[1])?.let { return uhr(it - 1, 45) } }
        Regex("\\bviertel $W").find(t)?.let { m -> stunde(m.groupValues[1])?.let { return uhr(it - 1, 15) } }
        Regex("\\b$W(?: minuten)? (vor|nach) $W").find(t)?.let { m ->
            val n = Zahlen.zahl(m.groupValues[1]); val h = stunde(m.groupValues[3])
            if (n != null && h != null && n < 60) return uhr(h, if (m.groupValues[2] == "vor") -n else n)
        }
        Regex("\\b$W uhr(?: $W)?").find(t)?.let { m ->
            stunde(m.groupValues[1])?.let { h ->
                return uhr(h, Zahlen.zahl(m.groupValues[2])?.takeIf { it < 60 } ?: 0)
            }
        }
        Regex("\\b(?:um|gegen|auf|ab) $W").find(t)?.let { m -> stunde(m.groupValues[1])?.let { return uhr(it, 0) } }
        if (Regex("\\bmitternacht\\b").containsMatchIn(t)) return LocalTime.MIDNIGHT
        // Nur noch eine nackte Zahl übrig: "sieben", "morgen früh sieben"
        val zahlen = t.split(" ").mapNotNull { w -> stunde(w)?.takeIf { w !in setOf("ein", "eine", "einen", "einer", "einem") } }
        if (zahlen.size == 1) return uhr(zahlen[0], 0)
        if (Regex("\\bmittags?\\b").containsMatchIn(t)) return LocalTime.NOON
        return null
    }

    private fun genau(h: String, m: String): LocalTime? {
        val hh = h.toInt(); val mm = m.toInt()
        return if (hh in 0..24 && mm in 0..59) LocalTime.of(hh % 24, mm) else null
    }

    // ---------- Tag ----------

    /** Tag und der Text ohne die Tagesangabe. */
    private fun tag(t: String, heute: LocalDate): Pair<LocalDate?, String> {
        fun ohne(m: MatchResult) = t.removeRange(m.range).replace(Regex("\\s+"), " ").trim()
        fun datum(tag: Int, monat: Int, jahr: Int?): LocalDate? = try {
            if (jahr != null) LocalDate.of(if (jahr < 100) 2000 + jahr else jahr, monat, tag)
            else LocalDate.of(heute.year, monat, tag).let { if (it < heute) LocalDate.of(heute.year + 1, monat, tag) else it }
        } catch (_: DateTimeException) { null }

        Regex("(?:\\bam |\\bden )?\\b([a-zäöüß0-9]+\\.?) ?(${monate.joinToString("|")})(?: (\\d{4}))?\\b").find(t)?.let { m ->
            val n = Zahlen.ordnung(m.groupValues[1]) ?: Zahlen.zahl(m.groupValues[1])
            if (n != null) return datum(n, monate.indexOf(m.groupValues[2]) + 1, m.groupValues[3].toIntOrNull()) to ohne(m)
        }
        Regex("(?:\\bam |\\bden )?(?<!um )\\b(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{4}|\\d{2})?(?!\\d)|$)").find(t)?.takeIf { it.groupValues[2].toInt() in 1..12 }?.let { m ->
            return datum(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toIntOrNull()) to ohne(m)
        }
        Regex("\\bin $W (tag|tagen|woche|wochen)\\b").find(t)?.let { m ->
            Zahlen.zahl(m.groupValues[1])?.let { n ->
                return heute.plusDays(n * if (m.groupValues[2].startsWith("w")) 7L else 1L) to ohne(m)
            }
        }
        Regex("(?<![a-zäöüß])übermorgen\\b").find(t)?.let { return heute.plusDays(2) to ohne(it) }
        Regex("\\bheute( morgen| früh)?\\b").find(t)?.let { return heute to ohne(it) }
        Regex("\\b(nächste woche )?(?:am |nächsten |kommenden |diesen )*(${wochentage.joinToString("|")})(abend|nachmittag|mittag|morgen|früh)?\\b( nächster woche| nächste woche)?").find(t)?.let { m ->
            val ziel = wochentage.indexOf(m.groupValues[2]) + 1
            val d = if (m.groupValues[1].isNotEmpty() || m.groupValues[4].isNotEmpty())
                heute.plusDays((8 - heute.dayOfWeek.value + ziel - 1).toLong())
            else heute.plusDays(((ziel - heute.dayOfWeek.value + 6) % 7 + 1).toLong())
            return d to (ohne(m) + " " + m.groupValues[3]).trim()
        }
        Regex("\\bmorgen\\b").find(t)?.let { return heute.plusDays(1) to ohne(it) }
        return null to t
    }

    fun zeitpunkt(text: String, jetzt: LocalDateTime): Zeitpunkt? {
        val t = saeubern(text)
        if (Regex("\\bin\\b").containsMatchIn(t)) dauer(t)?.let { s ->
            val z = jetzt.plusSeconds(s.toLong())
            return Zeitpunkt(z.toLocalDate(), z.toLocalTime().withSecond(0).withNano(0), true)
        }
        val (tag, rest) = tag(t, jetzt.toLocalDate())
        val uhr = uhrzeit(rest)
        if (tag == null && uhr == null) return null
        if (tag != null) return Zeitpunkt(tag, uhr, true)
        // Kein Tag genannt: das nächste Mal, dass diese Uhrzeit kommt.
        val h = jetzt.toLocalDate()
        return Zeitpunkt(if (uhr!! > jetzt.toLocalTime()) h else h.plusDays(1), uhr, false)
    }

    /** Der genannte Tag, oder null. */
    fun nurTag(text: String, heute: LocalDate): LocalDate? = tag(saeubern(text), heute).first

    private val zeitwoerter = setOf(
        "um", "gegen", "ab", "uhr", "halb", "viertel", "dreiviertel", "vor", "nach", "minuten",
        "abends", "morgens", "früh", "nachmittags", "mittags",
    )
    private val fuellwoerter = ("trag trage ein eine einen neuer neuen neue termin termine erinnerung mir mich für erstelle erstell mach " +
        "mache leg lege an in den dem der die kalender eintragen schreib schreibe notier notiere erinnere erinner ich habe hab das ist " +
        "setz setze plane plan kalendereintrag speicher speichere bitte um am auf dran daran mal und es").split(" ").toSet()

    /** Was von einem Termin-Satz übrig bleibt, wenn Zeit und Füllwörter weg sind. */
    fun titel(text: String): String {
        val w = tag(saeubern(text), LocalDate.of(2000, 1, 1)).second.split(" ").toMutableList()
        fun zahl(x: String) = Regex("\\d{1,2}[:.]\\d{2}").matches(x) || (Zahlen.zahl(x) != null && !x.startsWith("ein"))
        var i = 0
        while (i < w.size) {
            var j = i
            while (j < w.size && (w[j] in zeitwoerter || zahl(w[j]))) j++
            if ((i until j).any { zahl(w[it]) }) { repeat(j - i) { w.removeAt(i) }; break }
            i = maxOf(j, i + 1)
        }
        while (w.isNotEmpty() && w.first() in fuellwoerter) w.removeAt(0)
        while (w.isNotEmpty() && w.last() in fuellwoerter) w.removeAt(w.lastIndex)
        return w.joinToString(" ")
    }

    // ---------- Aussprechen ----------

    fun sag(uhr: LocalTime) = if (uhr.minute == 0) "${uhr.hour} Uhr" else "%d Uhr %02d".format(uhr.hour, uhr.minute)

    fun sag(tag: LocalDate, heute: LocalDate): String = when (tag) {
        heute -> "heute"
        heute.plusDays(1) -> "morgen"
        heute.plusDays(2) -> "übermorgen"
        else -> wochentage[tag.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() } +
            ", ${tag.dayOfMonth}. " + monate[tag.monthValue - 1].replaceFirstChar { it.uppercase() } +
            if (tag.year != heute.year) " ${tag.year}" else ""
    }

    fun sagDauer(sek: Int): String {
        fun teil(n: Int, eins: String, viele: String) = if (n == 0) null else if (n == 1) "1 $eins" else "$n $viele"
        return listOfNotNull(
            teil(sek / 3600, "Stunde", "Stunden"), teil(sek / 60 % 60, "Minute", "Minuten"), teil(sek % 60, "Sekunde", "Sekunden"),
        ).joinToString(" und ")
    }
}
