package de.simpleagent

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Holt neue Versionen aus den GitHub-Releases. Android selbst lehnt jede APK ab, die nicht mit demselben Schlüssel signiert ist. */
object Updater {
    private const val QUELLE = "https://api.github.com/repos/1Ash1Ash/Simple-Agent/releases"
    class Neu(val nummer: Int, val name: String, val apk: String, val groesse: Long, val summe: String?)

    /** Höchstens einmal am Tag und nur, wenn es eingeschaltet ist. Lädt nichts herunter. */
    fun taeglich() {
        val e = Assistent.e; val jetzt = System.currentTimeMillis()
        if (!e.updatesSuchen || Laden.neu != null || jetzt - e.letzteSuche in 0..20 * 3_600_000L) return
        kotlin.concurrent.thread { try { Laden.neu = suche(); e.letzteSuche = jetzt } catch (_: Exception) {} }
    }

    /** Null: schon aktuell. */
    fun suche(beta: Boolean = Assistent.e.beta): Neu? {
        val c = (URL(if (beta) "$QUELLE?per_page=20" else "$QUELLE/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 15_000; setRequestProperty("Accept", "application/vnd.github+json"); setRequestProperty("User-Agent", "SimpleAgent")
        }
        // GitHub zählt Anfragen je Internetadresse, und im Mobilfunk teilen sich viele eine.
        if (c.responseCode == 403 || c.responseCode == 429) return ohneZaehler(beta)
        if (c.responseCode == 404) return null // Noch kein Release
        if (c.responseCode != 200) throw IOException("GitHub antwortet mit ${c.responseCode}")
        return lies(c.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_CODE)
    }

    /** Derselbe Stand von den normalen GitHub-Seiten, die nicht gezählt werden. */
    private fun ohneZaehler(beta: Boolean): Neu? {
        val seite = "https://github.com/1Ash1Ash/Simple-Agent/releases"
        val c = (URL(if (beta) "$seite.atom" else "$seite/latest").openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 15_000 }
        if (c.responseCode != 200) throw IOException("GitHub antwortet mit ${c.responseCode}")
        val t = c.inputStream.bufferedReader().use { it.readText() }
        val nr = hoechste(if (beta) t else c.url.toString()) ?: throw IOException("Unbekannte Versionsnummer")
        if (nr <= BuildConfig.VERSION_CODE) return null
        val apk = "$seite/download/v$nr/Simple-Agent.apk"
        val k = (URL(apk).openConnection() as HttpURLConnection).apply { requestMethod = "HEAD"; connectTimeout = 15_000; readTimeout = 15_000 }
        if (k.responseCode != 200 || k.contentLengthLong <= 0) throw IOException("Im Release fehlt die APK")
        return Neu(nr, "Simple-Agent 1.$nr", apk, k.contentLengthLong, null)
    }
    fun hoechste(t: String) = Regex("/releases/tag/v(\\d+)").findAll(t).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()

    private fun nummer(o: JSONObject) = o.optString("tag_name").removePrefix("v").toIntOrNull()

    /** [t]: ein Release oder die Liste aller, dann zählt das mit der höchsten Nummer. */
    fun lies(t: String, jetzt: Int): Neu? {
        val o = if (t.trimStart().startsWith("[")) JSONArray(t).let { a -> (0 until a.length()).map(a::getJSONObject) }
            .filter { !it.optBoolean("draft") && nummer(it) != null }.maxByOrNull { nummer(it)!! } ?: return null else JSONObject(t)
        val nr = nummer(o) ?: throw IOException("Unbekannte Versionsnummer")
        if (nr <= jetzt) return null
        val a = o.getJSONArray("assets")
        val apk = (0 until a.length()).map(a::getJSONObject).find { it.getString("name").endsWith(".apk") } ?: throw IOException("Im Release fehlt die APK")
        return Neu(nr, o.optString("name", "v$nr"), apk.getString("browser_download_url"), apk.getLong("size"), apk.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 })
    }

    /** Lädt weiter, wo es aufgehört hat. Bricht erst ab, wenn fünfmal nacheinander gar nichts mehr kam. */
    fun lade(ctx: Context, n: Neu, stand: (Float) -> Unit): File {
        val f = File(ctx.cacheDir, "update-${n.nummer}.apk")
        ctx.cacheDir.listFiles { x -> x.name.startsWith("update") && x != f }?.forEach { it.delete() }
        if (f.length() > n.groesse) f.delete()
        // Die Datei, ihre Kopie beim Installieren und die ausgepackten Teile liegen kurz nebeneinander.
        val frei = ctx.cacheDir.usableSpace + f.length()
        if (frei < n.groesse * 7 / 2) throw IOException("Zu wenig Speicherplatz. Mach bitte etwa ${(n.groesse * 7 / 2 - frei) / 1_000_000 + 50} MB frei.")
        var leer = 0; var alt = -1
        while (f.length() < n.groesse) {
            val ab = f.length()
            try {
                val c = (URL(n.apk).openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000; if (ab > 0) setRequestProperty("Range", "bytes=$ab-") }
                try {
                    if (c.responseCode !in 200..206) throw IOException("GitHub antwortet mit ${c.responseCode}")
                    c.inputStream.use { e -> java.io.FileOutputStream(f, c.responseCode == 206).use { a ->
                        val b = ByteArray(1 shl 17); var s = if (c.responseCode == 206) ab else 0L
                        while (true) { val k = e.read(b); if (k < 0) break; a.write(b, 0, k); s += k; val pz = (s * 100 / n.groesse).toInt(); if (pz != alt) { alt = pz; stand(s.toFloat() / n.groesse) } }
                    } }
                } finally { c.disconnect() }
            } catch (x: IOException) { if (f.length() <= ab && leer >= 4) throw IOException("Der Download bricht immer wieder ab (${x.message}). Beim nächsten Versuch geht es bei ${ab * 100 / n.groesse} % weiter.") }
            if (f.length() > ab) leer = 0 else { if (++leer > 4) throw IOException("Der Download kommt nicht voran."); Thread.sleep(1000L * leer) }
        }
        val h = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { e -> val b = ByteArray(1 shl 17); while (true) { val k = e.read(b); if (k < 0) break; h.update(b, 0, k) } }
        if (f.length() != n.groesse || n.summe != null && h.digest().joinToString("") { "%02x".format(it) } != n.summe) { f.delete(); throw IOException("Die Datei kam beschädigt an. Versuch es noch einmal.") }
        return f
    }

    /** Übergibt die fertige Datei an Android. Wie es weitergeht, erfährt [InstallEmpfaenger]. */
    fun installiere(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        // Reste abgebrochener Versuche belegen sonst Speicher.
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName); setSize(f.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        })
        pi.openSession(id).use { s ->
            s.openWrite("apk", 0, f.length()).use { a -> f.inputStream().use { it.copyTo(a) }; s.fsync(a) }
            // Veränderbar, weil Android das Ergebnis hineinschreibt. Das Ziel ist fest auf unseren Empfänger gesetzt.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallEmpfaenger::class.java), flags).intentSender)
        }
    }

    fun melde(c: Context, titel: String, text: String, i: Intent) = c.getSystemService(NotificationManager::class.java).notify(8, Notification.Builder(c, Assistent.KANAL_FRAGE).setSmallIcon(R.drawable.ic_mic)
        .setContentTitle(titel).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(c, 8, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
}

/** Lädt das Update zu Ende, auch wenn die App nicht mehr vorn ist. Ohne ihn hält Android den Download an. */
class UpdateDienst : Service() {
    private var laeuft = false
    override fun onBind(i: Intent?) = null
    private fun hinweis(p: Float) = Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle("Update wird geladen").setProgress(100, (p * 100).toInt(), false).setOngoing(true).build()

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (Build.VERSION.SDK_INT >= 29) startForeground(6, hinweis(0f), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(6, hinweis(0f))
        val n = Laden.neu; if (n == null) { stopSelf(); return START_NOT_STICKY }
        if (laeuft) return START_NOT_STICKY
        laeuft = true; Laden.update = 0f; Laden.meldung = null
        val wach = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SimpleAgent:update").apply { acquire(60 * 60_000L) }
        thread {
            try {
                val d = Updater.lade(this, n) { Laden.update = it; getSystemService(NotificationManager::class.java).notify(6, hinweis(it)) }
                Laden.update = null; Laden.meldung = "Geladen. Android bereitet die Installation vor …"
                Updater.installiere(this, d)
            } catch (x: Exception) { android.util.Log.e("SimpleAgent", "Update", x); Laden.meldung = "Update fehlgeschlagen: ${x.message}" }
            finally { Laden.update = null; laeuft = false; if (wach.isHeld) wach.release(); stopSelf() }
        }
        return START_NOT_STICKY
    }
}

class InstallEmpfaenger : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        val genau = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        Laden.bestaetigen = null
        Laden.meldung = when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val frage = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
                Laden.bestaetigen = frage
                // Aus dem Hintergrund darf kein Fenster aufgehen. Dann wartet eine Benachrichtigung.
                if (MainActivity.sichtbar) runCatching { c.startActivity(frage) } else Updater.melde(c, "Update ist geladen", "Antippen zum Installieren", frage)
                "Bestätige das Update im Fenster von Android."
            }
            PackageInstaller.STATUS_SUCCESS -> return
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Die Installation wurde abgebrochen. Die Datei ist noch da, du kannst es gleich noch einmal versuchen."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Zu wenig Speicherplatz für das Update."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android oder Play Protect hat das Update blockiert. $genau"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "Das Update passt nicht zur installierten App (anderer Signaturschlüssel). $genau"
            else -> "Update fehlgeschlagen ($st): $genau"
        }
    }
}
