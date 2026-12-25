package de.simpleagent

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Warum die App zuletzt unfreiwillig endete. Hilft, wenn das Zuhören im Hintergrund aufhört. */
object Ende {
    fun zuletzt(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val x = runCatching { ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10) }.getOrNull().orEmpty()
            .firstOrNull { grund(it) != null } ?: return null
        return "${DateTimeFormatter.ofPattern("d.M. HH:mm").format(Instant.ofEpochMilli(x.timestamp).atZone(ZoneId.systemDefault()))}, ${grund(x)}"
    }

    @androidx.annotation.RequiresApi(30)
    private fun grund(x: ApplicationExitInfo): String? = when (x.reason) {
        ApplicationExitInfo.REASON_LOW_MEMORY -> "zu wenig Arbeitsspeicher"
        ApplicationExitInfo.REASON_CRASH -> "Absturz"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Absturz im Modell"
        ApplicationExitInfo.REASON_ANR -> "keine Rückmeldung"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "zu viel Akku verbraucht"
        ApplicationExitInfo.REASON_SIGNALED -> "vom System gestoppt"
        ApplicationExitInfo.REASON_OTHER -> "vom System gestoppt" + (x.description?.let { " ($it)" } ?: "")
        else -> null // Vom Nutzer beendet, Update, Rechte geändert
    }
}
