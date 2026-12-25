package de.simpleagent

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File

/** Übernimmt ein fremdes Weckwort: openWakeWord und LiveKit (.onnx, .tflite) oder microWakeWord (.tflite, gern mit .json daneben). */
object WeckwortDatei {
    private const val GEHT = "Es gehen openWakeWord und LiveKit (.onnx, .tflite) und microWakeWord (.tflite)."

    /** Liefert den Satz für die Oberfläche. Geändert wird nur, wenn das Modell wirklich läuft. */
    fun uebernimm(ctx: Context, dateien: List<Uri>): String {
        val probe = File(ctx.cacheDir, "probe.modell")
        try {
            val alle = dateien.map { u -> name(ctx, u) to ctx.contentResolver.openInputStream(u)!!.use { it.readNBytes_(50_000_000) } }
            val beschreibung = alle.firstOrNull { it.second.firstOrNull() == '{'.code.toByte() }
            val modell = alle.firstOrNull { it !== beschreibung } ?: return "Das ist nur die Beschreibung. Wähle die .tflite-Datei und die .json-Datei zusammen aus."
            when (modell.first.substringAfterLast('.').lowercase()) {
                "ppn" -> return "Dateien von Picovoice (.ppn) sind verschlüsselt und laufen nur mit deren eigener Software. $GEHT"
                "pmdl", "umdl" -> return "Snowboy (.${modell.first.substringAfterLast('.')}) ist eingestellt, das Format ist nicht offen. $GEHT"
            }
            val m = beschreibung?.let { runCatching { JSONObject(String(it.second)) }.getOrNull() }
            val ab = m?.optJSONObject("micro")?.optDouble("probability_cutoff", -1.0)?.toFloat()?.takeIf { it > 0f && it < 1f } ?: -1f
            val breite = m?.optJSONObject("micro")?.optInt("sliding_window_size", -1)?.takeIf { it in 1..100 } ?: -1
            probe.writeBytes(modell.second)
            try { WeckwortModell(ctx, probe, ab, breite).close() } catch (_: Exception) { return "Mit „${modell.first}“ kann ich nichts anfangen. $GEHT" }
            probe.copyTo(Dienst.datei(ctx), true)
            Assistent.e.setzeDatei(m?.optString("wake_word")?.ifBlank { null } ?: schoen(modell.first), ab, breite)
            return "Weckwort-Datei übernommen."
        } catch (_: Exception) { return "Die Datei lässt sich nicht lesen." } finally { probe.delete() }
    }

    /** "hey_jarvis_v0.1.tflite" wird "hey jarvis". */
    fun schoen(datei: String) = datei.substringBeforeLast('.').replace(Regex("_v?\\d.*$"), "").replace('_', ' ').ifBlank { "Eigenes Weckwort" }

    private fun name(ctx: Context, u: Uri) = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Eigenes Weckwort"
}
