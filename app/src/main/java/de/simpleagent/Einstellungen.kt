package de.simpleagent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import de.simpleagent.kern.AntwortArt
import de.simpleagent.kern.EigenerSatz
import de.simpleagent.kern.Routine
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriff
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class HelferArt { KEINER, HANDY, CLOUD }

enum class CloudModell(val kennung: String, val titel: String, val erklaerung: String) {
    HAIKU("claude-haiku-5-5", "Haiku", "Am schnellsten und mit Abstand am billigsten. Reicht für die meisten Sätze."),
    SONNET("claude-sonnet-5-6", "Sonnet", "Mittelweg bei Tempo und Preis."),
    OPUS("claude-opus-5-6", "Opus", "Am klügsten, dafür langsamer und am teuersten.")
}

/** Welche Antworten gesprochen werden. Fehler, Rückfragen und Auskünfte immer. */
enum class Sprechweise(val titel: String, val erklaerung: String, private val ab: AntwortArt) {
    ALLES("Alles", "Ich spreche jede Antwort.", AntwortArt.ERLEDIGT),
    WENIGER("Weniger", "Bei Licht, Lautstärke, Musik, Apps und Routen spreche ich nicht. Wecker, Timer und Termine bestätige ich noch, damit dir ein Hörfehler auffällt.", AntwortArt.ERLEDIGT_WICHTIG),
    WENIG("Nur Nötiges", "Ich spreche nur Auskünfte, Rückfragen und wenn etwas nicht klappt. Auch Wecker, Timer und Termine bestätige ich nicht mehr laut.", AntwortArt.AUSKUNFT);
    fun spricht(a: AntwortArt) = a >= ab
}

/** Aufgaben, für die man eine feste App wählen kann. */
enum class AppArt(val id: String, val titel: String, val erklaerung: String) {
    MUSIK("musik", "Musik", "„Musik an“ startet diese App"),
    KARTEN("karten", "Routen", "„Navigiere nach …“ öffnet diese Karten-App"),
    UHR("uhr", "Wecker und Timer", "Stellt Wecker und Timer in dieser Uhr-App"),
    BROWSER("browser", "Links", "Öffnet Links aus deinen eigenen Befehlen")
}

class Einstellungen(ctx: Context) {
    private val p = ctx.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    // Unbekannt oder kaputt zählt immer als AUS.
    fun stufe(z: Zugriff) = (Stufe.entries.find { it.name == p.getString("stufe_${z.id}", null) } ?: Stufe.AUS).let { if (z.immerFragen && it == Stufe.ERLAUBT) Stufe.FRAGEN else it }
    fun setze(z: Zugriff, s: Stufe) = p.edit { putString("stufe_${z.id}", s.name) }

    var weckwort: String
        get() = p.getString("weckwort", null) ?: "Computer"
        set(v) { val alt = rufe; p.edit { putString("weckwort", v.trim().ifEmpty { "Computer" }); putString("alte_rufe", alt.take(10).joinToString("\n")) } }
    /** Das jetzige Weckwort zuerst, dahinter frühere. */
    val rufe: List<String> get() = (listOf(rufname, weckwort) + p.getString("alte_rufe", null).orEmpty().split("\n") + "Computer").filter { it.isNotBlank() }.distinct()

    /** Name der eigenen Weckwort-Datei, oder null. */
    var weckwortDatei: String?
        get() = p.getString("weckwort_datei", null)
        set(v) = p.edit { putString("weckwort_datei", v); remove("weckwort_ab"); remove("weckwort_breite") }
    /** Schwelle und Mittelungsbreite aus der Beschreibung des Modells, -1: üblicher Wert. */
    /** So heißt das Weckwort in allen Texten. Aus „hey_jarvis_v0.1.onnx“ wird „Hey Jarvis“. */
    val rufname get() = weckwortDatei?.let(::rufname) ?: weckwort
    val weckwortAb get() = p.getString("weckwort_ab", null)?.toFloatOrNull() ?: -1f
    val weckwortBreite get() = p.getString("weckwort_breite", null)?.toIntOrNull() ?: -1
    fun setzeDatei(name: String, ab: Float, breite: Int) = p.edit { putString("weckwort_datei", name); putString("weckwort_ab", "$ab"); putString("weckwort_breite", "$breite") }

    var wetterort: String
        get() = p.getString("wetterort", null).orEmpty()
        set(v) = p.edit { putString("wetterort", v.trim()) }

    /** Einmal am Tag beim Öffnen der App nach einer neuen Version sehen. */
    var updatesSuchen: Boolean
        get() = p.getBoolean("updates_suchen", true)
        set(v) = p.edit { putBoolean("updates_suchen", v) }
    /** Auch Vorab-Versionen anbieten. Wer schon eine benutzt, bekommt sie weiter, bis er es ausschaltet. */
    var beta: Boolean
        get() = p.getBoolean("beta", BuildConfig.BETA)
        set(v) = p.edit { putBoolean("beta", v) }
    var letzteSuche: Long
        get() = p.getLong("letzte_suche", 0)
        set(v) = p.edit { putLong("letzte_suche", v) }

    /** Lief das Zuhören zuletzt? Dann erinnert die App nach einem Neustart daran. */
    var sollHoeren: Boolean
        get() = p.getBoolean("soll_hoeren", false)
        set(v) = p.edit { putBoolean("soll_hoeren", v) }

    /** Paketname der gewählten App, oder null: Android entscheidet. */
    fun app(a: AppArt): String? = p.getString("app_${a.id}", null)
    fun setze(a: AppArt, paket: String?) = p.edit { if (paket == null) remove("app_${a.id}") else putString("app_${a.id}", paket) }

    /** Nach jeder gesprochenen Frage kurz ohne Weckwort weiterhören. */
    var hintereinander: Boolean
        get() = p.getBoolean("hintereinander", true)
        set(v) = p.edit { putBoolean("hintereinander", v) }

    var sprechweise: Sprechweise
        get() = Sprechweise.entries.find { it.name == p.getString("sprechweise", null) } ?: Sprechweise.ALLES
        set(v) = p.edit { putString("sprechweise", v.name) }
    /** Auch bei ausgeschaltetem Bildschirm auf das Weckwort hören. */
    var hoertDunkel: Boolean
        get() = p.getBoolean("hoert_dunkel", true)
        set(v) = p.edit { putBoolean("hoert_dunkel", v) }

    /** Musik leiser stellen, solange gesprochen wird. */
    var musikLeiser: Boolean
        get() = p.getBoolean("musik_leiser", true)
        set(v) = p.edit { putBoolean("musik_leiser", v) }

    /** Kurzer Ton anstelle einer nicht gesprochenen Antwort. */
    var antwortton: Boolean
        get() = p.getBoolean("antwortton", true)
        set(v) = p.edit { putBoolean("antwortton", v) }

    var mikrofon: MikrofonWahl
        get() = MikrofonWahl.entries.find { it.name == p.getString("mikrofon", null) } ?: MikrofonWahl.AUTO
        set(v) = p.edit { putString("mikrofon", v.name) }

    var playlists: Map<String, String>
        get() = p.getString("playlists", null)?.let { runCatching { de.simpleagent.kern.Playlists.ausJson(it) }.getOrNull() } ?: emptyMap()
        set(v) = p.edit { putString("playlists", de.simpleagent.kern.Playlists.zuJson(v)) }

    var routinen: List<Routine>
        get() = p.getString("routinen", null)?.let { runCatching { Routine.ausJson(it) }.getOrNull() } ?: emptyList()
        set(v) = p.edit { putString("routinen", Routine.zuJson(v)) }
    /** Für welchen Zeitpunkt der Wecker der Routinen gestellt ist. */
    var routineUm: String
        get() = p.getString("routine_um", null).orEmpty()
        set(v) = p.edit { putString("routine_um", v) }

    /** Paketnamen der Apps, deren Benachrichtigungen vorgelesen werden dürfen. */
    var vorleseApps: Set<String>
        get() = p.getString("vorlese_apps", null).orEmpty().split(" ").filter { it.isNotEmpty() }.toSet()
        set(v) = p.edit { putString("vorlese_apps", v.joinToString(" ")) }
    /** Kalender, die der Nutzer selbst ein- oder ausgeschaltet hat. Die Nummern gelten nur auf diesem Handy. */
    var kalenderWahl: Map<Long, Boolean>
        get() = p.getString("kalender_wahl", null).orEmpty().split(" ").mapNotNull { t -> t.drop(1).toLongOrNull()?.let { it to (t[0] == '+') } }.toMap()
        set(v) = p.edit { putString("kalender_wahl", v.entries.joinToString(" ") { (k, an) -> (if (an) "+" else "-") + k }) }
    var sofortVorlesen: Boolean
        get() = p.getBoolean("sofort_vorlesen", false)
        set(v) = p.edit { putBoolean("sofort_vorlesen", v) }

    var notiz: String
        get() = p.getString("notiz", null).orEmpty()
        set(v) = p.edit { putString("notiz", v) }
    var lesetempo: Float
        get() = p.getString("lesetempo", null)?.toFloatOrNull()?.coerceIn(.5f, 3f) ?: 1f
        set(v) = p.edit { putString("lesetempo", "$v") }

    /** Beim Rufen ein Fenster über anderen Apps zeigen. */
    var einblenden: Boolean
        get() = p.getBoolean("einblenden", true)
        set(v) = p.edit { putBoolean("einblenden", v) }

    /** Nummer der Stimme fürs Vorlesen, -1 ist Thorsten. */
    var stimme: Int
        get() = p.getString("stimme", null)?.toIntOrNull()?.takeIf { it in -1..9 } ?: Stimme.THORSTEN
        set(v) = p.edit { putString("stimme", "$v") }
    /** Diese Stimme auch für Antworten. Dauert etwas länger als Thorsten. */
    var stimmeAntworten: Boolean
        get() = p.getBoolean("stimme_antworten", false)
        set(v) = p.edit { putBoolean("stimme_antworten", v) }
    var diktatGenau: Boolean
        get() = p.getBoolean("diktat_genau", true)
        set(v) = p.edit { putBoolean("diktat_genau", v) }
    var handyModell: Modellwahl
        get() = Modellwahl.entries.find { it.name == p.getString("handymodell", null) } ?: Modellwahl.GENAU
        set(v) = p.edit { putString("handymodell", v.name) }
    var cloudModell: CloudModell
        get() = CloudModell.entries.find { it.name == p.getString("cloudmodell", null) } ?: CloudModell.OPUS
        set(v) = p.edit { putString("cloudmodell", v.name) }

    var helfer: HelferArt
        get() = HelferArt.entries.find { it.name == p.getString("helfer", null) } ?: HelferArt.KEINER
        set(v) = p.edit { putString("helfer", v.name) }

    var saetze: List<EigenerSatz>
        get() = p.getString("saetze", null)?.let { runCatching { EigenerSatz.ausJson(it) }.getOrNull() } ?: emptyList()
        set(v) = p.edit { putString("saetze", EigenerSatz.zuJson(v)) }

    /** Für die Sicherung. Nur Text, Zahlen und Ja/Nein kommen vor. */
    fun alles(): Map<String, Any> = p.all.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    /** Ersetzt alles außer [bleibt]. Falsche Typen fliegen raus, sonst stürzt die App beim Lesen ab. */
    fun ersetze(neu: Map<String, Any>, bleibt: Set<String>) = p.edit {
        p.all.keys.filter { it !in bleibt }.forEach { remove(it) }
        for ((k, v) in neu) if (k in WAHRHEIT) { if (v is Boolean) putBoolean(k, v) } else if (v is String) putString(k, v)
    }

    /** Der Cloud-Schlüssel liegt nur verschlüsselt auf dem Handy; der Hauptschlüssel verlässt den Android-Keystore nie. */
    var cloudSchluessel: String?
        get() = p.getString("cloud", null)?.let { s -> runCatching {
            val b = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance(ART).apply { init(Cipher.DECRYPT_MODE, haupt(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrNull() }
        set(v) = if (v.isNullOrBlank()) p.edit { remove("cloud") } else {
            val c = Cipher.getInstance(ART).apply { init(Cipher.ENCRYPT_MODE, haupt()) }
            p.edit { putString("cloud", Base64.encodeToString(c.iv + c.doFinal(v.trim().toByteArray()), Base64.NO_WRAP)) }
        }

    private fun haupt(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("haupt", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("haupt", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    companion object { fun rufname(datei: String) = datei.substringBeforeLast('.').replace(Regex("[_ -]?v?\\d+(?:[._]\\d+)*$"), "").split('_', '-', ' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.ifEmpty { datei }
        private const val ART = "AES/GCM/NoPadding"; private val WAHRHEIT = setOf("updates_suchen", "hintereinander", "einblenden", "antwortton", "beta", "sofort_vorlesen", "hoert_dunkel", "musik_leiser", "stimme_antworten", "diktat_genau") }
}
