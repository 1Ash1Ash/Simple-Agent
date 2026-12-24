package de.simpleagent

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w411dp-h891dp-xhdpi")
class RufenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After fun zurueck() { Assistent.zustand = Assistent.Zustand.AUS }

    @Test fun fensterStartetEinenEinzelnenRuf() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch(RufFenster::class.java).use { s ->
            assertEquals(Dienst.RUF, shadowOf(app).nextStartedService.action)
            Assistent.zustand = Assistent.Zustand.HOERT
            compose.onNodeWithText("Sag deinen Befehl", substring = true).assertExists()
            s.onActivity { a ->
                val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
                File("build/bilder").mkdirs(); File("build/bilder/Ruf.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    @Test fun ohneMikrofonrechtWirdNichtGehoert() {
        ActivityScenario.launch(RufFenster::class.java).close()
        assertTrue(shadowOf(app).nextStartedService == null)
    }

    @Test fun nachNeustartNurHinweisUndNurWennAn() {
        val nm = app.getSystemService(NotificationManager::class.java)
        Assistent.e.sollHoeren = false; NeustartEmpfaenger().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); assertEquals(0, shadowOf(nm).size())
        Assistent.e.sollHoeren = true; NeustartEmpfaenger().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); assertEquals(1, shadowOf(nm).size())
        assertTrue(shadowOf(app).nextStartedService == null)
    }
}
