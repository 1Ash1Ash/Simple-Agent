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
    @Test fun ueberarbeiteteRegeln() {
        fun b(t: String) = Regeln.finde(t)?.let { "${it.aktion}|${it.text}|${it.wert}" }
        assertEquals("anrufen|mama|", b("Ruf Mama auf dem Handy an")); assertEquals("anrufen|tom|", b("Ruf bitte bei Tom an"))
        assertEquals("musik|rammstein|start", b("Spiel Musik von Rammstein auf Spotify")); assertEquals(null, b("Spiel etwas Musik auf Spotify"))
        assertEquals("musik||fortsetzen", b("Spiel weiter Musik")); assertEquals("musik||weiter", b("Spiel das nächste Lied"))
        assertEquals("nachricht|Ich bin gleich da|Tom", b("Schreib Tom ich bin gleich da")); assertEquals(null, b("Schreib auf ich muss los"))
        assertEquals("liste_dazu|Milch|Einkaufsliste", b("Wir brauchen noch Milch")); assertEquals("liste_dazu|Eier|Einkaufsliste", b("Ich brauche noch Eier auf der Einkaufsliste"))
        assertEquals(null, b("Wir brauchen noch fünf Minuten")); assertEquals(null, b("Vergiss nicht am Donnerstag ist Zahnreinigung"))
        assertEquals("app_oeffnen|kamera|", b("Mach ein Foto")); assertEquals("nachrichten_lesen||", b("Lies die letzte Nachricht vor"))
    }
    @Test fun zweiterBlindtest() {
        val falsch = mutableListOf<String>(); var richtig = 0; var weiter = 0
        val alle = File("../tools/blindtest2.tsv").readLines().filter { it.isNotBlank() }.map { it.split("\t") }
        for ((satz, soll) in alle) {
            val ist = if (Sofort.antwort(satz, LocalDateTime.now()) { 50 } != null) "sofort" else (Regeln.finde(satz) ?: erkenner.befehl(satz))?.aktion ?: "hilfe"
            if (ist == soll) richtig++ else if (ist == "hilfe") { weiter++; println("Blind2 weiter: $satz") } else falsch += "$satz -> $ist"
        }
        println("Blind2: $richtig richtig, $weiter weitergegeben, falsch ${falsch.size}: $falsch")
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

class NachRufTest {
    @Test fun textNachDemRuf() {
        val s = arrayOf(" C", "om", "p", "ut", "er", ",", " mach", " das", " Li", "cht", " an", "."); val z = floatArrayOf(.6f, .7f, .8f, .9f, 1.1f, 1.3f, 1.5f, 1.8f, 2f, 2.1f, 2.4f, 2.6f)
        assertEquals("mach das Licht an.", Satz.ab(s, z, 1f)); assertEquals("", Satz.ab(s, z, 3f)); assertEquals("", Satz.ab(emptyArray(), floatArrayOf(), 1f))
    }
}

class SofortTest {
    private val jetzt = LocalDateTime.of(2026, 12, 24, 20, 5)
    private fun a(s: String) = Sofort.antwort(s, jetzt) { 80 }

    @Test fun auskunft() {
        assertEquals("Es ist 20 Uhr 05.", a("Wie spät ist es?")); assertEquals("Es ist 20 Uhr 05.", a("wieviel uhr ist es"))
        assertEquals("Heute ist Donnerstag, der 24. Dezember 2026.", a("Welcher Tag ist heute?")); assertEquals(a("Welcher Tag ist heute?"), a("welches datum haben wir heute"))
        assertEquals("Noch 7 Tage, das ist Donnerstag, der 31. Dezember 2026.", a("wie viele Tage sind es noch bis Silvester"))
        assertEquals("Das ist heute.", a("wie lange noch bis weihnachten")); assertEquals("Der Akku hat noch 80 Prozent.", a("Wie voll ist mein Akku?"))
        assertEquals(LocalDate.of(2027, 3, 28), Sofort.ostern(2027)); assertEquals(LocalDate.of(2024, 3, 31), Sofort.ostern(2024))
        for (s in listOf("wie alt ist die erde", "mach das licht an", "zehn", "zwölf uhr dreißig", "12:30", "timer auf zehn minuten", "morgen", "")) assertNull(s, a(s))
    }
    @Test fun rechnen() {
        mapOf("Was ist zwei plus zwei?" to "4", "rechne 15 mal 12" to "180", "wie viel sind 20 Prozent von 80" to "16", "wieviel ist hundert geteilt durch acht" to "12,5",
            "2 plus 3 mal 4" to "14", "drei komma fünf mal zwei" to "7", "3,5 + 1,25" to "4,75", "zehn minus zwölf" to "minus 2", "zwei hoch zehn" to "1024",
            "zweitausendfünfhundert durch fünf" to "500", "1.000 mal 1.000" to "1000000", "rechne bitte 7 mal 8" to "56",
        ).forEach { (s, e) -> assertEquals(s, "Das ist $e.", a(s)) }
        assertEquals("Das ist ungefähr 3,333.", a("zehn durch drei")); assertEquals("Durch null kann man nicht teilen.", a("fünf durch null"))
        assertNull(a("was ist zwei plus")); assertNull(a("was ist ein hund plus eine katze"))
    }
    @Test fun wetterfragen() {
        mapOf("Wie wird das Wetter morgen?" to Befehl("wetter", "morgen"), "wie wird das wetter in berlin" to Befehl("wetter", "heute", "berlin"),
            "Regnet es heute?" to Befehl("wetter", "heute"), "wird es morgen regnen" to Befehl("wetter", "morgen"), "wie warm wird es am samstag in bad homburg" to Befehl("wetter", "samstag", "bad homburg"),
            "brauche ich morgen einen regenschirm" to Befehl("wetter", "morgen"), "wetter" to Befehl("wetter", "heute"), "wetter in köln am freitag" to Befehl("wetter", "freitag", "köln"),
        ).forEach { (s, b) -> assertEquals(s, b, Regeln.finde(s)) }
        assertEquals("app_oeffnen", Regeln.finde("öffne die wetter app")?.aktion); assertNull(Regeln.finde("wetterfeste jacke kaufen")); assertNull(Regeln.finde("ist es schlimm wenn ich fehle"))
    }
    @Test fun wetterSatz() {
        fun st(h: Int, g: Double, r: Double, c: Int, i: String) = """{"timestamp":"2026-12-25T%02d:00:00+01:00","temperature":$g,"precipitation":$r,"precipitation_probability":$c,"icon":"$i","wind_gust_speed":20.0}""".format(h)
        val zone = java.time.ZoneId.of("Europe/Berlin"); val heute = LocalDate.of(2026, 12, 24); val morgen = heute.plusDays(1)
        fun j(vararg s: String) = "{\"weather\":[${s.joinToString(",")}]}"
        assertEquals("Morgen in Köln: 2 bis 6 Grad, bewölkt. Regen ab etwa 14 Uhr möglich.",
            Wetter.sag(j(st(3, -4.0, 0.0, 0, "clear-night"), st(8, 2.0, 0.0, 5, "cloudy"), st(12, 6.0, 0.0, 10, "cloudy"), st(13, 5.0, 0.0, 10, "cloudy"), st(14, 5.0, 1.2, 80, "rain")), morgen, heute, 20, "Köln", zone))
        assertNull(Wetter.sag("{}", morgen, heute, 20, "Köln", zone)); assertNull(Wetter.sag(j(), morgen, heute, 20, "Köln", zone))
    }
}

class GehirnTest {
    private inner class Test_(var stufen: Map<Zugriff, Stufe> = emptyMap(), var ja: Boolean = true, val echt: Erkenner? = null) : Umgebung {
        val getan = mutableListOf<String>(); val gefragt = mutableListOf<String>()
        var fehler: String? = null; var geplant = 0; var hilfe: Hilfe? = null; var gesendet = 0
        var apps = emptyList<EigeneApp>(); var saetze = emptyList<EigenerSatz>()
        override fun stufe(z: Zugriff) = stufen[z] ?: Stufe.AUS
        override fun frage(text: String): Boolean { gefragt += text; return ja }
        override fun plane(b: Befehl): Plan { geplant++; return Plan(Zugriffe.fuer(b.aktion)!!, "${b.aktion} ${b.wert}") { fehler?.let { throw Hinweis(it) }; getan += b.aktion; "ok" } }
        override fun eigeneApps() = apps
        override fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String) = Plan(app.zugriff, b.name) { getan += "${b.name}:$text"; "ok" }
        override fun eigeneBefehle() = saetze
        override fun planeSchritt(s: Schritt) = Plan(Zugriffe.WEB, s.inhalt) { getan += s.inhalt; "ok" }
        override fun erkenne(satz: String): Befehl? = echt?.befehl(satz)
        override fun sofort(satz: String) = Sofort.antwort(satz, LocalDateTime.of(2026, 12, 24, 20, 5)) { 80 }
        override fun helfer() = hilfe?.let { h -> object : Helfer {
            override val zugriff = Zugriffe.CLOUD; override val weg = Weg.CLOUD
            override fun hilf(satz: String, apps: List<EigeneApp>, stueck: (String) -> Unit): Hilfe { gesendet++; return h }
        } }
    }

    @Test fun listenUndGedaechtnis() {
        fun r(s: String) = Regeln.finde(s)
        for (s in listOf("Setz Milch und Eier auf die Einkaufsliste", "Schreib Milch und Eier auf den Einkaufszettel", "Milch und Eier auf die Liste", "Füge Milch und Eier zur Einkaufsliste hinzu"))
            assertEquals(s, Befehl("liste_dazu", text = "Milch und Eier", wert = "Einkaufsliste"), r(s))
        assertEquals("Aufgabenliste", r("Setz Steuer machen auf die To-do-Liste")?.wert)
        for (s in listOf("Was steht auf der Einkaufsliste?", "Lies mir die Einkaufsliste vor", "Was muss ich noch einkaufen?")) assertEquals(s, "liste_lesen", r(s)?.aktion)
        assertEquals(Befehl("liste_weg", text = "die Milch", wert = "Einkaufsliste"), r("Streich die Milch von der Einkaufsliste"))
        assertEquals("liste_leeren", r("Leere die Einkaufsliste")?.aktion)
        assertEquals("merken", r("Merk dir, dass mein Fahrrad im Keller steht")?.aktion); assertEquals("erinnern", r("Was hast du dir gemerkt?")?.aktion)
        assertEquals("vergessen", r("Vergiss das mit dem Fahrrad")?.aktion)
        for (s in listOf("Öffne die Playlist", "Vergiss es", "Was weißt du über Napoleon", "Was steht morgen an")) assertFalse(s, r(s)?.aktion.orEmpty().let { it.startsWith("liste") || it in setOf("merken", "erinnern", "vergessen") })
        var m = Merker().dazu("Einkaufsliste", Merker.teile("die milch, 6 eier und brot")).dazu("Einkaufsliste", listOf("milch"))
        assertEquals(listOf("Milch", "6 eier", "Brot"), m.listen["Einkaufsliste"])
        m = m.streiche("Einkaufsliste", listOf("Eier")); assertEquals(listOf("Milch", "Brot"), m.listen["Einkaufsliste"])
        m = m.copy(gemerkt = listOf("dass mein Fahrrad im Keller steht", "mein Spind hat die Nummer 12"))
        assertEquals(1, m.suche("Wo ist mein Fahrrad?").size); assertEquals(1, m.suche("Welche Nummer hat mein Spind?").size)
        assertEquals(0, m.suche("Wo ist mein Auto?").size); assertEquals(0, m.suche("Was ist das?").size)
        assertEquals(m, Merker.ausJson(m.zuJson()))
    }
    @Test fun musikWeiterUndPlaylists() {
        for (s in listOf("Weiter", "Musik weiter", "Spiel weiter", "Mach weiter", "Mach die Musik wieder an", "Weiterspielen", "Spiel die Musik weiter")) assertEquals(s, Befehl("musik", wert = "fortsetzen"), Regeln.finde(s))
        assertEquals("weiter", Regeln.finde("Nächstes Lied")?.wert)
        for (s in listOf("Spiele Lieblingssongs", "Spiel meine Lieblingssongs", "Spiel meine Lieblingslieder", "Spiel meine Playlist Lieblingssongs", "Spiele Lieblingssongs auf Spotify")) assertTrue(s, Playlists.lieblinge(Regeln.finde(s)!!.text))
        assertFalse(Playlists.lieblinge("lieblingsmensch von namika"))
        val m = mapOf("Sommer Hits" to "spotify:playlist:1:play")
        for (s in listOf("Spiel Playlist Sommerhits", "Spiel meine Sommer Hits Playlist", "Spiel Sommer Hits")) assertEquals(s, "Sommer Hits", Playlists.finde(Regeln.finde(s)!!.text, m)?.first)
        assertNull(Playlists.finde("sommer", m)); assertEquals("chill", Playlists.name("meine playlist chill")); assertNull(Playlists.name("westerland"))
        assertEquals("spotify:playlist:37i9dQ:play", Playlists.adresse("https://open.spotify.com/intl-de/playlist/37i9dQ?si=abc")); assertEquals("https://music.youtube.com/playlist?list=1", Playlists.adresse("https://music.youtube.com/playlist?list=1"))
        assertNull(Playlists.adresse("sommer")); assertEquals(m, Playlists.ausJson(Playlists.zuJson(m)))
        assertEquals(12, Updater.hoechste("<a href='x/releases/tag/v9'/><a href='x/releases/tag/v12'/>")); assertNull(Updater.hoechste("x"))
    }
    @Test fun anrufenUndSchreiben() {
        fun r(s: String) = Regeln.finde(s)
        for (s in listOf("Ruf Mama an", "Mama anrufen")) assertEquals(s, Befehl("anrufen", text = "mama"), r(s)?.copy(text = r(s)!!.text.lowercase()))
        assertEquals(Befehl("nachricht", text = "Ich komme später", wert = "Mama"), r("Schreib Mama, dass ich später komme"))
        assertEquals(Befehl("nachricht", text = "Das Essen ist fertig", wert = "Tom|whatsapp"), r("Schreib Tom per WhatsApp, dass das Essen fertig ist"))
        assertEquals(Befehl("nachricht", text = "Ich bin gut angekommen", wert = "Anna Schmidt"), r("Schick eine SMS an Anna Schmidt, dass ich gut angekommen bin"))
        assertEquals("Was soll ich schreiben?", Regeln.nachfrage("Schreib Mama eine Nachricht")?.frage)
        for (s in listOf("Lies meine Nachrichten vor", "Habe ich neue Nachrichten?", "Lies mir die neuen Benachrichtigungen vor")) assertEquals(s, "nachrichten_lesen", r(s)?.aktion)
        for (s in listOf("Schreib mir für Freitag um 15 Uhr Zahnarzt in den Kalender", "Sag mir, dass du mich magst", "Schreib ein Gedicht")) assertNotEquals(s, "nachricht", r(s)?.aktion)
        for (s in listOf("Erinnere mich morgen um acht Mama anrufen", "Neuer Termin morgen um acht Mama anrufen", "Wähle ein Lied aus", "Wann soll ich Mama anrufen", "Ich muss noch Mama anrufen")) assertNotEquals(s, "anrufen", r(s)?.aktion)
        // Auch eine alte oder gefälschte Einstellung macht Anrufe nicht frei.
        val u = Test_(mapOf(Zugriffe.ANRUFEN to Stufe.ERLAUBT, Zugriffe.NACHRICHT_SENDEN to Stufe.ERLAUBT, Zugriffe.NACHRICHTEN_LESEN to Stufe.ERLAUBT), ja = false)
        Gehirn(u).verarbeite("Ruf Mama an"); Gehirn(u).verarbeite("Schreib Mama, dass ich später komme"); assertEquals(2, u.gefragt.size); assertTrue(u.getan.isEmpty())
        val g = Gehirn(u).antworte("Lies meine Nachrichten vor"); assertTrue(g.geheim)
        assertFalse("geheim" in Eintrag.zuJson(listOf(Eintrag(1, LocalDateTime.now(), "lies", "geheim", geheim = true))).toString())
        assertFalse(Gehirn(u).antworte("Wie spät ist es").geheim)
        val k = listOf(Kontakt("Mama", "1"), Kontakt("Stephan Meyer", "2"), Kontakt("Stephan Meyer", "3", mobil = true), Kontakt("Anna Alt", "4"), Kontakt("Anna Neu", "5"))
        assertEquals("1", Kontakte.finde("meine Mama", k).nummer); assertEquals("3", Kontakte.finde("Stefan Maier", k + Kontakt("Eva", "9")).nummer)
        for (n in listOf("Anna", "Papa")) assertTrue(n, runCatching { Kontakte.finde(n, k) }.exceptionOrNull() is Hinweis)
        assertEquals("491701", Kontakte.international("0170 1")); assertEquals("431", Kontakte.international("+43 1"))
    }
    @Test fun routinenKommenZurRechtenZeit() {
        val fr = LocalDateTime.of(2026, 12, 25, 7, 0); val r = Routine(java.time.LocalTime.of(7, 0), setOf(1, 5), "wetter")
        assertEquals(fr, r.naechste(fr.minusMinutes(1))); assertEquals(fr.plusDays(3), r.naechste(fr)); assertNull(r.copy(an = false).naechste(fr))
        assertEquals(listOf(r), Routinen.faellig(listOf(r, r.copy(uhr = java.time.LocalTime.of(8, 0))), fr, fr.plusSeconds(3)))
        assertTrue(Routinen.faellig(listOf(r), fr, fr.plusHours(2)).isEmpty())
        assertEquals(listOf(r), Routine.ausJson(Routine.zuJson(listOf(r))))
    }
    @Test fun headsetGehtVor() {
        val (b, k, h) = Mikrofone.Art.entries; val auto = MikrofonWahl.AUTO
        assertEquals(listOf(b, h), Mikrofone.reihe(setOf(b, h), auto, true))
        assertEquals("Musik soll nicht wie am Telefon klingen", listOf(h), Mikrofone.reihe(setOf(b, h), auto, false))
        assertEquals(listOf(k, b, h), Mikrofone.reihe(setOf(b, k, h), auto, true))
        assertEquals(listOf(b, h), Mikrofone.reihe(setOf(b, h), MikrofonWahl.HEADSET, false))
        assertEquals(listOf(h), Mikrofone.reihe(setOf(b, k, h), MikrofonWahl.HANDY, true)); assertEquals(listOf(h), Mikrofone.reihe(emptySet(), auto, true))
    }
    @Test fun pauseRichtetSichNachDemSatz() {
        for (s in listOf("Taschenlampe an", "Mach die Taschenlampe aus", "Lauter", "Wie spät ist es?", "Musik aus")) assertTrue(s, Regeln.pause(s) < 0.5)
        for (s in listOf("Stell einen Timer auf", "Navigiere nach", "Mach die Taschenlampe an und", "Spiel")) assertTrue(s, Regeln.pause(s) > 1)
        // Hier könnte noch etwas kommen: „und dreißig Sekunden“, „Uhr dreißig“, „von Queen“.
        for (s in listOf("Timer fünf Minuten", "Weck mich um sieben", "Spiel Musik", "Wie alt ist die Erde")) assertEquals(s, 0.75, Regeln.pause(s), 0.0)
    }
    @Test fun antwortKommtSatzweise() {
        for (t in listOf("Am 24. Dez", "Fertig.", "Sie ist ca. 4,5 Milliarden", "Fertig. ")) assertEquals(t, 0, HandyModell.fertigerSatz(t, 0))
        assertEquals(8, HandyModell.fertigerSatz("Gut so. U", 0))
        assertEquals(listOf("Am 24. Dezember um 18.30 Uhr.", "Das gilt z. B. hier."), Vorleser.saetze("Am 24. Dezember um 18.30 Uhr. Das gilt z. B. hier."))
    }
    @Test fun betaNurWennGewuenscht() {
        fun r(nr: String, vor: Boolean, entwurf: Boolean = false) = """{"tag_name":"$nr","name":"$nr","prerelease":$vor,"draft":$entwurf,"assets":[{"name":"a.apk","browser_download_url":"u","size":5}]}"""
        assertEquals(12, Updater.lies("[${r("v9", false)},${r("v12", true)},${r("v13", true, true)},${r("alt", false)}]", 3)?.nummer)
        assertNull(Updater.lies("[${r("v12", true)}]", 12)); assertNull(Updater.lies("[]", 3)); assertNull(Updater.lies(r("v9", false), 12))
        assertEquals(9, Updater.lies(r("v9", false), 3)?.nummer)
    }
    @Test fun nurBestaetigungenBleibenStumm() {
        val frei = Zugriffe.FEST.associateWith { Stufe.ERLAUBT }
        fun art(s: String, u: Test_ = Test_(frei)) = Gehirn(u).antworte(s).art
        assertEquals(AntwortArt.ERLEDIGT, art("taschenlampe an"))
        assertEquals(AntwortArt.ERLEDIGT_WICHTIG, art("timer 5 minuten"))
        assertEquals(AntwortArt.ERLEDIGT_WICHTIG, art("taschenlampe an und timer 5 minuten"))
        assertEquals(AntwortArt.AUSKUNFT, art("taschenlampe an und wie spät ist es"))
        assertEquals(AntwortArt.AUSKUNFT, art("wie spät ist es"))
        assertEquals(AntwortArt.AUSKUNFT, art("wie wird das wetter in köln"))
        assertEquals(AntwortArt.AUSKUNFT, art("taschenlampe an", Test_()))
        assertEquals(AntwortArt.AUSKUNFT, art("taschenlampe an", Test_(mapOf(Zugriffe.LAMPE to Stufe.FRAGEN), ja = false)))
        assertEquals(AntwortArt.AUSKUNFT, art("taschenlampe an", Test_(frei).apply { fehler = "Keine Lampe." }))
        assertEquals(listOf(false, true, true), AntwortArt.entries.map(Sprechweise.WENIGER::spricht))
        assertEquals(listOf(false, false, true), AntwortArt.entries.map(Sprechweise.WENIG::spricht))
        assertTrue(AntwortArt.entries.all(Sprechweise.ALLES::spricht))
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
    @Test fun mehrereBefehle() {
        val alle = Zugriffe.FEST.associateWith { Stufe.ERLAUBT }
        val u = Test_(alle); Gehirn(u).verarbeite("Mach die Taschenlampe an und öffne Spotify und dann mach lauter"); assertEquals(listOf("lampe", "app_oeffnen", "lautstaerke"), u.getan)
        for ((satz, soll) in listOf(
            "navigiere nach köln und mach die musik an" to listOf("navigation", "musik"), "timer auf zehn minuten und öffne spotify" to listOf("timer", "app_oeffnen"),
            "öffne spotify und mach lauter" to listOf("app_oeffnen", "lautstaerke"), "weck mich um sieben und mach das licht aus" to listOf("wecker", "lampe"),
            "trag morgen um acht brot und milch kaufen ein" to listOf<String>(),
        )) { val q = Test_(alle, echt = Erkenner(File("src/main/assets/erkenner.bin").inputStream())); Gehirn(q).verarbeite(satz); assertEquals(satz, soll, q.getan) }
        // Ein unbekannter Teil: gar nichts halb ausführen
        val v = Test_(alle); Gehirn(v).verarbeite("mach die taschenlampe an und bestell mir eine pizza"); assertTrue(v.getan.isEmpty())
        val w = Test_(alle); Gehirn(w).verarbeite("timer auf eine stunde und zehn minuten"); assertEquals(listOf("timer"), w.getan)
        // Jeder Teil braucht seine eigene Freigabe
        val x = Test_(mapOf(Zugriffe.LAMPE to Stufe.ERLAUBT)); Gehirn(x).verarbeite("öffne spotify und mach die taschenlampe an"); assertEquals(listOf("lampe"), x.getan)
    }
    @Test fun vorlesenTeiltSinnvoll() {
        assertEquals(listOf("Hallo Welt.", "Wie geht es?", "Gut"), Vorleser.saetze("Hallo Welt. Wie geht es?\n\n - \nGut"))
        val lang = "wort, ".repeat(200); val l = Vorleser.saetze(lang)
        assertTrue(l.all { it.length <= 221 }); assertEquals(lang.filter { it.isLetter() }, l.joinToString("").filter { it.isLetter() })
        assertEquals(1000, Vorleser.saetze("x".repeat(1000)).sumOf { it.length })
    }
    @Test fun liedwunsch() {
        for ((satz, titel) in mapOf("Spiel Bohemian Rhapsody von Queen" to "bohemian rhapsody von queen", "Spiele bitte das Lied Westerland ab" to "westerland",
            "Spiel mir was von den Ärzten" to "den ärzten", "Spiel Musik von Queen" to "queen", "Ich möchte das Lied Hey Jude hören" to "hey jude", "Spiel mal Atemlos" to "atemlos"))
            assertEquals(satz, Befehl("musik", text = titel, wert = "start"), Regeln.finde(satz))
        for (satz in listOf("Spiel Musik", "Spiel etwas Musik", "Spiel das nächste Lied", "Spiel das Lied davor nochmal", "Spiel ein anderes Lied", "Spiel ein Spiel mit mir", "Spiel ein Quiz", "Spiel was", "Spiel weiter", "Wie steht es im Spiel"))
            assertEquals(satz, "", Regeln.finde(satz)?.text.orEmpty())
    }
    @Test fun wegStehtDabei() {
        val alle = Zugriffe.FEST.associateWith { Stufe.ERLAUBT }; val echt = Erkenner(File("src/main/assets/erkenner.bin").inputStream())
        val u = Test_(alle, echt = echt); fun w(s: String) = Gehirn(u).antworte(s).wege
        assertEquals(listOf(Weg.SOFORT), w("wie spät ist es")); assertEquals(listOf(Weg.REGEL), w("taschenlampe an")); assertEquals(listOf(Weg.SCHNELL), w("licht wieder aus bitte"))
        assertEquals(listOf(Weg.KEINER), w("wie alt ist die erde")); assertEquals(listOf(Weg.NACHFRAGE), w("stell einen timer"))
        u.hilfe = Hilfe("Alt.", emptyList()); assertEquals(listOf(Weg.CLOUD), w("wie alt ist die erde"))
        // Gesperrte Cloud hat nicht geantwortet und steht darum auch nicht da.
        u.stufen = emptyMap(); assertEquals(listOf(Weg.KEINER), w("wie alt ist die erde"))
    }
    @Test fun nachfragen() {
        val u = Test_(mapOf(Zugriffe.WECKER to Stufe.ERLAUBT)); val g = Gehirn(u)
        val a = g.antworte("Stell einen Timer"); assertEquals("Wie lange soll der Timer laufen?", a.text); assertTrue(u.getan.isEmpty())
        assertNull(g.antworte("Zehn Minuten.", a.offen).offen); assertEquals(listOf("timer"), u.getan)
        assertEquals("Okay, ich lasse es.", g.antworte("abbrechen", a.offen).text); assertEquals(1, u.getan.size)
        assertEquals("Es ist 20 Uhr 05.", g.antworte("wie spät ist es", a.offen).text)
        // Auch die Antwort umgeht keine Freigabe
        u.stufen = emptyMap(); g.antworte("zehn minuten", a.offen); assertEquals(1, u.getan.size)
    }
    @Test fun weckerAusUndZeigen() {
        assertEquals("wecker_aus", Regeln.finde("stell den wecker aus")?.aktion); assertEquals("timer_aus", Regeln.finde("Timer stoppen")?.aktion); assertEquals("timer_aus", Regeln.finde("stopp den timer")?.aktion)
        assertEquals("wecker_zeigen", Regeln.finde("zeig mir meine wecker")?.aktion)
    }
    @Test fun einverstanden() {
        for (t in listOf("Einverstanden", "Ein verstanden.", "Okay, mach das", "Ja, bitte")) assertEquals(t, true, Gehirn.jaNein(t))
        for (t in listOf("nicht einverstanden", "Nein, bitte nicht", "Ein bitte nicht")) assertEquals(t, false, Gehirn.jaNein(t))
        for (t in listOf("", "Da bitte", "das habe ich verstanden")) assertNull(t, Gehirn.jaNein(t))
    }
    @Test fun jaNein() {
        assertEquals(true, Gehirn.jaNein("Ja, mach das.")); assertEquals(false, Gehirn.jaNein("nein")); assertEquals(false, Gehirn.jaNein("ja nee lass"))
        assertNull(Gehirn.jaNein("wie bitte")); assertNull(Gehirn.jaNein(""))
    }
}
