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
internal val Mono = FontFamily(Font(R.font.share_tech_mono))

/** Abgeschrägte Ecken oben rechts und, bei Karten, unten links. */
private fun ecke(gr: Int, unten: Boolean) = GenericShape { s, _ ->
    val c = gr * s.minDimension.let { minOf(3f, it / (gr * 2f)).coerceAtLeast(.5f) }
    moveTo(0f, 0f); lineTo(s.width - c, 0f); lineTo(s.width, c); lineTo(s.width, s.height)
    if (unten) { lineTo(c, s.height); lineTo(0f, s.height - c) } else lineTo(0f, s.height)
    close()
}
internal val Kante = ecke(12, true)
internal val KnopfKante = ecke(9, false)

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
        i.getStringExtra(SEITE)?.let { n -> Seite.entries.find { it.name == n }?.let { seite = it } }
        val t = when (i.action) { Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(); else -> null }?.take(200_000)
        if (t.isNullOrBlank()) return
        Vorleser.stopp(); if (i.action == Intent.ACTION_PROCESS_TEXT) Blatt.sofort = t else Blatt.text = Blatt.text.ifBlank { Assistent.e.notiz }.let { if (it.isBlank()) t else "$it\n\n$t" }; seite = Seite.TEXT
    }
    override fun onStart() { super.onStart(); sichtbar = true; Updater.taeglich() }
    override fun onStop() { super.onStop(); sichtbar = false }

    companion object { const val SEITE = "seite"; @Volatile var sichtbar = false; private set; internal var seite by mutableStateOf(Seite.START) }
}

// ---------- Bausteine ----------

@Composable internal fun T(t: String, farbe: Color = Hell, gr: Int = 16, m: Modifier = Modifier, fett: Boolean = false, mono: Boolean = false, mitte: Boolean = false, weit: Float = 0f, zeilen: Int = Int.MAX_VALUE) =
    BasicText(t, m, maxLines = zeilen, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TextStyle(color = farbe, fontSize = gr.sp, lineHeight = (gr * 1.3).sp, fontWeight = if (fett) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (mono) Mono else Schrift, textAlign = if (mitte) TextAlign.Center else TextAlign.Start, letterSpacing = weit.em))

@Composable internal fun Titel(t: String) = T("// $t", Cyan, 14, Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() }, mono = true, weit = .06f)

@Composable internal fun Karte(rand: Color = Linie, inhalt: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Kante).background(Flaeche).border(1.dp, rand, Kante).padding(14.dp), content = inhalt)

@Composable internal fun Knopf(t: String, m: Modifier = Modifier, farbe: Color = Cyan, voll: Boolean = false, an: Boolean = true, eng: Boolean = false, tu: () -> Unit) = Box(
    m.heightIn(min = 48.dp).clip(KnopfKante).background(if (voll) farbe.copy(alpha = if (an) 1f else .3f) else Tief).border(1.dp, farbe.copy(alpha = if (an) 1f else .3f), KnopfKante)
        .clickable(an, role = Role.Button, onClick = tu).padding(horizontal = if (eng) 6.dp else 14.dp, vertical = 10.dp), Alignment.Center,
) { T(t.uppercase(), if (voll) Nacht else farbe.copy(alpha = if (an) 1f else .5f), 15, fett = true, mitte = true, weit = .05f) }

/** Strichzeichnungen im 24er-Raster, eine je Zugriff. */
private val Bilder = mapOf(
    "menue" to "M4,6h16M4,12h16M4,18h16",
    "zurueck" to "M15,5l-7,7l7,7",
    "weiter" to "M9,5l7,7l-7,7",
    "schild" to "M12,2l8,3v6c0,6 -4,9 -8,11c-4,-2 -8,-5 -8,-11V5z",
    "blitz" to "M13,2L5,14h6l-1,8l9,-13h-6z",
    "text" to "M4,5h16M12,5v15M8,20h8",
    "zahnrad" to "M12,8a4,4 0 1,0 0.01,0zM12,2v4M12,18v4M2,12h4M18,12h4M5,5l3,3M16,16l3,3M19,5l-3,3M8,16l-3,3",
    "mikrofon" to "M9,3h6v11H9zM5,11a7,7 0 0,0 14,0M12,18v4",
    "chip" to "M7,7h10v10H7zM10,3v4M14,3v4M10,17v4M14,17v4M3,10h4M3,14h4M17,10h4M17,14h4",
    "handy" to "M7,2h10v20H7zM10,19h4",
    "fenster" to "M3,4h18v16H3zM3,9h18M7,14h7",
    "laden" to "M12,3v12M7,10l5,5l5,-5M4,20h16",
    "sicherung" to "M4,3h13l3,3v15H4zM8,3v6h8V3M8,21v-8h8v8",
    "uhrzeit" to "M12,3a9,9 0 1,0 0.01,0zM12,7v5l4,2",
    "tippen" to "M10,12V4a1.5,1.5 0 0,1 3,0v7l5,1.5v4L16,22h-6l-5,-7l2,-1z",
    "teilen" to "M4,12h11M11,8l4,4l-4,4M14,4h6v16h-6",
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

/** Nur das Zeichen, ohne Rahmen. */
@Composable internal fun Symbol(id: String, farbe: Color, gr: Int = 24) = Canvas(Modifier.size(gr.dp)) {
    val g = size.width / 24f; withTransform({ scale(g, g, Offset.Zero) }) { drawPath(Bilder[id] ?: Stecker, farbe, style = Stroke(1.8f)) }
}

/** Symbolfeld mit Leuchten, wie die Zeilen in All Maps. */
@Composable internal fun Zeichen(id: String, farbe: Color) = Canvas(
    Modifier.size(42.dp).clip(KnopfKante).background(Brush.radialGradient(listOf(farbe.copy(alpha = .25f), Color.Transparent))).border(1.dp, farbe.copy(alpha = .8f), KnopfKante)) {
    val g = size.width * .56f / 24f
    withTransform({ translate(size.width * .22f, size.height * .22f); scale(g, g, Offset.Zero) }) { drawPath(Bilder[id] ?: Stecker, farbe, style = Stroke(1.7f)) }
}

@Composable internal fun Schalter(an: Boolean, name: String, erkl: String, tu: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(an, role = Role.Switch, onValueChange = tu).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { T(name, Hell, 18, fett = true); T(erkl, Grau, 15) }
    Hebel(an)
}

@Composable internal fun Hebel(an: Boolean) = Box(Modifier.size(50.dp, 26.dp).background(if (an) Cyan.copy(alpha = .2f) else Tief).border(1.dp, if (an) Cyan else Grau).padding(4.dp), if (an) Alignment.CenterEnd else Alignment.CenterStart) {
    Box(Modifier.size(18.dp).background(if (an) Cyan else Grau))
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

internal fun farbeVon(z: Assistent.Zustand) = when (z) { Assistent.Zustand.AUS -> Grau; Assistent.Zustand.WARTET -> Cyan; Assistent.Zustand.HOERT -> Gelb; else -> Rot }

@Composable internal fun Rueckfrage(f: String) = Karte(Gelb) {
    T("// Darf ich?", Gelb, 14, mono = true); T(f, Hell, 20, fett = true)
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
        Knopf("Ja", Modifier.weight(1f), Gelb, true) { Assistent.beantworte(true) }
        Knopf("Nein", Modifier.weight(1f), Rot) { Assistent.beantworte(false) }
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
@Composable internal fun neuBeimZurueck(): Int {
    var n by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { n++; onPauseOrDispose { } }
    return n
}

@Composable internal fun BefehleSeite() {
    val e = Assistent.e
    var alle by remember { mutableStateOf(e.saetze) }
    var stelle by remember { mutableIntStateOf(-1) } // Bearbeiteter Befehl, -1: neu
    var satz by remember { mutableStateOf("") }
    val schritte = remember { mutableStateListOf(Schritt(Schritt.Art.BEFEHL, "")) }
    fun leer() { stelle = -1; satz = ""; schritte.clear(); schritte += Schritt(Schritt.Art.BEFEHL, "") }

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
}

/** Laufende Downloads überleben den Seitenwechsel. */
internal object Laden { var stand by mutableStateOf<Float?>(null); var fehler by mutableStateOf<String?>(null); var update by mutableStateOf<Float?>(null)
    var neu by mutableStateOf<Updater.Neu?>(null)
    /** Was beim Update gerade los ist, und das Fenster von Android, falls es noch bestätigt werden muss. */
    var meldung by mutableStateOf<String?>(null); var bestaetigen by mutableStateOf<Intent?>(null) }

@Composable internal fun Balken(p: Float, t: String) {
    T("$t ${(p * 100).toInt()} %", Cyan, 14, Modifier.padding(top = 10.dp), mono = true)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).background(Tief)) { Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(Cyan)) }
}

@Composable internal fun AppWahl(a: AppArt) {
    val e = Assistent.e
    var alle by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var offen by remember { mutableStateOf(false) }; var jetzt by remember { mutableStateOf(e.app(a)) }
    LaunchedEffect(Unit) { alle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Assistent.appAuswahl(a) } }
    val name = if (jetzt == null) "Automatisch" else alle?.let { l -> l.find { it.first == jetzt }?.second ?: "Nicht mehr installiert" } ?: "…"
    Column {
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

@Composable internal fun SicherungKarte() = Karte {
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
