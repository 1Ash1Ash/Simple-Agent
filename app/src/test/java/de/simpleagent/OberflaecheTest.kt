package de.simpleagent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriffe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Öffnet die echte Oberfläche und legt Bilder unter build/bilder ab. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w411dp-h891dp-xhdpi")
class OberflaecheTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    /** Die Seite überlebt absichtlich einen Neuaufbau, soll aber nicht in den nächsten Test. */
    @org.junit.After fun zurueck() { MainActivity.seite = Seite.START; Blatt.text = "" }

    private fun bild(name: String) {
        val b = app.runOnIdle {
            val v = app.activity.window.decorView
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
        val f = File("build/bilder").apply { mkdirs() }
        File(f, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tippe(name: String) = app.onNode(hasText(name) and hasClickAction()).performScrollTo().performClick()

    @Test fun alleSeitenOeffnen() {
        app.waitForIdle(); bild("Start")
        for (s in Seite.entries - Seite.START) { app.runOnIdle { MainActivity.seite = s }; app.waitForIdle(); app.onNodeWithText(s.titel).assertExists(); bild("S_${s.name}") }
    }

    /** Vom Menü in eine Einstellung und mit dem Pfeil wieder ganz zurück. */
    @Test fun wegeFuehrenHinUndZurueck() {
        app.onNodeWithContentDescription("Menü").performClick(); app.mainClock.advanceTimeBy(400); app.waitForIdle(); bild("Menue")
        tippe("Einstellungen"); app.waitForIdle(); tippe("Mikrofon"); app.waitForIdle(); assertEquals(Seite.MIKROFON, MainActivity.seite)
        app.onNodeWithContentDescription("Zurück").performClick(); app.waitForIdle(); assertEquals(Seite.EINSTELLUNGEN, MainActivity.seite)
        app.runOnIdle { app.activity.onBackPressedDispatcher.onBackPressed() }; app.waitForIdle(); assertEquals(Seite.START, MainActivity.seite)
    }

    @Test fun zugriffAendern() {
        app.runOnIdle { MainActivity.seite = Seite.ZUGRIFFE }; app.waitForIdle()
        app.onNodeWithText("ERLAUBT").assertDoesNotExist(); tippe("Taschenlampe"); app.waitForIdle(); bild("Zugriff_offen"); tippe("ERLAUBT"); app.waitForIdle()
        assertEquals(Stufe.ERLAUBT, Assistent.e.stufe(Zugriffe.LAMPE)); assertTrue(stand(Seite.ZUGRIFFE), stand(Seite.ZUGRIFFE).startsWith("1 erlaubt"))
    }

    @Test fun zuBeginnIstAllesAus() {
        Zugriffe.FEST.forEach { assertEquals(it.id, Stufe.AUS, Assistent.e.stufe(it)) }
        app.onNodeWithText("Alle Zugriffe sind noch aus", substring = true).assertExists()
    }

    @Test fun sofortantwortBrauchtKeineFreigabe() {
        app.onNode(hasSetTextAction()).performTextInput("Was ist zwölf mal zwölf")
        app.onNodeWithText("LOS").performClick()
        app.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.verlauf.firstOrNull()?.stand == Eintrag.Stand.FERTIG }
        assertEquals("Das ist 144.", Assistent.verlauf.first().er)
    }

    @Test fun getippterBefehlOhneFreigabeTutNichts() {
        app.onNode(hasSetTextAction()).performTextInput("Taschenlampe an")
        app.onNodeWithText("LOS").performClick()
        app.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.verlauf.firstOrNull()?.stand == Eintrag.Stand.FERTIG }
        app.waitForIdle(); bild("Verlauf")
        assertTrue(Assistent.verlauf.first().er, "Taschenlampe" in Assistent.verlauf.first().er || "aus" in Assistent.verlauf.first().er)
    }

    @Test fun geteilterTextLandetAufDerSeite() {
        app.activityRule.scenario.onActivity { it.startActivity(android.content.Intent()) ; val i = android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_TEXT, "Erster Satz. Zweiter Satz.")
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(it, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.content.Intent::class.java, i)) }
        app.onNodeWithText("Erster Satz. Zweiter Satz.").assertExists(); Blatt.haenge("Dritter."); app.waitForIdle(); bild("Text")
        app.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.e.notiz.endsWith("Dritter.") }
        Blatt.text = ""
    }

    private fun warte(n: Int) = app.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.verlauf.count { it.stand == Eintrag.Stand.FERTIG } == n && !Assistent.beschaeftigt }

    @Test fun mehrereFragenLaufenDerReiheNach() {
        listOf("Was ist zwei plus zwei", "Was ist drei plus drei", "Was ist vier plus vier").forEach { Assistent.frage(it, false) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, Assistent.verlauf.size) // Alle stehen sofort da, auch wenn noch keine fertig ist.
        warte(3)
        assertEquals(listOf("Das ist 8.", "Das ist 6.", "Das ist 4."), Assistent.verlauf.map { it.er })
        assertTrue(Assistent.verlauf.first().weg, Assistent.verlauf.first().weg.startsWith("Sofortantwort"))
    }

    @Test fun verlaufUeberlebtDenNeustart() {
        Assistent.frage("Was ist zwei plus zwei", false); warte(1)
        val datei = File(app.activity.filesDir, "verlauf.json")
        app.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)); datei.exists() && "Das ist 4." in datei.readText() }
        val alt = Assistent.verlauf.first()
        app.runOnIdle { Assistent.start(app.activity) }
        assertEquals(listOf(alt.ich to alt.er), Assistent.verlauf.map { it.ich to it.er }); assertEquals(alt.weg, Assistent.verlauf.first().weg)
    }

    @Test fun sicherungHinUndZurueck() {
        val e = Assistent.e
        e.setze(Zugriffe.LAMPE, Stufe.ERLAUBT); e.setze(Zugriffe.KALENDER_LESEN, Stufe.ERLAUBT); e.wetterort = "Köln"; e.hintereinander = false; e.setze(AppArt.KARTEN, "app.karte")
        Assistent.frage("Was ist zwei plus zwei", false); warte(1)
        val t = Sicherung.schreibe(app.activity, false)
        e.setze(Zugriffe.LAMPE, Stufe.AUS); e.setze(Zugriffe.MUSIK, Stufe.ERLAUBT); e.wetterort = "Wien"; e.hintereinander = true; e.setze(AppArt.KARTEN, null)
        app.runOnIdle { Assistent.leereVerlauf() }
        val fehlt = Sicherung.spieleEin(app.activity, Sicherung.lies(t)); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Stufe.ERLAUBT, e.stufe(Zugriffe.LAMPE)); assertEquals(Stufe.AUS, e.stufe(Zugriffe.MUSIK)); assertEquals("Köln", e.wetterort)
        assertEquals(false, e.hintereinander); assertEquals("app.karte", e.app(AppArt.KARTEN)); assertEquals("Das ist 4.", Assistent.verlauf.single().er)
        // Ohne Android-Recht bleibt ein Zugriff aus, statt nur so auszusehen.
        assertEquals(listOf("Kalender lesen"), fehlt); assertEquals(Stufe.AUS, e.stufe(Zugriffe.KALENDER_LESEN))
        for (k in listOf("", "{}", "[1]", "{\"art\":\"x\"}", t.take(t.length / 2))) assertTrue(k, runCatching { Sicherung.lies(k) }.isFailure)
    }

    @Test fun gewaehlteKartenAppBekommtDieRoute() {
        val pm = shadowOf(app.activity.packageManager)
        for (p in listOf("app.karte", "app.andere")) {
            val c = android.content.ComponentName(p, "$p.Haupt"); pm.addActivityIfNotPresent(c)
            pm.addIntentFilterForActivity(c, android.content.IntentFilter(android.content.Intent.ACTION_VIEW).apply { addCategory("android.intent.category.DEFAULT"); addDataScheme("geo") })
            pm.addIntentFilterForActivity(c, android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory("android.intent.category.LAUNCHER") })
        }
        assertEquals(setOf("app.karte", "app.andere"), Assistent.appAuswahl(AppArt.KARTEN).map { it.first }.toSet())
        Assistent.e.setze(Zugriffe.NAVIGATION, Stufe.ERLAUBT)
        fun ziel(): android.content.Intent { Assistent.verlauf.clear(); Assistent.frage("Navigiere nach Köln", false); warte(1); return shadowOf(app.activity.application).nextStartedActivity }
        Assistent.e.setze(AppArt.KARTEN, "app.andere"); assertEquals("app.andere", ziel().`package`)
        Assistent.e.setze(AppArt.KARTEN, "app.weg"); assertEquals(null, ziel().`package`) // Deinstalliert: Android entscheidet.
    }
}
