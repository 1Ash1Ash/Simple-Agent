package de.simpleagent

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.simpleagent.kern.*
import kotlin.concurrent.thread

private val Nacht = Color(0xFF07070D)
private val Flaeche = Color(0xFF12121C)
private val Gelb = Color(0xFFFCEE0A)
private val Cyan = Color(0xFF00F0FF)
private val Pink = Color(0xFFFF2A6D)
private val Hell = Color(0xFFE8F6F8)
private val Grau = Color(0xFF9AA5B4)

/** Abgeschrägte Ecken oben rechts und unten links. */
private val Kante = GenericShape { s, _ ->
    val c = minOf(s.height * .35f, 34f)
    moveTo(0f, 0f); lineTo(s.width - c, 0f); lineTo(s.width, c); lineTo(s.width, s.height); lineTo(c, s.height); lineTo(0f, s.height - c); close()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val leiste = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(leiste, leiste)
        setContent { Oberflaeche() }
    }
    override fun onStart() { super.onStart(); sichtbar = true }
    override fun onStop() { super.onStop(); sichtbar = false }

    companion object { @Volatile var sichtbar = false; private set }
}

// ---------- Bausteine ----------

@Composable private fun T(t: String, farbe: Color = Hell, gr: Int = 15, m: Modifier = Modifier, fett: Boolean = false, mono: Boolean = false, mitte: Boolean = false) =
    BasicTextAnzeige(t, m, TextStyle(color = farbe, fontSize = gr.sp, lineHeight = (gr * 1.4).sp, fontWeight = if (fett) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif, textAlign = if (mitte) TextAlign.Center else TextAlign.Start))

@Composable private fun BasicTextAnzeige(t: String, m: Modifier, s: TextStyle) = androidx.compose.foundation.text.BasicText(t, m, s)

@Composable private fun Titel(t: String) = T(t.uppercase(), Gelb, 14, Modifier.padding(top = 22.dp, bottom = 8.dp).semantics { heading() }, fett = true, mono = true)

@Composable private fun Karte(rand: Color = Cyan.copy(alpha = .35f), inhalt: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Kante).background(Flaeche).border(1.dp, rand, Kante).padding(14.dp), content = inhalt)

@Composable private fun Knopf(t: String, m: Modifier = Modifier, farbe: Color = Cyan, voll: Boolean = false, an: Boolean = true, tu: () -> Unit) = Box(
    m.heightIn(min = 48.dp).clip(Kante).background(if (voll) farbe else Color.Transparent).border(1.dp, farbe.copy(alpha = if (an) 1f else .3f), Kante)
        .clickable(an, role = Role.Button, onClick = tu).padding(horizontal = 14.dp, vertical = 10.dp), Alignment.Center,
) { T(t, if (voll) Nacht else farbe.copy(alpha = if (an) 1f else .4f), 14, fett = true, mono = true, mitte = true) }

@Composable private fun Feld(wert: String, hinweis: String, m: Modifier = Modifier, geheim: Boolean = false, fertig: (() -> Unit)? = null, neu: (String) -> Unit) = BasicTextField(
    wert, neu, m.fillMaxWidth(), textStyle = TextStyle(Hell, 16.sp), singleLine = true, cursorBrush = SolidColor(Gelb),
    visualTransformation = if (geheim) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(imeAction = if (fertig != null) ImeAction.Send else ImeAction.Done, autoCorrectEnabled = !geheim),
    keyboardActions = if (fertig != null) KeyboardActions(onSend = { fertig() }) else KeyboardActions.Default,
) { innen ->
    Box(Modifier.background(Nacht).border(1.dp, Grau.copy(alpha = .5f)).padding(horizontal = 12.dp, vertical = 14.dp)) {
        if (wert.isEmpty()) T(hinweis, Grau, 16); innen()
    }
}

@Composable private fun <A> Wahl(alle: List<Pair<A, String>>, jetzt: A, farbe: (A) -> Color = { Cyan }, tu: (A) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
    alle.forEach { (w, t) ->
        Knopf(t, Modifier.weight(1f).semantics { selected = w == jetzt }, if (w == jetzt) farbe(w) else Grau, voll = w == jetzt) { tu(w) }
    }
}

// ---------- Seiten ----------

@Composable private fun Oberflaeche() {
    var seite by rememberSaveable_(0)
    val seiten = listOf("Start", "Zugriffe", "Befehle", "KI", "System")
    Column(Modifier.fillMaxSize().background(Nacht).drawBehind {
        // Feine Rasterlinien
        var y = 0f; while (y < size.height) { drawLine(Cyan.copy(alpha = .035f), Offset(0f, y), Offset(size.width, y)); y += 12.dp.toPx() }
    }.safeDrawingPadding()) {
        Column(Modifier.weight(1f).verticalScroll(key(seite) { rememberScrollState() }).padding(horizontal = 16.dp, vertical = 10.dp)) {
            when (seite) { 0 -> Start { seite = 1 }; 1 -> ZugriffeSeite(); 2 -> BefehleSeite(); 3 -> KiSeite(); else -> SystemSeite() }
        }
        Row(Modifier.fillMaxWidth().background(Flaeche)) {
            seiten.forEachIndexed { i, t ->
                Column(Modifier.weight(1f).clickable(role = Role.Tab) { seite = i }.semantics { selected = seite == i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (seite == i) Gelb else Color.Transparent))
                    T(t, if (seite == i) Gelb else Grau, 12, Modifier.padding(vertical = 15.dp), fett = seite == i, mono = true)
                }
            }
        }
    }
}

@Composable private fun rememberSaveable_(a: Int) = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(a) }

@Composable private fun Start(zuZugriffen: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val z = Assistent.zustand; val an = z != Assistent.Zustand.AUS && Dienst.laeuft
    var fehlt by remember { mutableStateOf(false) }
    val recht = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true || ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            fehlt = false; ctx.startForegroundService(Intent(ctx, Dienst::class.java))
        } else fehlt = true
    }
    val puls by rememberInfiniteTransition(label = "p").animateFloat(.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    val farbe = when (z) { Assistent.Zustand.AUS -> Grau; Assistent.Zustand.WARTET -> Cyan; Assistent.Zustand.HOERT -> Gelb; else -> Pink }

    T("SIMPLE-AGENT", Gelb, 26, Modifier.semantics { heading() }, fett = true, mono = true)
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(170.dp).clip(Kante)
        .background(Brush.verticalGradient(listOf(farbe.copy(alpha = .22f), Flaeche))).border(2.dp, farbe.copy(alpha = if (an) puls else .5f), Kante), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
            T(z.text, farbe, 30, fett = true, mono = true)
            T(Assistent.mitschrift.ifEmpty { if (an) "Sag „${Assistent.e.weckwortDatei ?: Assistent.e.weckwort}“ und dann deinen Befehl" else "Das Mikrofon ist aus" }, Hell, 15, Modifier.padding(top = 8.dp), mitte = true)
        }
    }
    Assistent.offeneFrage?.let { f ->
        Karte(Gelb) {
            T(f, Hell, 18, fett = true)
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                Knopf("Ja", Modifier.weight(1f), Gelb, true) { Assistent.beantworte(true) }
                Knopf("Nein", Modifier.weight(1f), Pink) { Assistent.beantworte(false) }
            }
        }
    }
    Knopf(if (an) "Zuhören ausschalten" else "Zuhören einschalten", Modifier.fillMaxWidth(), if (an) Pink else Gelb, !an) {
        if (an) ctx.stopService(Intent(ctx, Dienst::class.java))
        else recht.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(Manifest.permission.RECORD_AUDIO))
    }
    if (fehlt) Karte(Pink) {
        T("Ohne Mikrofon kann ich dich nicht hören. Du kannst es in den App-Einstellungen erlauben.")
        Knopf("App-Einstellungen", Modifier.padding(top = 10.dp)) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
    }

    var text by remember { mutableStateOf("") }
    fun los() { if (text.isNotBlank()) { Assistent.frage(text.trim(), false); text = "" } }
    Titel("Oder tippen")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Feld(text, "z. B. Timer 10 Minuten", Modifier.weight(1f), fertig = ::los) { text = it }
        Knopf("Los", farbe = Gelb, voll = true) { los() }
    }

    Titel("Verlauf")
    if (Assistent.verlauf.isEmpty()) {
        val frei = remember { Zugriffe.FEST.any { Assistent.e.stufe(it) != Stufe.AUS } }
        Karte {
            T(if (frei) "Noch keine Befehle." else "Alle Zugriffe sind noch aus. Gib zuerst frei, was ich darf.")
            if (!frei) Knopf("Zugriffe freigeben", Modifier.padding(top = 10.dp), Gelb) { zuZugriffen() }
        }
    }
    Assistent.verlauf.forEach { Karte { T("${it.zeit}  ${it.ich}", Grau, 13, mono = true); T(it.er, m = Modifier.padding(top = 4.dp)) } }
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
        Karte(if (s == Stufe.AUS) Grau.copy(alpha = .3f) else if (s == Stufe.FRAGEN) Gelb.copy(alpha = .6f) else Cyan.copy(alpha = .7f)) {
            T(z.name, Hell, 17, fett = true); T(z.erklaerung, Grau, 14)
            Wahl(Stufe.entries.map { it to it.name_ }, s, { if (it == Stufe.AUS) Pink else if (it == Stufe.FRAGEN) Gelb else Cyan }) { n ->
                val fehlt = z.systemrechte.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (n != Stufe.AUS && fehlt.isNotEmpty()) { offen = z to n; recht.launch(fehlt.toTypedArray()) } else { e.setze(z, n); s = n }
            }
        }
    }

    Titel("Was darf ich?")
    T("Aus: passiert nie. Fragen: Du bestätigst jedes Mal mit Ja. Erlaubt: läuft sofort.", Grau, 14, Modifier.padding(bottom = 6.dp))
    hinweis?.let { Karte(Pink) { T(it) } }
    Zugriffe.FEST.forEach { Zeile(it) }
    Titel("Deine eigenen Apps")
    if (apps.isEmpty()) T("Noch keine gefunden. Wie du deine selbst programmierten Apps anbindest, steht im Repo unter docs/EIGENE_APPS.md.", Grau, 14)
    apps.forEach { Zeile(it.zugriff) }
}

@Composable private fun BefehleSeite() {
    val e = Assistent.e
    var alle by remember { mutableStateOf(e.saetze) }
    var stelle by remember { mutableIntStateOf(-1) } // Bearbeiteter Befehl, -1: neu
    var satz by remember { mutableStateOf("") }
    val schritte = remember { mutableStateListOf(Schritt(Schritt.Art.BEFEHL, "")) }
    fun leer() { stelle = -1; satz = ""; schritte.clear(); schritte += Schritt(Schritt.Art.BEFEHL, "") }

    Titel(if (stelle < 0) "Neuer Befehl" else "Befehl ändern")
    Karte(Gelb.copy(alpha = .6f)) {
        T("Wenn ich sage", Grau, 13); Feld(satz, "z. B. Gute Nacht") { satz = it }
        T("Ein * steht für freien Text: „suche nach *“. Du kannst * dann auch in den Schritten benutzen.", Grau, 13, Modifier.padding(top = 4.dp, bottom = 10.dp))
        schritte.forEachIndexed { i, s ->
            T("Schritt ${i + 1}", Grau, 13)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Schritt.Art.entries.forEach { a -> Knopf(a.titel, Modifier.semantics { selected = a == s.art }, if (a == s.art) Cyan else Grau, a == s.art) { schritte[i] = s.copy(art = a) } }
            }
            Feld(s.inhalt, s.art.hinweis) { schritte[i] = s.copy(inhalt = it) }
            if (schritte.size > 1) T("Schritt entfernen", Pink, 14, Modifier.clickable { schritte.removeAt(i) }.padding(vertical = 14.dp))
            Spacer(Modifier.height(10.dp))
        }
        val gut = satz.isNotBlank() && satz.trim() != "*" && satz.count { it == '*' } <= 1 && schritte.any { it.inhalt.isNotBlank() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Knopf("+ Schritt", an = schritte.size < 8) { schritte += Schritt(Schritt.Art.BEFEHL, "") }
            Knopf("Speichern", Modifier.weight(1f), Gelb, gut, gut) {
                val neu = EigenerSatz(satz.trim(), schritte.filter { it.inhalt.isNotBlank() }.map { it.copy(inhalt = it.inhalt.trim()) })
                alle = if (stelle < 0) alle + neu else alle.mapIndexed { i, x -> if (i == stelle) neu else x }
                e.saetze = alle; leer()
            }
        }
        if (stelle >= 0) T("Abbrechen", Grau, 14, Modifier.clickable { leer() }.padding(vertical = 14.dp))
    }
    Titel("Gespeichert")
    if (alle.isEmpty()) T("Noch keine eigenen Befehle. Jeder Schritt braucht weiterhin seine Freigabe unter Zugriffe.", Grau, 14)
    alle.forEachIndexed { i, s ->
        Karte {
            T("„${s.satz}“", Hell, 17, fett = true)
            s.schritte.forEach { T("→ ${it.art.titel}: ${it.inhalt}", Grau, 14) }
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                Knopf("Ändern", Modifier.weight(1f)) { stelle = i; satz = s.satz; schritte.clear(); schritte += s.schritte }
                Knopf("Löschen", Modifier.weight(1f), Pink) { alle = alle.filterIndexed { k, _ -> k != i }; e.saetze = alle; leer() }
            }
        }
    }
}

/** Laufende Downloads überleben den Seitenwechsel. */
private object Laden { var stand by mutableStateOf<Float?>(null); var fehler by mutableStateOf<String?>(null); var update by mutableStateOf<Float?>(null) }

@Composable private fun Balken(p: Float, t: String) {
    T("$t ${(p * 100).toInt()} %", Cyan, 14, Modifier.padding(top = 10.dp), mono = true)
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).background(Nacht)) { Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(Gelb)) }
}

@Composable private fun KiSeite() {
    val ctx = androidx.compose.ui.platform.LocalContext.current; val e = Assistent.e
    var art by remember { mutableStateOf(e.helfer) }
    Titel("Eingebaut")
    Karte { T("Schneller Befehlserkenner", Hell, 17, fett = true); T("Winzig, sofort da, komplett offline. Was er nicht sicher kennt, gibt er an den Helfer weiter.", Grau, 14) }
    Titel("Helfer für Schwieriges")
    Wahl(listOf(HelferArt.KEINER to "Keiner", HelferArt.HANDY to "Handy", HelferArt.CLOUD to "Cloud"), art) { art = it; e.helfer = it }
    if (art == HelferArt.HANDY) Karte {
        var da by remember(Laden.stand) { mutableStateOf(HandyModell.da(ctx)) }
        T(HandyModell.NAME, Hell, 17, fett = true)
        T("Läuft nur auf deinem Handy, 1,3 GB. Braucht pro Antwort einige Sekunden und macht mehr Fehler als die Cloud.", Grau, 14)
        if (!HandyModell.genugSpeicher(ctx)) T("Dein Handy hat wenig Arbeitsspeicher. Das Modell könnte zu groß sein.", Pink, 14, Modifier.padding(top = 6.dp))
        Laden.fehler?.let { T(it, Pink, 14, Modifier.padding(top = 6.dp)) }
        val s = Laden.stand
        when {
            s != null -> Balken(s, if (s >= 1f) "Prüfe" else "Lade")
            da -> Knopf("Modell löschen", Modifier.padding(top = 10.dp), Pink) { HandyModell.loesche(ctx); da = false }
            else -> Knopf("Herunterladen (am besten im WLAN)", Modifier.padding(top = 10.dp), Gelb, true) {
                Laden.stand = 0f; Laden.fehler = null; val a = ctx.applicationContext
                thread { try { HandyModell.ladeHerunter(a) { Laden.stand = it } } catch (f: Exception) { Laden.fehler = f.message ?: "Download fehlgeschlagen" } finally { Laden.stand = null } }
            }
        }
    }
    if (art == HelferArt.CLOUD) Karte {
        var k by remember { mutableStateOf("") }; var da by remember { mutableStateOf(e.cloudSchluessel != null) }
        T("Claude", Hell, 17, fett = true)
        T("Versteht freie Sätze und mehrere Schritte. Kostet je Anfrage ein wenig Geld über deinen eigenen API-Schlüssel (console.anthropic.com). Geschickt wird nur der erkannte Satz, kein Ton.", Grau, 14, Modifier.padding(bottom = 10.dp))
        if (da) { T("Schlüssel ist gespeichert.", Cyan, 14); Knopf("Schlüssel löschen", Modifier.padding(top = 10.dp), Pink) { e.cloudSchluessel = null; da = false } }
        else { Feld(k, "sk-ant-…", geheim = true) { k = it }; Knopf("Speichern", Modifier.padding(top = 10.dp), Gelb, true, k.isNotBlank()) { e.cloudSchluessel = k; k = ""; da = e.cloudSchluessel != null } }
        T("Denk daran, „Cloud-KI“ unter Zugriffe freizugeben.", Grau, 14, Modifier.padding(top = 10.dp))
    }
    Titel("Weckwort")
    Karte {
        var w by remember { mutableStateOf(e.weckwort) }; var datei by remember { mutableStateOf(e.weckwortDatei) }; var info by remember { mutableStateOf<String?>(null) }
        fun neu(t: String) { info = t; if (Dienst.laeuft) info = "$t Schalte das Zuhören einmal aus und wieder ein." }
        val waehlen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
            if (u != null) thread {
                val probe = java.io.File(ctx.cacheDir, "probe.onnx")
                val r = try {
                    ctx.contentResolver.openInputStream(u)!!.use { x -> probe.outputStream().use { a ->
                        val b = ByteArray(65536); var n = 0; while (true) { val l = x.read(b); if (l < 0) break; n += l; check(n < 50_000_000) { "Datei zu groß" }; a.write(b, 0, l) } } }
                    WeckwortModell(ctx, probe).close()
                    probe.copyTo(Dienst.datei(ctx), true)
                    val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                    e.weckwortDatei = (name ?: "Eigenes Weckwort").substringBeforeLast('.').replace(Regex("_v?\\d.*$"), "").replace('_', ' ')
                    "Weckwort-Datei übernommen."
                } catch (_: Exception) { "Diese Datei ist kein openWakeWord-Modell (.onnx)." } finally { probe.delete() }
                androidx.core.content.ContextCompat.getMainExecutor(ctx).execute { datei = e.weckwortDatei; neu(r) }
            }
        }
        if (datei == null) {
            T("Als Wort", Hell, 17, fett = true)
            T("Lange, deutsche Wörter gehen am besten. „Computer“ ist getestet; kurze Namen wie „Nova“ werden oft falsch gehört.", Grau, 14, Modifier.padding(bottom = 8.dp))
            Feld(w, "Computer") { w = it }
            Knopf("Speichern", Modifier.padding(top = 10.dp)) { e.weckwort = w; w = e.weckwort; neu("Weckwort ist „$w“.") }
        } else {
            T("Aus Datei: $datei", Hell, 17, fett = true)
            Knopf("Datei entfernen", Modifier.padding(top = 10.dp), Pink) { e.weckwortDatei = null; Dienst.datei(ctx).delete(); datei = null; neu("Es gilt wieder „${e.weckwort}“.") }
        }
        Spacer(Modifier.height(12.dp))
        T("Als Datei", Hell, 17, fett = true)
        T("Eigenes Modell im Format openWakeWord (.onnx). Spart Akku, weil die Spracherkennung bis zum Ruf ganz aus bleibt.", Grau, 14)
        Knopf("Datei auswählen", Modifier.padding(top = 10.dp)) { waehlen.launch(arrayOf("*/*")) }
        info?.let { T(it, Gelb, 14, Modifier.padding(top = 10.dp)) }
    }
}

@Composable private fun SystemSeite() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun oeffne(vararg i: Intent) { for (x in i) try { ctx.startActivity(x); return } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {} }
    val paket = Uri.parse("package:${ctx.packageName}")
    Titel("Im Hintergrund arbeiten")
    Karte {
        T("Über anderen Apps anzeigen", Hell, 17, fett = true)
        T("Nur damit darf ich Apps, Timer und Navigation starten, während du etwas anderes benutzt. Ohne das bekommst du eine Benachrichtigung zum Antippen.", Grau, 14)
        Knopf(if (Settings.canDrawOverlays(ctx)) "Ist erlaubt" else "Erlauben", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, paket), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
    Titel("Für andere Apps benutzen")
    Karte {
        T("Stimme", Hell, 17, fett = true); T("Wähle „Simple-Agent Stimme“ als bevorzugtes Modul, dann lesen auch andere Apps damit vor.", Grau, 14)
        Knopf("Sprachausgabe öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }
    Karte {
        T("Diktat", Hell, 17, fett = true)
        T("Schalte „Simple-Agent Diktat“ als Tastatur ein. Danach kannst du in jeder App über das Tastatur-Symbol dorthin wechseln.", Grau, 14)
        Knopf("Tastaturen öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        Knopf("Spracheingabe öffnen", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
    }
    Titel("Update")
    Karte {
        var neu by remember { mutableStateOf<Updater.Neu?>(null) }; var info by remember { mutableStateOf("Installiert: Version ${BuildConfig.VERSION_NAME}") }; var sucht by remember { mutableStateOf(false) }
        T(info)
        val u = Laden.update; val n = neu
        when {
            u != null -> Balken(u, "Lade")
            n == null -> Knopf(if (sucht) "Suche …" else "Nach Updates suchen", Modifier.padding(top = 10.dp), Gelb, true, !sucht) {
                sucht = true
                thread { try { neu = Updater.suche(); info = neu?.let { "Neu: ${it.name}, ${it.groesse / 1_000_000} MB" } ?: "Du hast die neueste Version (${BuildConfig.VERSION_NAME})." } catch (_: Exception) { info = "GitHub ist nicht erreichbar." } finally { sucht = false } }
            }
            !ctx.packageManager.canRequestPackageInstalls() -> {
                T("Android fragt einmal, ob diese App Updates installieren darf. Danach hier noch einmal suchen.", Grau, 14, Modifier.padding(top = 6.dp))
                Knopf("Installieren erlauben", Modifier.padding(top = 10.dp), Gelb, true) { oeffne(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, paket)); neu = null }
            }
            else -> Knopf("Installieren", Modifier.padding(top = 10.dp), Gelb, true) {
                Laden.update = 0f; val a = ctx.applicationContext
                thread { try { Updater.installiere(a, n) { Laden.update = it } } catch (f: Exception) { info = "Update fehlgeschlagen: ${f.message}" } finally { Laden.update = null } }
            }
        }
    }
}
