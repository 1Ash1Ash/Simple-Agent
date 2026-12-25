package de.simpleagent.kern

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Winziger Befehlserkenner (rund 300 KB, unter 1 ms). Trainiert mit tools/erkenner_training.py;
 * [merkmale] muss dort und hier gleich bleiben.
 *
 * Er wählt nur die Art des Befehls. Uhrzeit, Name usw. liest fester Code aus dem Satz.
 * Klappt eines von beiden nicht sicher, kommt null zurück und der Satz geht weiter an den Helfer.
 */
class Erkenner(ein: InputStream) {
    private val klassen: List<String>
    private val basis: FloatArray
    private val maske: Int
    private val skala: Float
    private val gewichte: Array<ByteArray>

    init {
        DataInputStream(ein.buffered()).use { d ->
            val n = d.readInt(); val bits = d.readInt(); skala = d.readFloat(); maske = (1 shl bits) - 1
            val b = FloatArray(n)
            klassen = (0 until n).map { i ->
                val name = ByteArray(d.readUnsignedShort()).also(d::readFully)
                b[i] = d.readFloat(); String(name, Charsets.UTF_8)
            }
            basis = b
            gewichte = Array(n) { ByteArray(1 shl bits).also(d::readFully) }
        }
    }

    private fun platz(s: String): Int {
        var h = 0x811C9DC5.toInt()
        for (b in s.toByteArray(Charsets.UTF_8)) h = (h xor (b.toInt() and 0xFF)) * 0x01000193
        return h and maske
    }

    private fun merkmale(satz: String): IntArray {
        val w = satz.split(" ")
        val m = HashSet<Int>()
        w.forEach { m += platz("w$it") }
        w.zipWithNext { a, b -> m += platz("b$a $b") }
        m += platz("a" + w.take(2).joinToString(" ")); m += platz("e" + w.last())
        for (x in w) { val y = "<$x>"; for (n in 3..4) for (i in 0..y.length - n) m += platz("c" + y.substring(i, i + n)) }
        return m.toIntArray()
    }

    /** Klasse und Sicherheit von 0 bis 1. */
    fun rate(satz: String): Pair<String, Float> {
        val t = Regeln.glatt(satz); if (t.isEmpty()) return Befehl.HILFE to 1f
        val f = merkmale(t); val teiler = sqrt(f.size.toFloat())
        val z = FloatArray(klassen.size) { k -> basis[k] + f.sumOf { gewichte[k][it].toInt() } * skala / teiler }
        val max = z.max(); var summe = 0f
        for (x in z) summe += exp(x - max)
        return klassen[z.indexOfFirst { it == max }] to 1f / summe
    }

    fun befehl(satz: String): Befehl? = wahl(satz)?.takeIf { it.aktion == "app_oeffnen" && " " !in Regeln.glatt(satz) || Anlass.passt(it, satz) }

    private fun wahl(satz: String): Befehl? {
        val (klasse, sicher) = rate(satz)
        if (sicher < GRENZE || klasse == Befehl.HILFE) return null
        val t = Regeln.glatt(satz)
        // "Schreib Tom, ich bin in zehn Minuten da" ist eine Nachricht und kein Timer.
        if (nachricht.containsMatchIn(t) && !t.contains("kalender")) return null
        // „Das Licht ist schön heute“ erzählt etwas und will nichts.
        if (klasse.substringBefore(':') in setOf("lampe", "musik", "lautstaerke") && erzaehlt.containsMatchIn(t)) return null
        val aktion = klasse.substringBefore(':'); val wert = klasse.substringAfter(':', "")
        return when (aktion) {
            "timer" -> if (Zeit.dauer(t) == null) null else Befehl(aktion, zeit = t,
                text = Regex("\\b(?:für|an) (?:die|den|das) ([a-zäöüß]+)").find(t)?.groupValues?.get(1).orEmpty())
            "wecker" -> if (Zeit.uhrzeit(t) == null) null else Befehl(aktion, zeit = t)
            "termin_neu" -> Zeit.titel(t).removePrefix("beim ").let { if (it.isEmpty() || Zeit.zeitpunkt(t, java.time.LocalDateTime.now()) == null) null else Befehl(aktion, t, it) }
            "termine_lesen" -> Befehl(aktion, zeit = t)
            "app_oeffnen" -> app(t)?.let { Befehl(aktion, text = it) }
            "navigation" -> Regex("\\b(?:nach|zur|zum|zu) (.+?)(?: (?:fahren|gehen|navigieren|laufen))?$").find(t)?.let { Befehl(aktion, text = it.groupValues[1]) }
            "lautstaerke" -> if (wert != "%") Befehl(aktion, wert = wert)
                else t.split(" ").firstNotNullOfOrNull(Zahlen::zahl)?.takeIf { it <= 100 }?.let { Befehl(aktion, wert = "$it") }
            else -> Befehl(aktion, wert = wert)
        }
    }

    private fun app(t: String): String? {
        val w = t.split(" ").toMutableList()
        while (w.isNotEmpty() && w.first() in vorn) w.removeAt(0)
        while (w.isNotEmpty() && w.last() in hinten) w.removeAt(w.lastIndex)
        return w.joinToString(" ").ifEmpty { null }
    }

    companion object {
        const val GRENZE = 0.6f
        private val nachricht = Regex("^(?:schreib|schreibe|schick|schicke|sag|sage|antworte|richte) (?!mir |mich |in |das |es |bescheid)[a-zäöüß]+ .*\\b(?:ich|dass|wir|er|sie|bin|komme)\\b")
        private val erzaehlt = Regex("^(?:(?:ich|er|sie|wir) (?:hab|habe|hat|haben|war|waren|bin)\\b|(?:das licht|die musik|das lied|die lampe) (?:ist|war|hat) (?!(?:viel |ein bisschen |etwas )?(?:zu |noch )?(?:an|aus|laut|leise|dunkel)\\b)|(?:wer|wann|warum) )")
        private val vorn = ("öffne öffnet starte startet start mach macht mache mir geh auf in zeig zeige ich möchte will brauche zu zur wechsel wechsle " +
            "ruf bring mich spring die der den das app").split(" ").toSet()
        private val hinten = "öffnen starten aufmachen auf app an".split(" ").toSet()
    }
}
