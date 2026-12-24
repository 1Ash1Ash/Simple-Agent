package de.simpleagent

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.simpleagent.kern.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class SimpleAgentApp : Application() {
    override fun onCreate() { super.onCreate(); Assistent.start(this) }
}

data class Eintrag(val zeit: java.time.LocalTime, val ich: String, val er: String)

/** Verbindet Hören, Gehirn, Rückfragen und Sprechen. Es gibt genau einen. */
@SuppressLint("StaticFieldLeak") // Hält nur den Application-Context.
object Assistent : Umgebung {
    enum class Zustand(val text: String) { AUS("OFFLINE"), WARTET("BEREIT"), HOERT("ICH HÖRE"), DENKT("ARBEITE"), SPRICHT("SPRECHE") }

    lateinit var ctx: Context; private set
    lateinit var e: Einstellungen; private set
    private lateinit var aktionen: Aktionen
    private val erkenner by lazy { Erkenner(ctx.assets.open("erkenner.bin")) }
    private val arbeit = Executors.newSingleThreadExecutor()
    private val aufraeumen = Executors.newSingleThreadScheduledExecutor()
    private var entladen: java.util.concurrent.ScheduledFuture<*>? = null

    var zustand by mutableStateOf(Zustand.AUS)
    var offeneFrage by mutableStateOf<String?>(null); private set
    var mitschrift by mutableStateOf("")
    val verlauf = mutableStateListOf<Eintrag>()
    @Volatile private var antwort: CompletableFuture<Boolean?>? = null
    @Volatile var spricht = false; private set
    private var offen: Nachfrage? = null
    private var offenBis = 0L
    /** Der Dienst soll ohne neues Weckwort auf die Antwort warten. */
    @Volatile var nachhaken = false
    val wartetAufJa get() = antwort != null

    private const val NOCHMAL = "Das war undeutlich. Sag bitte „Einverstanden“ oder „Nein, bitte nicht“."
    const val KANAL_DIENST = "dienst"
    const val KANAL_FRAGE = "frage"

    fun start(c: Context) {
        ctx = c.applicationContext; e = Einstellungen(ctx); aktionen = Aktionen(ctx)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(KANAL_DIENST, "Zuhören", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(KANAL_FRAGE, "Rückfragen", NotificationManager.IMPORTANCE_HIGH),
        ))
    }

    private fun haupt(tu: () -> Unit) { ctx.mainExecutor_().execute(tu) }
    private fun Context.mainExecutor_() = androidx.core.content.ContextCompat.getMainExecutor(this)

    private val laufend = java.util.concurrent.atomic.AtomicInteger()
    /** Ein Befehl wird gerade bearbeitet oder beantwortet. */
    val beschaeftigt get() = laufend.get() > 0

    fun frage(satz: String, laut: Boolean) {
        laufend.incrementAndGet()
        haupt { zustand = Zustand.DENKT; mitschrift = satz }
        arbeit.execute { try {
            val davor = offen?.takeIf { System.currentTimeMillis() < offenBis }; offen = null
            val a = try { Gehirn(this).antworte(satz, davor) } catch (f: Exception) {
                android.util.Log.e("SimpleAgent", "Befehl gescheitert", f); Antwort("Das hat leider nicht geklappt.")
            }
            val r = a.text
            haupt { verlauf.add(0, Eintrag(java.time.LocalTime.now().withNano(0), satz, r)); if (verlauf.size > 30) verlauf.removeAt(verlauf.lastIndex) }
            if (laut) sprich(r)
            if (a.offen != null) { offen = a.offen; offenBis = System.currentTimeMillis() + 30_000; nachhaken = laut && Dienst.laeuft }
            haupt { mitschrift = ""; zustand = if (Dienst.laeuft) Zustand.WARTET else Zustand.AUS }
            } finally { laufend.decrementAndGet() }
            // Das große Modell belegt über 1 GB; nach zwei Minuten Ruhe wieder freigeben.
            entladen?.cancel(false); entladen = aufraeumen.schedule({ HandyModell.entlade() }, 2, TimeUnit.MINUTES)
        }
    }

    private fun sprich(t: String) {
        haupt { zustand = Zustand.SPRICHT }
        spricht = true
        try { Stimme.sprich(ctx, t) } catch (f: Exception) { android.util.Log.e("SimpleAgent", "Stimme", f) } finally { spricht = false }
    }

    fun piep() = runCatching {
        val g = ToneGenerator(AudioManager.STREAM_MUSIC, 60); g.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        aufraeumen.schedule({ g.release() }, 400, TimeUnit.MILLISECONDS)
    }

    fun fehler(t: String) = haupt { verlauf.add(0, Eintrag(java.time.LocalTime.now().withNano(0), "System", t)) }

    fun beantworte(ja: Boolean) { antwort?.complete(ja) }
    /** Es wurde etwas gesagt, aber weder Ja noch Nein verstanden. */
    fun unklar() { antwort?.complete(null) }

    // ---------- Umgebung ----------

    override fun stufe(z: Zugriff) = e.stufe(z)
    override fun plane(b: Befehl) = aktionen.plane(b)
    override fun eigeneApps() = aktionen.eigeneApps()
    override fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String) = aktionen.planeEigene(app, b, text)
    override fun sofort(satz: String) = Sofort.antwort(satz, java.time.LocalDateTime.now()) {
        ctx.getSystemService(android.os.BatteryManager::class.java)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
    }
    override fun eigeneBefehle() = e.saetze
    override fun planeSchritt(s: Schritt) = aktionen.planeSchritt(s)
    override fun erkenne(satz: String) = erkenner.befehl(satz)
    override fun helfer(): Helfer? = when (e.helfer) {
        HelferArt.KEINER -> null
        HelferArt.HANDY -> HandyHelfer(ctx)
        HelferArt.CLOUD -> CloudHelfer(e.cloudSchluessel)
    }

    override fun frage(text: String): Boolean {
        haupt { offeneFrage = text }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun knopf(name: String, ja: Boolean) = Notification.Action.Builder(null, name, PendingIntent.getBroadcast(ctx, if (ja) 1 else 2,
            Intent(ctx, AntwortEmpfaenger::class.java).putExtra("ja", ja), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build()
        nm.notify(2, Notification.Builder(ctx, KANAL_FRAGE).setSmallIcon(R.drawable.ic_mic).setContentTitle("Darf ich?").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).addAction(knopf("Ja", true)).addAction(knopf("Nein", false)).setTimeoutAfter(75_000).build())
        try {
            // Ein einzelnes „Ja“ geht in der Spracherkennung oft unter, „Einverstanden“ kommt meist an.
            for (gesagt in listOf("$text Einverstanden?", NOCHMAL, NOCHMAL)) {
                val f = CompletableFuture<Boolean?>(); antwort = f
                if (Dienst.laeuft) { sprich(gesagt); haupt { zustand = Zustand.HOERT } }
                f.get(20, TimeUnit.SECONDS)?.let { return it }
            }
            return false
        } catch (_: TimeoutException) { return false } finally {
            antwort = null; nm.cancel(2); haupt { offeneFrage = null; zustand = Zustand.DENKT }
        }
    }
}

class AntwortEmpfaenger : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Assistent.beantworte(i.getBooleanExtra("ja", false))
}
