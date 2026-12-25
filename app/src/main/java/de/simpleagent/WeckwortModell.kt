package de.simpleagent

import android.content.Context
import java.io.File

/**
 * Hört auf einzelne Wörter, ohne dass die große Spracherkennung läuft. Eingebaut sind „Computer“ und „Nein“ (ein drittes, „Ja“, ist zu ungenau und bleibt ungenutzt)
 * (Training: tools/weckwort_training), dazu kommt auf Wunsch eine eigene Datei ([WeckwortDatei]).
 * Der native Teil steht in weckwort.cpp.
 */
class WeckwortModell(ctx: Context, eigene: File?, ab: Float = -1f, breite: Int = -1) : AutoCloseable {
    /** Wie sicher jedes Wort gerade gefallen ist, 0 bis 1. */
    class Werte(val computer: Float, val nein: Float, val eigenes: Float)

    private var p: Long
    private val block = FloatArray(BLOCK)
    private var voll = 0

    init {
        System.loadLibrary("onnxruntime"); System.loadLibrary("nativ")
        p = lade(Dateien.auspacken(ctx, "modelle/mel.onnx").path, Dateien.auspacken(ctx, "modelle/merkmale.onnx").path,
            Dateien.auspacken(ctx, "worte.onnx").path, eigene?.path.orEmpty(), ab, breite)
    }

    /** Alle 80 ms ein Ergebnis, dazwischen null. */
    fun hoere(a: FloatArray): Werte? {
        var w: Werte? = null
        for (x in a) {
            block[voll++] = x
            if (voll == BLOCK) { voll = 0; w = hoere(p, block).let { Werte(it[0], it[2], it.getOrElse(3) { 0f }) } }
        }
        return w
    }

    fun vergiss() { voll = 0; neu(p) }
    override fun close() { if (p != 0L) frei(p); p = 0 }

    companion object {
        private const val BLOCK = 1280
        @JvmStatic private external fun lade(mel: String, merkmale: String, worte: String, datei: String, ab: Float, breite: Int): Long
        @JvmStatic private external fun hoere(p: Long, a: FloatArray): FloatArray
        @JvmStatic private external fun neu(p: Long)
        @JvmStatic private external fun frei(p: Long)
    }
}
