package de.simpleagent

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Kleines Fenster für einen einzelnen Befehl: Assistent-Geste, Kachel und "Sprechen" am App-Symbol führen hierher. */
class RufFenster : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        // Erst nach dem ersten Bild: Android bricht die App ab, wenn der Dienst nicht binnen Sekunden da ist.
        setContent { LaunchedEffect(Unit) { if (b == null) ruf() }; Inhalt(::finish) }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); ruf() }
    private fun ruf() = startForegroundService(Intent(this, Dienst::class.java).setAction(Dienst.RUF))

    @Composable private fun Inhalt(zu: () -> Unit) {
        val z = Assistent.zustand
        val davor = remember { Assistent.verlauf.maxOfOrNull { it.nr } ?: 0 }
        val neu = Assistent.verlauf.filter { it.nr > davor }.take(4).reversed()
        var los by remember { mutableStateOf(false) } // Das Laden der Spracherkennung dauert beim ersten Mal kurz.
        val ruhig = z == Assistent.Zustand.AUS || z == Assistent.Zustand.WARTET
        LaunchedEffect(z) {
            if (!ruhig) los = true else { delay(if (los) 4000 else 15_000); zu() }
        }
        Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = zu).safeDrawingPadding(), Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 520.dp).padding(16.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}) {
                Assistent.offeneFrage?.let { Rueckfrage(it) }
                neu.forEach { key(it.nr) { Zeile(it) } }
                Anzeige(z, !ruhig, Assistent.mitschrift.ifEmpty { if (z == Assistent.Zustand.HOERT) "Sag deinen Befehl" else if (!los) "Einen Moment …" else "" })
            }
        }
    }
}

/** Schnelleinstellung "Sprechen". */
class Kachel : TileService() {
    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val i = Intent(this, RufFenster::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_IMMUTABLE)) else startActivityAndCollapse(i)
    }

    companion object {
        fun anbieten(c: Context) {
            if (Build.VERSION.SDK_INT >= 33) c.getSystemService(android.app.StatusBarManager::class.java)
                .requestAddTileService(ComponentName(c, Kachel::class.java), c.getString(R.string.sprechen), Icon.createWithResource(c, R.drawable.ic_mic), c.mainExecutor) {}
        }
    }
}

/** Android erlaubt nach einem Neustart kein Mikrofon ohne dein Zutun. Darum nur ein Hinweis, und nur, wenn das Zuhören an war. */
class NeustartEmpfaenger : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED || !Assistent.e.sollHoeren) return
        c.getSystemService(NotificationManager::class.java).notify(4, Notification.Builder(c, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Zuhören ist aus").setContentText("Antippen, dann höre ich wieder auf „${Assistent.e.weckwortDatei ?: Assistent.e.weckwort}“.").setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 4, Intent(c, Einschalten::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())
    }
}

/** Unsichtbar: Der Dienst darf das Mikrofon nur aus einem Fenster heraus öffnen. */
class Einschalten : android.app.Activity() {
    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startForegroundService(Intent(this, Dienst::class.java))
        else startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
