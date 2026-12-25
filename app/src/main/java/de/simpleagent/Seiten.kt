package de.simpleagent

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.simpleagent.kern.*
import kotlin.concurrent.thread

private fun Context.oeffne(vararg i: Intent) { for (x in i) try { startActivity(x); return } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {} }
private val Context.paket get() = Uri.parse("package:$packageName")

@Composable internal fun EinstellungenSeite() {
    neuBeimZurueck()
    var gruppe = ""
    Seite.entries.filter { it.gruppe.isNotEmpty() }.forEach { s ->
        if (s.gruppe != gruppe) { gruppe = s.gruppe; Titel(gruppe) }
        Punkt(s, stand(s), if (s == Seite.HINTERGRUND && fehltHintergrund()) Gelb else Cyan) { MainActivity.seite = s }
    }
}

// ---------- Zugriffe ----------

private val GRUPPEN = listOf(
    "Uhr und Kalender" to listOf(Zugriffe.WECKER, Zugriffe.KALENDER_LESEN, Zugriffe.KALENDER_SCHREIBEN),
    "Handy und Musik" to listOf(Zugriffe.APPS, Zugriffe.LAMPE, Zugriffe.LAUTSTAERKE, Zugriffe.MUSIK, Zugriffe.NAVIGATION),
    "Anrufe und Nachrichten" to listOf(Zugriffe.ANRUFEN, Zugriffe.NACHRICHT_SENDEN, Zugriffe.NACHRICHTEN_LESEN),
    "Merken" to listOf(Zugriffe.LISTEN, Zugriffe.GEDAECHTNIS),
    "Internet" to listOf(Zugriffe.WETTER, Zugriffe.CLOUD, Zugriffe.LINKS, Zugriffe.WEB),
).let { g -> g + ("Weitere" to Zugriffe.FEST - g.flatMap { it.second }.toSet()) }.filter { it.second.isNotEmpty() }

@Composable internal fun ZugriffeSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var takt by remember { mutableIntStateOf(0) }
    var hinweis by remember { mutableStateOf<String?>(null) }
    var offen by remember { mutableStateOf<Pair<Zugriff, Stufe>?>(null) }
    var auf by remember { mutableStateOf<String?>(null) } // Nur eine Zeile ist aufgeklappt.
    val recht = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        offen?.let { (z, s) ->
            if (z.systemrechte.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { e.setze(z, s); hinweis = null }
            else hinweis = "Android hat „${z.name}“ abgelehnt. Der Zugriff bleibt aus."
        }
        offen = null; takt++
    }
    var apps by remember { mutableStateOf(emptyList<EigeneApp>()) }
    LaunchedEffect(Unit) { apps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Assistent.eigeneApps() } }

    @Composable fun Zeile(z: Zugriff) = key(z.id, takt) {
        var s by remember { mutableStateOf(e.stufe(z)) }
        fun farbe(x: Stufe) = if (x == Stufe.AUS) Grau else if (x == Stufe.FRAGEN) Gelb else Cyan
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Button, onClickLabel = "Ändern") { auf = if (auf == z.id) null else z.id }.padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Zeichen(z.id, farbe(s)); T(z.name, Hell, 18, Modifier.weight(1f), fett = true); T(s.name_.uppercase(), farbe(s), 15, fett = true, weit = .05f)
            }
            if (auf == z.id) Column(Modifier.padding(bottom = 12.dp)) {
                T(z.erklaerung, Grau, 15)
                Wahl(Stufe.entries.filter { it != Stufe.ERLAUBT || !z.immerFragen }.map { it to it.name_ }, s, ::farbe) { n ->
                    val fehlt = z.systemrechte.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                    if (n != Stufe.AUS && fehlt.isNotEmpty()) { offen = z to n; recht.launch(fehlt.toTypedArray()) } else { e.setze(z, n); s = n }
                }
            }
        }
    }

    T("Tippe auf einen Zugriff, um ihn zu ändern. Fragen: Du bestätigst jedes Mal, am besten mit „Einverstanden“.", Grau, 15)
    hinweis?.let { Karte(Rot) { T(it) } }
    GRUPPEN.forEach { (n, l) -> Titel(n); l.forEach { Zeile(it) } }
    Titel("Deine eigenen Apps")
    if (apps.isEmpty()) T("Noch keine gefunden. Wie du deine selbst programmierten Apps anbindest, steht im Repo unter docs/EIGENE_APPS.md.", Grau, 15)
    apps.forEach { Zeile(it.zugriff) }
}

// ---------- Zuhören ----------

@Composable internal fun WeckwortSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var w by remember { mutableStateOf(e.weckwort) }; var datei by remember { mutableStateOf(e.weckwortDatei) }; var info by remember { mutableStateOf<String?>(null) }
    fun neu(t: String) { info = t; Dienst.neuesWort = true }
    val waehlen = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u ->
        if (u.isNotEmpty()) thread {
            val r = WeckwortDatei.uebernimm(ctx, u)
            androidx.core.content.ContextCompat.getMainExecutor(ctx).execute { datei = e.weckwortDatei; neu(r) }
        }
    }
    val eingebaut = remember(info, datei) { e.weckwort.lowercase().removePrefix("hey ").trim() == "computer" }
    info?.let { Karte(Gelb) { T(it, Gelb) } }
    if (datei == null) {
        Titel("Als Wort")
        Karte {
            Feld(w, "Dein Weckwort") { w = it }
            Knopf("Speichern", Modifier.padding(top = 10.dp)) { e.weckwort = w; w = e.weckwort; neu("Weckwort ist „$w“.") }
            T(if (eingebaut) "Dafür ist ein eigenes kleines Modell eingebaut, deshalb geht es am besten." else "Längere, seltene Wörter gehen besser als kurze. Am genauesten ist das eingebaute Wort, dafür das Feld leeren und speichern.", Grau, 15, Modifier.padding(top = 10.dp))
        }
    }
    if (datei == null && eingebaut) {
        LaunchedEffect(Unit) { Einsprechen.zaehle(ctx) }
        DisposableEffect(Unit) { onDispose { Einsprechen.stopp() } }
        val darf = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Einsprechen.start(ctx) else info = "Ohne Mikrofon geht das nicht." }
        val s = Einsprechen.stand; val da = Einsprechen.rufe
        Titel("Deine Stimme")
        Karte(if (s != null) Cyan else Linie) {
            if (s != null) {
                T("Sag jetzt „${e.weckwort}“", Cyan, 24, fett = true)
                T("${s + 1} von ${Einsprechen.ANZAHL}. Nach jedem Mal piept es. Sprich mal lauter, mal leiser, auch von weiter weg.", Hell, 16)
            } else {
                T(if (da > 0) "Eingesprochen: $da Mal" else "Weckwort einsprechen", Hell, 18, fett = true)
                T("Sag ${Einsprechen.ANZAHL} Mal „${e.weckwort}“, dann erkenne ich dich besser. Nimm das Mikrofon, das du sonst auch benutzt. Der Ton wird nicht gespeichert.", Grau, 15)
            }
            Einsprechen.hinweis?.let { T(it, Gelb, 15, Modifier.padding(top = 8.dp)) }
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                if (s != null) Knopf("Abbrechen", farbe = Rot) { Einsprechen.stopp() }
                else {
                    Knopf(if (da > 0) "Noch mehr einsprechen" else "Einsprechen", farbe = Rot, voll = da == 0) { darf.launch(android.Manifest.permission.RECORD_AUDIO) }
                    if (da > 0) Knopf("Löschen", farbe = Rot) { Einsprechen.setze(ctx, null) }
                }
            }
        }
    }
    Titel("Als Datei")
    Karte {
        if (datei != null) { T("$datei", Hell, 18, fett = true); Knopf("Datei entfernen", Modifier.padding(vertical = 10.dp), Rot) { e.weckwortDatei = null; Dienst.datei(ctx).delete(); datei = null; neu("Es gilt wieder „${e.weckwort}“.") } }
        T("openWakeWord und LiveKit (.onnx, .tflite) oder microWakeWord (.tflite, wenn vorhanden zusammen mit der .json). Spart Akku, weil die Spracherkennung bis zum Ruf ganz aus bleibt.", Grau, 15)
        Knopf("Datei auswählen", Modifier.padding(top = 10.dp)) { waehlen.launch(arrayOf("*/*")) }
    }
    Titel("Mehrere Fragen")
    Karte {
        var h by remember { mutableStateOf(e.hintereinander) }
        Schalter(h, "Nacheinander fragen", "Nach jeder Frage höre ich 5 Sekunden ohne Weckwort weiter. Was in dieser Zeit gesagt wird, geht auch an den Helfer.") { h = it; e.hintereinander = it }
    }
}

@Composable internal fun MikrofonSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    neuBeimZurueck()
    Karte {
        var w by remember { mutableStateOf(e.mikrofon) }
        Wahl(MikrofonWahl.entries.map { it to it.titel }, w) { w = it; e.mikrofon = it }
        T(w.erklaerung, Grau, 15, Modifier.padding(top = 10.dp))
        T("Gefunden: " + Mikrofone.alle(ctx).joinToString().ifEmpty { "Handy" }, Cyan, 14, Modifier.padding(top = 10.dp), mono = true)
        Mikrofone.jetzt?.let { T("Hört gerade: $it", Gelb, 14, Modifier.padding(top = 4.dp), mono = true) }
    }
    Karte {
        var m by remember { mutableStateOf(e.musikLeiser) }
        Schalter(m, "Musik leiser beim Reden", "Solange du sprichst oder ich antworte. Danach wird sie wieder laut.") { m = it; e.musikLeiser = it }
    }
}

@Composable internal fun HintergrundSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    neuBeimZurueck()
    val oben = Settings.canDrawOverlays(ctx); val frei = ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    Titel("Erlaubnisse von Android")
    Karte(if (oben) Linie else Gelb) {
        T("Über anderen Apps anzeigen", Hell, 18, fett = true)
        T("Nur damit darf ich Apps, Timer und Navigation starten, während du etwas anderes benutzt.", Grau, 15)
        if (oben) T("Ist erlaubt.", Cyan, 15, Modifier.padding(top = 8.dp))
        else Knopf("Erlauben", Modifier.padding(top = 10.dp), Rot, true) { ctx.oeffne(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, ctx.paket), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
    Karte(if (frei) Linie else Gelb) {
        T("Nicht schlafen legen", Hell, 18, fett = true)
        T("Damit das Handy das Zuhören nicht zum Stromsparen beendet. Bei Samsung, Xiaomi, Huawei, Oppo und OnePlus stell in den App-Einstellungen außerdem den Akku auf „Nicht eingeschränkt“.", Grau, 15)
        if (frei) T("Ist erlaubt.", Cyan, 15, Modifier.padding(top = 8.dp))
        else @Suppress("BatteryLife") Knopf("Erlauben", Modifier.padding(top = 10.dp), Rot, true) { ctx.oeffne(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ctx.paket), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        Knopf("App-Einstellungen", Modifier.padding(top = 10.dp)) { ctx.oeffne(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ctx.paket)) }
        remember { Ende.zuletzt(ctx) }?.let { T("Zuletzt vom Handy beendet: $it", Gelb, 14, Modifier.padding(top = 10.dp), mono = true) }
    }
    Titel("Verhalten")
    Karte {
        var d by remember { mutableStateOf(e.hoertDunkel) }; var ein by remember { mutableStateOf(e.einblenden) }
        Schalter(d, "Bei ausgeschaltetem Bildschirm zuhören", "Aus spart Akku: Das Mikrofon geht mit dem Bildschirm aus und wieder an.") { d = it; e.hoertDunkel = it }
        Schalter(ein, "Fenster beim Rufen", "Zeigt unten ein kleines Fenster über der App, die gerade offen ist.") { ein = it; e.einblenden = it }
    }
}

@Composable internal fun RufenSeite() {
    val ctx = LocalContext.current
    T("So rufst du mich, ohne dass das Mikrofon dauernd läuft.", Grau, 15)
    Karte {
        T("Wischgeste oder langer Druck", Hell, 18, fett = true)
        T("Wähle Simple-Agent als „Digitalen Assistenten“.", Grau, 15)
        Knopf("Assistent wählen", Modifier.padding(top = 10.dp)) { ctx.oeffne(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }
    Karte {
        T("Kachel oben in den Schnelleinstellungen", Hell, 18, fett = true)
        if (Build.VERSION.SDK_INT >= 33) Knopf("Kachel hinzufügen", Modifier.padding(top = 10.dp)) { Kachel.anbieten(ctx) }
        else T("Zieh die Leiste oben herunter, tippe auf Bearbeiten und füge „Sprechen“ hinzu.", Grau, 15)
    }
    Karte { T("App-Symbol und Widget", Hell, 18, fett = true); T("Halte das App-Symbol gedrückt, dort steht „Sprechen“. Das Widget legst du wie jedes andere auf den Startbildschirm.", Grau, 15) }
}

// ---------- Verstehen und antworten ----------

@Composable internal fun KiSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var art by remember { mutableStateOf(e.helfer) }
    T("Einfache Befehle versteht die App immer selbst, sofort und offline. Der Helfer übernimmt, was sie nicht sicher kennt.", Grau, 15)
    Titel("Helfer für Schwieriges")
    Wahl(listOf(HelferArt.KEINER to "Keiner", HelferArt.HANDY to "Handy", HelferArt.CLOUD to "Cloud"), art) { art = it; e.helfer = it }
    Spacer(Modifier.height(6.dp))
    if (art == HelferArt.HANDY) Karte {
        var w by remember { mutableStateOf(e.handyModell) }
        T("Welches Modell?", Hell, 18, fett = true); T("Läuft nur auf deinem Handy, auch ohne Internet.", Grau, 15)
        Wahl(Modellwahl.entries.map { it to it.titel }, w) { w = it; e.handyModell = it; Assistent.bereite() }
        var da by remember(Laden.stand, w) { mutableStateOf(HandyModell.da(ctx, w)) }
        T("${w.erklaerung} Größe: ${w.groesse / 1_000_000} MB.", Grau, 15, Modifier.padding(top = 10.dp))
        if (!HandyModell.genugSpeicher(ctx, w)) T("Dein Handy hat wenig Arbeitsspeicher. Das Modell könnte zu groß sein.", Rot, 14, Modifier.padding(top = 6.dp))
        Laden.fehler?.let { T(it, Rot, 14, Modifier.padding(top = 6.dp)) }
        val s = Laden.stand
        when {
            s != null -> Balken(s, if (s >= 1f) "Prüfe" else "Lade")
            da -> Knopf("Modell löschen", Modifier.padding(top = 10.dp), Rot) { thread { HandyModell.loesche(ctx, w) }; da = false }
            else -> Knopf("Herunterladen (am besten im WLAN)", Modifier.padding(top = 10.dp), Rot, true) {
                Laden.stand = 0f; Laden.fehler = null; val a = ctx.applicationContext
                thread { try { HandyModell.ladeHerunter(a, w) { Laden.stand = it }; Assistent.bereite() } catch (f: Exception) { Laden.fehler = f.message ?: "Download fehlgeschlagen" } finally { Laden.stand = null } }
            }
        }
    }
    if (art == HelferArt.CLOUD) Karte {
        var k by remember { mutableStateOf("") }; var da by remember { mutableStateOf(e.cloudSchluessel != null) }
        T("Claude", Hell, 18, fett = true)
        T("Versteht freie Sätze und mehrere Schritte. Kostet je Anfrage ein wenig Geld über deinen eigenen API-Schlüssel (console.anthropic.com). Geschickt wird nur der erkannte Satz, kein Ton.", Grau, 15)
        var c by remember { mutableStateOf(e.cloudModell) }
        Wahl(CloudModell.entries.map { it to it.titel }, c) { c = it; e.cloudModell = it }
        T(c.erklaerung, Grau, 15, Modifier.padding(vertical = 10.dp))
        if (da) { T("Schlüssel ist gespeichert.", Cyan, 14); Knopf("Schlüssel löschen", Modifier.padding(top = 10.dp), Rot) { e.cloudSchluessel = null; da = false } }
        else { Feld(k, "sk-ant-…", geheim = true) { k = it }; Knopf("Speichern", Modifier.padding(top = 10.dp), Rot, true, k.isNotBlank()) { e.cloudSchluessel = k; k = ""; da = e.cloudSchluessel != null } }
        if (e.stufe(Zugriffe.CLOUD) == Stufe.AUS) { T("Der Zugriff „Cloud-KI“ ist noch aus.", Gelb, 15, Modifier.padding(top = 10.dp)); Knopf("Zu den Zugriffen", Modifier.padding(top = 10.dp)) { MainActivity.seite = Seite.ZUGRIFFE } }
    }
}

@Composable internal fun AntwortenSeite() {
    val e = Assistent.e
    Titel("Was ich laut sage")
    var a by remember { mutableStateOf(e.sprechweise) }; var ton by remember { mutableStateOf(e.antwortton) }
    Wahl(Sprechweise.entries.map { it to it.titel }, a) { a = it; e.sprechweise = it }
    T(a.erklaerung, Grau, 15, Modifier.padding(vertical = 10.dp))
    if (a != Sprechweise.ALLES) Karte { Schalter(ton, "Antwortton", "Ein kurzer Doppelton statt der Stimme, wenn etwas geklappt hat.") { ton = it; e.antwortton = it; if (it) Assistent.fertigton() } }
}

@Composable internal fun KalenderSeite() {
    val ctx = LocalContext.current; val k = remember { Kalender(ctx) }
    if (!k.erlaubt()) { Karte { T("Dafür brauche ich zuerst den Zugriff „Kalender lesen“.", Grau, 15); Knopf("Zu den Zugriffen", Modifier.padding(top = 10.dp), Rot, true) { MainActivity.seite = Seite.ZUGRIFFE } }; return }
    val heute = java.time.LocalDate.now()
    val alle = remember { runCatching { k.alle() }.getOrDefault(emptyList()) }
    val anzahl = remember { runCatching { k.termine(heute, heute.plusDays(30)) }.getOrDefault(emptyList()).groupingBy { it.kalender }.eachCount() }
    var wahl by remember { mutableStateOf(Assistent.e.kalenderWahl) }
    T("Eingeschaltete Kalender lese ich dir vor.", Grau, 15)
    if (alle.isEmpty()) Karte(Gelb) { T("Auf diesem Handy ist kein Kalender eingerichtet, den ich lesen kann.", Gelb, 16) }
    else Karte { alle.forEach { e -> val n = anzahl[e.id] ?: 0
        Schalter(wahl[e.id] ?: e.sichtbar, e.name, listOfNotNull(e.konto.ifEmpty { null }, if (n == 1) "1 Termin in 30 Tagen" else "$n Termine in 30 Tagen", if (!e.abgeglichen) "wird nicht synchronisiert" else null).joinToString(", ")) { an -> wahl = wahl + (e.id to an); Assistent.e.kalenderWahl = wahl } } }
    Titel("Es fehlen Termine?")
    Karte { T("Ich sehe nur, was im Kalender von Android steht. Manche Apps, zum Beispiel Proton Kalender, behalten ihre Termine für sich. Bei anderen, etwa Outlook, lässt sich das Weitergeben in der App einschalten. Google-Termine erscheinen, wenn das Konto am Handy angemeldet ist und den Kalender synchronisiert.", Grau, 15) }
}

/** Herunterladen, Fortschritt und Löschen eines Pakets. */
@Composable private fun PaketTeil(p: Paket, weg: () -> Unit) {
    val ctx = LocalContext.current; val s = Pakete.stand[p]
    Pakete.fehler[p]?.let { T(it, Rot, 14, Modifier.padding(top = 6.dp)) }
    if (!p.genugSpeicher(ctx)) T("Dein Handy hat wenig Arbeitsspeicher. Das Modell könnte zu groß sein.", Rot, 14, Modifier.padding(top = 6.dp))
    when {
        s != null -> if (s > 1f) T("Wird ausgepackt, das dauert ein bis zwei Minuten …", Cyan, 15, Modifier.padding(top = 10.dp)) else Balken(s, "Lade")
        p.da(ctx) -> { var sicher by remember { mutableStateOf(false) }; Knopf(if (sicher) "Wirklich löschen?" else "Vom Handy löschen", Modifier.padding(top = 10.dp), Rot, sicher) { if (sicher) { Pakete.loesche(ctx, p); weg() }; sicher = !sicher } }
        else -> Knopf("Herunterladen (${p.groesse / 1_000_000} MB)", Modifier.padding(top = 10.dp), Rot, true) { Pakete.starte(ctx, p) }
    }
}

@Composable internal fun StimmeSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var takt by remember { mutableIntStateOf(0) }; val da = remember(takt, Pakete.stand[Paket.STIMMEN]) { Paket.STIMMEN.da(ctx) }
    var nr by remember { mutableIntStateOf(e.stimme) }; val gilt = if (da) nr else Stimme.THORSTEN
    fun nimm(n: Int) { nr = n; e.stimme = n; Assistent.stimmeBereit() }
    fun probe() = Vorleser.lies(ctx.applicationContext, "Hallo, so klinge ich. Es ist 14:35 Uhr, und morgen werden es 8 Grad.", 1f, gilt)
    T("Alle Stimmen laufen in dieser App, ohne Internet und ohne die Sprachausgabe des Handys.", Grau, 15)
    Titel("Eingebaut")
    Wahl(listOf(Stimme.THORSTEN to "Thorsten"), gilt) { nimm(it); probe() }
    Titel("Natürlichere Stimmen")
    if (da) {
        T("Frauen", Grau, 15); Wahl((0..4).map { it to "${it + 1}" }, gilt) { nimm(it); probe() }
        T("Männer", Grau, 15, Modifier.padding(top = 8.dp)); Wahl((5..9).map { it to "${it - 4}" }, gilt) { nimm(it); probe() }
    }
    Karte {
        T(if (da) "Zehn Stimmen sind geladen" else "Zehn weitere Stimmen", Hell, 18, fett = true)
        T("Klingen natürlicher als Thorsten, brauchen aber etwas länger. Einmal laden, danach geht alles offline.", Grau, 15)
        PaketTeil(Paket.STIMMEN) { Vorleser.stopp(); Stimme.vergissPaket(); takt++ }
    }
    if (da) Karte { var a by remember { mutableStateOf(e.stimmeAntworten) }
        Schalter(a, "Auch für Antworten", "Aus: Antworten spricht Thorsten, weil das am schnellsten geht. Vorgelesen wird immer mit der gewählten Stimme.") { a = it; e.stimmeAntworten = it; Assistent.stimmeBereit() } }
    Knopf(if (Vorleser.laeuft) "Stopp" else "Probe hören", Modifier.padding(top = 10.dp), if (Vorleser.laeuft) Gelb else Cyan) { if (Vorleser.laeuft) Vorleser.stopp() else probe() }
    Vorleser.fehler?.let { T(it, Rot, 15) }
}

@Composable internal fun DiktatSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var takt by remember { mutableIntStateOf(0) }; val da = remember(takt, Pakete.stand[Paket.DIKTAT]) { Paket.DIKTAT.da(ctx) }
    T("Beide Modelle laufen in dieser App, ohne Internet.", Grau, 15)
    Karte { T("Schnell", Hell, 18, fett = true); T("Eingebaut. Zeigt den Text schon, während du sprichst.", Grau, 15) }
    Karte(if (da && e.diktatGenau) Cyan else Linie) {
        var g by remember { mutableStateOf(e.diktatGenau) }
        T("Genau", Hell, 18, fett = true)
        T("Hört jeden fertigen Satz noch einmal und verbessert ihn. Macht vor allem bei Lärm deutlich weniger Fehler.", Grau, 15)
        if (da) Schalter(g, "Benutzen", "Gilt fürs Diktieren in dieser App, mit der Tastatur und in anderen Apps.") { g = it; e.diktatGenau = it }
        PaketTeil(Paket.DIKTAT) { Genau.vergiss(); takt++ }
    }
    Titel("Beim Diktieren sagen")
    Karte { for ((a, b) in listOf("Punkt, Komma, Fragezeichen" to "setzt das Zeichen", "Neue Zeile, neuer Absatz" to "beginnt eine neue Zeile", "Lösche den letzten Satz" to "nimmt ihn wieder weg")) { T("„$a“", Hell, 17); T(b, Grau, 15, Modifier.padding(bottom = 8.dp)) } }
}

@Composable internal fun NachrichtenSeite() { val ctx = LocalContext.current; neuBeimZurueck(); VorleseKarte { ctx.oeffne(it) } }

// ---------- Apps ----------

@Composable internal fun StandardSeite() {
    T("Womit ich etwas öffne. „Automatisch“ heißt: Android entscheidet.", Grau, 15)
    AppArt.entries.forEach { Karte { AppWahl(it) } }
}

@Composable internal fun WetterSeite() = Karte {
    val e = Assistent.e; var ort by remember { mutableStateOf(e.wetterort) }; var gut by remember { mutableStateOf(false) }
    T("Dein Ort", Hell, 18, fett = true); T("Gilt, wenn du beim Fragen keinen Ort nennst. Deinen Standort lese ich nicht aus.", Grau, 15, Modifier.padding(bottom = 8.dp))
    Feld(ort, "z. B. Köln") { ort = it; gut = false }
    Knopf(if (gut) "Gespeichert" else "Speichern", Modifier.padding(top = 10.dp)) { e.wetterort = ort; gut = true }
}

@Composable internal fun AndereSeite() {
    val ctx = LocalContext.current
    Karte {
        T("Stimme", Hell, 18, fett = true); T("Wähle „Simple-Agent Stimme“ als bevorzugtes Modul, dann lesen auch andere Apps damit vor.", Grau, 15)
        Knopf("Sprachausgabe öffnen", Modifier.padding(top = 10.dp)) { ctx.oeffne(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }
    Karte {
        T("Diktat", Hell, 18, fett = true)
        T("Schalte „Simple-Agent Diktat“ als Tastatur ein. Danach kannst du in jeder App über das Tastatur-Symbol dorthin wechseln.", Grau, 15)
        Knopf("Tastaturen öffnen", Modifier.padding(top = 10.dp)) { ctx.oeffne(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        Knopf("Spracheingabe öffnen", Modifier.padding(top = 10.dp)) { ctx.oeffne(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
    }
}

// ---------- Diese App ----------

@Composable internal fun UpdateSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    neuBeimZurueck()
    var info by remember { mutableStateOf<String?>(null) }; var sucht by remember { mutableStateOf(false) }
    Karte {
        T("Installiert: Version ${BuildConfig.VERSION_NAME}", Hell, 18, fett = true)
        val u = Laden.update; val n = Laden.neu
        (n?.let { "Neu: ${it.name}, ${it.groesse / 1_000_000} MB" } ?: info)?.let { T(it, Cyan, 16) }
        Laden.meldung?.let { T(it, Gelb, 15, Modifier.padding(top = 6.dp)) }
        when {
            u != null -> Balken(u, "Lade")
            n == null -> Knopf(if (sucht) "Suche …" else "Nach Updates suchen", Modifier.padding(top = 10.dp), Rot, true, !sucht) {
                sucht = true; Laden.meldung = null
                thread { try { Laden.neu = Updater.suche(); info = if (Laden.neu == null) "Du hast die neueste Version." else null } catch (f: Exception) { info = "Die Suche ging nicht: ${f.message}" } finally { sucht = false } }
            }
            !ctx.packageManager.canRequestPackageInstalls() -> {
                T("Android fragt einmal, ob diese App Updates installieren darf. Danach kommst du hierher zurück.", Grau, 15, Modifier.padding(top = 6.dp))
                Knopf("Installieren erlauben", Modifier.padding(top = 10.dp), Rot, true) { ctx.oeffne(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, ctx.paket)) }
            }
            else -> Knopf("Installieren", Modifier.padding(top = 10.dp), Rot, true) {
                // Wartet noch ein Fenster von Android, dann nur das wieder zeigen.
                val offen = Laden.bestaetigen
                if (offen == null || runCatching { ctx.startActivity(offen) }.isFailure) { Laden.bestaetigen = null; Laden.update = 0f; ctx.startForegroundService(Intent(ctx, UpdateDienst::class.java)) }
            }
        }
    }
    Karte {
        var selbst by remember { mutableStateOf(e.updatesSuchen) }
        Schalter(selbst, "Selbst nachsehen", "Einmal am Tag beim Öffnen der App. Installiert wird nur, wenn du tippst.") { selbst = it; e.updatesSuchen = it }
        var beta by remember { mutableStateOf(e.beta) }
        Schalter(beta, "Beta-Versionen", "Neues früher bekommen, dafür weniger erprobt. Schaltest du das aus, bleibt deine Version, bis eine neuere fertige erscheint.") {
            beta = it; e.beta = it; e.letzteSuche = 0; Laden.neu = null; Laden.meldung = null; Laden.bestaetigen = null; info = null
        }
    }
}

@Composable internal fun SicherungSeite() {
    Titel("Exportieren und importieren")
    SicherungKarte()
    Titel("Verlauf")
    Karte {
        var sicher by remember { mutableStateOf(false) }
        T("${Assistent.verlauf.size} Einträge, höchstens 300 bleiben gespeichert.", Grau, 15)
        Knopf(if (sicher) "Wirklich löschen?" else "Verlauf löschen", Modifier.padding(top = 10.dp), Rot, sicher, Assistent.verlauf.isNotEmpty()) { if (sicher) Assistent.leereVerlauf(); sicher = !sicher }
    }
}
