package de.simpleagent

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Läuft auf einem echten Android: Laden und arbeiten die nativen Teile dort wirklich? Aufruf: ./gradlew connectedDebugAndroidTest -Pabi=x86_64 */
class GeraetTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val test = InstrumentationRegistry.getInstrumentation().context

    private fun ton(n: String): FloatArray {
        val b = ByteBuffer.wrap(test.assets.open(n).readBytes().drop(44).toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(b.remaining()) { b.get(it) / 32768f }
    }
    private fun FloatArray.stuecke() = asList().chunked(512).filter { it.size == 512 }.map { it.toFloatArray() }

    @Test fun eingebautesWeckwort() = WeckwortModell(ctx, null).use { m ->
        val w = ton("computer.wav").stuecke().mapNotNull(m::hoere)
        assertTrue("${w.maxOf { it.computer }}", w.maxOf { it.computer } > 0.9f)
        m.vergiss(); assertTrue(ton("jarvis.wav").stuecke().mapNotNull(m::hoere).maxOf { it.computer } < 0.5f)
    }

    /** Einsprechen mit einer Aufnahme: „Computer“ wird genommen, ein anderes Wort nicht, und danach ist die Ähnlichkeit hoch. */
    @Test fun einsprechen() {
        val still = FloatArray(16_000) { (Math.random() * 0.002 - 0.001).toFloat() }
        val muster = WeckwortModell(ctx, null).use { m ->
            val s = Einsprechen.Sammler(m)
            // Die Aufnahmen haben vorn und hinten Stille. Laut genug heißt hier Sprache.
            fun spiel(n: String) = (still.stuecke() + ton(n).stuecke() + still.stuecke()).map { a -> s.hoere(a, a.sumOf { (it * it).toDouble() } / a.size > 3e-5) }
            assertTrue(Einsprechen.Sammler.Was.GUT !in spiel("jarvis.wav")); assertEquals(0, s.fertig.size)
            assertEquals(1, spiel("computer.wav").count { it == Einsprechen.Sammler.Was.GUT }); s.fertig.single()
        }
        val zurueck = Einsprechen.ausBytes(Einsprechen.zuBytes(muster))!!; assertTrue(muster.contentEquals(zurueck))
        WeckwortModell(ctx, null, muster = zurueck).use { m ->
            still.stuecke().forEach(m::hoere)
            val w = (ton("computer.wav").stuecke() + still.stuecke()).mapNotNull(m::hoere); assertTrue("${w.maxOf { it.aehnlich }}", w.maxOf { it.aehnlich } > 0.8f)
            m.vergiss(); assertTrue(ton("jarvis.wav").stuecke().mapNotNull(m::hoere).none { it.ruf })
        }
    }

    @Test fun fremdeDateien() {
        for (f in listOf("micro.tflite", "oww.tflite")) {
            val d = File(ctx.cacheDir, f).apply { writeBytes(test.assets.open(f).readBytes()) }
            WeckwortModell(ctx, d).use { m ->
                assertTrue(f, ton("jarvis.wav").stuecke().mapNotNull(m::hoere).maxOf { it.eigenes } >= 0.5f)
                m.vergiss(); assertTrue(f, ton("computer.wav").stuecke().mapNotNull(m::hoere).maxOf { it.eigenes } < 0.5f)
            }
        }
        val kaputt = File(ctx.cacheDir, "kaputt").apply { writeText("kein Modell") }
        assertTrue(runCatching { WeckwortModell(ctx, kaputt) }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun spracherkennungUndStimme() {
        val s = Satz(Hoeren.erkenner(ctx)); var t = ""
        for (a in ton("computer.wav").stuecke()) s.fuettere(a)?.let { t += it }
        t += s.ende(); assertTrue(t, "wetter" in t.lowercase() && "morgen" in t.lowercase())
        assertTrue(Stimme.tts(ctx).generate("Hallo", 0, 1f).samples.size > 4000)
    }

    @Test fun llamaBibliothekLaedt() {
        System.loadLibrary("nativ")
        val f = runCatching { Llama.lade(ctx.applicationInfo.nativeLibraryDir.toByteArray(), "/gibt/es/nicht".toByteArray()) }.exceptionOrNull()
        assertEquals("Das Modell lässt sich nicht laden.", f?.message)
    }

    private fun warte(sek: Int, bis: () -> Boolean): Boolean { repeat(sek * 5) { if (bis()) return true; Thread.sleep(200) }; return false }
    private fun shell(b: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(b)).use { String(it.readBytes()) }
    private fun fehler() = Assistent.verlauf.filter { it.ich == "System" }.joinToString { it.er }

    /** Der Kern der App: einschalten, App verlassen, weiter zuhören, antworten. */
    @Test fun hoertImHintergrundWeiter() {
        shell("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow")
        InstrumentationRegistry.getInstrumentation().startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ctx.startForegroundService(Intent(ctx, Dienst::class.java))
        assertTrue("Zuhören startet nicht: ${fehler()}", warte(40) { Mikrofone.jetzt != null })
        shell("input keyevent KEYCODE_HOME")
        assertTrue("Oberfläche noch da", warte(10) { !MainActivity.sichtbar })
        Thread.sleep(12_000)
        assertTrue("Zuhören endete im Hintergrund: ${fehler()}", Dienst.laeuft && Mikrofone.jetzt != null)

        Assistent.e.setze(de.simpleagent.kern.Zugriffe.LAUTSTAERKE, de.simpleagent.kern.Stufe.ERLAUBT)
        val haupt = android.os.Handler(android.os.Looper.getMainLooper())
        haupt.post { Obenauf.zeige() }
        Assistent.frage("Wie spät ist es?", true); Assistent.frage("Lauter", true)
        assertTrue("Keine Antwort", warte(40) { Assistent.verlauf.count { it.stand == Eintrag.Stand.FERTIG && (it.er.startsWith("Es ist") || it.er.startsWith("Lautstärke")) } == 2 })
        assertTrue("Fenster fehlt", shell("dumpsys window windows").contains(Regex("APPLICATION_OVERLAY")))
        assertTrue("Stimme hört nicht auf", warte(40) { !Assistent.beschaeftigt })
        assertTrue(Dienst.laeuft)
        try {
            shell("input keyevent KEYCODE_SLEEP"); Thread.sleep(8_000); assertTrue("Hört trotz Voreinstellung bei dunklem Bildschirm nicht", Mikrofone.jetzt != null)
            Assistent.e.hoertDunkel = false
            assertTrue("Mikrofon noch an, obwohl der Bildschirm aus ist", warte(20) { Mikrofone.jetzt == null })
            shell("input keyevent KEYCODE_WAKEUP")
            assertTrue("Mikrofon bleibt nach dem Einschalten aus: ${fehler()}", warte(20) { Mikrofone.jetzt != null }); Thread.sleep(3_000); assertTrue(fehler(), Dienst.laeuft && Mikrofone.jetzt != null)
        } finally { Assistent.e.hoertDunkel = true; shell("input keyevent KEYCODE_WAKEUP") }
        ctx.startService(Intent(ctx, Dienst::class.java).setAction(Dienst.STOPP)); assertTrue(warte(20) { !Dienst.laeuft && Mikrofone.jetzt == null })
    }

    /** Nach einem Befehl bleibt das Zuhören an, auch wenn es mit einem Tipp auf das Feld begonnen hat. */
    @Test fun bleibtNachDemBefehlAn() {
        InstrumentationRegistry.getInstrumentation().startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun ruf(dauerhaft: Boolean) {
            assertTrue(warte(20) { !Dienst.laeuft }); Assistent.e.sollHoeren = dauerhaft
            ctx.startForegroundService(Intent(ctx, Dienst::class.java).setAction(Dienst.RUF))
            assertTrue("Zuhören startet nicht: ${fehler()}", warte(40) { Mikrofone.jetzt != null })
            Assistent.frage("Wie spät ist es?", true); assertTrue(warte(40) { !Assistent.beschaeftigt })
        }
        ruf(true); Thread.sleep(16_000); assertTrue("Nach dem Befehl aus: ${fehler()}", Dienst.laeuft && Mikrofone.jetzt != null)
        // Ein neues Weckwort gilt sofort, ohne aus- und einzuschalten.
        Assistent.e.weckwort = "Sternenlicht"; Dienst.neuesWort = true
        assertTrue("Neues Weckwort wird nicht übernommen", warte(20) { !Dienst.neuesWort }); Thread.sleep(3_000); assertTrue(fehler(), warte(20) { Dienst.laeuft && Mikrofone.jetzt != null })
        Assistent.e.weckwort = ""; ctx.startService(Intent(ctx, Dienst::class.java).setAction(Dienst.STOPP))
        ruf(false); assertTrue("Der einmalige Ruf endet nicht", warte(30) { !Dienst.laeuft })
    }

    @Test fun vorlesenMitKnoepfen() {
        InstrumentationRegistry.getInstrumentation().startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun haupt(tu: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(tu)
        haupt { Vorleser.lies(ctx, (1..12).joinToString(" ") { "Das ist der Satz Nummer $it, und er ist nicht besonders kurz." }, 1f) }
        assertTrue("Fängt nicht an: ${Vorleser.fehler}", warte(40) { Vorleser.nummer == 1 }); Thread.sleep(2_000)
        haupt { Vorleser.halte(true) }; Thread.sleep(1_500); val n = Vorleser.nummer; Thread.sleep(6_000); assertEquals("Pause hält nicht an", n, Vorleser.nummer)
        haupt { Vorleser.springe(3) }; assertTrue("Springt nicht", warte(20) { Vorleser.nummer >= n + 3 }); assertFalse(Vorleser.pause)
        shell("input keyevent KEYCODE_HOME"); val m = Vorleser.nummer; assertTrue("Liest im Hintergrund nicht weiter", warte(40) { Vorleser.nummer > m })
        haupt { Vorleser.stopp() }; assertTrue(warte(20) { !Vorleser.laeuft }); assertEquals(null, Vorleser.fehler)
    }

    /** Eine nachgestellte Musik-App: Sie nimmt Wünsche nur über die Fernbedienung an. */
    @Test fun musikSpieltWirklich() {
        val ich = android.content.ComponentName(ctx, Lauscher::class.java).flattenToString(); shell("cmd notification allow_listener $ich"); assertTrue(warte(20) { Lauscher.erlaubt(ctx) })
        val inst = InstrumentationRegistry.getInstrumentation(); val gehoert = java.util.Collections.synchronizedList(mutableListOf<String>()); lateinit var s: android.media.session.MediaSession
        fun stand(z: Int, titel: String) {
            s.setMetadata(android.media.MediaMetadata.Builder().putString(android.media.MediaMetadata.METADATA_KEY_TITLE, titel).build())
            s.setPlaybackState(android.media.session.PlaybackState.Builder().setState(z, 0, 1f).setActions(-1).build())
        }
        val spielt = android.media.session.PlaybackState.STATE_PLAYING; val steht = android.media.session.PlaybackState.STATE_PAUSED
        inst.runOnMainSync { s = android.media.session.MediaSession(ctx, "probe").apply { setCallback(object : android.media.session.MediaSession.Callback() {
            override fun onPlay() { gehoert += "play"; stand(spielt, "altes") }
            override fun onPlayFromSearch(q: String?, x: android.os.Bundle?) { gehoert += "suche $q"; if (q != "taub") stand(spielt, "$q") }
        }); isActive = true }; stand(steht, "altes") }
        try {
            val m = Musik(ctx); val p = ctx.packageName; var offen = 0
            assertEquals(Musik.Ergebnis.WUNSCH, m.wuensche(p, { it.playFromSearch("queen", null) }) { offen++ }); assertEquals(listOf("suche queen"), gehoert.toList()); assertEquals("App unnötig geöffnet", 0, offen)
            assertEquals(Musik.Ergebnis.WUNSCH, m.wuensche(p, { it.playFromSearch("abba", null) }) { offen++ }); assertEquals(0, offen)
            inst.runOnMainSync { stand(steht, "altes") }; gehoert.clear()
            assertEquals(Musik.Ergebnis.WUNSCH, m.spieleWeiter(p) { offen++ }); assertEquals(listOf("play"), gehoert.toList()); assertEquals(0, offen)
            inst.runOnMainSync { stand(steht, "altes") }
            assertEquals("Nicht angenommener Wunsch gilt als erfüllt", Musik.Ergebnis.IRGENDWAS, m.wuensche(p, { it.playFromSearch("taub", null) }) { offen++ }); assertEquals(1, offen)
        } finally { inst.runOnMainSync { s.release() }; shell("cmd notification disallow_listener $ich") }
    }

    @Test fun ausgeblendeteKalenderWerdenNichtVerschwiegen() {
        val r = ctx.contentResolver; val k = android.provider.CalendarContract.Calendars.CONTENT_URI; val e = android.provider.CalendarContract.Events.CONTENT_URI; val heute = java.time.LocalDate.now()
        fun alsAbgleich(u: android.net.Uri) = u.buildUpon().appendQueryParameter("caller_is_syncadapter", "true").appendQueryParameter("account_name", "probe").appendQueryParameter("account_type", "LOCAL").build()
        val id = android.content.ContentUris.parseId(r.insert(alsAbgleich(k), android.content.ContentValues().apply {
            put("account_name", "probe"); put("account_type", "LOCAL"); put("name", "Probe"); put("calendar_displayName", "Probe"); put("calendar_color", 1); put("calendar_access_level", 700); put("ownerAccount", "probe"); put("visible", 0); put("sync_events", 1) })!!)
        try {
            val kal = Kalender(ctx); assertEquals(Kalender.NICHTS_DA, kal.lies(heute, heute, "heute"))
            val t = heute.atTime(15, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            r.insert(e, android.content.ContentValues().apply { put("calendar_id", id); put("title", "Zahnarzt"); put("dtstart", t); put("dtend", t + 3_600_000); put("eventTimezone", java.time.ZoneId.systemDefault().id) })
            kal.lies(heute, heute, "heute").let { assertTrue(it, "ausgeblendeten Kalender, Probe" in it && "15 Uhr Zahnarzt" in it) }
            Assistent.e.kalenderWahl = mapOf(id to true); assertEquals("Heute: um 15 Uhr Zahnarzt.", kal.lies(heute, heute, "heute"))
            Assistent.e.kalenderWahl = mapOf(id to false); assertEquals("Heute steht nichts im Kalender.", kal.lies(heute, heute, "heute"))
        } finally { Assistent.e.kalenderWahl = emptyMap(); r.delete(alsAbgleich(android.content.ContentUris.withAppendedId(k, id)), null, null) }
    }

    /** Kommt die Routine zur Minute, ohne dass jemand die App anfasst? */
    @Test fun routineLaeuftVonAllein() {
        shell("input keyevent KEYCODE_HOME")
        val um = java.time.LocalTime.now().plusSeconds(75).withSecond(0).withNano(0)
        Assistent.e.routinen = listOf(de.simpleagent.kern.Routine(um, (1..7).toSet(), "Welcher Tag ist heute?")); Routinen.stelle(ctx)
        try { assertTrue("Routine lief nicht: ${Assistent.verlauf.map { it.ich }}", warte(150) { Assistent.verlauf.any { it.ich == "Welcher Tag ist heute?" && it.stand == Eintrag.Stand.FERTIG } }) }
        finally { Assistent.e.routinen = emptyList(); Routinen.stelle(ctx) }
    }

    /** Lädt trotz Abbruch zu Ende und bringt Android dazu, nach der Installation zu fragen. */
}

/**
 * Lädt ein Update mit Abbruch in der Mitte und installiert es über die laufende App. Gelingt das, beendet Android diesen Test
 * mittendrin. Darum läuft er einzeln, und tools/geraetetest.sh prüft danach, ob die App wirklich ersetzt wurde.
 */
class UpdateTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun updateLaedtWeiterUndErsetztDieApp() {
        val apk = File(ctx.packageCodePath); val anfragen = java.util.concurrent.atomic.AtomicInteger(); val server = java.net.ServerSocket(0)
        kotlin.concurrent.thread { while (true) try { server.accept().use { s ->
            var ab = 0L; val e = s.getInputStream().bufferedReader(); while (true) { val z = e.readLine() ?: break; if (z.isEmpty()) break; Regex("(?i)range: bytes=(\\d+)-").find(z)?.let { ab = it.groupValues[1].toLong() } }
            val halb = anfragen.incrementAndGet() == 1; android.util.Log.i("SimpleAgent", "Testserver: ab $ab"); val o = s.getOutputStream()
            o.write("HTTP/1.1 ${if (ab > 0) "206 Partial Content" else "200 OK"}\r\nContent-Length: ${apk.length() - ab}\r\nConnection: close\r\n\r\n".toByteArray())
            apk.inputStream().use { d -> d.skip(ab); val b = ByteArray(1 shl 16); var rest = if (halb) apk.length() / 2 else Long.MAX_VALUE; while (rest > 0) { val k = d.read(b); if (k < 0) break; o.write(b, 0, k); rest -= k } }
        } } catch (_: java.io.IOException) { if (server.isClosed) break } }
        InstrumentationRegistry.getInstrumentation().startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Laden.neu = Updater.Neu(99, "Test", "http://127.0.0.1:${server.localPort}/a.apk", apk.length(), null)
        ctx.startForegroundService(Intent(ctx, UpdateDienst::class.java))
        val bis = System.currentTimeMillis() + 240_000; while (System.currentTimeMillis() < bis) Thread.sleep(500)
        throw AssertionError("Die App wurde nicht ersetzt: ${Laden.meldung}, wartet auf Bestätigung: ${Laden.bestaetigen != null}")
    }
}
