package de.simpleagent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriffe

/** Jede Seite hat genau ein Thema. Aufbau wie in All Maps: Startseite, Menü links, dahinter kurze Seiten mit Zurück-Pfeil. */
internal enum class Seite(val titel: String, val symbol: String, val gruppe: String = "") {
    START("Simple-Agent", "mikrofon"),

    ZUGRIFFE("Zugriffe", "schild"),
    BEFEHLE("Eigene Befehle", "blitz"),
    ROUTINEN("Routinen", "uhrzeit"),
    PLAYLISTS("Playlists", "musik"),
    LISTEN("Listen und Gemerktes", "listen"),
    TEXT("Vorlesen und Diktieren", "text"),
    EINSTELLUNGEN("Einstellungen", "zahnrad"),

    WECKWORT("Weckwort", "blitz", "Zuhören"),
    MIKROFON("Mikrofon", "mikrofon", "Zuhören"),
    HINTERGRUND("Im Hintergrund", "handy", "Zuhören"),
    RUFEN("Schnell rufen", "tippen", "Zuhören"),
    KI("KI", "chip", "Verstehen und antworten"),
    ANTWORTEN("Antworten", "nachricht_senden", "Verstehen und antworten"),
    STIMME("Stimme", "lautstaerke", "Verstehen und antworten"),
    DIKTAT("Diktieren", "text", "Verstehen und antworten"),
    NACHRICHTEN("Nachrichten vorlesen", "nachrichten_lesen", "Verstehen und antworten"),
    KALENDER("Kalender", "kalender_lesen", "Apps"),
    STANDARD("Standard-Apps", "apps", "Apps"),
    WETTER("Wetter", "wetter", "Apps"),
    ANDERE("Stimme und Diktat für andere Apps", "teilen", "Apps"),
    UPDATE("Update", "laden", "Diese App"),
    SICHERUNG("Sicherung und Verlauf", "sicherung", "Diese App");

    val eltern get() = if (gruppe.isNotEmpty()) EINSTELLUNGEN else START
}

@Composable internal fun Oberflaeche() {
    var menue by remember { mutableStateOf(false) }
    val seite = MainActivity.seite
    BackHandler(menue || seite != Seite.START) { if (menue) menue = false else MainActivity.seite = seite.eltern }
    Box(Modifier.fillMaxSize().background(Nacht).drawBehind {
        drawRect(Brush.verticalGradient(listOf(Rot.copy(alpha = .07f), Color.Transparent), endY = size.height * .35f))
        var y = 0f; while (y < size.height) { drawLine(Color.White.copy(alpha = .012f), Offset(0f, y), Offset(size.width, y)); y += 3.dp.toPx() }
    }) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (seite == Seite.START) Start { menue = true } else {
                Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tipp("zurueck", "Zurück", Cyan) { MainActivity.seite = seite.eltern }
                    T(seite.titel, Hell, 22, Modifier.weight(1f).semantics { heading() }, fett = true, zeilen = 1)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Linie))
                Column(Modifier.weight(1f).verticalScroll(key(seite) { rememberScrollState() }).padding(horizontal = 16.dp, vertical = 10.dp)) { Inhalt(seite) }
            }
        }
        AnimatedVisibility(menue, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Menü schließen") { menue = false })
        }
        AnimatedVisibility(menue, enter = slideInHorizontally(tween(200)) { -it }, exit = slideOutHorizontally(tween(160)) { -it }) { Menue { menue = false; MainActivity.seite = it } }
    }
}

@Composable private fun Inhalt(s: Seite) = when (s) {
    Seite.START -> {}
    Seite.ZUGRIFFE -> ZugriffeSeite()
    Seite.BEFEHLE -> BefehleSeite()
    Seite.ROUTINEN -> RoutinenKarten()
    Seite.PLAYLISTS -> PlaylistKarten()
    Seite.LISTEN -> ListenSeite()
    Seite.TEXT -> TextSeite()
    Seite.EINSTELLUNGEN -> EinstellungenSeite()
    Seite.WECKWORT -> WeckwortSeite()
    Seite.MIKROFON -> MikrofonSeite()
    Seite.HINTERGRUND -> HintergrundSeite()
    Seite.RUFEN -> RufenSeite()
    Seite.KI -> KiSeite()
    Seite.ANTWORTEN -> AntwortenSeite()
    Seite.STIMME -> StimmeSeite()
    Seite.DIKTAT -> DiktatSeite()
    Seite.NACHRICHTEN -> NachrichtenSeite()
    Seite.KALENDER -> KalenderSeite()
    Seite.STANDARD -> StandardSeite()
    Seite.WETTER -> WetterSeite()
    Seite.ANDERE -> AndereSeite()
    Seite.UPDATE -> UpdateSeite()
    Seite.SICHERUNG -> SicherungSeite()
}

/** Symbol zum Antippen, groß genug für den Daumen. */
@Composable private fun Tipp(symbol: String, name: String, farbe: Color, tu: () -> Unit) =
    Box(Modifier.size(56.dp).clickable(role = Role.Button, onClick = tu).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol, farbe, 26) }

/** Eine Zeile in Menü und Einstellungen: Symbol, Name, was gerade gilt. */
@Composable internal fun Punkt(s: Seite, stand: String, farbe: Color = Cyan, tu: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = tu).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Symbol(s.symbol, farbe)
    Column(Modifier.weight(1f)) { T(s.titel, Hell, 18, fett = true); if (stand.isNotEmpty()) T(stand, Grau, 14, zeilen = 1) }
    Symbol("weiter", Grau, 16)
}

@Composable private fun Menue(zu: (Seite) -> Unit) {
    val e = Assistent.e; val m = Speicher.jetzt
    Column(Modifier.fillMaxHeight().widthIn(max = 330.dp).fillMaxWidth(.86f).background(Flaeche).drawBehind { drawLine(Rot, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }
        .clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Kreuz(Rot, 1f, 40)
            Column { T("SIMPLE-AGENT", Rot, 22, fett = true, weit = .06f); T("Version ${BuildConfig.VERSION_NAME}", Grau, 14) }
        }
        Punkt(Seite.ZUGRIFFE, stand(Seite.ZUGRIFFE), Rot) { zu(Seite.ZUGRIFFE) }
        Titel("Deins")
        for (s in listOf(Seite.BEFEHLE, Seite.ROUTINEN, Seite.PLAYLISTS)) Punkt(s, stand(s)) { zu(s) }
        Titel("Benutzen")
        Punkt(Seite.LISTEN, anzahl(m.listen.values.sumOf { it.size } + m.gemerkt.size, "Eintrag", "Einträge")) { zu(Seite.LISTEN) }
        Punkt(Seite.TEXT, if (e.notiz.isBlank()) "" else "Ein Text liegt bereit") { zu(Seite.TEXT) }
        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(1.dp).background(Linie))
        Punkt(Seite.EINSTELLUNGEN, "Weckwort, KI, Update, Sicherung", Grau) { zu(Seite.EINSTELLUNGEN) }
    }
}

private fun anzahl(n: Int, eins: String, viele: String) = when (n) { 0 -> "Noch nichts"; 1 -> "1 $eins"; else -> "$n $viele" }

/** Was auf einer Seite gerade eingestellt ist, damit man sie dafür nicht öffnen muss. */
internal fun stand(s: Seite): String {
    val e = Assistent.e
    return when (s) {
        Seite.ZUGRIFFE -> Zugriffe.FEST.groupingBy { e.stufe(it) }.eachCount().let { n -> if (n[Stufe.AUS] == Zugriffe.FEST.size) "Noch alle aus" else
            listOfNotNull(n[Stufe.ERLAUBT]?.let { "$it erlaubt" }, n[Stufe.FRAGEN]?.let { "$it fragen" }, n[Stufe.AUS]?.let { "$it aus" }).joinToString() }
        Seite.BEFEHLE -> anzahl(e.saetze.size, "Befehl", "Befehle")
        Seite.ROUTINEN -> anzahl(e.routinen.size, "Routine", "Routinen")
        Seite.PLAYLISTS -> anzahl(e.playlists.size, "Playlist", "Playlists")
        Seite.WECKWORT -> "„${e.rufname}“"
        Seite.MIKROFON -> e.mikrofon.titel
        Seite.HINTERGRUND -> if (fehltHintergrund()) "Hier fehlt noch etwas" else "Eingerichtet"
        Seite.RUFEN -> "Wischgeste, Kachel, App-Symbol"
        Seite.KI -> when (e.helfer) { HelferArt.KEINER -> "Kein Helfer"; HelferArt.HANDY -> "Handy: ${e.handyModell.titel}"; HelferArt.CLOUD -> "Cloud: ${e.cloudModell.titel}" }
        Seite.ANTWORTEN -> "Spricht: ${e.sprechweise.titel}"
        Seite.STIMME -> Stimme.name(if (Paket.STIMMEN.da(Assistent.ctx)) e.stimme else Stimme.THORSTEN)
        Seite.DIKTAT -> if (e.diktatGenau && Paket.DIKTAT.da(Assistent.ctx)) "Genau" else "Schnell"
        Seite.NACHRICHTEN -> if (!Lauscher.erlaubt(Assistent.ctx)) "Aus" else anzahl(e.vorleseApps.size, "App", "Apps")
        Seite.KALENDER -> "Welche ich vorlese"
        Seite.STANDARD -> "Musik, Karten, Uhr, Browser"
        Seite.WETTER -> e.wetterort.ifEmpty { "Kein Ort eingetragen" }
        Seite.UPDATE -> Laden.neu?.let { "Neu: ${it.name.removePrefix("Simple-Agent ")}" } ?: "Version ${BuildConfig.VERSION_NAME}"
        else -> ""
    }
}

internal fun fehltHintergrund(): Boolean { val c = Assistent.ctx
    return !Settings.canDrawOverlays(c) || !c.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName) }

// ---------- Startseite: oben Zustand, in der Mitte der Verlauf, unten die Eingabe ----------

@Composable private fun ColumnScope.Start(menue: () -> Unit) {
    val ctx = LocalContext.current; val z = Assistent.zustand; val an = Dienst.laeuft && z != Assistent.Zustand.AUS
    var fehlt by remember { mutableStateOf(false) }
    var danach by remember { mutableStateOf<String?>(null) } // Wofür das Mikrofon gebraucht wird
    val recht = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            fehlt = false; Assistent.e.sollHoeren = true; ctx.startForegroundService(Intent(ctx, Dienst::class.java).setAction(danach))
        } else fehlt = true
    }
    fun los(aktion: String?) {
        danach = aktion
        recht.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(Manifest.permission.RECORD_AUDIO))
    }
    val takt = neuBeimZurueck()
    var text by remember { mutableStateOf("") }
    fun ab(t: String) { if (t.isNotBlank()) Assistent.frage(t.trim(), false) }

    Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Tipp("menue", "Menü", Cyan, menue)
        T("SIMPLE-AGENT", Rot, 22, Modifier.weight(1f).semantics { heading() }, fett = true, weit = .06f, zeilen = 1)
        Row(Modifier.heightIn(min = 48.dp).toggleable(an, role = Role.Switch) { if (it) los(null) else { Assistent.e.sollHoeren = false; ctx.stopService(Intent(ctx, Dienst::class.java)) } },
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T("Zuhören", if (an) Cyan else Grau, 16, fett = true); Hebel(an) }
    }
    Anzeige(z, an, Assistent.mitschrift.ifEmpty { if (an) "Sag „${Assistent.e.rufname}“ oder tippe hier" else "Tippe hier zum Einschalten" }) { los(Dienst.RUF) }

    Assistent.offeneFrage?.let { Box(Modifier.padding(horizontal = 16.dp)) { Rueckfrage(it) } }

    val liste = rememberLazyListState()
    LaunchedEffect(Assistent.verlauf.firstOrNull()?.nr) { if (liste.firstVisibleItemIndex < 6) liste.animateScrollToItem(0) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), liste, PaddingValues(16.dp, 4.dp, 16.dp, 12.dp)) {
        if (fehlt) item("mikrofon") { Karte(Rot) {
            T("Ohne Mikrofon kann ich dich nicht hören. Du kannst es in den App-Einstellungen erlauben.")
            Knopf("App-Einstellungen", Modifier.padding(top = 10.dp)) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
        } }
        item("zu tun") { key(takt) {
            val keine = Zugriffe.FEST.all { Assistent.e.stufe(it) == Stufe.AUS }
            Column {
                Laden.neu?.let { n -> Hinweiszeile("laden", "Neue Version ${n.name.removePrefix("Simple-Agent ")}", "Antippen zum Installieren", Cyan) { MainActivity.seite = Seite.UPDATE } }
                if (keine) Hinweiszeile("schild", "Alle Zugriffe sind noch aus", "Gib zuerst frei, was ich darf", Rot) { MainActivity.seite = Seite.ZUGRIFFE }
                else if (fehltHintergrund()) Hinweiszeile("handy", "Im Hintergrund fehlt noch etwas", "Sonst höre ich dich dort vielleicht nicht", Gelb) { MainActivity.seite = Seite.HINTERGRUND }
            }
        } }
        if (Assistent.verlauf.isEmpty()) item("leer") { Karte { T("Noch keine Befehle. Probier „Wie spät ist es?“ oder „Was kannst du?“, das geht ohne Freigabe.", Grau) } }
        items(Assistent.verlauf, { it.nr }) { Zeile(it) }
    }

    Box(Modifier.fillMaxWidth().height(1.dp).background(Linie))
    Column(Modifier.fillMaxWidth().background(Flaeche).padding(horizontal = 16.dp, vertical = 10.dp)) {
        val oft = remember(Assistent.verlauf.size) { haeufig() }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { oft.forEach { s ->
            Box(Modifier.heightIn(min = 40.dp).border(1.dp, Grau.copy(alpha = .4f)).clickable(role = Role.Button) { ab(s) }.padding(horizontal = 12.dp), Alignment.Center) { T(s, Hell, 15, zeilen = 1) } } }
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Feld(text, "Oder tippen …", Modifier.weight(1f), fertig = { ab(text); text = "" }) { text = it }
            Knopf("Los", farbe = Rot, voll = true) { ab(text); text = "" }
        }
    }
}

/** Was oft gesagt wird, steht zum Antippen bereit. Anfangs ein paar Vorschläge. */
private fun haeufig(): List<String> {
    val gut = Assistent.verlauf.filter { it.stand == Eintrag.Stand.FERTIG && it.ich != "System" && it.weg.isNotEmpty() && !it.weg.startsWith("Nicht erkannt") && !it.weg.startsWith("Nachfrage") }
    val oft = de.simpleagent.kern.Weckwort.vorschlaege(gut.map { it.ich }, Assistent.e.rufe)
    return (oft + listOf("Wie spät ist es?", "Timer 10 Minuten", "Musik an", "Termine heute", "Was kannst du?")).distinctBy { it.lowercase() }.take(6)
}

/** Etwas, das noch zu tun ist: eine Zeile, die zur richtigen Seite führt. */
@Composable private fun Hinweiszeile(symbol: String, titel: String, was: String, farbe: Color, tu: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Kante).background(Flaeche).border(1.dp, farbe.copy(alpha = .7f), Kante).clickable(role = Role.Button, onClick = tu).padding(horizontal = 14.dp, vertical = 12.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Symbol(symbol, farbe); Column(Modifier.weight(1f)) { T(titel, Hell, 17, fett = true); T(was, Grau, 14) }; Symbol("weiter", Grau, 16)
}

/** Das Fadenkreuz, zugleich das Zeichen der App. */
@Composable private fun Kreuz(farbe: Color, puls: Float, gr: Int) = Canvas(Modifier.size(gr.dp)) {
    val c = center; val r = size.width / 2; val s = 2.dp.toPx()
    drawCircle(farbe, r * .62f, style = Stroke(s)); drawCircle(farbe.copy(alpha = puls), r * .20f)
    drawCircle(farbe.copy(alpha = .35f * puls), r * (.7f + .25f * puls), style = Stroke(s))
    for ((x, y) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) drawLine(farbe, Offset(c.x + x * r * .42f, c.y + y * r * .42f), Offset(c.x + x * r * .95f, c.y + y * r * .95f), s)
}

/** Zeigt, was die App gerade tut, und ist der Knopf zum Sprechen. */
@Composable private fun Anzeige(z: Assistent.Zustand, lebt: Boolean, zeile: String, tu: () -> Unit) {
    val puls = if (!lebt) .5f else rememberInfiniteTransition(label = "p").animateFloat(.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p").value
    val farbe = farbeVon(z)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(Kante).background(Flaeche).background(Brush.horizontalGradient(listOf(farbe.copy(alpha = .20f), Color.Transparent)))
        .border(1.dp, farbe.copy(alpha = .3f + .7f * puls), Kante).clickable(role = Role.Button, onClickLabel = "Sprechen", onClick = tu).semantics { liveRegion = LiveRegionMode.Polite }
        .padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Kreuz(farbe, puls, 60)
        Column(Modifier.weight(1f)) { T(z.text, farbe, 24, fett = true, weit = .1f); T(if (zeile.length > 90) "… " + zeile.takeLast(86) else zeile, Hell, 17, zeilen = 3) }
    }
}
