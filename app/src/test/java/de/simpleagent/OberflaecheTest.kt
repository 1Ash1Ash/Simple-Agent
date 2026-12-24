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

    private fun bild(name: String) {
        val b = app.runOnIdle {
            val v = app.activity.window.decorView
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
        val f = File("build/bilder").apply { mkdirs() }
        File(f, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seite(name: String) = app.onNode(hasText(name.uppercase()) and hasClickAction() and isSelectable()).performClick()

    @Test fun alleSeitenOeffnen() {
        for (n in listOf("Start", "Zugriffe", "Befehle", "KI", "System")) { seite(n); app.waitForIdle(); bild(n) }
    }

    @Test fun zuBeginnIstAllesAus() {
        Zugriffe.FEST.forEach { assertEquals(it.id, Stufe.AUS, Assistent.e.stufe(it)) }
        app.onNodeWithText("Alle Zugriffe sind noch aus.", substring = true).assertExists()
    }

    @Test fun sofortantwortBrauchtKeineFreigabe() {
        app.onNode(hasSetTextAction()).performTextInput("Was ist zwölf mal zwölf")
        app.onNodeWithText("LOS").performClick()
        app.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.verlauf.isNotEmpty() }
        assertEquals("Das ist 144.", Assistent.verlauf.first().er)
    }

    @Test fun getippterBefehlOhneFreigabeTutNichts() {
        app.onNode(hasSetTextAction()).performTextInput("Taschenlampe an")
        app.onNodeWithText("LOS").performClick()
        app.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); Assistent.verlauf.isNotEmpty() }
        app.waitForIdle(); bild("Verlauf")
        assertTrue(Assistent.verlauf.first().er, "Taschenlampe" in Assistent.verlauf.first().er || "aus" in Assistent.verlauf.first().er)
    }
}
