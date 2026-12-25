package de.simpleagent

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Der Nutzer sagt ein paarmal „Computer“, danach erkennt die App seine Stimme an seinem Mikrofon besser.
 * Gespeichert werden nur Zahlen, mit denen sich der Klang vergleichen lässt, kein Ton.
 */
object Einsprechen {
    const val ANZAHL = 6
    /** Mehr bringt kaum noch etwas. Die ältesten fallen dann heraus. */
    private const val HOECHSTENS = 12
    private const val JE_RUF = 3
    const val WERTE = 16 * 96

    /** So viele Rufe sind in diesem Durchgang im Kasten, null: läuft gerade nicht. */
    var stand by mutableStateOf<Int?>(null); private set
    var hinweis by mutableStateOf<String?>(null); private set
    /** Gespeicherte Rufe. */
    var rufe by mutableIntStateOf(0); private set
    @Volatile private var laeuft = false

    fun datei(ctx: Context) = File(ctx.filesDir, "stimme.bin")

    fun lies(ctx: Context): FloatArray? = runCatching { datei(ctx).takeIf { it.exists() }?.readBytes()?.let(::ausBytes) }.getOrNull()
    fun ausBytes(b: ByteArray): FloatArray? {
        if (b.isEmpty() || b.size % (WERTE * JE_RUF * 4) != 0 || b.size > WERTE * JE_RUF * 4 * HOECHSTENS) return null
        return FloatArray(b.size / 4).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }.takeIf { f -> f.all { it.isFinite() } }
    }
    fun zuBytes(f: FloatArray): ByteArray = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asFloatBuffer().put(f) }.array()
    fun zaehle(ctx: Context) { rufe = (lies(ctx)?.size ?: 0) / WERTE / JE_RUF }

    fun setze(ctx: Context, b: ByteArray?) {
        if (b == null) datei(ctx).delete() else { val n = File(ctx.filesDir, "stimme.neu"); n.writeBytes(b); n.renameTo(datei(ctx)) }
        zaehle(ctx)
        // Läuft das Zuhören schon, lädt es die neuen Muster von selbst.
        neu = true
    }
    /** Der Dienst soll die Muster neu laden. */
    @Volatile var neu = false

    /**
     * Sammelt aus dem laufenden Ton einzelne Rufe. Ohne Mikrofon und Android, damit es sich mit Aufnahmen prüfen lässt.
     * Je Ruf zählt die Stelle, an der es am meisten nach „Computer“ klingt, und die zwei danach.
     */
    class Sammler(private val m: WeckwortModell) {
        enum class Was { NICHTS, GUT, UNKLAR }
        private val werte = ArrayList<Float>(); private val fenster = ArrayList<FloatArray>()
        private var redet = false; private var nach = 0
        val fertig = ArrayList<FloatArray>()

        fun hoere(a: FloatArray, sprache: Boolean): Was {
            val w = m.hoere(a)
            if (sprache && !redet) { redet = true; werte.clear(); fenster.clear() }
            if (!redet) return Was.NICHTS
            if (w != null) { werte += w.computer; fenster += m.fenster(); nach = if (sprache) 0 else nach + 1 }
            // Erst eine halbe Sekunde Ruhe abwarten, der höchste Wert kommt kurz nach dem Wort.
            if (nach < 6 && werte.size < 60) return Was.NICHTS
            redet = false; nach = 0
            val i = werte.indices.maxByOrNull { werte[it] } ?: return Was.NICHTS
            // Andere Wörter bleiben fast immer unter diesem Wert, „Computer“ liegt auch bei schwierigen Stimmen meist darüber. Sonst fragt die App noch einmal.
            if (werte[i] < 0.02f || werte.size > 45) return Was.UNKLAR
            fertig += (0 until JE_RUF).map { fenster[minOf(i + it, fenster.lastIndex)] }.reduce { x, y -> x + y }
            return Was.GUT
        }
    }

    /** Braucht das Mikrofon-Recht. */
    fun start(c: Context) {
        if (laeuft) return
        val ctx = c.applicationContext
        laeuft = true; stand = 0; hinweis = null; Mikro.leihe()
        Thread({
            var modell: WeckwortModell? = null; var vad: com.k2fsa.sherpa.onnx.Vad? = null
            try {
                modell = WeckwortModell(ctx, null); vad = Hoeren.vad(ctx)
                val s = Sammler(modell); var still = 0
                Mikrofon(ctx).use { mik ->
                    while (laeuft && s.fertig.size < ANZAHL) {
                        val a = mik.lies() ?: throw IllegalStateException("Mikrofon unterbrochen")
                        if (Assistent.spricht) continue
                        vad.acceptWaveform(a); val sprache = vad.isSpeechDetected(); while (!vad.empty()) vad.pop()
                        still = if (sprache) 0 else still + 1
                        if (still > 20 * Hoeren.RATE / Mikrofon.STUECK) throw IllegalStateException("Ich habe 20 Sekunden nichts gehört")
                        when (s.hoere(a, sprache)) {
                            Sammler.Was.GUT -> { stand = s.fertig.size; hinweis = null; Assistent.piep() }
                            Sammler.Was.UNKLAR -> hinweis = "Das klang nicht nach „${Assistent.e.rufname}“. Sag es noch einmal, mit kurzer Pause davor und danach."
                            Sammler.Was.NICHTS -> {}
                        }
                    }
                }
                if (s.fertig.size >= ANZAHL) {
                    val alles = (lies(ctx)?.let { alt -> (0 until alt.size / (WERTE * JE_RUF)).map { alt.copyOfRange(it * WERTE * JE_RUF, (it + 1) * WERTE * JE_RUF) } }.orEmpty() + s.fertig).takeLast(HOECHSTENS)
                    setze(ctx, zuBytes(alles.reduce { x, y -> x + y })); hinweis = "Fertig. Ich kenne jetzt deine Stimme."
                }
            } catch (f: Throwable) {
                android.util.Log.e("SimpleAgent", "Einsprechen", f); hinweis = "Das ging nicht: ${f.message}"
            } finally { modell?.close(); vad?.release(); Mikro.zurueck(); laeuft = false; stand = null }
        }, "einsprechen").start()
    }
    fun stopp() { laeuft = false }
}
