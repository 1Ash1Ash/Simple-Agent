package de.simpleagent

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriffe

/** Liest Benachrichtigungen, aber nur von Apps, die der Nutzer einzeln freigibt. Gespeichert wird nichts. */
class Lauscher : NotificationListenerService() {
    override fun onListenerConnected() { da = this }
    override fun onListenerDisconnected() { da = null }
    override fun onDestroy() { da = null; super.onDestroy() }

    override fun onNotificationPosted(n: StatusBarNotification) {
        val e = Assistent.e
        if (!e.sofortVorlesen || e.stufe(Zugriffe.NACHRICHTEN_LESEN) != Stufe.ERLAUBT || n.packageName !in e.vorleseApps) return
        // Auf lautlos oder beim Telefonieren bleibt es still.
        val am = getSystemService(AudioManager::class.java)
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL || am.mode != AudioManager.MODE_NORMAL) return
        val t = text(n) ?: return
        // Viele Apps schicken dieselbe Nachricht mehrmals.
        synchronized(gesagt) { if (!gesagt.add("${n.packageName}|$t")) return; if (gesagt.size > 50) gesagt.remove(gesagt.first()) }
        Assistent.sprichAus(t)
    }
    private val gesagt = LinkedHashSet<String>()

    private fun name(p: String) = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
    private fun text(n: StatusBarNotification): String? {
        val x = n.notification.extras
        if (n.isOngoing || n.packageName == packageName || n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val titel = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val t = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()
        if (titel.isEmpty() && t.isEmpty()) return null
        // Internet-Adressen vorzulesen dauert ewig und hilft keinem.
        val kurz = t.replace(Regex("https?://\\S+"), "Link").let { if (it.length > 250) it.take(250).substringBeforeLast(' ') + " und so weiter" else it }
        return "${name(n.packageName)}, $titel: $kurz".replace(Regex("\\s+"), " ")
    }
    private fun alle() = runCatching { activeNotifications.toList() }.getOrDefault(emptyList()).sortedByDescending { it.postTime }

    companion object {
        @Volatile private var da: Lauscher? = null
        fun erlaubt(c: Context) = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().split(":").any { ComponentName.unflattenFromString(it)?.packageName == c.packageName }
        /** Null: Android hat den Dienst (noch) nicht gestartet. */
        fun texte(apps: Set<String>): List<String>? = da?.let { l -> l.alle().filter { it.packageName in apps }.mapNotNull(l::text).distinct() }
        /** Apps mit einer Benachrichtigung: Paketname und Name. */
        fun apps(): List<Pair<String, String>> = da?.let { l -> l.alle().filter { l.text(it) != null }.map { it.packageName }.distinct().map { it to l.name(it) } }.orEmpty()
    }
}
