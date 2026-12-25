package de.simpleagent

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.*
import de.simpleagent.kern.Diktattext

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
        sileroVadModelConfig = SileroVadModelConfig("modelle/vad.onnx", 0.4f, VAD_STILLE, 0.1f, 512, 20f), sampleRate = RATE,
    ))

    /** Nach so viel Stille meldet die Pause-Erkennung das Ende. Wie lange dann noch gewartet wird, entscheidet [de.simpleagent.kern.Regeln.pause]. */
    const val VAD_STILLE = 0.25f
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
    /** Hier klang etwas nach dem Weckwort, aber nicht sicher. */
    private var vielleicht = 0f
    val sekunden get() = proben / Hoeren.RATE.toFloat()

    fun rufHier() { ab = maxOf(0.01f, sekunden - 0.1f) }

    /** [offen]: Der Satz ist erkennbar unvollständig, eine Pause beendet ihn noch nicht. */
    fun fuettere(a: FloatArray, offen: Boolean = false): String? {
        proben += a.size
        s.acceptWaveform(a, Hoeren.RATE)
        while (r.isReady(s)) r.decode(s)
        bisher = r.getResult(s).text.trim()
        if (!r.isEndpoint(s) || offen && sekunden < 20f) return null
        return ende()
    }

    fun vielleichtHier() { if (vielleicht == 0f) vielleicht = maxOf(0.01f, sekunden - 0.1f) }
    /** Text nach dem unsicheren Ruf, null ohne einen solchen. Nur nach [ende] sinnvoll. */
    var nachVielleicht: String? = null; private set

    /** Der Text nach dem Ruf, gemessen an der Zeit jeder Silbe. Nur vor [ende] sinnvoll. */
    var nachRuf = ""; private set

    /**
     * Schließt den Satz sofort ab. Das Modell gibt ein Wort erst aus, wenn es rund 1,6 Sekunden weiter ist. Ohne genug Stille
     * hinterher fehlt das letzte Wort. Gemessen mit tools/alltag.tsv, gesprochen: 0,6 s verstehen 61 % der Befehle, 2 s 89 %.
     */
    fun ende(): String {
        s.acceptWaveform(FloatArray(Hoeren.RATE * 18 / 10), Hoeren.RATE)
        while (r.isReady(s)) r.decode(s)
        // Bei Geräuschen liefert das Modell einzelne Satzzeichen; sie sind kein Satz und kein Befehl.
        val e = r.getResult(s)
        val t = e.text.trimStart { !it.isLetterOrDigit() }.trimEnd()
        nachRuf = if (ab > 0f) ab(e.tokens, e.timestamps, ab) else ""
        nachVielleicht = if (vielleicht > 0f) ab(e.tokens, e.timestamps, vielleicht) else null
        r.reset(s); bisher = ""; proben = 0; ab = 0f; vielleicht = 0f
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

class Mikrofon(private val ctx: Context) : AutoCloseable {
    private var geraet = Mikrofone.waehle(ctx)
    private val kanal = geraet?.let { Mikrofone.art(it.type) } == Mikrofone.Art.BLUETOOTH && Mikrofone.kanalAn(ctx).also { gut ->
        if (!gut) { Mikrofone.meldeTot(Mikrofone.Art.BLUETOOTH); geraet = Mikrofone.waehle(ctx) }
    }
    @SuppressLint("MissingPermission") // Wird vor jedem Start geprüft.
    private val rec = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, Hoeren.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        // Zehn Sekunden Puffer: Im Hintergrund gibt Android langsamere Kerne, und beim Rufen lädt nebenbei das KI-Modell. Kein Ton darf verloren gehen.
        maxOf(AudioRecord.getMinBufferSize(Hoeren.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), Hoeren.RATE * 2 * 10),
    ).also {
        if (it.state != AudioRecord.STATE_INITIALIZED) { it.release(); if (kanal) Mikrofone.kanalAus(ctx); throw IllegalStateException("Mikrofon nicht verfügbar") }
        geraet?.let { g -> it.preferredDevice = g }
        it.startRecording()
        Mikrofone.jetzt = Mikrofone.name(geraet)
    }
    private val roh = ShortArray(STUECK)
    /** Echte Mikrofone rauschen. Kommt von Anfang an nur Null, hat das Gerät keins oder gibt es nicht her. */
    private var nurNull = 0

    /** Ein anderes Gerät passt jetzt besser: Headset verbunden oder getrennt, Musik an oder aus, oder dieses hier liefert nichts. */
    fun wechseln(): Boolean {
        if (nurNull > 5 * Hoeren.RATE / STUECK && !stumm) geraet?.let { g -> Mikrofone.art(g.type)?.takeIf { it != Mikrofone.Art.HANDY }?.let(Mikrofone::meldeTot) }
        return Mikrofone.waehle(ctx)?.id != geraet?.id
    }

    /** 32 ms Ton, oder null bei einem Fehler. */
    fun lies(): FloatArray? {
        var n = 0
        while (n < STUECK) { val k = rec.read(roh, n, STUECK - n); if (k <= 0) return null; n += k }
        if (nurNull >= 0) nurNull = if (roh.all { it == 0.toShort() }) nurNull + 1 else -1
        return FloatArray(STUECK) { roh[it] / 32768f }
    }

    /** Android liefert nur Stille, weil eine andere App das Mikrofon hat. */
    val stumm get() = android.os.Build.VERSION.SDK_INT >= 29 && rec.activeRecordingConfiguration?.isClientSilenced == true

    override fun close() { runCatching { rec.stop() }; rec.release(); if (kanal) Mikrofone.kanalAus(ctx); Mikrofone.jetzt = null }

    companion object { const val STUECK = 512 }
}

/**
 * Schreibt Gesprochenes mit. Die schnelle Erkennung zeigt den Text schon beim Sprechen. Ist das genaue Modell geladen ([Paket.DIKTAT]),
 * hört es jeden fertigen Satz noch einmal und liefert die endgültige Fassung.
 */
class Diktat(
    ctx: Context, private val dauerhaft: Boolean,
    private val teil: (String) -> Unit, private val satz: (String) -> Unit, private val fertig: (String?) -> Unit,
) {
    @Volatile private var laeuft = true
    @Volatile private var abgebrochen = false
    private val ctx = ctx.applicationContext

    init {
        Mikro.leihe()
        Thread({
            var fehler: String? = null; val genau = Genau.oeffne(this.ctx); val schreiber = java.util.concurrent.Executors.newSingleThreadExecutor()
            fun gib(schnell: String, ton: List<FloatArray>) = schreiber.execute {
                if (abgebrochen) return@execute
                val t = genau?.let { g -> runCatching { g.verstehe(ton) }.onFailure { android.util.Log.e("SimpleAgent", "Genaues Diktat", it) }.getOrNull() }?.ifBlank { null } ?: schnell
                Diktattext.wandle(t).takeIf { it.isNotEmpty() && !abgebrochen }?.let(satz)
            }
            try {
                // Erst das Mikrofon: Was während des Ladens gesagt wird, wartet im Puffer und geht nicht verloren.
                Mikrofon(this.ctx).use { m -> genau?.lade(); Satz(Hoeren.erkenner(this.ctx)).use { s ->
                    var alt = ""; var stille = 0; val ton = ArrayList<FloatArray>()
                    while (laeuft) {
                        val a = m.lies() ?: throw IllegalStateException("Mikrofon unterbrochen")
                        ton += a; val t = s.fuettere(a)
                        // Ohne Worte nur den Anlauf behalten.
                        if (t == null && s.bisher.isEmpty() && ton.size > 40) ton.removeAt(0)
                        if (t != null) {
                            // Beim Diktieren darf man nachdenken, erst nach einer halben Minute Stille ist Schluss.
                            if (t.isNotEmpty()) { gib(t, ton.toList()); stille = 0; if (!dauerhaft) return@use } else if (++stille >= if (dauerhaft) 12 else 3) return@use
                            alt = ""; ton.clear()
                        } else if (s.bisher != alt) { alt = s.bisher; teil(alt) }
                    }
                    if (!abgebrochen) s.ende().takeIf { it.isNotEmpty() }?.let { gib(it, ton.toList()) }
                } }
            } catch (f: Exception) { fehler = f.message ?: "Fehler" } finally { Mikro.zurueck() }
            schreiber.shutdown(); if (!abgebrochen) schreiber.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)
            genau?.zurueck()
            if (!abgebrochen) fertig(fehler)
        }, "diktat").start()
    }

    fun stopp() { laeuft = false }
    fun abbruch() { abgebrochen = true; laeuft = false }
}

/** Das genaue Modell (Parakeet). Bleibt nach dem Diktat noch eine Minute geladen, dann gibt es den Speicher frei. */
class Genau private constructor(private val ctx: Context) {
    fun lade() { arbeiter.execute { try { erkenner() } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Genaues Diktat", f) } } }

    private fun erkenner(): OfflineRecognizer = modell ?: Paket.DIKTAT.ordner(ctx).path.let { o ->
        // ort.config und die ausgelagerten Gewichte senken den Arbeitsspeicher auf etwa ein Drittel.
        OfflineRecognizer(null, OfflineRecognizerConfig(featConfig = FeatureConfig(Hoeren.RATE, 80, 0f), modelConfig = OfflineModelConfig(
            transducer = OfflineTransducerModelConfig("$o/encoder.int8.onnx", "$o/decoder.int8.onnx", "$o/joiner.int8.onnx"),
            tokens = "$o/tokens.txt", numThreads = 4, modelType = "nemo_transducer", provider = "cpu:$o/ort.config")))
    }.also { modell = it }

    fun verstehe(ton: List<FloatArray>): String = arbeiter.submit<String> {
        val a = laut(ton); val r = erkenner(); val s = r.createStream()
        try { s.acceptWaveform(a, Hoeren.RATE); r.decode(s); r.getResult(s).text.trim() } finally { s.release() }
    }.get()

    fun zurueck() { val n = nutzung.incrementAndGet(); arbeiter.schedule({ if (nutzung.get() == n) { modell?.release(); modell = null } }, 60, java.util.concurrent.TimeUnit.SECONDS) }

    companion object {
        private val arbeiter = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        private val nutzung = java.util.concurrent.atomic.AtomicInteger()
        private var modell: OfflineRecognizer? = null
        fun oeffne(ctx: Context) = if (Assistent.e.diktatGenau && Paket.DIKTAT.da(ctx)) Genau(ctx).also { nutzung.incrementAndGet() } else null
        fun vergiss() { arbeiter.execute { modell?.release(); modell = null } }
        /** Leise Aufnahmen versteht das Modell schlecht. */
        fun laut(ton: List<FloatArray>): FloatArray {
            val a = FloatArray(ton.sumOf { it.size }); var i = 0; ton.forEach { it.copyInto(a, i); i += it.size }
            val h = a.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
            if (h in .002f..<.4f) { val g = minOf(.6f / h, 20f); for (k in a.indices) a[k] *= g }
            return a
        }
    }
}

/** Der Assistent hört nicht mit, solange diktiert wird. */
object Mikro {
    private val n = java.util.concurrent.atomic.AtomicInteger()
    val verliehen get() = n.get() > 0
    fun leihe() { n.incrementAndGet() }
    fun zurueck() { n.decrementAndGet() }
}
