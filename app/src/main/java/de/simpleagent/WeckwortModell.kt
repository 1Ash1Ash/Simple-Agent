package de.simpleagent

import android.content.Context
import java.io.File

/**
 * Hört auf einzelne Wörter, ohne dass die große Spracherkennung läuft. Eingebaut sind „Computer“ und „Nein“ (ein drittes, „Ja“, ist zu ungenau und bleibt ungenutzt)
 * (Training: tools/weckwort_training), dazu kommt auf Wunsch eine eigene Datei ([WeckwortDatei]).
 * Der native Teil steht in weckwort.cpp.
 */
class WeckwortModell(ctx: Context, eigene: File?, ab: Float = -1f, breite: Int = -1, muster: FloatArray? = null) : AutoCloseable {
    /** Wie sicher jedes Wort gerade gefallen ist, 0 bis 1. */
    class Werte(val computer: Float, val nein: Float, val aehnlich: Float, val eigenes: Float) {
        /**
         * Klingt es sehr nach den eingesprochenen Rufen, genügt ein schwacher Anklang an „Computer“. Gemessen mit
         * tools/weckwort_training/6_einsprechen.py: Schwierige Stimmen steigen von 62 auf 94 %, bei gleich vielen Fehlalarmen.
         */
        val ruf get() = computer >= 0.9f || computer >= 0.05f && aehnlich > 0.45f || computer >= 0.005f && aehnlich > 0.5f
    }

    private var p: Long
    private val block = FloatArray(BLOCK)
    private var voll = 0

    init {
        System.loadLibrary("onnxruntime"); System.loadLibrary("nativ")
        p = lade(Dateien.auspacken(ctx, "modelle/mel.onnx").path, Dateien.auspacken(ctx, "modelle/merkmale.onnx").path,
            Dateien.auspacken(ctx, "worte.onnx").path, eigene?.path.orEmpty(), ab, breite)
        muster?.let { setzeMuster(p, it) }
    }

    /** Alle 80 ms ein Ergebnis, dazwischen null. */
    fun hoere(a: FloatArray): Werte? {
        var w: Werte? = null
        for (x in a) {
            block[voll++] = x
            if (voll == BLOCK) { voll = 0; w = hoere(p, block).let { Werte(it[0], it[2], it[3], it.getOrElse(4) { 0f }) } }
        }
        return w
    }

    /** Was gerade zu hören war, zum Vergleichen mit späteren Rufen. */
    fun fenster(): FloatArray = fenster(p)
    fun setzeMuster(a: FloatArray) = setzeMuster(p, a)
    fun vergiss() { voll = 0; neu(p) }
    override fun close() { if (p != 0L) frei(p); p = 0 }

    companion object {
        private const val BLOCK = 1280
        @JvmStatic private external fun lade(mel: String, merkmale: String, worte: String, datei: String, ab: Float, breite: Int): Long
        @JvmStatic private external fun hoere(p: Long, a: FloatArray): FloatArray
        @JvmStatic private external fun fenster(p: Long): FloatArray
        @JvmStatic private external fun setzeMuster(p: Long, a: FloatArray)
        @JvmStatic private external fun neu(p: Long)
        @JvmStatic private external fun frei(p: Long)
    }
}
