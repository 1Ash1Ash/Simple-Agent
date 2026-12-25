package de.simpleagent

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** Liest lange Texte Satz für Satz vor, auch weiter, wenn die App nicht mehr vorn ist. Die nächsten Sätze entstehen schon, während der vorige klingt. */
object Vorleser {
    var laeuft by mutableStateOf(false); private set
    var pause by mutableStateOf(false); private set
    /** Der Satz, der gerade zu hören ist, seine Nummer ab 1 und wie viele es sind. */
    var satz by mutableStateOf(""); private set
    var nummer by mutableIntStateOf(0); private set
    var anzahl by mutableIntStateOf(0); private set
    var fehler by mutableStateOf<String?>(null); private set
    @Volatile private var lauf: Lauf? = null

    private class Lauf(@Volatile var tempo: Float) {
        @Volatile var stopp = false; @Volatile var pause = false; @Volatile var sprung = 0; @Volatile var vonSelbst = false
    }

    fun stopp() { lauf?.stopp = true }
    fun halte(an: Boolean) { lauf?.let { it.pause = an; it.vonSelbst = false; pause = an; VorleseDienst.zeige() } }
    /** Zurück oder vor, gezählt in Sätzen. */
    fun springe(um: Int) { lauf?.let { it.sprung += um; if (it.pause) halte(false) } }
    fun tempo(t: Float) { lauf?.tempo = t }

    fun lies(ctx: Context, text: String, tempo: Float, stimme: Int = Assistent.e.stimme) {
        stopp()
        val alle = saetze(text)
        val l = Lauf(tempo); lauf = l; val haupt = androidx.core.content.ContextCompat.getMainExecutor(ctx)
        laeuft = true; pause = false; fehler = null; satz = ""; nummer = 0; anzahl = alle.size
        // Hält den Vorgang am Leben, wenn die App in den Hintergrund geht. Liest auch ohne ihn vor.
        if (alle.size > 1) runCatching { ctx.startForegroundService(Intent(ctx, VorleseDienst::class.java)) }.onFailure { android.util.Log.w("SimpleAgent", "Vorlesedienst", it) }
        thread(name = "vorlesen") {
            val am = ctx.getSystemService(AudioManager::class.java)
            val art = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val vorrang = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(art).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { f -> haupt.execute {
                    // Anruf oder Navigation: anhalten und danach von selbst weiterlesen.
                    if (lauf !== l) return@execute
                    if (f == AudioManager.AUDIOFOCUS_GAIN) { if (l.vonSelbst) halte(false) } else if (f < 0 && !l.pause) { halte(true); l.vonSelbst = f != AudioManager.AUDIOFOCUS_LOSS }
                } }.build()
            var problem: String? = null; val macher = Executors.newSingleThreadExecutor()
            // Solange die App selbst spricht, hört der Assistent nicht mit.
            var geliehen = false
            fun leihe(an: Boolean) { if (an != geliehen) { geliehen = an; if (an) Mikro.leihe() else Mikro.zurueck() } }
            try {
                leihe(true); am.requestAudioFocus(vorrang)
                val q = Stimme.quelle(ctx, stimme); val rate = q.rate
                val fertig = HashMap<Pair<Int, Float>, Future<ShortArray>>()
                fun hole(i: Int) = fertig.getOrPut(i to l.tempo) { val t = l.tempo; macher.submit<ShortArray> { if (l.stopp) ShortArray(0) else q.ton(alle[i], t) } }
                val puffer = maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 4 * 2) // Eine viertel Sekunde. Ungerade Größen lehnt Android ab.
                val track = AudioTrack.Builder().setAudioAttributes(art)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(puffer).build()
                try {
                    track.play(); var i = 0
                    while (i < alle.size && !l.stopp) {
                        val nr = i; haupt.execute { if (lauf === l) { satz = alle[nr]; nummer = nr + 1; VorleseDienst.zeige() } }
                        val f = hole(i); for (k in 1..2) if (i + k < alle.size) hole(i + k)
                        fertig.entries.removeAll { (k, v) -> (k.first !in i - 1..i + 2 || k.second != l.tempo) && v !== f && (v.cancel(false) || v.isDone) }
                        var p: ShortArray? = null
                        while (p == null && !l.stopp && l.sprung == 0) try { p = f.get(150, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) {}
                        var k = 0
                        // Kleine Stücke, damit alle Knöpfe sofort wirken.
                        while (p != null && k < p.size && !l.stopp && l.sprung == 0) {
                            if (l.pause) { track.pause(); leihe(false); while (l.pause && !l.stopp && l.sprung == 0) Thread.sleep(60); leihe(true); if (!l.vonSelbst) am.requestAudioFocus(vorrang); track.play(); continue }
                            val n = track.write(p, k, minOf(rate / 10, p.size - k)); if (n <= 0) break; k += n
                        }
                        val s = l.sprung
                        if (s != 0) { l.sprung = 0; track.pause(); track.flush(); track.play(); i = (i + s).coerceAtLeast(0) } else i++
                    }
                    if (l.stopp) track.pause() else { track.stop(); Thread.sleep(puffer * 500L / rate + 150) }
                } finally { track.release() }
            } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Vorlesen", f); problem = "Vorlesen ist gescheitert." } finally {
                macher.shutdown(); am.abandonAudioFocusRequest(vorrang); leihe(false)
                haupt.execute { if (lauf === l) { laeuft = false; pause = false; satz = ""; fehler = problem; lauf = null; VorleseDienst.ende() } }
            }
        }
    }

    /** Wo [satz] in [text] steht, damit die Seite ihn hervorheben kann. */
    fun stelle(text: String, nummer: Int): IntRange? {
        var ab = 0
        for ((i, s) in saetze(text).withIndex()) { val k = text.indexOf(s, ab); if (k < 0) return null; if (i == nummer - 1) return k until k + s.length; ab = k + s.length }
        return null
    }

    /** Nicht hinter „24.“, „z. B.“ oder „ca. 5“. */
    val SATZENDE = Regex("(?<=[.!?…:;])(?<!\\d\\.)(?<!\\b\\p{L}\\.)\\s+(?=[^\\s\\p{Ll}\\d])")

    /** Teilt an Satzenden und Absätzen. Überlange Sätze an Kommas, sonst wartet man zu lange auf den ersten Ton. */
    fun saetze(t: String): List<String> = t.split(Regex("${SATZENDE.pattern}|\\n+")).flatMap { s ->
        val l = mutableListOf<String>(); var rest = s.trim()
        while (rest.length > 220) {
            val k = rest.lastIndexOf(", ", 220).takeIf { it > 40 } ?: rest.lastIndexOf(' ', 220).takeIf { it > 40 } ?: 220
            l += rest.take(k + 1).trim(); rest = rest.drop(k + 1).trim()
        }
        l + rest
    }.filter { s -> s.any { it.isLetterOrDigit() } }
}

/** Benachrichtigung mit Knöpfen zum Steuern, auch am Headset und auf dem Sperrbildschirm. */
class VorleseDienst : Service() {
    private var sitzung: MediaSession? = null
    override fun onBind(i: Intent?) = null

    private fun hinweis(): Notification {
        fun knopf(bild: Int, name: String, was: String) = Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, bild), name,
            PendingIntent.getService(this, was.hashCode(), Intent(this, VorleseDienst::class.java).setAction(was), PendingIntent.FLAG_IMMUTABLE)).build()
        val haelt = Vorleser.pause
        sitzung?.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (haelt) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        return Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle(if (haelt) "Vorlesen angehalten" else "Liest vor")
            .setContentText(Vorleser.satz.ifEmpty { "Einen Moment …" }).setSubText(if (Vorleser.nummer > 0) "${Vorleser.nummer} von ${Vorleser.anzahl}" else null).setOngoing(!haelt)
            .setContentIntent(PendingIntent.getActivity(this, 9, Intent(this, MainActivity::class.java).putExtra(MainActivity.SEITE, Seite.TEXT.name), PendingIntent.FLAG_IMMUTABLE))
            .addAction(knopf(android.R.drawable.ic_media_previous, "Zurück", "zurueck"))
            .addAction(if (haelt) knopf(android.R.drawable.ic_media_play, "Weiter", "weiter") else knopf(android.R.drawable.ic_media_pause, "Pause", "pause"))
            .addAction(knopf(android.R.drawable.ic_media_next, "Vor", "vor")).addAction(knopf(android.R.drawable.ic_menu_close_clear_cancel, "Stopp", "stopp"))
            .setStyle(Notification.MediaStyle().setMediaSession(sitzung?.sessionToken).setShowActionsInCompactView(0, 1, 3)).build()
    }

    private fun tu(was: String?) { when (was) { "zurueck" -> Vorleser.springe(-1); "vor" -> Vorleser.springe(1); "pause" -> Vorleser.halte(true); "weiter" -> Vorleser.halte(false); "stopp" -> Vorleser.stopp() } }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (sitzung == null) sitzung = MediaSession(this, "vorlesen").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = tu("weiter"); override fun onPause() = tu("pause"); override fun onStop() = tu("stopp")
                override fun onSkipToNext() = tu("vor"); override fun onSkipToPrevious() = tu("zurueck")
            })
            isActive = true
        }
        jetzt = this
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(9, hinweis(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(9, hinweis()) } catch (x: Exception) { android.util.Log.w("SimpleAgent", "Vorlesedienst", x); stopSelf(); return START_NOT_STICKY }
        tu(i?.action)
        if (!Vorleser.laeuft) stopSelf()
        return START_NOT_STICKY
    }
    override fun onDestroy() { jetzt = null; sitzung?.release(); super.onDestroy() }

    companion object {
        private var jetzt: VorleseDienst? = null
        /** Läuft der Dienst gerade erst an, beendet er sich in [onStartCommand] selbst. Ein stopService davor wäre ein Absturz. */
        fun ende() { jetzt?.stopSelf() }
        /** Nur im Hauptfaden aufrufen. */
        fun zeige() { jetzt?.let { it.getSystemService(android.app.NotificationManager::class.java).notify(9, it.hinweis()) } }
    }
}
