package de.simpleagent

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Liest lange Texte Satz für Satz vor. Der nächste Satz entsteht schon, während der vorige klingt. */
object Vorleser {
    var laeuft by mutableStateOf(false); private set
    /** Der Satz, der gerade zu hören ist. */
    var satz by mutableStateOf(""); private set
    var fehler by mutableStateOf<String?>(null); private set
    @Volatile private var lauf: Lauf? = null

    private class Lauf { @Volatile var stopp = false }

    fun stopp() { lauf?.stopp = true }

    fun lies(ctx: Context, text: String, tempo: Float) {
        stopp()
        val l = Lauf(); lauf = l; val haupt = androidx.core.content.ContextCompat.getMainExecutor(ctx)
        laeuft = true; fehler = null; satz = ""
        // Solange die App selbst spricht, hört der Assistent nicht mit.
        Mikro.leihe()
        thread(name = "vorlesen") {
            val am = ctx.getSystemService(AudioManager::class.java)
            val art = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val vorrang = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(art)
                .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) l.stopp = true }.build()
            var problem: String? = null
            try {
                am.requestAudioFocus(vorrang)
                val rate = Stimme.tts(ctx).sampleRate()
                val schlange = ArrayBlockingQueue<Pair<String, ShortArray>>(2)
                val ende = "" to ShortArray(0)
                val macher = thread(name = "vorlesen-stimme") {
                    fun gib(x: Pair<String, ShortArray>) { while (!l.stopp && !schlange.offer(x, 200, TimeUnit.MILLISECONDS)) Unit }
                    try { for (s in saetze(text)) { if (l.stopp) break; gib(s to Stimme.erzeuge(ctx, s, tempo)) } } catch (f: Throwable) { problem = "Vorlesen ist gescheitert." } finally { gib(ende) }
                }
                val track = AudioTrack.Builder().setAudioAttributes(art)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 2)).build()
                try {
                    track.play()
                    while (!l.stopp) {
                        val (s, p) = schlange.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        if (p.isEmpty() && s.isEmpty()) break
                        haupt.execute { if (lauf === l) satz = s }
                        // Kleine Stücke, damit "Stopp" sofort wirkt.
                        var i = 0; while (i < p.size && !l.stopp) { val n = track.write(p, i, minOf(rate / 10, p.size - i)); if (n <= 0) break; i += n }
                    }
                    if (l.stopp) track.pause() else { track.stop(); Thread.sleep(300) }
                } finally { track.release() }
                macher.join(3000)
            } catch (_: Exception) { problem = "Vorlesen ist gescheitert." } finally {
                am.abandonAudioFocusRequest(vorrang); Mikro.zurueck()
                haupt.execute { if (lauf === l) { laeuft = false; satz = ""; fehler = problem; lauf = null } }
            }
        }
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
