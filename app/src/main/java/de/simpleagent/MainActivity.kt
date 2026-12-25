package de.simpleagent

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.simpleagent.kern.*
import kotlin.concurrent.thread

// Farben und Formen wie in All Maps ("Neon"): Rot führt, Cyan beschriftet, Gelb heißt "läuft gerade".
internal val Nacht = Color(0xFF07080A)
internal val Flaeche = Color(0xFF0E0F13)
internal val Tief = Color(0xFF14161B)
internal val Rot = Color(0xFFFF3B4E)
internal val Cyan = Color(0xFF2FE6F2)
internal val Gelb = Color(0xFFFCEE0A)
internal val Hell = Color(0xFFE8E6E3)
internal val Grau = Color(0xFF9A9DA4)
internal val Linie = Color(0xFF3A1218)

internal val Schrift = FontFamily(Font(R.font.rajdhani_500, FontWeight.Normal), Font(R.font.rajdhani_600, FontWeight.SemiBold), Font(R.font.rajdhani_700, FontWeight.Bold))
private val Mono = FontFamily(Font(R.font.share_tech_mono))

/** Abgeschrägte Ecken oben rechts und, bei Karten, unten links. */
private fun ecke(gr: Int, unten: Boolean) = GenericShape { s, _ ->
    val c = gr * s.minDimension.let { minOf(3f, it / (gr * 2f)).coerceAtLeast(.5f) }
    moveTo(0f, 0f); lineTo(s.width - c, 0f); lineTo(s.width, c); lineTo(s.width, s.height)
    if (unten) { lineTo(c, s.height); lineTo(0f, s.height - c) } else lineTo(0f, s.height)
    close()
}
internal val Kante = ecke(12, true)
private val KnopfKante = ecke(9, false)

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val leiste = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(leiste, leiste)
        if (b == null) nimm(intent)
        setContent { Oberflaeche() }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); nimm(i) }

    /** Text aus "Teilen" oder dem Textmenü einer anderen App. */
    private fun nimm(i: Intent) {
        val t = when (i.action) { Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(); else -> null }?.take(200_000)
        if (t.isNullOrBlank()) return
        Vorleser.stopp(); if (i.action == Intent.ACTION_PROCESS_TEXT) Blatt.sofort = t else Blatt.text = Blatt.text.ifBlank { Assistent.e.notiz }.let { if (it.isBlank()) t else "$it\n\n$t" }; seite.intValue = 3
    }
    override fun onStart() { super.onStart(); sichtbar = true; Updater.taeglich() }
    override fun onStop() { super.onStop(); sichtbar = false }

    companion object { @Volatile var sichtbar = false; private set; internal val seite = mutableIntStateOf(0) }
}

// ---------- Bausteine ----------

@Composable internal fun T(t: String, farbe: Color = Hell, gr: Int = 16, m: Modifier = Modifier, fett: Boolean = false, mono: Boolean = false, mitte: Boolean = false, weit: Float = 0f, zeilen: Int = Int.MAX_VALUE) =
    BasicText(t, m, maxLines = zeilen, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TextStyle(color = farbe, fontSize = gr.sp, lineHeight = (gr * 1.3).sp, fontWeight = if (fett) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (mono) Mono else Schrift, textAlign = if (mitte) TextAlign.Center else TextAlign.Start, letterSpacing = weit.em))

/** "// Kleine Zeile" in Cyan, darunter der Titel in Rot und ein kurzer Balken. */
@Composable internal fun Kopf(klein: String, t: String) = Column(Modifier.padding(top = 6.dp, bottom = 10.dp)) {
    T("// $klein", Cyan, 13, mono = true, weit = .06f)
    T(t.uppercase(), Rot, 30, Modifier.semantics { heading() }, fett = true, weit = .06f)
    Box(Modifier.padding(top = 4.dp).size(28.dp, 3.dp).background(Rot))
}

@Composable internal fun Titel(t: String) = T("// $t", Cyan, 14, Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() }, mono = true, weit = .06f)

@Composable internal fun Karte(rand: Color = Linie, inhalt: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Kante).background(Flaeche).border(1.dp, rand, Kante).padding(14.dp), content = inhalt)

@Composable internal fun Knopf(t: String, m: Modifier = Modifier, farbe: Color = Cyan, voll: Boolean = false, an: Boolean = true, eng: Boolean = false, tu: () -> Unit) = Box(
    m.heightIn(min = 48.dp).clip(KnopfKante).background(if (voll) farbe.copy(alpha = if (an) 1f else .3f) else Tief).border(1.dp, farbe.copy(alpha = if (an) 1f else .3f), KnopfKante)
        .clickable(an, role = Role.Button, onClick = tu).padding(horizontal = if (eng) 6.dp else 14.dp, vertical = 10.dp), Alignment.Center,
) { T(t.uppercase(), if (voll) Nacht else farbe.copy(alpha = if (an) 1f else .5f), 15, fett = true, mitte = true, weit = .05f) }

/** Strichzeichnungen im 24er-Raster, eine je Zugriff. */
private val Bilder = mapOf(
    "wecker" to "M12,5a8,8 0 1,0 0.01,0zM12,9v4l3,2M5,3L2,6M19,3l3,3",
    "kalender_lesen" to "M4,5h16v16H4zM4,10h16M8,2v5M16,2v5M8,14h8M8,17h5",
    "kalender_schreiben" to "M4,5h16v16H4zM4,10h16M8,2v5M16,2v5M12,12.5v6M9,15.5h6",
    "apps" to "M4,4h6v6H4zM14,4h6v6h-6zM4,14h6v6H4zM14,14h6v6h-6z",
    "lampe" to "M7,3h10v4l-3,4v10h-4V11L7,7zM7,7h10M12,13v3",
    "lautstaerke" to "M3,9h4l5,-4v14l-5,-4H3zM15.5,9a4,4 0 0,1 0,6M18,6a8,8 0 0,1 0,12",
    "musik" to "M9,18V5l11,-2v13M9,18a3,2.5 0 1,1 -6,0a3,2.5 0 1,1 6,0M20,16a3,2.5 0 1,1 -6,0a3,2.5 0 1,1 6,0",
    "navigation" to "M12,2L20,21L12,17L4,21z",
    "wetter" to "M7,18a4,4 0 0,1 0,-8a5.5,5.5 0 0,1 10.5,1.5a3.3,3.3 0 0,1 0,6.5zM16,3v2M21,8h-2M20,4l-1.5,1.5",
    "anrufen" to "M6,3l4,1l1,5l-2.5,1.5a11,11 0 0,0 5,5l1.5,-2.5l5,1l1,4a2,2 0 0,1 -2,2a16,16 0 0,1 -15,-15a2,2 0 0,1 2,-2z",
    "nachricht_senden" to "M3,5h18v12h-10l-5,4v-4H3zM8,11h8",
    "nachrichten_lesen" to "M6,17V11a6,6 0 0,1 12,0v6l2,2H4zM10,21h4",
    "listen" to "M9,6h11M9,12h11M9,18h11M4,5l1,1l2,-2M4,11l1,1l2,-2M4,17l1,1l2,-2",
    "gedaechtnis" to "M12,21v-18M12,5a3.5,3.5 0 0,0 -6.5,1.5a3.5,3.5 0 0,0 -1,6.5a3.5,3.5 0 0,0 3,6a3,3 0 0,0 4.5,-1M12,5a3.5,3.5 0 0,1 6.5,1.5a3.5,3.5 0 0,1 1,6.5a3.5,3.5 0 0,1 -3,6a3,3 0 0,1 -4.5,-1",
    "links" to "M10,14l4,-4M8,11l-3,3a3.5,3.5 0 0,0 5,5l3,-3M16,13l3,-3a3.5,3.5 0 0,0 -5,-5l-3,3",
    "web" to "M12,3a9,9 0 1,0 0.01,0zM3,12h18M12,3c-6,6 -6,12 0,18c6,-6 6,-12 0,-18",
    "cloud" to "M7,19a4.5,4.5 0 0,1 0,-9a6,6 0 0,1 11.5,1.5a3.8,3.8 0 0,1 0,7.5zM12,16v-5M10,13l2,-2l2,2",
).mapValues { androidx.compose.ui.graphics.vector.PathParser().parsePathString(it.value).toPath() }
private val Stecker = androidx.compose.ui.graphics.vector.PathParser().parsePathString("M8,3v5M16,3v5M5,8h14v4a7,7 0 0,1 -14,0zM12,19v3").toPath()

/** Symbolfeld mit Leuchten, wie die Zeilen in All Maps. */
@Composable private fun Zeichen(id: String, farbe: Color) = Canvas(
    Modifier.size(42.dp).clip(KnopfKante).background(Brush.radialGradient(listOf(farbe.copy(alpha = .25f), Color.Transparent))).border(1.dp, farbe.copy(alpha = .8f), KnopfKante)) {
    val g = size.width * .56f / 24f
    withTransform({ translate(size.width * .22f, size.height * .22f); scale(g, g, Offset.Zero) }) { drawPath(Bilder[id] ?: Stecker, farbe, style = Stroke(1.7f)) }
}

@Composable internal fun Schalter(an: Boolean, name: String, erkl: String, tu: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(an, role = Role.Switch, onValueChange = tu).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { T(name, Hell, 18, fett = true); T(erkl, Grau, 15) }
    Box(Modifier.size(50.dp, 26.dp).background(if (an) Cyan.copy(alpha = .2f) else Tief).border(1.dp, if (an) Cyan else Grau).padding(4.dp), if (an) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(18.dp).background(if (an) Cyan else Grau)) }
}

@Composable internal fun Feld(wert: String, hinweis: String, m: Modifier = Modifier, geheim: Boolean = false, fertig: (() -> Unit)? = null, neu: (String) -> Unit) = BasicTextField(
    wert, neu, m.fillMaxWidth(), textStyle = TextStyle(Hell, 17.sp, fontFamily = Schrift), singleLine = true, cursorBrush = SolidColor(Rot),
    visualTransformation = if (geheim) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(imeAction = if (fertig != null) ImeAction.Send else ImeAction.Done, autoCorrectEnabled = !geheim),
    keyboardActions = if (fertig != null) KeyboardActions(onSend = { fertig() }) else KeyboardActions.Default,
) { innen ->
    Box(Modifier.background(Tief).border(1.dp, Grau.copy(alpha = .5f)).padding(horizontal = 12.dp, vertical = 14.dp)) {
        if (wert.isEmpty()) T(hinweis, Grau, 17); innen()
    }
}

@Composable internal fun <A> Wahl(alle: List<Pair<A, String>>, jetzt: A, farbe: (A) -> Color = { Cyan }, tu: (A) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
    alle.forEach { (w, t) ->
        Knopf(t, Modifier.weight(1f).semantics { selected = w == jetzt }, if (w == jetzt) farbe(w) else Grau, voll = w == jetzt, eng = true) { tu(w) }
    }
}

// ---------- Seiten ----------

@Composable private fun Oberflaeche() {
    var seite by MainActivity.seite
    val seiten = listOf("Start", "Zugriffe", "Befehle", "Text", "KI", "System")
    Column(Modifier.fillMaxSize().background(Nacht).drawBehind {
        drawRect(Brush.verticalGradient(listOf(Rot.copy(alpha = .07f), Color.Transparent), endY = size.height * .35f))
        var y = 0f; while (y < size.height) { drawLine(Color.White.copy(alpha = .012f), Offset(0f, y), Offset(size.width, y)); y += 3.dp.toPx() }
    }.safeDrawingPadding()) {
        Column(Modifier.weight(1f).verticalScroll(key(seite) { rememberScrollState() }).padding(horizontal = 16.dp, vertical = 10.dp)) {
            when (seite) { 0 -> Start({ seite = 1 }, { seite = 5 }); 1 -> ZugriffeSeite(); 2 -> BefehleSeite(); 3 -> TextSeite(); 4 -> KiSeite(); else -> SystemSeite() }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Linie))
        Row(Modifier.fillMaxWidth().background(Flaeche)) {
            seiten.forEachIndexed { i, t ->
                Column(Modifier.weight(1f).clickable(role = Role.Tab) { seite = i }.semantics { selected = seite == i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(28.dp, 3.dp).background(if (seite == i) Rot else Color.Transparent))
                    T(t.uppercase(), if (seite == i) Rot else Grau, 14, Modifier.padding(vertical = 15.dp), fett = true, zeilen = 1)
                }
            }
        }
    }
}

internal fun farbeVon(z: Assistent.Zustand) = when (z) { Assistent.Zustand.AUS -> Grau; Assistent.Zustand.WARTET -> Cyan; Assistent.Zustand.HOERT -> Gelb; else -> Rot }

@Composable internal fun Rueckfrage(f: String) = Karte(Gelb) {
    T("// Darf ich?", Gelb, 14, mono = true); T(f, Hell, 20, fett = true)
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
        Knopf("Ja", Modifier.weight(1f), Gelb, true) { Assistent.beantworte(true) }
        Knopf("Nein", Modifier.weight(1f), Rot) { Assistent.beantworte(false) }
    }
}

/** Fadenkreuz im Rahmen: Das Zeichen der App zeigt zugleich, was sie gerade tut. */
@Composable internal fun Anzeige(z: Assistent.Zustand, lebt: Boolean, zeile: String) {
    val puls = if (!lebt) .5f else rememberInfiniteTransition(label = "p").animateFloat(.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p").value
    val farbe = farbeVon(z)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(Kante).background(Flaeche).background(Brush.radialGradient(listOf(farbe.copy(alpha = .20f), Color.Transparent)))
        .border(1.dp, farbe.copy(alpha = .3f + .7f * puls), Kante).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(84.dp)) {
            val c = center; val r = size.width / 2; val s = 2.dp.toPx()
            drawCircle(farbe, r * .62f, style = Stroke(s)); drawCircle(farbe.copy(alpha = puls), r * .20f)
            drawCircle(farbe.copy(alpha = .35f * puls), r * (.7f + .25f * puls), style = Stroke(s))
            for ((x, y) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) drawLine(farbe, Offset(c.x + x * r * .42f, c.y + y * r * .42f), Offset(c.x + x * r * .95f, c.y + y * r * .95f), s)
        }
        T(z.text, farbe, 28, Modifier.padding(top = 8.dp), fett = true, mitte = true, weit = .12f)
        T(zeile, Hell, 17, Modifier.padding(top = 2.dp), mitte = true)
    }
}

@Composable private fun Start(zuZugriffen: () -> Unit, zuSystem: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val z = Assistent.zustand; val an = z != Assistent.Zustand.AUS && Dienst.laeuft
    var fehlt by remember { mutableStateOf(false) }
    var danach by remember { mutableStateOf<String?>(null) } // Wofür das Mikrofon gebraucht wird
    val recht = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            fehlt = false; ctx.startForegroundService(Intent(ctx, Dienst::class.java).setAction(danach))
        } else fehlt = true
    }
    fun los(aktion: String?) {
        danach = aktion
        recht.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(Manifest.permission.RECORD_AUDIO))
    }
    val takt = neuBeimZurueck()
    val stufen = remember(takt, Assistent.verlauf.size) { Zugriffe.FEST.associateWith { Assistent.e.stufe(it) } }

    Kopf("Sprachassistent", "Simple-Agent")
    Laden.neu?.let { n ->
        Karte(Cyan) {
            T("Neue Version ${n.name.removePrefix("Simple-Agent ")} ist da", Hell, 18, fett = true)
            Knopf("Zum Update", Modifier.padding(top = 10.dp)) { zuSystem() }
        }
    }
    Anzeige(z, an, Assistent.mitschrift.ifEmpty { if (an) "Sag „${Assistent.e.weckwortDatei ?: Assistent.e.weckwort}“ und dann deinen Befehl" else "Das Mikrofon ist aus" })
    Assistent.offeneFrage?.let { Rueckfrage(it) }
    Row(Modifier.padding(top = 4.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        Knopf(if (an) "Zuhören aus" else "Zuhören an", Modifier.weight(1f).fillMaxHeight(), Rot, !an) {
            if (an) { Assistent.e.sollHoeren = false; ctx.stopService(Intent(ctx, Dienst::class.java)) } else los(null)
        }
        Knopf("Einmal sprechen", Modifier.weight(1f).fillMaxHeight(), Cyan) { los(Dienst.RUF) }
    }
    if (fehlt) Karte(Rot) {
        T("Ohne Mikrofon kann ich dich nicht hören. Du kannst es in den App-Einstellungen erlauben.")
        Knopf("App-Einstellungen", Modifier.padding(top = 10.dp)) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    }

    var text by remember { mutableStateOf("") }
    fun ab() { if (text.isNotBlank()) { Assistent.frage(text.trim(), false); text = "" } }
    Titel("Oder tippen")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Feld(text, "z. B. Timer 10 Minuten", Modifier.weight(1f), fertig = ::ab) { text = it }
        Knopf("Los", farbe = Rot, voll = true) { ab() }
    }

    val keine = stufen.values.all { it == Stufe.AUS }
    val vorne = !keine && !Settings.canDrawOverlays(ctx)
    val schlaf = !keine && remember(takt) { !ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    if (keine || vorne || schlaf) {
        Titel("Noch einrichten")
        if (keine) Karte { T("Alle Zugriffe sind noch aus. Gib zuerst frei, was ich darf."); Knopf("Zugriffe freigeben", Modifier.padding(top = 10.dp), Rot) { zuZugriffen() } }
        if (vorne) Karte { T("Damit ich Apps und Timer auch starten kann, während du etwas anderes benutzt, fehlt „Über anderen Apps anzeigen“."); Knopf("Einrichten", Modifier.padding(top = 10.dp)) { zuSystem() } }
        if (schlaf) Karte { T("Dein Handy darf mich im Hintergrund zum Stromsparen abschalten. Dann höre ich dich nicht mehr."); Knopf("Beheben", Modifier.padding(top = 10.dp)) { zuSystem() } }
    }

    Titel("Verlauf")
    if (Assistent.verlauf.isEmpty()) Karte { T("Noch keine Befehle. Probier „Wie spät ist es?“ oder „Was kannst du?“, das geht ohne Freigabe.", Grau) }
    var alleZeigen by rememberSaveable { mutableStateOf(false) }
    (if (alleZeigen) Assistent.verlauf else Assistent.verlauf.take(30)).forEach { key(it.nr) { Zeile(it) } }
    if (Assistent.verlauf.size > 30 && !alleZeigen) Knopf("Ältere zeigen", Modifier.padding(top = 6.dp)) { alleZeigen = true }
    if (Assistent.verlauf.isNotEmpty()) {
        var sicher by remember { mutableStateOf(false) }
        T(if (sicher) "Wirklich löschen? Noch einmal tippen." else "Verlauf löschen", if (sicher) Rot else Grau, 15,
            Modifier.clickable(role = Role.Button) { if (sicher) Assistent.leereVerlauf(); sicher = !sicher }.padding(vertical = 14.dp))
    }
}

private val UHR = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
private val TAG = java.time.format.DateTimeFormatter.ofPattern("d.M. HH:mm")

/** Eine Frage im Verlauf, auch wenn sie noch wartet oder läuft. */
@Composable internal fun Zeile(z: Eintrag) = Karte(when (z.stand) { Eintrag.Stand.LAEUFT -> Gelb; Eintrag.Stand.WARTET -> Grau; else -> Linie }) {
    T("${z.zeit.format(if (z.zeit.toLocalDate() == java.time.LocalDate.now()) UHR else TAG)}  ${z.ich}", Cyan, 14, mono = true)
    when (z.stand) {
        Eintrag.Stand.LAEUFT -> T(z.er.ifEmpty { "Läuft …" }, Gelb, 17, Modifier.padding(top = 4.dp), fett = true)
        Eintrag.Stand.WARTET -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T("Wartet", Grau, 17, fett = true)
            T("Entfernen", Rot, 15, Modifier.clickable(role = Role.Button) { Assistent.verwirf(z.nr) }.padding(12.dp))
        }
        else -> { T(z.er, gr = 17, m = Modifier.padding(top = 4.dp)); if (z.weg.isNotEmpty()) T("» ${z.weg}", Rot, 13, Modifier.padding(top = 6.dp), mono = true) }
    }
}

/** Zählt hoch, wenn man aus den Android-Einstellungen zurückkommt, damit Anzeigen stimmen. */
@Composable private fun neuBeimZurueck(): Int {
    var n by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { n++; onPauseOrDispose { } }
    return n
}

@Composable private fun ZugriffeSeite() {
    val ctx = androidx.compose.ui.platform.LocalContext.current; val e = Assistent.e
    var takt by remember { mutableIntStateOf(0) }
    var hinweis by remember { mutableStateOf<String?>(null) }
    var offen by remember { mutableStateOf<Pair<Zugriff, Stufe>?>(null) }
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
        val f = if (s == Stufe.AUS) Grau else if (s == Stufe.FRAGEN) Gelb else Cyan
        Karte(if (s == Stufe.AUS) Linie else f.copy(alpha = .6f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Zeichen(z.id, f)
                Column { T(z.name, Hell, 18, fett = true); T(z.erklaerung, Grau, 15) }
            }
            Wahl(Stufe.entries.filter { it != Stufe.ERLAUBT || !z.immerFragen }.map { it to it.name_ }, s, { if (it == Stufe.AUS) Grau else if (it == Stufe.FRAGEN) Gelb else Cyan }) { n ->
                val fehlt = z.systemrechte.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (n != Stufe.AUS && fehlt.isNotEmpty()) { offen = z to n; recht.launch(fehlt.toTypedArray()) } else { e.setze(z, n); s = n }
            }
        }
    }

    Kopf("Was darf ich?", "Zugriffe")
    T("Aus: passiert nie. Fragen: Du bestätigst jedes Mal, am besten mit „Einverstanden“. Erlaubt: läuft sofort.", Grau, 15, Modifier.padding(bottom = 6.dp))
    hinweis?.let { Karte(Rot) { T(it) } }
    Zugriffe.FEST.forEach { Zeile(it) }
    Titel("Deine eigenen Apps")
    if (apps.isEmpty()) T("Noch keine gefunden. Wie du deine selbst programmierten Apps anbindest, steht im Repo unter docs/EIGENE_APPS.md.", Grau, 15)
    apps.forEach { Zeile(it.zugriff) }
}

@Composable private fun BefehleSeite() {
    val e = Assistent.e
    var alle by remember { mutableStateOf(e.saetze) }
    var stelle by remember { mutableIntStateOf(-1) } // Bearbeiteter Befehl, -1: neu
    var satz by remember { mutableStateOf("") }
    val schritte = remember { mutableStateListOf(Schritt(Schritt.Art.BEFEHL, "")) }
    fun leer() { stelle = -1; satz = ""; schritte.clear(); schritte += Schritt(Schritt.Art.BEFEHL, "") }

    Kopf("Deine eigenen Sätze", "Befehle")
    Titel(if (stelle < 0) "Neuer Befehl" else "Befehl ändern")
    Karte(Rot.copy(alpha = .5f)) {
        T("Wenn ich sage", Grau, 15); Feld(satz, "z. B. Gute Nacht") { satz = it }
        T("Ein * steht für freien Text: „suche nach *“. Du kannst * dann auch in den Schritten benutzen.", Grau, 15, Modifier.padding(top = 4.dp, bottom = 10.dp))
        schritte.forEachIndexed { i, s ->
            T("Schritt ${i + 1}", Grau, 15)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Schritt.Art.entries.forEach { a -> Knopf(a.titel, Modifier.semantics { selected = a == s.art }, if (a == s.art) Cyan else Grau, a == s.art) { schritte[i] = s.copy(art = a) } }
            }
            Feld(s.inhalt, s.art.hinweis) { schritte[i] = s.copy(inhalt = it) }
            if (schritte.size > 1) T("Schritt entfernen", Rot, 14, Modifier.clickable { schritte.removeAt(i) }.padding(vertical = 14.dp))
            Spacer(Modifier.height(10.dp))
        }
        val gut = satz.isNotBlank() && satz.trim() != "*" && satz.count { it == '*' } <= 1 && schritte.any { it.inhalt.isNotBlank() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Knopf("+ Schritt", an = schritte.size < 8) { schritte += Schritt(Schritt.Art.BEFEHL, "") }
            Knopf("Speichern", Modifier.weight(1f), Rot, gut, gut) {
                val neu = EigenerSatz(satz.trim(), schritte.filter { it.inhalt.isNotBlank() }.map { it.copy(inhalt = it.inhalt.trim()) })
                alle = if (stelle < 0) alle + neu else alle.mapIndexed { i, x -> if (i == stelle) neu else x }
                e.saetze = alle; leer()
            }
        }
        if (stelle >= 0) T("Abbrechen", Grau, 15, Modifier.clickable { leer() }.padding(vertical = 14.dp))
    }
    Titel("Gespeichert")
    if (alle.isEmpty()) T("Noch keine eigenen Befehle. Jeder Schritt braucht weiterhin seine Freigabe unter Zugriffe.", Grau, 15)
    alle.forEachIndexed { i, s ->
        Karte {
            T("„${s.satz}“", Hell, 18, fett = true)
            s.schritte.forEach { T("» ${it.art.titel}: ${it.inhalt}", Grau, 15) }
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                Knopf("Ändern", Modifier.weight(1f)) { stelle = i; satz = s.satz; schritte.clear(); schritte += s.schritte }
                Knopf("Löschen", Modifier.weight(1f), Rot) { alle = alle.filterIndexed { k, _ -> k != i }; e.saetze = alle; leer() }
            }
        }
    }
    PlaylistKarten()
    RoutinenKarten()
}

/** Laufende Downloads überleben den Seitenwechsel. */
internal object Laden { var stand by mutableStateOf<Float?>(null); var fehler by mutableStateOf<String?>(null); var update by mutableStateOf<Float?>(null)
    var neu by mutableStateOf<Updater.Neu?>(null)
    /** Was beim Update gerade los ist, und das Fenster von Android, falls es noch bestätigt werden muss. */
    var meldung by mutableStateOf<String?>(null); var bestaetigen by mutableStateOf<Intent?>(null) }

@Composable private fun Balken(p: Float, t: String) {
    T("$t ${(p * 100).toInt()} %", Cyan, 14, Modifier.padding(top = 10.dp), mono = true)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).background(Tief)) { Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(Cyan)) }
}

@Composable private fun KiSeite() {
    val ctx = androidx.compose.ui.platform.LocalContext.current; val e = Assistent.e
    var art by remember { mutableStateOf(e.helfer) }
    Kopf("Wer versteht was?", "KI")
    Titel("Eingebaut")
    Karte { T("Schneller Befehlserkenner", Hell, 18, fett = true); T("Winzig, sofort da, komplett offline. Was er nicht sicher kennt, gibt er an den Helfer weiter.", Grau, 15) }
    Titel("Helfer für Schwieriges")
    Wahl(listOf(HelferArt.KEINER to "Keiner", HelferArt.HANDY to "Handy", HelferArt.CLOUD to "Cloud"), art) { art = it; e.helfer = it }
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
            da -> Knopf("Modell löschen", Modifier.padding(top = 10.dp), Rot) { HandyModell.loesche(ctx, w); da = false }
            else -> Knopf("Herunterladen (am besten im WLAN)", Modifier.padding(top = 10.dp), Rot, true) {
                Laden.stand = 0f; Laden.fehler = null; val a = ctx.applicationContext
                thread { try { HandyModell.ladeHerunter(a, w) { Laden.stand = it }; Assistent.bereite() } catch (f: Exception) { Laden.fehler = f.message ?: "Download fehlgeschlagen" } finally { Laden.stand = null } }
            }
        }
    }
    if (art == HelferArt.CLOUD) Karte {
        var k by remember { mutableStateOf("") }; var da by remember { mutableStateOf(e.cloudSchluessel != null) }
        T("Claude", Hell, 18, fett = true)
        T("Versteht freie Sätze und mehrere Schritte. Kostet je Anfrage ein wenig Geld über deinen eigenen API-Schlüssel (console.anthropic.com). Geschickt wird nur der erkannte Satz, kein Ton. Ist der Zugriff erlaubt, baue ich die Verbindung schon beim Weckwort auf, damit es schneller geht.", Grau, 15)
        var c by remember { mutableStateOf(e.cloudModell) }
        Wahl(CloudModell.entries.map { it to it.titel }, c) { c = it; e.cloudModell = it }
        T(c.erklaerung, Grau, 15, Modifier.padding(vertical = 10.dp))
        if (da) { T("Schlüssel ist gespeichert.", Cyan, 14); Knopf("Schlüssel löschen", Modifier.padding(top = 10.dp), Rot) { e.cloudSchluessel = null; da = false } }
        else { Feld(k, "sk-ant-…", geheim = true) { k = it }; Knopf("Speichern", Modifier.padding(top = 10.dp), Rot, true, k.isNotBlank()) { e.cloudSchluessel = k; k = ""; da = e.cloudSchluessel != null } }
        T("Denk daran, „Cloud-KI“ unter Zugriffe freizugeben.", Grau, 15, Modifier.padding(top = 10.dp))
    }
    Titel("Gesprochene Antworten")
    Karte {
        var a by remember { mutableStateOf(e.sprechweise) }; var ton by remember { mutableStateOf(e.antwortton) }
        Wahl(Sprechweise.entries.map { it to it.titel }, a) { a = it; e.sprechweise = it }
        T(a.erklaerung, Grau, 15, Modifier.padding(vertical = 10.dp))
        if (a != Sprechweise.ALLES) Schalter(ton, "Antwortton", "Ein kurzer Doppelton statt der Stimme, wenn etwas geklappt hat.") { ton = it; e.antwortton = it; if (it) Assistent.fertigton() }
    }
    Titel("Mehrere Fragen")
    Karte {
        var h by remember { mutableStateOf(e.hintereinander) }
        Schalter(h, "Nacheinander fragen", "Nach jeder Frage höre ich 5 Sekunden ohne Weckwort weiter. Die Fragen stehen im Verlauf und laufen der Reihe nach. Was in dieser Zeit gesagt wird, geht auch an den Helfer.") { h = it; e.hintereinander = it }
    }
    Titel("Weckwort")
    Karte {
        var w by remember { mutableStateOf(e.weckwort) }; var datei by remember { mutableStateOf(e.weckwortDatei) }; var info by remember { mutableStateOf<String?>(null) }
        fun neu(t: String) { info = t; if (Dienst.laeuft) info = "$t Schalte das Zuhören einmal aus und wieder ein." }
        val waehlen = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u ->
            if (u.isNotEmpty()) thread {
                val r = WeckwortDatei.uebernimm(ctx, u)
                androidx.core.content.ContextCompat.getMainExecutor(ctx).execute { datei = e.weckwortDatei; neu(r) }
            }
        }
        if (datei == null) {
            T("Als Wort", Hell, 18, fett = true)
            T("Lange, deutsche Wörter gehen am besten. „Computer“ geht am besten, dafür ist ein eigenes kleines Modell eingebaut. Kurze Namen wie „Nova“ werden oft falsch gehört.", Grau, 15, Modifier.padding(bottom = 8.dp))
            Feld(w, "Computer") { w = it }
            Knopf("Speichern", Modifier.padding(top = 10.dp)) { e.weckwort = w; w = e.weckwort; neu("Weckwort ist „$w“.") }
        } else {
            T("Aus Datei: $datei", Hell, 18, fett = true)
            Knopf("Datei entfernen", Modifier.padding(top = 10.dp), Rot) { e.weckwortDatei = null; Dienst.datei(ctx).delete(); datei = null; neu("Es gilt wieder „${e.weckwort}“.") }
        }
        Spacer(Modifier.height(12.dp))
        T("Als Datei", Hell, 18, fett = true)
        T("openWakeWord und LiveKit (.onnx, .tflite) oder microWakeWord (.tflite, wenn vorhanden zusammen mit der .json). Spart Akku, weil die Spracherkennung bis zum Ruf ganz aus bleibt.", Grau, 15)
        Knopf("Datei auswählen", Modifier.padding(top = 10.dp)) { waehlen.launch(arrayOf("*/*")) }
        info?.let { T(it, Gelb, 14, Modifier.padding(top = 10.dp)) }
    }
}

@Composable private fun AppWahl(a: AppArt) {
    val e = Assistent.e
    var alle by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var offen by remember { mutableStateOf(false) }; var jetzt by remember { mutableStateOf(e.app(a)) }
    LaunchedEffect(Unit) { alle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Assistent.appAuswahl(a) } }
    val name = if (jetzt == null) "Automatisch" else alle?.let { l -> l.find { it.first == jetzt }?.second ?: "Nicht mehr installiert" } ?: "…"
    Column(Modifier.padding(top = 14.dp)) {
        T(a.titel, Hell, 18, fett = true); T(a.erklaerung, Grau, 15)
        Knopf(name, Modifier.fillMaxWidth().padding(top = 8.dp), if (jetzt == null) Grau else Cyan) { offen = !offen }
        if (offen) {
            (listOf<Pair<String?, String>>(null to "Automatisch") + alle.orEmpty()).forEach { (p, n) ->
                T((if (p == jetzt) "» " else "") + n, if (p == jetzt) Cyan else Hell, 17, Modifier.fillMaxWidth().clickable(role = Role.Button) { e.setze(a, p); jetzt = p; offen = false }.padding(horizontal = 12.dp, vertical = 13.dp))
            }
            if (alle?.isEmpty() == true) T("Keine passende App gefunden.", Grau, 15, Modifier.padding(12.dp))
        }
    }
}

@Composable private fun SicherungKarte() = Karte {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val haupt = androidx.core.content.ContextCompat.getMainExecutor(ctx)
    var schluessel by remember { mutableStateOf(false) }; var info by remember { mutableStateOf<String?>(null) }
    var bereit by remember { mutableStateOf<Sicherung.Inhalt?>(null) }
    val hinaus = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) { val t = Sicherung.schreibe(ctx, schluessel); thread {
            val r = try { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(t.toByteArray()) }; "Gespeichert." } catch (_: Exception) { "Speichern hat nicht geklappt." }
            haupt.execute { info = r } } }
    }
    val herein = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) thread {
            val r = runCatching { Sicherung.lies(ctx.contentResolver.openInputStream(u)!!.use { String(it.readNBytes_(80_000_000)) }) }
            haupt.execute { bereit = r.getOrNull(); info = if (r.isSuccess) null else "Das ist keine Sicherung von Simple-Agent." } }
    }
    T("Exportieren und importieren", Hell, 18, fett = true)
    T("Einstellungen, Freigaben, eigene Befehle, Standard-Apps, Verlauf und Weckwort-Datei in einer Datei. Das KI-Modell ist zu groß und wird neu geladen.", Grau, 15)
    if (Assistent.e.cloudSchluessel != null) Schalter(schluessel, "API-Schlüssel mitnehmen", "Er steht dann lesbar in der Datei. Gib sie niemandem.") { schluessel = it }
    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
        Knopf("Exportieren", Modifier.weight(1f)) { hinaus.launch("Simple-Agent-${java.time.LocalDate.now()}.json") }
        Knopf("Importieren", Modifier.weight(1f)) { herein.launch(arrayOf("*/*")) }
    }
    bereit?.let { b ->
        T("In der Datei: ${b.text}", Gelb, 15, Modifier.padding(top = 12.dp))
        T("Das ersetzt alles, was jetzt eingestellt ist, auch die Freigaben. Nimm nur Dateien, die du selbst exportiert hast.", Grau, 15)
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
            Knopf("Ersetzen", Modifier.weight(1f), Rot, true) {
                bereit = null; info = "Moment …"
                thread {
                    val r = try { Sicherung.spieleEin(ctx, b).let { if (it.isEmpty()) "Alles übernommen." else "Übernommen. Android muss hier noch gefragt werden für: ${it.joinToString(", ")}. Schalte das unter Zugriffe wieder ein." } }
                        catch (_: Throwable) { "Der Import hat nicht geklappt, die Datei ist beschädigt." }
                    haupt.execute { info = if (Dienst.laeuft) "$r Schalte das Zuhören einmal aus und wieder ein." else r }
                }
            }
            Knopf("Abbrechen", Modifier.weight(1f), Grau) { bereit = null }
        }
    }
    info?.let { T(it, Gelb, 15, Modifier.padding(top = 10.dp)) }
}

/** Liest höchstens [max] Byte. Ab Android 13 gäbe es das fertig. */
internal fun java.io.InputStream.readNBytes_(max: Int): ByteArray {
    val a = java.io.ByteArrayOutputStream(); val b = ByteArray(65536)
    while (true) { val n = read(b); if (n < 0) break; require(a.size() + n <= max) { "Datei zu groß" }; a.write(b, 0, n) }
    return a.toByteArray()
}

@Composable private fun SystemSeite() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun oeffne(vararg i: Intent) { for (x in i) try { ctx.startActivity(x); return } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {} }
    val paket = Uri.parse("package:${ctx.packageName}"); val e = Assistent.e
    neuBeimZurueck()
    Kopf("Handy und App", "System")
    Titel("Im Hintergrund arbeiten")
    Karte {
        T("Über anderen Apps anzeigen", Hell, 18, fett = true)
        T("Nur damit darf ich Apps, Timer und Navigation starten, während du etwas anderes benutzt. Ohne das bekommst du eine Benachrichtigung zum Antippen.", Grau, 15)
        Knopf(if (Settings.canDrawOverlays(ctx)) "Ist erlaubt" else "Erlauben", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, paket), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
    Karte {
        val frei = ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        T("Nicht schlafen legen", Hell, 18, fett = true)
        T("Damit das Handy das Zuhören im Hintergrund nicht zum Stromsparen beendet. Bei Samsung, Xiaomi, Huawei, Oppo und OnePlus stell in den App-Einstellungen außerdem den Akku auf „Nicht eingeschränkt“.", Grau, 15)
        if (!frei) Knopf("Erlauben", Modifier.padding(top = 10.dp), Rot, true) { oeffne(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, paket), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        else T("Ist erlaubt.", Cyan, 15, Modifier.padding(top = 8.dp))
        Knopf("App-Einstellungen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, paket)) }
        remember { Ende.zuletzt(ctx) }?.let { T("Zuletzt vom Handy beendet: $it", Gelb, 14, Modifier.padding(top = 10.dp), mono = true) }
    }
    Karte {
        var ein by remember { mutableStateOf(e.einblenden) }
        Schalter(ein, "Fenster beim Rufen", "Sagst du das Weckwort, erscheint unten ein Fenster über der App, die gerade offen ist. Braucht die Erlaubnis darüber.") { ein = it; e.einblenden = it }
    }
    Titel("Mikrofon")
    Karte {
        var w by remember { mutableStateOf(e.mikrofon) }
        Wahl(MikrofonWahl.entries.map { it to it.titel }, w) { w = it; e.mikrofon = it }
        T(w.erklaerung, Grau, 15, Modifier.padding(top = 10.dp))
        T("Gefunden: " + Mikrofone.alle(ctx).joinToString().ifEmpty { "Handy" }, Cyan, 14, Modifier.padding(top = 10.dp), mono = true)
        Mikrofone.jetzt?.let { T("Hört gerade: $it", Gelb, 14, Modifier.padding(top = 4.dp), mono = true) }
    }
    Karte {
        var d by remember { mutableStateOf(e.hoertDunkel) }
        Schalter(d, "Bei ausgeschaltetem Bildschirm zuhören", "Aus: Das Mikrofon geht mit dem Bildschirm aus und wieder an. Das spart Akku.") { d = it; e.hoertDunkel = it }
    }
    Titel("Nachrichten")
    VorleseKarte { oeffne(it) }
    Titel("Schnell rufen")
    Karte {
        T("Assistent des Handys", Hell, 18, fett = true)
        T("Wähle Simple-Agent als „Digitalen Assistenten“. Dann rufst du mich mit der Wischgeste aus der Ecke oder dem langen Druck, ohne dass das Mikrofon dauernd läuft.", Grau, 15)
        Knopf("Assistent wählen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        T("Es gibt auch eine Kachel für die Schnelleinstellungen. Und halte das App-Symbol gedrückt, dort steht „Sprechen“.", Grau, 15, Modifier.padding(top = 10.dp))
        if (Build.VERSION.SDK_INT >= 33) Knopf("Kachel hinzufügen", Modifier.padding(top = 10.dp)) { Kachel.anbieten(ctx) }
    }
    Titel("Wetter")
    Karte {
        var ort by remember { mutableStateOf(e.wetterort) }; var gut by remember { mutableStateOf(false) }
        T("Dein Ort", Hell, 18, fett = true); T("Gilt, wenn du beim Fragen keinen Ort nennst. Deinen Standort lese ich nicht aus.", Grau, 15, Modifier.padding(bottom = 8.dp))
        Feld(ort, "z. B. Köln") { ort = it; gut = false }
        Knopf(if (gut) "Gespeichert" else "Speichern", Modifier.padding(top = 10.dp)) { e.wetterort = ort; gut = true }
    }
    Titel("Standard-Apps")
    Karte {
        T("Womit ich etwas öffne. „Automatisch“ heißt: Android entscheidet.", Grau, 15)
        AppArt.entries.forEach { AppWahl(it) }
    }
    Titel("Sicherung")
    SicherungKarte()
    Titel("Für andere Apps benutzen")
    Karte {
        T("Stimme", Hell, 18, fett = true); T("Wähle „Simple-Agent Stimme“ als bevorzugtes Modul, dann lesen auch andere Apps damit vor.", Grau, 15)
        Knopf("Sprachausgabe öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }
    Karte {
        T("Diktat", Hell, 18, fett = true)
        T("Schalte „Simple-Agent Diktat“ als Tastatur ein. Danach kannst du in jeder App über das Tastatur-Symbol dorthin wechseln.", Grau, 15)
        Knopf("Tastaturen öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        Knopf("Spracheingabe öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
    }
    Titel("Update")
    Karte {
        var info by remember { mutableStateOf(Laden.neu?.let { "Neu: ${it.name}, ${it.groesse / 1_000_000} MB" } ?: "Installiert: Version ${BuildConfig.VERSION_NAME}") }; var sucht by remember { mutableStateOf(false) }
        T(info)
        Laden.meldung?.let { T(it, Gelb, 15, Modifier.padding(top = 6.dp)) }
        val u = Laden.update; val n = Laden.neu
        when {
            u != null -> Balken(u, "Lade")
            n == null -> Knopf(if (sucht) "Suche …" else "Nach Updates suchen", Modifier.padding(top = 10.dp), Rot, true, !sucht) {
                sucht = true; Laden.meldung = null
                thread { try { Laden.neu = Updater.suche(); info = Laden.neu?.let { "Neu: ${it.name}, ${it.groesse / 1_000_000} MB" } ?: "Du hast die neueste Version (${BuildConfig.VERSION_NAME})." } catch (f: Exception) { info = "Die Suche ging nicht: ${f.message}" } finally { sucht = false } }
            }
            !ctx.packageManager.canRequestPackageInstalls() -> {
                T("Android fragt einmal, ob diese App Updates installieren darf. Danach kommst du hierher zurück.", Grau, 15, Modifier.padding(top = 6.dp))
                Knopf("Installieren erlauben", Modifier.padding(top = 10.dp), Rot, true) { oeffne(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, paket)) }
            }
            else -> Knopf("Installieren", Modifier.padding(top = 10.dp), Rot, true) {
                // Wartet noch ein Fenster von Android, dann nur das wieder zeigen.
                val offen = Laden.bestaetigen
                if (offen == null || runCatching { ctx.startActivity(offen) }.isFailure) { Laden.bestaetigen = null; Laden.update = 0f; ctx.startForegroundService(Intent(ctx, UpdateDienst::class.java)) }
            }
        }
        var selbst by remember { mutableStateOf(e.updatesSuchen) }
        Spacer(Modifier.height(6.dp))
        Schalter(selbst, "Selbst nachsehen", "Einmal am Tag beim Öffnen der App bei GitHub. Installiert wird nur, wenn du tippst.") { selbst = it; e.updatesSuchen = it }
        var beta by remember { mutableStateOf(e.beta) }
        Schalter(beta, "Beta-Versionen", "Neues früher bekommen, dafür weniger erprobt. Schaltest du das aus, bleibt deine Version, bis eine neuere fertige erscheint.") {
            beta = it; e.beta = it; e.letzteSuche = 0; Laden.neu = null; Laden.meldung = null; Laden.bestaetigen = null; info = "Installiert: Version ${BuildConfig.VERSION_NAME}"
        }
    }
}
