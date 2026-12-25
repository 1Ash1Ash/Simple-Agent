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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.simpleagent.kern.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class SimpleAgentApp : Application() {
    override fun onCreate() { super.onCreate(); Assistent.start(this) }
}

/** Eine Zeile im Verlauf. [weg]: Wer geantwortet hat und wie lange es dauerte, Rückfragen und Vorlesen nicht mitgerechnet. */
data class Eintrag(val nr: Long, val zeit: LocalDateTime, val ich: String, val er: String = "", val weg: String = "", val stand: Stand = Stand.FERTIG,
    /** Fremde Nachrichten: sichtbar, bis die App endet, aber nie auf dem Speicher. */
    val geheim: Boolean = false) {
    enum class Stand { WARTET, LAEUFT, FERTIG }

    companion object {
        fun zuJson(l: List<Eintrag>) = JSONArray(l.filter { it.stand == Stand.FERTIG }.map { JSONObject().put("zeit", it.zeit.toString()).put("ich", it.ich).put("er", if (it.geheim) "(Vorgelesene Nachrichten speichere ich nicht)" else it.er).put("weg", it.weg) })
        fun ausJson(a: JSONArray, nr: () -> Long) = (0 until a.length()).mapNotNull { i -> runCatching {
            a.getJSONObject(i).let { Eintrag(nr(), LocalDateTime.parse(it.getString("zeit")), it.getString("ich"), it.getString("er"), it.optString("weg")) } }.getOrNull() }
    }
}

/** Verbindet Hören, Gehirn, Rückfragen und Sprechen. Es gibt genau einen. */
@SuppressLint("StaticFieldLeak") // Hält nur den Application-Context.
object Assistent : Umgebung {
    enum class Zustand(val text: String) { AUS("OFFLINE"), WARTET("BEREIT"), HOERT("ICH HÖRE"), DENKT("ARBEITE"), SPRICHT("SPRECHE") }

    lateinit var ctx: Context; private set
    lateinit var e: Einstellungen; private set
    private lateinit var aktionen: Aktionen
    private val erkenner by lazy { Erkenner(ctx.assets.open("erkenner.bin")) }
    private val arbeit = Executors.newSingleThreadExecutor()
    /** Spricht der Reihe nach, damit die nächste Frage schon bearbeitet werden kann. */
    private val mund = Executors.newSingleThreadExecutor()
    private val vorab = Executors.newSingleThreadExecutor()
    private val aufraeumen = Executors.newSingleThreadScheduledExecutor()
    private var entladen: java.util.concurrent.ScheduledFuture<*>? = null

    var zustand by mutableStateOf(Zustand.AUS)
    var offeneFrage by mutableStateOf<String?>(null); private set
    /** Das Weckwort war undeutlich. */
    var zweifel by mutableStateOf(false)
    var mitschrift by mutableStateOf("")
    /** Lautstärke am Mikrofon, 0 bis 1, für die Tonwelle. */
    var pegel by mutableFloatStateOf(0f)
    val verlauf = mutableStateListOf<Eintrag>()
    @Volatile private var antwort: CompletableFuture<Boolean?>? = null
    @Volatile var spricht = false; private set
    @Volatile private var offen: Nachfrage? = null
    @Volatile private var offenBis = 0L
    /** Der Dienst soll ohne neues Weckwort auf die Antwort warten. */
    @Volatile var nachhaken = false
    /** Nach der Antwort noch kurz weiterhören, für die nächste Frage. */
    @Volatile var weiter = false
    /** Der Dienst nimmt gerade eine Frage auf. */
    @Volatile var ohr = false; set(v) { if (field != v) { field = v; zeige(); leiser() } }
    /** Das offene Ohr wartet nur auf eine mögliche weitere Frage. Dann bleibt die Musik, wie sie ist. */
    @Volatile var ohrFolgt = false; set(v) { if (field != v) { field = v; leiser() } }
    /** Der Nutzer spricht gerade. Dann warte ich mit dem Vorlesen. */
    @Volatile var redest = false; set(v) { if (field != v) { field = v; leiser() } }
    val wartetAufJa get() = antwort != null

    private const val NOCHMAL = "Das war undeutlich. Sag bitte „Einverstanden“ oder „Nein, bitte nicht“."
    const val KANAL_DIENST = "dienst"
    const val KANAL_FRAGE = "frage"

    fun start(c: Context) {
        ctx = c.applicationContext; e = Einstellungen(ctx); aktionen = Aktionen(ctx); Speicher.start(ctx); ladeVerlauf()
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(KANAL_DIENST, "Zuhören", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(KANAL_FRAGE, "Rückfragen", NotificationManager.IMPORTANCE_HIGH),
        ))
    }

    /** Solange ich zuhöre oder spreche, macht Android die Musik leiser. Podcasts halten kurz an, weil man sonst zwei Stimmen hört. */
    private val vorrang by lazy {
        android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) leise = false }.build()
    }
    private var leise = false
    private fun leiser() = haupt {
        val soll = e.musikLeiser && (spricht || wartetAufJa || redest || ohr && !ohrFolgt)
        if (soll == leise) return@haupt
        val am = ctx.getSystemService(AudioManager::class.java)
        if (soll) leise = am.requestAudioFocus(vorrang) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED else { leise = false; am.abandonAudioFocusRequest(vorrang) }
    }

    private fun haupt(tu: () -> Unit) { ctx.mainExecutor_().execute(tu) }
    private fun Context.mainExecutor_() = androidx.core.content.ContextCompat.getMainExecutor(this)

    private val laufend = java.util.concurrent.atomic.AtomicInteger()
    /** Mindestens eine Frage wird gerade bearbeitet oder beantwortet. */
    val beschaeftigt get() = laufend.get() > 0

    /** Hören geht vor: Man soll sehen, dass die nächste Frage schon aufgenommen wird, während die vorige läuft. */
    fun zeige() = haupt {
        zustand = when {
            spricht -> Zustand.SPRICHT
            Dienst.laeuft && (ohr || wartetAufJa) -> Zustand.HOERT
            beschaeftigt -> Zustand.DENKT
            Dienst.laeuft -> Zustand.WARTET
            else -> Zustand.AUS
        }
    }

    // ---------- Verlauf ----------

    private const val HOECHSTENS = 300
    private val zaehler = java.util.concurrent.atomic.AtomicLong()
    private val datei get() = File(ctx.filesDir, "verlauf.json")

    private fun ladeVerlauf() {
        verlauf.clear(); speichert = false
        runCatching { if (datei.exists()) verlauf.addAll(Eintrag.ausJson(JSONArray(datei.readText())) { zaehler.incrementAndGet() }) }
    }
    private var speichert = false
    /** Nur im Hauptfaden aufrufen. */
    private fun merke() {
        while (verlauf.size > HOECHSTENS) verlauf.removeAt(verlauf.lastIndex)
        if (speichert) return
        // Kurz sammeln: Eine lange Antwort ändert den Verlauf viele Male.
        speichert = true; val f = datei
        aufraeumen.schedule({ haupt {
            speichert = false; val l = verlauf.toList()
            aufraeumen.execute { runCatching { val neu = File(f.path + ".neu"); neu.writeText(Eintrag.zuJson(l).toString()); neu.renameTo(f) } }
        } }, 300, TimeUnit.MILLISECONDS)
    }
    private fun aendere(nr: Long, tu: (Eintrag) -> Eintrag) = haupt { val i = verlauf.indexOfFirst { it.nr == nr }; if (i >= 0) { verlauf[i] = tu(verlauf[i]); merke() } }
    fun leereVerlauf() = haupt { verlauf.removeAll { it.stand == Eintrag.Stand.FERTIG }; merke() }
    fun ersetzeVerlauf(a: JSONArray) = haupt { verlauf.removeAll { it.stand == Eintrag.Stand.FERTIG }; verlauf.addAll(Eintrag.ausJson(a) { zaehler.incrementAndGet() }); merke() }

    // ---------- Fragen ----------

    /** Nimmt eine Frage, die noch wartet, wieder aus der Liste. */
    fun verwirf(nr: Long) = haupt { if (verlauf.removeAll { it.nr == nr && it.stand == Eintrag.Stand.WARTET }) weg.add(nr) }
    private val weg = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /**
     * Die Frage steht sofort im Verlauf und wartet dort, bis sie dran ist. [ohneRuf]: ohne Weckwort direkt nach einer anderen gesagt.
     * [nurSicher]: Vielleicht war ich gar nicht gemeint. Dann bleibt der Helfer aus, und nur ein Befehl kommt in den Verlauf.
     */
    fun frage(gesagt: String, laut: Boolean, ohneRuf: Boolean = false, nurSicher: Boolean = false) {
        // Das Weckwort gehört nicht zum Befehl und soll weder im Verlauf noch in den Vorschlägen stehen.
        val satz = if (laut) Weckwort.ohne(gesagt, setOf(e.rufname, e.weckwort)).ifBlank { gesagt } else gesagt
        laufend.incrementAndGet()
        val nr = zaehler.incrementAndGet()
        // Nur was nach der Gegenfrage kommt, kann sie beantworten. Schon wartende Fragen nicht.
        val davor = offen?.takeIf { System.currentTimeMillis() < offenBis }; offen = null
        haupt { mitschrift = ""; if (!nurSicher) verlauf.add(0, Eintrag(nr, LocalDateTime.now().withNano(0), satz, stand = Eintrag.Stand.WARTET)) }
        zeige()
        arbeit.execute {
            if (weg.remove(nr)) { laufend.decrementAndGet(); zeige(); return@execute }
            aendere(nr) { it.copy(stand = Eintrag.Stand.LAEUFT) }
            val beginn = System.nanoTime(); gewartet = 0; val teile = mutableListOf<String>(); ohneHelfer = nurSicher
            val a = try { Gehirn(this) { s ->
                // Der erste Satz einer langen Antwort klingt schon, während das Modell den nächsten schreibt.
                teile += s; aendere(nr) { it.copy(er = teile.joinToString(" ")) }
                if (laut) mund.execute { sag(s) }
            }.antworte(satz, davor) } catch (f: Throwable) { // Auch wenn der Arbeitsspeicher nicht reicht: Die nächste Frage muss noch gehen.
                android.util.Log.e("SimpleAgent", "Befehl gescheitert", f); Antwort("Das hat leider nicht geklappt.")
            }
            val pfad = (a.wege.joinToString(" + ") { it.text } + " · " + "%.1f s".format(java.util.Locale.GERMAN, (System.nanoTime() - beginn - gewartet) / 1e9)).removePrefix(" · ")
            if (!nurSicher) aendere(nr) { it.copy(er = a.text, weg = pfad, stand = Eintrag.Stand.FERTIG, geheim = a.geheim) }
            else if (a.wege != listOf(Weg.KEINER)) haupt { verlauf.add(0, Eintrag(nr, LocalDateTime.now().withNano(0), satz, a.text, pfad, geheim = a.geheim)); merke() }
            if (a.offen != null) { offen = a.offen; offenBis = System.currentTimeMillis() + 30_000 }
            // Was ohne Weckwort kam und kein Befehl war, galt wohl nicht mir: still bleiben und nicht weiter zuhören.
            val still = !laut || ohneRuf && a.wege == listOf(Weg.KEINER)
            mund.execute {
                try {
                    if (!still) { if (e.sprechweise.spricht(a.art)) sag(rest(a.text, teile)) else if (e.antwortton) fertigton(); if (a.offen != null) nachhaken = Dienst.laeuft else weiter = Dienst.laeuft && e.hintereinander }
                } finally { laufend.decrementAndGet(); zeige() }
            }
            // Das große Modell belegt viel Arbeitsspeicher; nach fünf Minuten Ruhe wieder freigeben.
            spaeterEntladen()
        }
    }

    /** Sagt etwas von sich aus, zum Beispiel eine neue Nachricht. */
    fun sprichAus(t: String) { laufend.incrementAndGet(); mund.execute { try { sag(t) } finally { laufend.decrementAndGet(); zeige() } } }

    /** Was von [t] noch nicht gesprochen ist. */
    private fun rest(t: String, gesagt: List<String>): String {
        var i = 0
        for (g in gesagt) { val k = t.indexOf(g, i); if (k < 0) return t; i = k + g.length }
        return t.substring(i).trim()
    }

    /** Die Stimme braucht zum Laden einige Sekunden. Besser vor der ersten Antwort als mittendrin. */
    fun stimmeBereit() { mund.execute { try { Stimme.bereite(ctx) } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Stimme", f) } } }

    private fun spaeterEntladen() { entladen?.cancel(false); entladen = aufraeumen.schedule({ vorab.execute { HandyModell.entlade() } }, 5, TimeUnit.MINUTES) }

    /** Lädt das Handy-Modell, sobald jemand ruft. Bis der Satz zu Ende ist, ist es meist schon bereit. */
    fun bereite() {
        if (e.helfer == HelferArt.CLOUD && stufe(Zugriffe.CLOUD) == Stufe.ERLAUBT) vorab.execute { try { CloudHelfer(e.cloudSchluessel, e.cloudModell).bereite() } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Verbinden", f) } }
        if (e.helfer != HelferArt.HANDY) return
        vorab.execute { try { HandyHelfer(ctx).bereite() } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Vorladen", f) } }
        spaeterEntladen()
    }

    /** Nur im Faden [mund]. Fällt niemandem ins Wort. */
    private fun sag(t: String) {
        if (t.isBlank()) return
        val bis = System.currentTimeMillis() + 12_000
        while (redest && System.currentTimeMillis() < bis) Thread.sleep(50)
        spricht = true; zeige(); leiser()
        try { Stimme.sprich(ctx, t) } catch (f: Throwable) { android.util.Log.e("SimpleAgent", "Stimme", f) } finally { spricht = false; zeige(); leiser() }
    }

    /** Zweimal kurz: Erledigt. */
    fun fertigton() = ton(ToneGenerator.TONE_PROP_ACK, 250)
    /** Einmal kurz: Ich höre. */
    fun piep() = ton(ToneGenerator.TONE_PROP_BEEP, 120)
    private fun ton(art: Int, ms: Int) { runCatching {
        val g = ToneGenerator(AudioManager.STREAM_MUSIC, 60); g.startTone(art, ms)
        aufraeumen.schedule({ g.release() }, ms + 300L, TimeUnit.MILLISECONDS)
    } }

    fun fehler(t: String) = haupt { verlauf.add(0, Eintrag(zaehler.incrementAndGet(), LocalDateTime.now().withNano(0), "System", t)); merke() }

    fun beantworte(ja: Boolean) { antwort?.complete(ja) }
    /** Es wurde etwas gesagt, aber weder Ja noch Nein verstanden. */
    fun unklar() { antwort?.complete(null) }

    // ---------- Umgebung ----------

    override fun stufe(z: Zugriff) = e.stufe(z)
    override fun plane(b: Befehl) = aktionen.plane(b)
    fun appAuswahl(a: AppArt) = aktionen.auswahl(a)
    override fun eigeneApps() = aktionen.eigeneApps()
    override fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String) = aktionen.planeEigene(app, b, text)
    private val nochmal = Regex("(?:wiederhol(?:e|en)?|sag)(?: mir)? (?:das|die antwort|deine antwort)(?: noch ?mal| noch einmal)?|(?:was|wie) (?:hast du (?:gerade |eben )?gesagt|bitte)|noch ?mal(?: bitte)?|noch einmal")
    private val ruhe = Regex("(?:hör|höre) (?:jetzt )?(?:auf zuzuhören|nicht mehr zu|auf zu lauschen)|(?:schalt|schalte|mach) (?:dich|das zuhören|das mikrofon|das mikro) (?:aus|ab)|(?:zuhören|mikrofon) (?:aus|ausschalten)")
    override fun sofort(satz: String): String? {
        val t = de.simpleagent.kern.Regeln.glatt(satz)
        if (nochmal.matches(t)) return verlauf.toList().firstOrNull { it.stand == Eintrag.Stand.FERTIG && it.ich != "System" && !it.geheim }?.er ?: "Ich habe noch nichts gesagt."
        if (ruhe.matches(t)) { e.sollHoeren = false; ctx.stopService(Intent(ctx, Dienst::class.java)); return "Ich höre nicht mehr zu. Einschalten kannst du mich in der App." }
        return auskunft(satz)
    }
    private fun auskunft(satz: String) = Sofort.antwort(satz, java.time.LocalDateTime.now()) {
        ctx.getSystemService(android.os.BatteryManager::class.java)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
    }
    override fun eigeneBefehle() = e.saetze
    override fun planeSchritt(s: Schritt) = aktionen.planeSchritt(s)
    private val frage = Regex("^(?:wo|was|wer|wann|wie|welche[rsn]?|weißt du)\\b.*", RegexOption.IGNORE_CASE)
    override fun gemerkt(satz: String) = if (stufe(Zugriffe.GEDAECHTNIS) != Stufe.AUS && frage.matches(satz.trim()) && Speicher.jetzt.suche(satz).isNotEmpty()) Befehl("erinnern", text = satz) else null
    override fun erkenne(satz: String) = erkenner.befehl(satz)
    @Volatile private var ohneHelfer = false
    override fun helfer(): Helfer? = if (ohneHelfer) null else when (e.helfer) {
        HelferArt.KEINER -> null
        HelferArt.HANDY -> HandyHelfer(ctx)
        HelferArt.CLOUD -> CloudHelfer(e.cloudSchluessel, e.cloudModell)
    }

    /** So lange wurde auf ein Ja gewartet, in Nanosekunden. */
    private var gewartet = 0L

    override fun frage(text: String): Boolean {
        val seit = System.nanoTime()
        haupt { offeneFrage = text }
        if (Dienst.laeuft) Obenauf.zeige()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun knopf(name: String, ja: Boolean) = Notification.Action.Builder(null, name, PendingIntent.getBroadcast(ctx, if (ja) 1 else 2,
            Intent(ctx, AntwortEmpfaenger::class.java).putExtra("ja", ja), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build()
        nm.notify(2, Notification.Builder(ctx, KANAL_FRAGE).setSmallIcon(R.drawable.ic_mic).setContentTitle("Darf ich?").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).addAction(knopf("Ja", true)).addAction(knopf("Nein", false)).setTimeoutAfter(75_000).build())
        try {
            // Ein einzelnes „Ja“ geht in der Spracherkennung oft unter, „Einverstanden“ kommt meist an.
            for (gesagt in listOf("$text Einverstanden?", NOCHMAL, NOCHMAL)) {
                val f = CompletableFuture<Boolean?>(); antwort = f; leiser()
                if (Dienst.laeuft) mund.submit { redest = false; sag(gesagt) }.get()
                zeige()
                f.get(20, TimeUnit.SECONDS)?.let { return it }
            }
            return false
        } catch (_: TimeoutException) { return false } finally {
            gewartet += System.nanoTime() - seit; antwort = null; nm.cancel(2); haupt { offeneFrage = null }; zeige(); leiser()
        }
    }
}

class AntwortEmpfaenger : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = Assistent.beantworte(i.getBooleanExtra("ja", false))
}
