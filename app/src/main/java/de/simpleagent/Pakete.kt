package de.simpleagent

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

private const val QUELLE = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

/** Modelle, die zu groß für die APK sind. Danach läuft alles ohne Internet. [dateien]: Nur diese werden ausgepackt. */
enum class Paket(val adresse: String, val groesse: Long, val ausgepackt: Long, val pruefsumme: String, val arbeitsspeicher: Long, val dateien: List<String>) {
    STIMMEN("$QUELLE/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2", 128_774_318, 146_000_000, "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427", 3_000_000_000,
        listOf("duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx", "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin", "LICENSE")),
    DIKTAT("$QUELLE/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2", 488_140_825, 672_000_000, "0c4fb936b934732112af7ad6f4721f618235af155a590e9beba34eabd5cdd568", 5_000_000_000,
        listOf("encoder.int8.onnx", "encoder.int8.weights", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt", "ort.config"));

    fun ordner(ctx: Context) = File(ctx.noBackupFilesDir, "paket-${pruefsumme.take(12)}")
    fun da(ctx: Context) = ordner(ctx).isDirectory
    fun genugSpeicher(ctx: Context) = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem > arbeitsspeicher
}

object Pakete {
    /** Was gerade geladen wird, 0 bis 1. Über 1: wird ausgepackt. */
    val stand = mutableStateMapOf<Paket, Float>()
    val fehler = mutableStateMapOf<Paket, String>()

    fun starte(c: Context, p: Paket) {
        if (stand.containsKey(p)) return
        val ctx = c.applicationContext; stand[p] = 0f; fehler.remove(p)
        thread(name = "paket") {
            try { lade(ctx, p) } catch (f: Exception) { android.util.Log.e("SimpleAgent", "Paket", f); fehler[p] = f.message ?: "Download fehlgeschlagen" } finally { stand.remove(p) }
        }
    }
    fun loesche(ctx: Context, p: Paket) { p.ordner(ctx).deleteRecursively(); File(ctx.noBackupFilesDir, p.ordner(ctx).name + ".teil").delete() }

    private fun lade(ctx: Context, p: Paket) {
        val ziel = p.ordner(ctx); val teil = File(ziel.path + ".teil"); val neu = File(ziel.path + ".neu"); neu.deleteRecursively()
        if (teil.length() > p.groesse) teil.delete()
        val braucht = p.groesse - teil.length() + p.ausgepackt + 100_000_000
        if (ctx.noBackupFilesDir.usableSpace < braucht) throw IOException("Zu wenig Speicherplatz, gebraucht werden ${braucht / 1_000_000} MB.")
        var leer = 0
        while (teil.length() < p.groesse) {
            val ab = teil.length()
            try {
                val c = (URL(p.adresse).openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000; if (ab > 0) setRequestProperty("Range", "bytes=$ab-") }
                try {
                    if (c.responseCode !in 200..206) throw IOException("Der Server antwortet mit ${c.responseCode}")
                    c.inputStream.use { e -> java.io.FileOutputStream(teil, c.responseCode == 206).use { a ->
                        val b = ByteArray(1 shl 17); var s = if (c.responseCode == 206) ab else 0L; var alt = -1L
                        while (true) { val k = e.read(b); if (k < 0) break; a.write(b, 0, k); s += k; val pz = s * 100 / p.groesse; if (pz != alt) { alt = pz; stand[p] = (s.toFloat() / p.groesse).coerceAtMost(.99f) }; if (s > p.groesse) break }
                    } }
                } finally { c.disconnect() }
            } catch (x: IOException) { if (teil.length() <= ab && leer >= 4) throw IOException("Der Download bricht ab (${x.message}). Beim nächsten Versuch geht es weiter, wo er aufgehört hat.") }
            if (teil.length() > ab) leer = 0 else { if (++leer > 4) throw IOException("Der Download kommt nicht voran."); Thread.sleep(1000L * leer) }
        }
        stand[p] = 2f
        val h = MessageDigest.getInstance("SHA-256"); teil.inputStream().use { e -> val b = ByteArray(1 shl 18); while (true) { val k = e.read(b); if (k < 0) break; h.update(b, 0, k) } }
        if (h.digest().joinToString("") { "%02x".format(it) } != p.pruefsumme) { teil.delete(); throw IOException("Die Datei passt nicht zur erwarteten. Versuch es noch einmal. Klappt es wieder nicht, hat der Anbieter sie geändert, dann hilft erst ein App-Update.") }
        try { packeAus(teil, neu, p.dateien) } catch (f: Exception) { neu.deleteRecursively(); throw f }
        ziel.deleteRecursively(); if (!neu.renameTo(ziel)) throw IOException("Speichern fehlgeschlagen")
        teil.delete()
    }

    /** Nur die erwarteten Dateien, immer direkt in [ziel]. */
    fun packeAus(archiv: File, ziel: File, dateien: List<String>) {
        ziel.mkdirs(); val offen = dateien.toMutableSet()
        TarArchiveInputStream(BZip2CompressorInputStream(archiv.inputStream().buffered(1 shl 18), true)).use { t ->
            while (offen.isNotEmpty()) {
                val e = t.nextEntry ?: break; val n = e.name.substringAfterLast('/')
                if (e.isFile && n in offen) { File(ziel, n).outputStream().use { t.copyTo(it, 1 shl 18) }; offen -= n }
            }
        }
        if (offen.isNotEmpty()) throw IOException("Im Paket fehlt ${offen.first()}")
    }
}
