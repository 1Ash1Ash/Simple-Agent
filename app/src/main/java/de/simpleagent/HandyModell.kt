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
    @JvmStatic external fun vorwaermen(p: Long, vorspann: ByteArray, lager: ByteArray)
    /** Liest die Frage. Danach liefert [weiter] die Antwort Stück für Stück, null am Ende. */
    @JvmStatic external fun beginne(p: Long, vorspann: ByteArray, lager: ByteArray, frage: ByteArray, grammatik: ByteArray, hoechstens: Int)
    @JvmStatic external fun weiter(p: Long): ByteArray?
    @JvmStatic external fun frei(p: Long)
}

/** [arbeitsspeicher]: So viel sollte das Handy insgesamt haben. Die Dateien liegen im öffentlichen Lager von Docker. */
enum class Modellwahl(val titel: String, val erklaerung: String, val lager: String, val groesse: Long, val pruefsumme: String, val arbeitsspeicher: Long) {
    SCHNELL("Schnell", "Kurze Antworten in etwa der halben Zeit, macht aber mehr Fehler.", "ai/qwen3.5", 532_517_120, "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517", 3_000_000_000),
    GENAU("Genau", "Versteht am meisten, braucht dafür länger.", "ai/qwen3.5", 1_280_835_840, "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223", 5_000_000_000);

    val kennung get() = pruefsumme.take(12)
}

/** Das stärkere Modell auf dem Handy. Jedes wird einmal geladen und per Prüfsumme geprüft. */
object HandyModell {
    private fun datei(ctx: Context, w: Modellwahl) = File(ctx.noBackupFilesDir, "modell-${w.kennung}.gguf")
    fun da(ctx: Context, w: Modellwahl) = datei(ctx, w).length() == w.groesse
    /** Der Teil-Download gehört immer zu einem bestimmten Modell. */
    private fun teil(ctx: Context, w: Modellwahl) = File(ctx.noBackupFilesDir, "modell-${w.kennung}.teil")
    private fun staende(ctx: Context, w: Modellwahl) = ctx.noBackupFilesDir.listFiles { f -> f.name.startsWith("stand-${w.kennung}") }.orEmpty()
    fun loesche(ctx: Context, w: Modellwahl) { if (geladen == w) entlade(); datei(ctx, w).delete(); teil(ctx, w).delete(); staende(ctx, w).forEach { it.delete() } }
    fun genugSpeicher(ctx: Context, w: Modellwahl) = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem > w.arbeitsspeicher

    /** Setzt abgebrochene Downloads fort. */
    fun ladeHerunter(ctx: Context, w: Modellwahl, stand: (Float) -> Unit) {
        val groesse = w.groesse; val summe = w.pruefsumme; val lager = w.lager
        File(ctx.noBackupFilesDir, "modell.teil").delete() // Rest aus alten Versionen
        val t = teil(ctx, w)
        if (t.length() > groesse) t.delete()
        if (t.length() < groesse) {
            if (ctx.noBackupFilesDir.usableSpace < groesse - t.length() + 200_000_000) throw IOException("Zu wenig Speicherplatz, gebraucht werden etwa ${groesse / 1_000_000 + 200} MB.")
            val marke = JSONObject(URL("https://auth.docker.io/token?service=registry.docker.io&scope=repository:$lager:pull").readText()).getString("token")
            val c = URL("https://registry-1.docker.io/v2/$lager/blobs/sha256:$summe").openConnection() as HttpURLConnection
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
                    val pz = (n * 100 / groesse).toInt(); if (pz != alt) { alt = pz; stand(n.toFloat() / groesse) }
                }
            } }
        }
        val h = MessageDigest.getInstance("SHA-256")
        t.inputStream().use { e -> val b = ByteArray(1 shl 18); while (true) { val k = e.read(b); if (k < 0) break; h.update(b, 0, k) } }
        if (h.digest().joinToString("") { "%02x".format(it) } != summe) { t.delete(); throw IOException("Die Datei kam beschädigt an. Bitte noch einmal laden.") }
        if (!t.renameTo(datei(ctx, w))) throw IOException("Speichern fehlgeschlagen")
    }

    private var p = 0L
    private var geladen: Modellwahl? = null

    private fun lade(ctx: Context, w: Modellwahl) {
        if (geladen != w) entlade()
        if (p != 0L) return
        System.loadLibrary("nativ")
        p = Llama.lade(ctx.applicationInfo.nativeLibraryDir.toByteArray(), datei(ctx, w).path.toByteArray()); geladen = w
    }

    /** Hier liegt der gelesene Vorspann. Neue App-Version oder neuer Text: neue Datei, die alte verschwindet. */
    private fun lager(ctx: Context, w: Modellwahl, vorspann: String): ByteArray {
        val h = MessageDigest.getInstance("SHA-256").digest(vorspann.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        val v = "stand-${w.kennung}-${BuildConfig.VERSION_CODE}-"
        staende(ctx, w).filter { !it.name.startsWith(v) }.forEach { it.delete() }
        return File(ctx.noBackupFilesDir, "$v$h").path.toByteArray()
    }

    @Synchronized fun antworte(ctx: Context, w: Modellwahl, vorspann: String, frage: String, grammatik: String, hoechstens: Int, satz: (String) -> Unit = {}): String {
        lade(ctx, w)
        Llama.beginne(p, vorspann.toByteArray(), lager(ctx, w, vorspann), frage.toByteArray(), grammatik.toByteArray(), hoechstens)
        // Bytes sammeln, nicht Text: Ein Umlaut kann auf zwei Stücke verteilt sein.
        val aus = java.io.ByteArrayOutputStream(); var gesagt = 0
        while (true) {
            aus.write(Llama.weiter(p) ?: break)
            val t = aus.toString("UTF-8"); val ende = fertigerSatz(t, gesagt)
            if (ende > gesagt) { satz(t.substring(gesagt, ende).trim()); gesagt = ende }
        }
        return aus.toString("UTF-8").trim()
    }

    @Synchronized fun waermeVor(ctx: Context, w: Modellwahl, vorspanne: List<String>) {
        lade(ctx, w); vorspanne.forEach { Llama.vorwaermen(p, it.toByteArray(), lager(ctx, w, it)) }
    }

    /** Bis wohin [t] ab [ab] aus ganzen Sätzen besteht. Der Anfang des nächsten muss schon da sein. */
    fun fertigerSatz(t: String, ab: Int) = Vorleser.SATZENDE.findAll(t, ab).lastOrNull()?.range?.last?.plus(1) ?: ab

    /** Gibt den Arbeitsspeicher wieder frei. */
    @Synchronized fun entlade() { if (p != 0L) Llama.frei(p); p = 0; geladen = null }
}

class HandyHelfer(private val ctx: Context) : Helfer {
    override val weg = Weg.HANDY
    override val zugriff = null // Verlässt das Handy nicht.
    private fun lies(n: String) = ctx.assets.open(n).bufferedReader().readText().trim()

    private val wahl = Assistent.e.handyModell
    private val befehle get() = zug("system", lies("prompt.txt")) + lies("beispiele.txt").lines().chunked(2).joinToString("") { (f, a) -> zug("user", f) + zug("assistant", STILL + a) }
    private val reden = zug("system", "Du bist ein Sprachassistent auf einem Handy. Antworte auf Deutsch in höchstens zwei kurzen Sätzen, ohne Formatierung. " +
        "Du kannst nichts nachschlagen und hier nichts ausführen. Wenn du etwas nicht weißt oder nicht kannst, sag das offen.")

    /** Lädt das Modell schon, während der Nutzer noch spricht. */
    fun bereite() { if (HandyModell.da(ctx, wahl)) HandyModell.waermeVor(ctx, wahl, listOf(befehle, reden)) }

    override fun hilf(satz: String, apps: List<EigeneApp>, stueck: (String) -> Unit): Hilfe {
        if (!HandyModell.da(ctx, wahl)) throw Hinweis("Das Handy-Modell „${wahl.titel}“ ist noch nicht geladen. Das geht in der App unter Einstellungen, KI.")
        val sauber = satz.replace("<|", "< |")
        try {
            val befehl = Befehl.ausJson(HandyModell.antworte(ctx, wahl, befehle, zug("user", sauber.lowercase()) + "<|im_start|>assistant\n$STILL", lies("befehl.gbnf"), 120))
            // Kleine Modelle plappern manchmal ein Beispiel nach. Ausgeführt wird nur, was im Satz auch vorkommt.
            if (befehl != null && befehl.aktion in Befehl.AKTIONEN && befehl.belegt(satz)) return Hilfe("", listOf(befehl))
            return Hilfe(HandyModell.antworte(ctx, wahl, reden, zug("user", sauber) + "<|im_start|>assistant\n$STILL", "", 160, stueck), emptyList())
        } catch (f: IllegalStateException) { throw Hinweis(f.message ?: "Das Handy-Modell ist gescheitert.") }
    }

    private fun zug(wer: String, t: String) = "<|im_start|>$wer\n$t<|im_end|>\n"
    private companion object { const val STILL = "<think>\n\n</think>\n\n" }
}
