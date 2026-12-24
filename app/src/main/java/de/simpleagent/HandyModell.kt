package de.simpleagent

import android.app.ActivityManager
import android.content.Context
import de.simpleagent.kern.*
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Brücke zu llama.cpp (nativ.cpp). Texte gehen als UTF-8-Bytes, JNI-Strings würden Emojis zerstören. */
object Llama {
    @JvmStatic external fun lade(ordner: ByteArray, datei: ByteArray): Long
    @JvmStatic external fun antworte(p: Long, vorspann: ByteArray, frage: ByteArray, grammatik: ByteArray, hoechstens: Int): ByteArray
    @JvmStatic external fun frei(p: Long)
}

/** Das stärkere Modell auf dem Handy. Wird einmal geladen und per Prüfsumme geprüft. */
object HandyModell {
    const val NAME = "Qwen3.5 2B"
    const val GROESSE = 1_280_835_840L
    private const val PRUEFSUMME = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"
    private const val LAGER = "ai/qwen3.5"

    private fun datei(ctx: Context) = File(ctx.noBackupFilesDir, "modell-${PRUEFSUMME.take(12)}.gguf")
    fun da(ctx: Context) = datei(ctx).length() == GROESSE
    fun loesche(ctx: Context) { entlade(); datei(ctx).delete(); teil(ctx).delete() }
    private fun teil(ctx: Context) = File(ctx.noBackupFilesDir, "modell.teil")
    fun genugSpeicher(ctx: Context) = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem > 5_000_000_000L

    /** Setzt abgebrochene Downloads fort. */
    fun ladeHerunter(ctx: Context, stand: (Float) -> Unit) {
        val t = teil(ctx)
        if (t.length() > GROESSE) t.delete()
        if (t.length() < GROESSE) {
            if (ctx.noBackupFilesDir.usableSpace < GROESSE - t.length() + 200_000_000) throw IOException("Zu wenig Speicherplatz, es fehlen etwa 1,5 GB.")
            val marke = JSONObject(URL("https://auth.docker.io/token?service=registry.docker.io&scope=repository:$LAGER:pull").readText()).getString("token")
            val c = URL("https://registry-1.docker.io/v2/$LAGER/blobs/sha256:$PRUEFSUMME").openConnection() as HttpURLConnection
            // Erst selbst weiterleiten: der Speicher-Server darf das Token nicht bekommen.
            c.instanceFollowRedirects = false; c.setRequestProperty("Authorization", "Bearer $marke"); c.connectTimeout = 20_000; c.readTimeout = 30_000
            val ziel = if (c.responseCode in 300..399) c.getHeaderField("Location") else throw IOException("Download nicht möglich (${c.responseCode})")
            c.disconnect()
            val d = URL(ziel).openConnection() as HttpURLConnection
            d.connectTimeout = 20_000; d.readTimeout = 30_000
            if (t.length() > 0) d.setRequestProperty("Range", "bytes=${t.length()}-")
            val weiter = d.responseCode == 206
            if (!weiter && d.responseCode != 200) throw IOException("Download nicht möglich (${d.responseCode})")
            d.inputStream.use { e -> java.io.FileOutputStream(t, weiter).use { a ->
                val b = ByteArray(1 shl 18); var n = t.length(); var alt = -1
                while (true) {
                    val k = e.read(b); if (k < 0) break
                    a.write(b, 0, k); n += k
                    val pz = (n * 100 / GROESSE).toInt(); if (pz != alt) { alt = pz; stand(n.toFloat() / GROESSE) }
                }
            } }
        }
        val h = MessageDigest.getInstance("SHA-256")
        t.inputStream().use { e -> val b = ByteArray(1 shl 18); while (true) { val k = e.read(b); if (k < 0) break; h.update(b, 0, k) } }
        if (h.digest().joinToString("") { "%02x".format(it) } != PRUEFSUMME) { t.delete(); throw IOException("Die Datei kam beschädigt an. Bitte noch einmal laden.") }
        if (!t.renameTo(datei(ctx))) throw IOException("Speichern fehlgeschlagen")
    }

    private var p = 0L

    @Synchronized fun antworte(ctx: Context, vorspann: String, frage: String, grammatik: String, hoechstens: Int): String {
        if (p == 0L) {
            System.loadLibrary("nativ")
            p = Llama.lade(ctx.applicationInfo.nativeLibraryDir.toByteArray(), datei(ctx).path.toByteArray())
        }
        return String(Llama.antworte(p, vorspann.toByteArray(), frage.toByteArray(), grammatik.toByteArray(), hoechstens)).trim()
    }

    /** Gibt den Arbeitsspeicher wieder frei. */
    @Synchronized fun entlade() { if (p != 0L) Llama.frei(p); p = 0 }
}

class HandyHelfer(private val ctx: Context) : Helfer {
    override val zugriff = null // Verlässt das Handy nicht.
    private fun lies(n: String) = ctx.assets.open(n).bufferedReader().readText().trim()

    override fun hilf(satz: String, apps: List<EigeneApp>): Hilfe {
        if (!HandyModell.da(ctx)) throw Hinweis("Das Handy-Modell ist noch nicht geladen. Das geht in der App unter KI.")
        val sauber = satz.replace("<|", "< |")
        try {
            val b = lies("beispiele.txt").lines()
            val verlauf = b.chunked(2).joinToString("") { (f, a) -> zug("user", f) + zug("assistant", STILL + a) }
            val befehl = Befehl.ausJson(HandyModell.antworte(ctx,
                zug("system", lies("prompt.txt")) + verlauf, zug("user", sauber.lowercase()) + "<|im_start|>assistant\n$STILL", lies("befehl.gbnf"), 120))
            if (befehl != null && befehl.aktion in Befehl.AKTIONEN) return Hilfe("", listOf(befehl))
            val text = HandyModell.antworte(ctx, zug("system",
                "Du bist ein Sprachassistent auf einem Handy. Antworte auf Deutsch in höchstens drei kurzen Sätzen, ohne Formatierung. " +
                    "Du kannst nichts nachschlagen und hier nichts ausführen. Wenn du etwas nicht weißt oder nicht kannst, sag das offen."),
                zug("user", sauber) + "<|im_start|>assistant\n$STILL", "", 220)
            return Hilfe(text, emptyList())
        } catch (f: IllegalStateException) { throw Hinweis(f.message ?: "Das Handy-Modell ist gescheitert.") }
    }

    private fun zug(wer: String, t: String) = "<|im_start|>$wer\n$t<|im_end|>\n"
    private companion object { const val STILL = "<think>\n\n</think>\n\n" }
}
