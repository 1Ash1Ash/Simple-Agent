package de.simpleagent

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class MikrofonWahl(val titel: String, val erklaerung: String) {
    AUTO("Automatisch", "Ist ein Headset verbunden, höre ich darüber, sonst über das Handy. Läuft Musik über Bluetooth, nehme ich das Handy-Mikrofon, sonst klänge sie wie am Telefon."),
    HANDY("Handy", "Ich höre immer über das Mikrofon im Handy."),
    HEADSET("Headset", "Ich höre immer über das Headset, auch während Musik läuft. Über Bluetooth klingt sie dann schlechter.")
}

/** Sucht das passende Mikrofon. Bluetooth-Headsets schaltet Android nur auf ausdrücklichen Wunsch ein. */
object Mikrofone {
    enum class Art { BLUETOOTH, KABEL, HANDY }

    /** Name des Mikrofons, das gerade zuhört. */
    var jetzt by mutableStateOf<String?>(null)

    fun art(typ: Int): Art? = when (typ) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> Art.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> Art.KABEL
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> Art.HANDY
        else -> null
    }

    /** Reihenfolge der Versuche. Kabel zuerst, weil es weder Klang noch Akku kostet. */
    fun reihe(da: Set<Art>, wahl: MikrofonWahl, bluetoothFrei: Boolean): List<Art> = when (wahl) {
        MikrofonWahl.HANDY -> listOf(Art.HANDY)
        MikrofonWahl.AUTO -> listOf(Art.KABEL, Art.BLUETOOTH, Art.HANDY).filter { it != Art.BLUETOOTH || bluetoothFrei }
        MikrofonWahl.HEADSET -> listOf(Art.KABEL, Art.BLUETOOTH, Art.HANDY)
    }.filter { it in da || it == Art.HANDY }

    private fun am(ctx: Context) = ctx.getSystemService(AudioManager::class.java)
    private fun geraete(ctx: Context) = am(ctx).getDevices(AudioManager.GET_DEVICES_INPUTS).filter { art(it.type) != null }
    fun name(d: AudioDeviceInfo?) = if (d == null || art(d.type) == Art.HANDY) "Handy" else "${d.productName}".ifBlank { "Headset" } + if (art(d.type) == Art.BLUETOOTH) " (Bluetooth)" else ""
    fun alle(ctx: Context): List<String> = geraete(ctx).map(::name).distinct()

    /** Geräte, die nur Stille geliefert haben, werden eine Minute übergangen. */
    private val tot = java.util.concurrent.ConcurrentHashMap<Art, Long>()
    fun meldeTot(a: Art) { tot[a] = System.currentTimeMillis() + 60_000 }

    /** Null heißt: Android entscheiden lassen. */
    fun waehle(ctx: Context): AudioDeviceInfo? {
        val g = geraete(ctx); val am = am(ctx)
        // Beim Telefonieren gehört das Headset dem Anruf.
        val wahl = if (am.mode == AudioManager.MODE_NORMAL) Assistent.e.mikrofon else MikrofonWahl.HANDY
        val musik = am.isMusicActive && !Assistent.beschaeftigt
        val r = reihe(g.mapNotNull { art(it.type) }.toSet(), wahl, !musik).filter { (tot[it] ?: 0) < System.currentTimeMillis() }
        return r.firstOrNull()?.let { a -> g.firstOrNull { art(it.type) == a } }
    }

    // Diktat und Assistent wechseln sich ab. Erst wenn keiner das Headset mehr braucht, wird es frei.
    private var nutzer = 0

    /** Schaltet den Sprachkanal ein und wartet, bis er steht. Falsch, wenn das Headset nicht mitmacht. */
    @Suppress("DEPRECATION")
    @Synchronized fun kanalAn(ctx: Context): Boolean {
        val am = am(ctx)
        val gut = try {
            if (Build.VERSION.SDK_INT >= 31) {
                val d = am.availableCommunicationDevices.firstOrNull { art(it.type) == Art.BLUETOOTH } ?: return false
                am.setCommunicationDevice(d) && warte { am.communicationDevice?.type == d.type }
            } else { am.startBluetoothSco(); am.isBluetoothScoOn = true; warte { am.isBluetoothScoOn } }
        } catch (f: RuntimeException) { android.util.Log.e("SimpleAgent", "Headset", f); false }
        if (gut) nutzer++ else if (nutzer == 0) aus(am)
        return gut
    }
    @Synchronized fun kanalAus(ctx: Context) { if (nutzer > 0 && --nutzer == 0) aus(am(ctx)) }

    @Suppress("DEPRECATION")
    private fun aus(am: AudioManager) { runCatching { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else { am.isBluetoothScoOn = false; am.stopBluetoothSco() } } }

    private fun warte(tu: () -> Boolean): Boolean { val bis = System.currentTimeMillis() + 2500; while (!tu()) { if (System.currentTimeMillis() > bis) return false; Thread.sleep(40) }; return true }
}
