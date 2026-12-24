package de.simpleagent

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import com.k2fsa.sherpa.onnx.*
import kotlin.math.roundToInt

/** Deutsche Stimme "Thorsten", läuft auf dem Handy. */
object Stimme {
    private var tts: OfflineTts? = null

    @Synchronized fun tts(ctx: Context): OfflineTts = tts ?: run {
        val o = Dateien.auspacken(ctx.applicationContext, "modelle/stimme").path
        OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = "$o/stimme.onnx", tokens = "$o/tokens.txt", dataDir = "$o/espeak-ng-data"), numThreads = 2,
        )))
    }.also { tts = it }

    fun pcm(f: FloatArray) = ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767).roundToInt().toShort() }

    /** Spricht und kehrt zurück, wenn der Satz zu Ende ist. */
    @Synchronized fun sprich(ctx: Context, text: String) {
        val t = tts(ctx)
        val a = t.generate(text, 0, 1f)
        if (a.samples.isEmpty()) return
        val p = pcm(a.samples)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(a.sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(a.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192)).build()
        try {
            track.play(); track.write(p, 0, p.size); track.stop()
            Thread.sleep(250) // Rest im Puffer
        } finally { track.release() }
    }
}

/** Macht die Stimme in den Android-Einstellungen unter "Sprachausgabe" für alle Apps wählbar. */
class StimmenDienst : TextToSpeechService() {
    @Volatile private var stopp = false

    private fun deutsch(l: String?) = l == "deu" || l == "ger" || l == "de"
    override fun onIsLanguageAvailable(l: String?, land: String?, v: String?) = when {
        !deutsch(l) -> TextToSpeech.LANG_NOT_SUPPORTED
        land == "DEU" || land == "DE" -> TextToSpeech.LANG_COUNTRY_AVAILABLE
        else -> TextToSpeech.LANG_AVAILABLE
    }
    override fun onGetLanguage() = arrayOf("deu", "DEU", "")
    override fun onLoadLanguage(l: String?, land: String?, v: String?) = onIsLanguageAvailable(l, land, v)
    override fun onStop() { stopp = true }

    override fun onSynthesizeText(q: SynthesisRequest, cb: SynthesisCallback) {
        stopp = false
        if (!deutsch(q.language)) { cb.error(TextToSpeech.ERROR_INVALID_REQUEST); return }
        try {
            val t = Stimme.tts(this)
            cb.start(t.sampleRate(), AudioFormat.ENCODING_PCM_16BIT, 1)
            val text = q.charSequenceText.toString()
            if (text.isNotBlank()) t.generateWithCallback(text, 0, (q.speechRate / 100f).coerceIn(0.3f, 3f)) { f ->
                val p = Stimme.pcm(f); val b = ByteArray(p.size * 2)
                p.forEachIndexed { i, s -> b[2 * i] = s.toByte(); b[2 * i + 1] = (s.toInt() shr 8).toByte() }
                var i = 0
                while (i < b.size && !stopp) {
                    val n = minOf(cb.maxBufferSize, b.size - i)
                    if (cb.audioAvailable(b, i, n) != TextToSpeech.SUCCESS) stopp = true
                    i += n
                }
                if (stopp) 0 else 1
            }
            cb.done()
        } catch (_: Exception) { cb.error(TextToSpeech.ERROR_SYNTHESIS) }
    }
}

/** Die Android-Einstellungen fragen hier nach, welche Sprachen vorhanden sind und was als Beispiel vorgelesen wird. */
class StimmenAuskunft : android.app.Activity() {
    override fun onCreate(b: android.os.Bundle?) {
        super.onCreate(b)
        if (intent.action == TextToSpeech.Engine.ACTION_CHECK_TTS_DATA) setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, android.content.Intent()
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, arrayListOf("deu-DEU"))
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, arrayListOf()))
        else setResult(TextToSpeech.LANG_AVAILABLE, android.content.Intent().putExtra("sampleText", "Hallo, so klinge ich auf deinem Handy."))
        finish()
    }
}
