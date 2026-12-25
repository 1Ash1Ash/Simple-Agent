package de.simpleagent

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent

/**
 * Bringt eine Musik-App wirklich zum Spielen, statt sie nur zu öffnen, und prüft das nach.
 * Mit dem Zugriff auf Benachrichtigungen gibt Android die Fernbedienung der App frei, dann kommen Wünsche direkt an.
 * Ohne ihn bleiben Öffnen und die Abspieltaste.
 */
class Musik(private val ctx: Context) {
    enum class Ergebnis {
        /** Spielt, und zwar das Gewünschte. */ WUNSCH,
        /** Spielt erst nach der Abspieltaste, also vielleicht das Letzte. */ IRGENDWAS,
        STUMM
    }
    private val am = ctx.getSystemService(AudioManager::class.java)

    private fun sitzungen(): List<MediaController> = try {
        ctx.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(ctx, Lauscher::class.java))
    } catch (_: SecurityException) { emptyList() }
    private fun sitzung(p: String?) = sitzungen().let { l -> if (p == null) l.firstOrNull() else l.firstOrNull { it.packageName == p } }
    fun letzteApp() = sitzungen().firstOrNull()?.packageName

    /** Nur Musik anderer Apps. Meine eigene Stimme zählt nicht. */
    fun laeuft() = am.activePlaybackConfigurations.any { it.audioAttributes.usage in setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN) }
    private fun spielt(p: String?) = sitzung(p)?.let { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: laeuft()
    private fun titel(c: MediaController?) = c?.metadata?.let { listOf(MediaMetadata.METADATA_KEY_MEDIA_ID, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_ARTIST).map(it::getString) }

    fun warte(ms: Long, bis: () -> Boolean = ::laeuft): Boolean {
        val ende = System.currentTimeMillis() + ms
        while (true) { if (bis()) return true; if (System.currentTimeMillis() >= ende) return false; Thread.sleep(150) }
    }

    /** Ohne [p] geht der Druck an die App, die zuletzt gespielt hat. */
    fun taste(t: Int, p: String? = null) {
        val r = p?.let { ctx.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(it), 0).firstOrNull { r -> r.activityInfo.exported }?.activityInfo }
        for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val e = KeyEvent(a, t)
            if (r == null) am.dispatchMediaKeyEvent(e)
            else ctx.sendOrderedBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(r.packageName, r.name)).putExtra(Intent.EXTRA_KEY_EVENT, e), null)
        }
    }

    /** Spielt weiter, was in [p] zuletzt lief. Die App geht nur auf, wenn es anders nicht klappt. */
    fun spieleWeiter(p: String?, oeffne: (() -> Unit)?): Ergebnis {
        fun druecke() { sitzung(p)?.transportControls?.play() ?: taste(KeyEvent.KEYCODE_MEDIA_PLAY, p) }
        fun geschafft(ms: Long) = warte(ms) { spielt(p) }
        if (spielt(p)) return Ergebnis.WUNSCH
        druecke(); if (geschafft(3_000)) return Ergebnis.WUNSCH
        if (oeffne == null) return Ergebnis.STUMM
        oeffne()
        // Die App braucht nach dem Start einen Moment, bis sie auf die Taste hört.
        repeat(5) { if (geschafft(if (it == 0) 1_500 else 2_000)) return Ergebnis.WUNSCH; if (it < 3) druecke() else taste(KeyEvent.KEYCODE_MEDIA_PLAY) }
        return if (geschafft(2_000)) Ergebnis.WUNSCH else Ergebnis.STUMM
    }

    /** [bitte] schickt den Wunsch über die Fernbedienung, [oeffne] übergibt ihn der App beim Öffnen. */
    fun wuensche(p: String?, bitte: (MediaController.TransportControls) -> Unit, oeffne: () -> Unit): Ergebnis {
        val vorher = p?.let(::sitzung); val alt = titel(vorher); val ab = android.os.SystemClock.elapsedRealtime()
        /** Lief schon etwas, zählt erst ein neues Lied oder ein neuer Anfang. */
        fun neu(): Boolean {
            val c = p?.let(::sitzung) ?: return laeuft(); val s = c.playbackState ?: return false
            return s.state == PlaybackState.STATE_PLAYING && (alt == null || titel(c) != alt || s.lastPositionUpdateTime > ab && s.position < 3_000)
        }
        if (vorher != null) { bitte(vorher.transportControls); if (warte(4_000, ::neu)) return Ergebnis.WUNSCH }
        // Ohne Fernbedienung ist ein neues Lied nur zu erkennen, wenn vorher Ruhe ist.
        else if (laeuft()) { taste(KeyEvent.KEYCODE_MEDIA_PAUSE); if (!warte(1_500) { !laeuft() }) { oeffne(); return Ergebnis.WUNSCH } }
        oeffne()
        repeat(2) { if (warte(3_500, ::neu)) return Ergebnis.WUNSCH; p?.let(::sitzung)?.let { c -> bitte(c.transportControls) } }
        if (warte(2_500, ::neu)) return Ergebnis.WUNSCH
        if (spielt(p)) return Ergebnis.IRGENDWAS
        repeat(2) { sitzung(p)?.transportControls?.play() ?: taste(KeyEvent.KEYCODE_MEDIA_PLAY, p); if (warte(2_500) { spielt(p) }) return Ergebnis.IRGENDWAS }
        return Ergebnis.STUMM
    }
}
