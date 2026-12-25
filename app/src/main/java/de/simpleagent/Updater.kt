package de.simpleagent

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
        if (c.responseCode == 404) return null // Noch kein Release
        if (c.responseCode != 200) throw IOException("GitHub antwortet mit ${c.responseCode}")
        return lies(c.inputStream.bufferedReader().use { it.readText() }, BuildConfig.VERSION_CODE)
    }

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

    fun installiere(ctx: Context, n: Neu, stand: (Float) -> Unit) {
        val f = File(ctx.cacheDir, "update.apk")
        val h = MessageDigest.getInstance("SHA-256")
        val c = (URL(n.apk).openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000 }
        if (c.responseCode != 200) throw IOException("Download nicht möglich (${c.responseCode})")
        c.inputStream.use { e -> f.outputStream().use { a ->
            val b = ByteArray(1 shl 17); var s = 0L; var alt = -1
            while (true) { val k = e.read(b); if (k < 0) break; a.write(b, 0, k); h.update(b, 0, k); s += k; val pz = (s * 100 / n.groesse).toInt(); if (pz != alt) { alt = pz; stand(s.toFloat() / n.groesse) } }
        } }
        if (n.summe != null && h.digest().joinToString("") { "%02x".format(it) } != n.summe) { f.delete(); throw IOException("Die Datei kam beschädigt an.") }
        val pi = ctx.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(f.length()) })
        pi.openSession(id).use { s ->
            s.openWrite("apk", 0, f.length()).use { a -> f.inputStream().use { it.copyTo(a) }; s.fsync(a) }
            f.delete()
            // Veränderbar, weil Android das Ergebnis hineinschreibt. Das Ziel ist fest auf unseren Empfänger gesetzt.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallEmpfaenger::class.java), flags).intentSender)
        }
    }
}

class InstallEmpfaenger : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Assistent.fehler("Das Update passt nicht zur installierten App (anderer Signaturschlüssel). Einmal deinstallieren und neu installieren.")
            else -> Assistent.fehler("Update fehlgeschlagen: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
