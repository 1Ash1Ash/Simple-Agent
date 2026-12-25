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

/**
 * Alle Stimmen laufen in der App, ohne Internet und ohne die Sprachausgabe des Handys: „Thorsten“ ist eingebaut und sehr schnell,
 * zehn weitere (Supertonic 3) lädt der Nutzer auf Wunsch einmal herunter ([Paket.STIMMEN]).
 */
object Stimme {
    const val THORSTEN = -1
    fun name(nr: Int) = when (nr) { in 0..4 -> "Frau ${nr + 1}"; in 5..9 -> "Mann ${nr - 4}"; else -> "Thorsten" }

    private var thorsten: OfflineTts? = null
    private var viele: OfflineTts? = null

    @Synchronized fun tts(ctx: Context): OfflineTts = thorsten ?: run {
        val o = Dateien.auspacken(ctx.applicationContext, "modelle/stimme").path
        OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = "$o/stimme.onnx", tokens = "$o/tokens.txt", dataDir = "$o/espeak-ng-data"), numThreads = 2,
        )))
    }.also { thorsten = it }

    @Synchronized private fun supertonic(ctx: Context): OfflineTts = viele ?: run {
        val o = Paket.STIMMEN.ordner(ctx).path
        OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(numThreads = 4, supertonic = OfflineTtsSupertonicModelConfig(
            durationPredictor = "$o/duration_predictor.int8.onnx", textEncoder = "$o/text_encoder.int8.onnx", vectorEstimator = "$o/vector_estimator.int8.onnx",
            vocoder = "$o/vocoder.int8.onnx", ttsJson = "$o/tts.json", unicodeIndexer = "$o/unicode_indexer.bin", voiceStyle = "$o/voice.bin"))))
    }.also { viele = it }

    @Synchronized fun vergissPaket() { viele = null; quellen.clear() }

    /** Eine bestimmte Stimme. Macht aus einem Satz Ton. */
    class Quelle internal constructor(private val t: OfflineTts, val nr: Int) {
        val rate = t.sampleRate()
        // Mehr Schritte klingen sauberer. Kommt das Handy nicht hinterher, müssen fünf reichen, sonst gibt es Pausen.
        private var schritte = 8
        /** Kurze, häufige Antworten wie „Licht ist an.“ liegen fertig bereit. */
        private val vorrat = object : LinkedHashMap<String, ShortArray>(32, .75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ShortArray>) = size > 40
        }
        fun ton(satz: String, tempo: Float = 1f, schnell: Boolean = false): ShortArray {
            val fuerVorrat = satz.length <= 60 && tempo == 1f
            if (fuerVorrat) synchronized(vorrat) { vorrat[satz] }?.let { return it }
            val s = de.simpleagent.kern.Sprechtext.glatt(satz)
            val p = if (nr == THORSTEN) pcm(t.generate(s, 0, tempo).samples) else {
                val ab = System.nanoTime()
                val f = t.generateWithConfig(s, GenerationConfig(speed = tempo, sid = nr, numSteps = if (schnell) 5 else schritte, extra = mapOf("lang" to "de"))).samples
                if (!schnell && (System.nanoTime() - ab) / 1e9 > .7 * f.size / rate) schritte = 5
                // Diese Stimmen sind von Haus aus leiser als Thorsten.
                pcm(FloatArray(f.size) { f[it] * 1.25f })
            }
            if (fuerVorrat && p.isNotEmpty()) synchronized(vorrat) { vorrat[satz] = p }
            return p
        }
    }

    private val quellen = HashMap<Int, Quelle>()
    /** Fehlt das Paket oder lädt es nicht, spricht Thorsten. */
    @Synchronized fun quelle(ctx: Context, nr: Int): Quelle {
        if (nr != THORSTEN && Paket.STIMMEN.da(ctx)) try { return quellen.getOrPut(nr) { Quelle(supertonic(ctx), nr) } } catch (f: Exception) { android.util.Log.e("SimpleAgent", "Stimmen", f) }
        return quellen.getOrPut(THORSTEN) { Quelle(tts(ctx), THORSTEN) }
    }
    private fun fuerAntworten(ctx: Context) = quelle(ctx, if (Assistent.e.stimmeAntworten) Assistent.e.stimme else THORSTEN)

    fun pcm(f: FloatArray) = ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767).roundToInt().toShort() }

    /** Lädt die Stimme und bereitet die häufigsten Sätze vor. */
    fun bereite(ctx: Context) { val q = fuerAntworten(ctx); for (s in listOf("Licht ist an.", "Licht ist aus.", "Einverstanden?")) q.ton(s, schnell = true) }

    private val sprechen = Any()
    /** Spricht und kehrt zurück, wenn der Satz zu Ende ist. */
    fun sprich(ctx: Context, text: String): Unit = synchronized(sprechen) {
        val q = fuerAntworten(ctx); val rate = q.rate; val saetze = Vorleser.saetze(text)
        if (saetze.isEmpty()) return
        val erster = q.ton(saetze[0], schnell = true)
        // Der erste Satz klingt schon, während der zweite entsteht.
        val schlange = java.util.concurrent.LinkedBlockingQueue<ShortArray>()
        if (saetze.size > 1) kotlin.concurrent.thread(name = "stimme") {
            for (s in saetze.drop(1)) schlange.put(try { q.ton(s, schnell = true) } catch (f: Exception) { android.util.Log.e("SimpleAgent", "Stimme", f); ShortArray(0) })
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192)).build()
        try {
            for (i in saetze.indices) {
                val p = if (i == 0) erster else schlange.take()
                if (i == 0) track.play()
                track.write(p, 0, p.size)
            }
            track.stop()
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
            val t = Stimme.quelle(this, Assistent.e.stimme)
            cb.start(t.rate, AudioFormat.ENCODING_PCM_16BIT, 1)
            for (satz in Vorleser.saetze(q.charSequenceText.toString())) {
                if (stopp) break
                val p = t.ton(satz, (q.speechRate / 100f).coerceIn(0.3f, 3f)); val b = ByteArray(p.size * 2)
                p.forEachIndexed { i, s -> b[2 * i] = s.toByte(); b[2 * i + 1] = (s.toInt() shr 8).toByte() }
                var i = 0
                while (i < b.size && !stopp) {
                    val n = minOf(cb.maxBufferSize, b.size - i)
                    if (cb.audioAvailable(b, i, n) != TextToSpeech.SUCCESS) stopp = true
                    i += n
                }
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
