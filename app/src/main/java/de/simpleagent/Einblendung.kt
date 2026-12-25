package de.simpleagent

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Das kleine Fenster beim Rufen: Pegel, Mitschrift, Rückfragen und die Fragen dieser Runde. Schließt sich von selbst. */
@Composable internal fun Einblendung(zu: () -> Unit) {
    val z = Assistent.zustand
    val davor = remember { Assistent.verlauf.maxOfOrNull { it.nr } ?: 0 }
    val neu = Assistent.verlauf.filter { it.nr > davor }.take(4).reversed()
    var los by remember { mutableStateOf(false) } // Das Laden der Spracherkennung dauert beim ersten Mal kurz.
    var da by remember { mutableStateOf(false) }; var weg by remember { mutableStateOf(false) }
    val ruhig = z == Assistent.Zustand.AUS || z == Assistent.Zustand.WARTET
    LaunchedEffect(Unit) { da = true }
    LaunchedEffect(z, neu.size) { if (!ruhig) los = true else { delay(if (los) 4000 else 15_000); weg = true } }
    LaunchedEffect(weg) { if (weg) { da = false; delay(220); zu() } }

    AnimatedVisibility(da, enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)), exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180))) {
        val farbe by animateColorAsState(farbeVon(z), tween(200), label = "farbe")
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(10.dp).clip(Kante).background(Nacht.copy(alpha = .96f)).drawBehind {
            var y = 0f; while (y < size.height) { drawLine(farbe.copy(alpha = .05f), Offset(0f, y), Offset(size.width, y)); y += 3.dp.toPx() }
        }.border(1.dp, farbe.copy(alpha = .8f), Kante)) {
            Leiste(farbe) { weg = true }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Balken(z, farbe)
                Column(Modifier.weight(1f)) {
                    Glitch(z.text, farbe, lebt = !ruhig)
                    val zeile = Assistent.mitschrift.ifEmpty { when { z == Assistent.Zustand.HOERT && Assistent.offeneFrage != null -> "„Einverstanden“ oder „Nein, bitte nicht“"
                        z == Assistent.Zustand.HOERT && Assistent.zweifel -> "Meintest du mich? Dann sag deinen Befehl"
                        z == Assistent.Zustand.HOERT -> if (neu.isEmpty()) "Sag deinen Befehl" else "Noch etwas?"; !los -> "Einen Moment …"; else -> "" } }
                    // Beim Mitschreiben zählt das Ende des Satzes.
                    if (zeile.isNotEmpty()) T(if (zeile.length > 70) "… " + zeile.takeLast(66) else zeile, Hell, 17, zeilen = 2)
                }
            }
            if (neu.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 170.dp).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                neu.forEach { key(it.nr) { Kurz(it) } }
            }
            Assistent.offeneFrage?.let { Box(Modifier.padding(horizontal = 8.dp)) { Rueckfrage(it) } }
        }
    }
}

/** Warnstreifen, Kennung und Schließen. */
@Composable private fun Leiste(farbe: Color, zu: () -> Unit) = Row(Modifier.fillMaxWidth().height(32.dp).background(farbe.copy(alpha = .10f)), verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.width(54.dp).fillMaxHeight()) {
        clipRect { val b = 7.dp.toPx(); var x = -size.height; while (x < size.width) { drawLine(farbe, Offset(x, size.height), Offset(x + size.height, 0f), b * .55f); x += b * 1.6f } }
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Nacht), startX = size.width * .45f))
    }
    T("SIMPLE-AGENT//LIVE", farbe, 12, Modifier.weight(1f).padding(start = 6.dp), mono = true, weit = .1f, zeilen = 1)
    T("X", Rot, 15, Modifier.clickable(role = Role.Button, onClick = zu).semantics { contentDescription = "Schließen" }.padding(horizontal = 20.dp, vertical = 6.dp), fett = true)
}

/** Eine Frage und ihre Antwort, eng gesetzt. Der volle Text steht im Verlauf der App. */
@Composable private fun Kurz(e: Eintrag) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
    val f = when (e.stand) { Eintrag.Stand.LAEUFT -> Gelb; Eintrag.Stand.WARTET -> Grau; else -> Cyan }
    Box(Modifier.width(2.dp).fillMaxHeight().background(f))
    Column(Modifier.padding(start = 8.dp)) {
        T("> ${e.ich}", f, 13, mono = true, zeilen = 1)
        T(when (e.stand) { Eintrag.Stand.LAEUFT -> e.er.ifEmpty { "Läuft …" }; Eintrag.Stand.WARTET -> "Wartet"; else -> e.er }, if (e.stand == Eintrag.Stand.FERTIG) Hell else f, 16, zeilen = 4)
        if (e.weg.isNotEmpty()) T(e.weg, Rot, 11, mono = true, zeilen = 1)
    }
}

/** Schrift mit versetzten roten und cyanfarbenen Schatten, die ab und zu springen. */
@Composable private fun Glitch(t: String, farbe: Color, lebt: Boolean) {
    var x by remember { mutableFloatStateOf(1.5f) }; var y by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lebt) { while (lebt) { x = 1.5f; y = 0f; delay(Random.nextLong(500, 1500)); repeat(4) { x = Random.nextFloat() * 8 - 4; y = Random.nextFloat() * 3 - 1.5f; delay(45) } } }
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        for ((f, r) in listOf(Rot to 1f, Cyan to -1f)) T(t, f.copy(alpha = .65f), 21, Modifier.offset((x * r).dp, (y * r).dp).clearAndSetSemantics {}, fett = true, weit = .1f)
        T(t, farbe, 21, fett = true, weit = .1f)
    }
}

/** Pegelbalken aus einzelnen Stufen, wie an einem alten Verstärker. */
@Composable private fun Balken(z: Assistent.Zustand, farbe: Color) {
    val lebt = z != Assistent.Zustand.AUS && z != Assistent.Zustand.WARTET
    val zeit = if (!lebt) 0f else rememberInfiniteTransition(label = "b").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "b").value
    val ziel = when (z) { Assistent.Zustand.HOERT -> .15f + .85f * Assistent.pegel; Assistent.Zustand.SPRICHT -> .7f; Assistent.Zustand.DENKT -> .4f; else -> .1f }
    val hoch by animateFloatAsState(ziel, tween(80), label = "h")
    Canvas(Modifier.size(66.dp, 42.dp)) {
        val n = 9; val stufen = 8; val b = size.width / n; val h = size.height / stufen
        for (i in 0 until n) {
            val welle = if (z == Assistent.Zustand.DENKT) (sin(zeit - i * .7f) + 1) / 2 else .45f + .55f * ((sin(zeit * (1 + i % 3) + i * 2.1f) + 1) / 2)
            val an = (hoch * welle * stufen).roundToInt().coerceAtLeast(1)
            for (k in 0 until stufen) drawRect(if (k >= an) farbe.copy(alpha = .10f) else if (k >= stufen - 2) Rot else farbe,
                Offset(i * b, size.height - (k + 1) * h), Size(b * .68f, h * .62f))
        }
    }
}

/** Legt [Einblendung] über alle Apps, wenn das Weckwort fällt. Braucht „Über anderen Apps anzeigen“. */
@SuppressLint("StaticFieldLeak") // Die Ansicht hält nur den Application-Context und verschwindet nach der Antwort.
object Obenauf {
    private class Traeger : SavedStateRegistryOwner, LifecycleOwner {
        val leben = LifecycleRegistry(this); private val c = SavedStateRegistryController.create(this)
        override val lifecycle get() = leben
        override val savedStateRegistry get() = c.savedStateRegistry
        init { c.performRestore(null); leben.currentState = Lifecycle.State.RESUMED }
    }

    private var ansicht: ComposeView? = null
    private var traeger: Traeger? = null
    /** Das Fenster der Assistent-Geste ist schon offen. */
    @Volatile var rufFenster = false

    fun zeige() {
        val ctx = Assistent.ctx
        if (rufFenster || MainActivity.sichtbar || !Assistent.e.einblenden || !Settings.canDrawOverlays(ctx)) return
        androidx.core.content.ContextCompat.getMainExecutor(ctx).execute {
            if (ansicht != null) return@execute
            val t = Traeger()
            val v = ComposeView(ctx).apply { setViewTreeLifecycleOwner(t); setViewTreeSavedStateRegistryOwner(t); setContent { Einblendung(::weg) } }
            // Die App darunter bleibt bedienbar, nur das Fenster selbst nimmt Berührungen.
            val p = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
                .apply { gravity = Gravity.BOTTOM }
            try { ctx.getSystemService(WindowManager::class.java).addView(v, p); ansicht = v; traeger = t }
            catch (f: Exception) { android.util.Log.e("SimpleAgent", "Einblenden", f) } // Das Recht kann gerade entzogen worden sein.
        }
    }

    fun weg() {
        val v = ansicht ?: return; ansicht = null
        traeger?.leben?.currentState = Lifecycle.State.DESTROYED; traeger = null
        runCatching { Assistent.ctx.getSystemService(WindowManager::class.java).removeView(v) }
    }
}
