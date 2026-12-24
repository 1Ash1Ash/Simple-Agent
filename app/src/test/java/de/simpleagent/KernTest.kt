package de.simpleagent

import de.simpleagent.kern.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ZeitTest {
    // Donnerstag
    private val jetzt = LocalDateTime.of(2026, 12, 24, 20, 0)
    private fun tag(s: String) = Zeit.zeitpunkt(s, jetzt)!!.tag
    private fun uhr(s: String) = Zeit.uhrzeit(s).toString()

    @Test fun zahlen() {
        assertEquals(45, Zahlen.zahl("fünfundvierzig")); assertEquals(120, Zahlen.zahl("hundertzwanzig"))
        assertEquals(250, Zahlen.zahl("zweihundertfünfzig")); assertNull(Zahlen.zahl("hund")); assertNull(Zahlen.zahl("und"))
        assertEquals(3, Zahlen.ordnung("dritten")); assertEquals(21, Zahlen.ordnung("einundzwanzigsten")); assertEquals(1, Zahlen.ordnung("ersten"))
        assertEquals(7, Zahlen.ordnung("siebten")); assertEquals(8, Zahlen.ordnung("achten")); assertEquals(12, Zahlen.ordnung("12."))
    }
    @Test fun dauer() {
        mapOf("zehn minuten" to 600, "eine halbe stunde" to 1800, "anderthalb stunden" to 5400, "zweieinhalb stunden" to 9000,
            "eine stunde dreißig" to 5400, "eine stunde und zehn minuten" to 4200, "einer viertelstunde" to 900, "viertelstunde" to 900,
            "eine dreiviertelstunde" to 2700, "90 sekunden" to 90, "5min" to 300, "2 minuten 30" to 150, "eine minute" to 60,
        ).forEach { (s, n) -> assertEquals(s, n, Zeit.dauer(s, streng = true)) }
        assertNull(Zeit.dauer("morgen um acht")); assertNull(Zeit.dauer("zehn minuten und mach licht an", streng = true))
        assertNull(Zeit.dauer("30 stunden"))
    }
    @Test fun uhrzeit() {
        mapOf("halb sieben" to "06:30", "viertel vor neun" to "08:45", "viertel nach sechs" to "06:15", "fünf vor halb acht" to "07:25",
            "zehn nach sechs" to "06:10", "acht uhr dreißig" to "08:30", "5 uhr 45" to "05:45", "um 7:15" to "07:15", "15.30 uhr" to "15:30",
            "sieben" to "07:00", "acht uhr abends" to "20:00", "dreiviertel acht" to "07:45", "um eins" to "01:00", "mittags" to "12:00",
            "24 uhr" to "00:00", "halb eins" to "00:30", "zwanzig uhr fünfzehn" to "20:15",
        ).forEach { (s, u) -> assertEquals(s, u, uhr(s)) }
        assertNull(Zeit.uhrzeit("spaghetti kochen")); assertNull(Zeit.uhrzeit("25:70"))
    }
    @Test fun tage() {
        assertEquals(LocalDate.of(2026, 12, 25), tag("morgen um halb sieben")); assertEquals(LocalDate.of(2026, 12, 26), tag("übermorgen"))
        assertEquals(LocalDate.of(2026, 12, 25), tag("am freitag um 15 uhr")); assertEquals(LocalDate.of(2026, 12, 31), tag("donnerstag"))
        assertEquals(LocalDate.of(2027, 1, 3), tag("am dritten januar um 10 uhr")); assertEquals(LocalDate.of(2027, 1, 3), tag("3.1."))
        assertEquals(LocalDate.of(2026, 12, 29), tag("nächste woche dienstag")); assertEquals(LocalDate.of(2026, 12, 27), tag("in drei tagen"))
        assertEquals(LocalTime.of(10, 0), Zeit.zeitpunkt("am dritten januar um 10 uhr", jetzt)!!.uhr)
        assertEquals(LocalTime.of(18, 0), Zeit.zeitpunkt("freitagabend um sechs", jetzt)!!.uhr)
        // Ohne Tag zählt das nächste Mal
        assertEquals(LocalDate.of(2026, 12, 25), tag("um sieben")); assertEquals(LocalDate.of(2026, 12, 24), tag("um 21 uhr"))
        assertEquals(LocalTime.of(22, 0), Zeit.zeitpunkt("in zwei stunden", jetzt)!!.uhr)
        assertNull(Zeit.zeitpunkt("am 31. februar", jetzt)?.uhr); assertNull(Zeit.zeitpunkt("irgendwann", jetzt))
    }
    @Test fun titel() {
        mapOf("trag für freitag um fünfzehn uhr dreißig zahnarzt ein" to "zahnarzt", "neuer termin morgen um 18 uhr essen mit lisa" to "essen mit lisa",
            "am dritten januar habe ich geburtstag trag das ein" to "geburtstag", "erinnere mich morgen um acht an müll rausbringen" to "müll rausbringen",
        ).forEach { (s, t) -> assertEquals(t, Zeit.titel(s)) }
    }
}

class VerstehenTest {
    private val erkenner = Erkenner(File("src/main/assets/erkenner.bin").inputStream())

    @Test fun alleTestsaetzeMitInhalt() {
        val fehler = mutableListOf<String>()
        File("../tools/testsaetze.tsv").readLines().filter { it.isNotBlank() }.forEach { z ->
            val (satz, aktion, _, text, wert) = z.split("\t") + List(4) { "" }
            val b = Regeln.finde(satz) ?: erkenner.befehl(satz)
            val ok = if (aktion == "hilfe") b == null else b != null && b.aktion == aktion && text in b.text && wert == b.wert
            if (!ok) fehler += "$satz -> $b"
        }
        assertEquals(emptyList<String>(), fehler)
    }
    /** Sätze, die erst nach dem Training geschrieben wurden. Weitergeben ist erlaubt, Falsches tun nicht. */
    @Test fun blindtest() {
        var richtig = 0; var weiter = 0; val falsch = mutableListOf<String>()
        val alle = File("../tools/blindtest.tsv").readLines().filter { it.isNotBlank() }.map { it.split("\t") }
        for ((satz, aktion) in alle) {
            val b = Regeln.finde(satz) ?: erkenner.befehl(satz); val ist = b?.aktion ?: "hilfe"
            if (ist == aktion) richtig++ else if (b == null) { weiter++; println("Blind weiter: $satz") } else falsch += "$satz -> $b"
        }
        println("Blindtest: $richtig richtig, $weiter weitergegeben, falsch ${falsch.size}: $falsch")
        assertTrue("$falsch", falsch.size <= alle.size / 20)
    }
    @Test fun schnell() {
        repeat(200) { erkenner.befehl("mach mal bitte das licht an") }
        val t = System.nanoTime(); repeat(1000) { erkenner.befehl("trag für dienstag um 10 uhr friseur ein") }
        val us = (System.nanoTime() - t) / 1_000_000; println("Erkenner: $us µs je Satz"); assertTrue(us < 2000)
    }
    @Test fun regeln() {
        assertEquals(Befehl("timer", "zehn minuten", "nudeln"), Regeln.finde("Stell bitte einen Timer auf zehn Minuten für die Nudeln."))
        assertEquals(Befehl("app_oeffnen", text = "spotify"), Regeln.finde("Öffne Spotify"))
        assertNull(Regeln.finde("mach die lampe an und öffne spotify")); assertNull(Regeln.finde("starte den wecker"))
    }
    @Test fun weckwort() {
        val w = Weckwort("Computer")
        assertEquals("stell einen Timer", w.nachWeckwort("Computer, stell einen Timer")); assertEquals("", w.nachWeckwort("Comput"))
        assertEquals("öffne Spotify", w.nachWeckwort("Okay Computer öffne Spotify")); assertNull(w.nachWeckwort("Mein Computer ist kaputt"))
        assertNull(w.nachWeckwort("Komm mal her")); assertNull(w.nachWeckwort("")); assertEquals("hallo", Weckwort("Hey Lisa").nachWeckwort("hey lisa hallo"))
    }
}

class GehirnTest {
    private inner class Test_(var stufen: Map<Zugriff, Stufe> = emptyMap(), var ja: Boolean = true) : Umgebung {
        val getan = mutableListOf<String>(); val gefragt = mutableListOf<String>()
        var geplant = 0; var hilfe: Hilfe? = null; var gesendet = 0
        var apps = emptyList<EigeneApp>(); var saetze = emptyList<EigenerSatz>()
        override fun stufe(z: Zugriff) = stufen[z] ?: Stufe.AUS
        override fun frage(text: String): Boolean { gefragt += text; return ja }
        override fun plane(b: Befehl): Plan { geplant++; return Plan(Zugriffe.fuer(b.aktion)!!, "${b.aktion} ${b.wert}") { getan += b.aktion; "ok" } }
        override fun eigeneApps() = apps
        override fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String) = Plan(app.zugriff, b.name) { getan += "${b.name}:$text"; "ok" }
        override fun eigeneBefehle() = saetze
        override fun planeSchritt(s: Schritt) = Plan(Zugriffe.WEB, s.inhalt) { getan += s.inhalt; "ok" }
        override fun erkenne(satz: String): Befehl? = null
        override fun helfer() = hilfe?.let { h -> object : Helfer {
            override val zugriff = Zugriffe.CLOUD
            override fun hilf(satz: String, apps: List<EigeneApp>): Hilfe { gesendet++; return h }
        } }
    }

    @Test fun ausFuehrtNichtsAus() {
        val u = Test_(); assertTrue(Gehirn(u).verarbeite("taschenlampe an").contains("ist aus"))
        assertEquals(0, u.geplant); assertTrue(u.getan.isEmpty())
    }
    @Test fun fragenBrauchtJa() {
        val u = Test_(mapOf(Zugriffe.LAMPE to Stufe.FRAGEN), ja = false); Gehirn(u).verarbeite("taschenlampe an")
        assertEquals(1, u.gefragt.size); assertTrue(u.getan.isEmpty())
        u.ja = true; Gehirn(u).verarbeite("taschenlampe an"); assertEquals(listOf("lampe"), u.getan)
    }
    @Test fun erlaubtFragtNicht() {
        val u = Test_(mapOf(Zugriffe.LAMPE to Stufe.ERLAUBT)); Gehirn(u).verarbeite("taschenlampe an")
        assertTrue(u.gefragt.isEmpty()); assertEquals(listOf("lampe"), u.getan)
    }
    @Test fun cloudNurMitFreigabeUndUmgehtKeineAnderen() {
        val u = Test_(); u.hilfe = Hilfe("Gut.", listOf(Befehl("lampe", wert = "an"), Befehl("musik", wert = "start"), Befehl("loeschen")))
        Gehirn(u).verarbeite("irgendwas schweres"); assertEquals(0, u.gesendet)
        u.stufen = mapOf(Zugriffe.CLOUD to Stufe.ERLAUBT, Zugriffe.MUSIK to Stufe.ERLAUBT)
        Gehirn(u).verarbeite("irgendwas schweres"); assertEquals(1, u.gesendet); assertEquals(listOf("musik"), u.getan)
    }
    @Test fun eigeneAppMitEigenerFreigabe() {
        val a = EigeneApp("de.ich", "R", "Trinken", "ab12", listOf(EigenerBefehl.lese("wasser | Wasser eintragen | trage * wasser ein")!!))
        val u = Test_(); u.apps = listOf(a); Gehirn(u).verarbeite("Trage zwei Gläser Wasser ein"); assertTrue(u.getan.isEmpty())
        u.stufen = mapOf(a.zugriff to Stufe.ERLAUBT); Gehirn(u).verarbeite("Trage zwei Gläser Wasser ein"); assertEquals(listOf("wasser:zwei gläser"), u.getan)
        assertNull(EigenerBefehl.lese("böse|x|*")); assertNull(EigenerBefehl.lese("nur|zwei"))
    }
    @Test fun eigenerSatzMitSchritten() {
        val u = Test_(mapOf(Zugriffe.LAMPE to Stufe.ERLAUBT, Zugriffe.WEB to Stufe.ERLAUBT))
        u.saetze = EigenerSatz.ausJson(EigenerSatz.zuJson(listOf(EigenerSatz("suche nach *", listOf(
            Schritt(Schritt.Art.BEFEHL, "taschenlampe aus"), Schritt(Schritt.Art.BEFEHL, "suche nach x"), Schritt(Schritt.Art.WEB, "https://a.de/?q=*"))))))
        Gehirn(u).verarbeite("Suche nach Kaffee & Tee"); assertEquals(listOf("lampe", "https://a.de/?q=kaffee%20%26%20tee"), u.getan)
    }
    @Test fun jaNein() {
        assertEquals(true, Gehirn.jaNein("Ja, mach das.")); assertEquals(false, Gehirn.jaNein("nein")); assertEquals(false, Gehirn.jaNein("ja nee lass"))
        assertNull(Gehirn.jaNein("wie bitte")); assertNull(Gehirn.jaNein(""))
    }
}
