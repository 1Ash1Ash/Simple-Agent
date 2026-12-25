package de.simpleagent

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import de.simpleagent.kern.Routine
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/** Stellt den Wecker für die nächste Routine. Immer nur einen, danach den nächsten. */
object Routinen {
    fun stelle(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, RoutinenEmpfaenger::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        val wann = Assistent.e.routinen.mapNotNull { it.naechste(LocalDateTime.now()) }.minOrNull() ?: return
        Assistent.e.routineUm = "$wann"
        val ms = wann.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    /** Was zu dem gestellten Zeitpunkt dran ist. Kommt der Wecker stark verspätet (Handy war aus), fällt der Lauf aus. */
    fun faellig(l: List<Routine>, um: LocalDateTime, jetzt: LocalDateTime) = if (jetzt < um.minusMinutes(1) || jetzt > um.plusMinutes(30)) emptyList() else l.filter { it.naechste(um.minusSeconds(1)) == um }
}

class RoutinenEmpfaenger : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val um = runCatching { LocalDateTime.parse(Assistent.e.routineUm) }.getOrNull()
        val dran = um?.let { Routinen.faellig(Assistent.e.routinen, it, LocalDateTime.now()) }.orEmpty()
        Routinen.stelle(c)
        if (dran.isEmpty()) return
        // Der Dienst hält die App wach, bis alles gesprochen ist. Ohne ihn dürfte Android sie mittendrin anhalten.
        try { c.startForegroundService(Intent(c, RoutinenDienst::class.java)) } catch (f: IllegalStateException) { android.util.Log.e("SimpleAgent", "Routine", f) }
        dran.forEach { Assistent.frage(it.satz, true) }
    }
}

class RoutinenDienst : Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val n = Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle("Routine läuft").build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(5, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) else startForeground(5, n)
        thread { val bis = System.currentTimeMillis() + 160_000; Thread.sleep(500); while (Assistent.beschaeftigt && System.currentTimeMillis() < bis) Thread.sleep(200); stopSelf(id) }
        return START_NOT_STICKY
    }
    override fun onTimeout(id: Int) = stopSelf()
}
