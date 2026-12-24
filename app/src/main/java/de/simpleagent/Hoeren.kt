package de.simpleagent

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.*

/** Spracherkennung, komplett auf dem Handy. Wird vom Assistenten, der Diktat-Tastatur und dem Systemdienst geteilt. */
object Hoeren {
    const val RATE = 16_000
    private var erkenner: OnlineRecognizer? = null

    @Synchronized fun erkenner(ctx: Context): OnlineRecognizer = erkenner ?: OnlineRecognizer(
        ctx.applicationContext.assets,
        OnlineRecognizerConfig(
            featConfig = FeatureConfig(RATE, 80, 0f),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig("$ORT/encoder.onnx", "$ORT/decoder.onnx", "$ORT/joiner.onnx"),
                tokens = "$ORT/tokens.txt", numThreads = 2, modelType = "zipformer2",
            ),
            endpointConfig = EndpointConfig(EndpointRule(false, 2.4f, 0f), EndpointRule(true, 1.0f, 0f), EndpointRule(false, 0f, 20f)),
        ),
    ).also { erkenner = it }

    fun vad(ctx: Context) = Vad(ctx.applicationContext.assets, VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig("modelle/vad.onnx", 0.4f, 0.6f, 0.1f, 512, 20f), sampleRate = RATE,
    ))

    private const val ORT = "modelle/hoeren"
}

/** Ein laufender Satz. [fuettere] liefert den Text, sobald der Satz zu Ende ist. */
class Satz(private val r: OnlineRecognizer) : AutoCloseable {
    private val s = r.createStream()
    var bisher = ""; private set
    private var proben = 0
    /** Sekunden, ab denen der Text zählt: Das Weckwort-Modell hat hier gerufen, davor steht nur das Weckwort. */
    private var ab = 0f
    val gerufen get() = ab > 0f
    val sekunden get() = proben / Hoeren.RATE.toFloat()

    fun rufHier() { ab = maxOf(0.01f, sekunden - 0.1f) }

    fun fuettere(a: FloatArray): String? {
        proben += a.size
        s.acceptWaveform(a, Hoeren.RATE)
        while (r.isReady(s)) r.decode(s)
        bisher = r.getResult(s).text.trim()
        if (!r.isEndpoint(s)) return null
        return ende()
    }

    /** Der Text nach dem Ruf, gemessen an der Zeit jeder Silbe. Nur vor [ende] sinnvoll. */
    var nachRuf = ""; private set

    /** Schließt den Satz sofort ab. Etwas Stille hinterher, sonst fehlt die letzte Silbe. */
    fun ende(): String {
        s.acceptWaveform(FloatArray(Hoeren.RATE * 6 / 10), Hoeren.RATE)
        while (r.isReady(s)) r.decode(s)
        // Bei Geräuschen liefert das Modell einzelne Satzzeichen; sie sind kein Satz und kein Befehl.
        val e = r.getResult(s)
        val t = e.text.trimStart { !it.isLetterOrDigit() }.trimEnd()
        nachRuf = if (ab > 0f) ab(e.tokens, e.timestamps, ab) else ""
        r.reset(s); bisher = ""; proben = 0; ab = 0f
        return t
    }

    override fun close() = s.release()

    companion object {
        /** Ganze Wörter, die ab [ab] Sekunden beginnen. Wortanfänge tragen das Zeichen "▁" oder ein Leerzeichen. */
        fun ab(silben: Array<String>, zeiten: FloatArray, ab: Float): String {
            val i = silben.indices.firstOrNull { it < zeiten.size && zeiten[it] >= ab && silben[it].let { x -> x.startsWith(" ") || x.startsWith("▁") } } ?: return ""
            return silben.drop(i).joinToString("").replace('▁', ' ').trimStart { !it.isLetterOrDigit() }.trimEnd()
        }
    }
}

class Mikrofon : AutoCloseable {
    @SuppressLint("MissingPermission") // Wird vor jedem Start geprüft.
    private val rec = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, Hoeren.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        maxOf(AudioRecord.getMinBufferSize(Hoeren.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), Hoeren.RATE),
    ).also {
        check(it.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon nicht verfügbar" }
        it.startRecording()
    }
    private val roh = ShortArray(STUECK)

    /** 32 ms Ton, oder null bei einem Fehler. */
    fun lies(): FloatArray? {
        var n = 0
        while (n < STUECK) { val k = rec.read(roh, n, STUECK - n); if (k <= 0) return null; n += k }
        return FloatArray(STUECK) { roh[it] / 32768f }
    }

    override fun close() { runCatching { rec.stop() }; rec.release() }

    companion object { const val STUECK = 512 }
}

/** Nimmt einen einzelnen Satz auf, fürs Diktieren. Läuft auf eigenem Thread. */
class Diktat(
    private val ctx: Context, private val dauerhaft: Boolean,
    private val teil: (String) -> Unit, private val satz: (String) -> Unit, private val fertig: (String?) -> Unit,
) {
    @Volatile private var laeuft = true
    @Volatile private var abgebrochen = false

    init {
        Mikro.leihe()
        Thread({
            var fehler: String? = null
            try {
                val r = Hoeren.erkenner(ctx)
                Mikrofon().use { m -> Satz(r).use { s ->
                    var alt = ""; var stille = 0
                    while (laeuft) {
                        val a = m.lies() ?: throw IllegalStateException("Mikrofon unterbrochen")
                        val t = s.fuettere(a)
                        if (t != null) {
                            if (t.isNotEmpty()) { satz(t); stille = 0; if (!dauerhaft) return@use } else if (++stille >= 3) return@use
                            alt = ""
                        } else if (s.bisher != alt) { alt = s.bisher; teil(alt) }
                    }
                    if (!abgebrochen) s.ende().takeIf { it.isNotEmpty() }?.let(satz)
                } }
            } catch (f: Exception) { fehler = f.message ?: "Fehler" } finally { Mikro.zurueck() }
            if (!abgebrochen) fertig(fehler)
        }, "diktat").start()
    }

    fun stopp() { laeuft = false }
    fun abbruch() { abgebrochen = true; laeuft = false }
}

/** Der Assistent hört nicht mit, solange diktiert wird. */
object Mikro {
    private val n = java.util.concurrent.atomic.AtomicInteger()
    val verliehen get() = n.get() > 0
    fun leihe() { n.incrementAndGet() }
    fun zurueck() { n.decrementAndGet() }
}
