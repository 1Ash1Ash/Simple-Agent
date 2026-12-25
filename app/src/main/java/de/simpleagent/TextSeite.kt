package de.simpleagent

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import de.simpleagent.kern.Diktattext

/** Der Text der Seite. Kommt auch aus "Teilen" und dem Textmenü anderer Apps. */
internal object Blatt {
    var text by mutableStateOf("")
    /** Markierter Text aus einer anderen App: nur vorlesen, das Blatt bleibt, wie es ist. */
    var sofort by mutableStateOf<String?>(null)
    /** Hängt Diktiertes an, mit Leerzeichen oder neuer Zeile dazwischen. */
    fun haenge(neu: String) { text = if (neu == Diktattext.LOESCHEN) text.dropLast(Diktattext.letzterSatz(text)) else text + Diktattext.abstand(text, neu) + neu }
}

@Composable internal fun TextSeite() {
    val ctx = LocalContext.current; val e = Assistent.e
    var teil by remember { mutableStateOf("") }; var info by remember { mutableStateOf<String?>(null) }
    var tempo by remember { mutableFloatStateOf(e.lesetempo) }
    var diktat by remember { mutableStateOf<Diktat?>(null) }
    val haupt = remember { androidx.core.content.ContextCompat.getMainExecutor(ctx) }

    LaunchedEffect(Unit) { if (Blatt.text.isEmpty()) Blatt.text = e.notiz }
    LaunchedEffect(Blatt.sofort) { Blatt.sofort?.let { Blatt.sofort = null; Vorleser.lies(ctx.applicationContext, it, tempo) } }
    LaunchedEffect(Blatt.text) { kotlinx.coroutines.delay(400); e.notiz = Blatt.text }
    DisposableEffect(Unit) { onDispose { e.notiz = Blatt.text; diktat?.stopp() } }

    fun diktiere() {
        Vorleser.stopp(); info = null
        diktat = Diktat(ctx.applicationContext, true, { t -> haupt.execute { teil = t } }, { t -> haupt.execute { teil = ""; Blatt.haenge(t) } }, { f -> haupt.execute { diktat = null; teil = ""; info = f } })
    }
    val recht = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) diktiere() else info = "Ohne Mikrofon kann ich nichts aufschreiben." }

    val hoert = diktat != null
    Row(Modifier.height(IntrinsicSize.Min).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        Knopf(if (hoert) "Fertig" else "Diktieren", Modifier.weight(1f).fillMaxHeight(), if (hoert) Gelb else Rot, true) {
            if (hoert) diktat?.stopp() else if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) diktiere() else recht.launch(Manifest.permission.RECORD_AUDIO)
        }
        Knopf(if (Vorleser.laeuft) "Stopp" else "Vorlesen", Modifier.weight(1f).fillMaxHeight(), if (Vorleser.laeuft) Gelb else Cyan, true, (Blatt.text.isNotBlank() || Vorleser.laeuft) && !hoert) {
            if (Vorleser.laeuft) Vorleser.stopp() else Vorleser.lies(ctx.applicationContext, Blatt.text, tempo)
        }
    }
    when {
        hoert -> T("// ${teil.ifEmpty { "Ich schreibe mit …" }}", Gelb, 15, Modifier.padding(vertical = 6.dp), mono = true)
        Vorleser.laeuft -> Column(Modifier.padding(bottom = 8.dp)) {
            T(if (Vorleser.nummer == 0) "// Einen Moment …" else "// Satz ${Vorleser.nummer} von ${Vorleser.anzahl}", Cyan, 15, Modifier.padding(vertical = 6.dp), mono = true)
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                Knopf("Zurück", Modifier.weight(1f).fillMaxHeight(), eng = true) { Vorleser.springe(-1) }
                Knopf(if (Vorleser.pause) "Weiter" else "Pause", Modifier.weight(1f).fillMaxHeight(), Gelb, eng = true) { Vorleser.halte(!Vorleser.pause) }
                Knopf("Vor", Modifier.weight(1f).fillMaxHeight(), eng = true) { Vorleser.springe(1) }
            }
        }
    }
    (info ?: Vorleser.fehler)?.let { T(it, Rot, 15, Modifier.padding(vertical = 6.dp)) }
    val hier = if (Vorleser.laeuft) remember(Vorleser.nummer, Blatt.text) { Vorleser.stelle(Blatt.text, Vorleser.nummer) } else null
    val zeigen = remember(hier) { VisualTransformation { t -> TransformedText(if (hier == null || hier.last >= t.length) t else buildAnnotatedString { append(t); addStyle(SpanStyle(Nacht, background = Cyan), hier.first, hier.last + 1) }, OffsetMapping.Identity) } }
    BasicTextField(Blatt.text, { Blatt.text = it }, Modifier.fillMaxWidth(), visualTransformation = zeigen, textStyle = TextStyle(Hell, 19.sp, lineHeight = 26.sp, fontFamily = Schrift), cursorBrush = SolidColor(Rot)) { innen ->
        Box(Modifier.fillMaxWidth().heightIn(min = 240.dp).background(Tief).border(1.dp, if (hoert) Gelb else Grau.copy(alpha = .5f)).padding(14.dp)) {
            if (Blatt.text.isEmpty()) T("Schreib, füge ein oder diktiere. Satzzeichen kommen von selbst.", Grau, 19); innen()
        }
    }
    Row(Modifier.padding(top = 8.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        val da = Blatt.text.isNotBlank()
        Knopf("Kopieren", Modifier.weight(1f).fillMaxHeight(), an = da, eng = true) { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Text", Blatt.text)); info = null }
        Knopf("Teilen", Modifier.weight(1f).fillMaxHeight(), an = da, eng = true) { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Blatt.text), null)) }
        var sicher by remember(Blatt.text) { mutableStateOf(false) }
        Knopf(if (sicher) "Sicher?" else "Leeren", Modifier.weight(1f).fillMaxHeight(), Rot, sicher, da, true) { if (sicher) { Vorleser.stopp(); Blatt.text = "" } else sicher = true }
    }
    Titel("Tempo")
    Wahl(listOf(.8f to "Ruhig", 1f to "Normal", 1.3f to "Flott", 1.7f to "Schnell"), tempo) { tempo = it; e.lesetempo = it; Vorleser.tempo(it) }
    Spacer(Modifier.height(8.dp))
    for (s in listOf(Seite.STIMME, Seite.DIKTAT)) Punkt(s, stand(s)) { MainActivity.seite = s }
    T("Alles läuft in dieser App, ohne Internet und ohne die Sprachfunktionen des Handys. Beim Diktieren kannst du „Punkt“, „Komma“, „Fragezeichen“, „neue Zeile“, „neuer Absatz“ und „lösche den letzten Satz“ sagen. In anderen Apps kannst du Text markieren und im Menü „Vorlesen“ wählen oder Text an Simple-Agent teilen.", Grau, 15, Modifier.padding(top = 14.dp))
}

/** Einkaufsliste, andere Listen und was sich die App merken soll. */
@Composable internal fun ListenSeite() {
    val m = Speicher.jetzt
    @Composable fun Reihe(t: String, weg: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, androidx.compose.ui.Alignment.CenterVertically) {
        T(t, Hell, 17, Modifier.weight(1f)); Knopf("Weg", farbe = Grau, eng = true, tu = weg)
    }
    m.listen.forEach { (n, l) -> Titel(n); Karte { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { d -> Reihe(d) { Speicher.aendere { x -> x.copy(listen = (x.listen + (n to x.listen[n].orEmpty() - d)).filterValues { it.isNotEmpty() }) } } } } } }
    if (m.gemerkt.isNotEmpty()) { Titel("Gemerkt"); Karte { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { m.gemerkt.forEach { d -> Reihe(d) { Speicher.aendere { x -> x.copy(gemerkt = x.gemerkt - d) } } } } } }
    if (m.listen.isEmpty() && m.gemerkt.isEmpty()) T("Noch leer. Sag „Setz Milch auf die Einkaufsliste“ oder „Merk dir, dass das Fahrrad im Keller steht“.", Grau, 17)
}
