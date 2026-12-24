package de.simpleagent

import android.content.Context
import java.io.File

/** Weckwort aus einer eigenen Datei (openWakeWord, .onnx). Der native Teil steht in weckwort.cpp. */
class WeckwortModell(ctx: Context, datei: File) : AutoCloseable {
    private var p: Long
    private val block = FloatArray(BLOCK)
    private var voll = 0

    init {
        System.loadLibrary("onnxruntime"); System.loadLibrary("nativ")
        p = lade(Dateien.auspacken(ctx, "modelle/mel.onnx").path, Dateien.auspacken(ctx, "modelle/merkmale.onnx").path, datei.path)
    }

    /** Wahr, sobald das Weckwort fiel. */
    fun hoere(a: FloatArray): Boolean {
        var treffer = false
        for (x in a) {
            block[voll++] = x
            if (voll == BLOCK) { voll = 0; if (hoere(p, block) >= SCHWELLE) treffer = true }
        }
        if (treffer) vergiss()
        return treffer
    }

    fun vergiss() { voll = 0; neu(p) }
    override fun close() { if (p != 0L) frei(p); p = 0 }

    companion object {
        private const val BLOCK = 1280
        private const val SCHWELLE = 0.5f
        @JvmStatic private external fun lade(mel: String, merkmale: String, wort: String): Long
        @JvmStatic private external fun hoere(p: Long, a: FloatArray): Float
        @JvmStatic private external fun neu(p: Long)
        @JvmStatic private external fun frei(p: Long)
    }
}
