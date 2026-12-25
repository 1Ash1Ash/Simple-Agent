package de.simpleagent

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.simpleagent.kern.Routine
import de.simpleagent.kern.Zeit

private val TAGE = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

/** Sätze nach Uhrzeit, auf der Seite "Routinen". */
@Composable internal fun RoutinenKarten() {
    val ctx = LocalContext.current; val e = Assistent.e
    var alle by remember { mutableStateOf(e.routinen) }
    var satz by remember { mutableStateOf("") }; var uhr by remember { mutableStateOf("") }; var tage by remember { mutableStateOf((1..7).toSet()) }; var fehler by remember { mutableStateOf<String?>(null) }
    fun setze(l: List<Routine>) { alle = l.sortedBy { it.uhr }; e.routinen = alle; Routinen.stelle(ctx.applicationContext) }
    Karte {
        T("Läuft von allein zu einer Uhrzeit, als hättest du es gesagt. Auch deine eigenen Befehle gehen, zum Beispiel „Guten Morgen“.", Grau, 15, Modifier.padding(bottom = 8.dp))
        Feld(satz, "z. B. Wie wird das Wetter?") { satz = it }; Spacer(Modifier.height(8.dp)); Feld(uhr, "z. B. 7:30") { uhr = it }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) { TAGE.forEachIndexed { i, t -> val an = i + 1 in tage
            Knopf(t, Modifier.weight(1f).semantics { selected = an }, if (an) Cyan else Grau, an, eng = true) { tage = if (an) tage - (i + 1) else tage + (i + 1) } } }
        fehler?.let { T(it, Rot, 15, Modifier.padding(top = 8.dp)) }
        Knopf("Speichern", Modifier.padding(top = 10.dp), Rot, true, satz.isNotBlank() && uhr.isNotBlank() && tage.isNotEmpty()) {
            val z = Zeit.uhrzeit(uhr.trim()) ?: Zeit.uhrzeit("um ${uhr.trim()} uhr")
            if (z == null) fehler = "Die Uhrzeit verstehe ich nicht. Schreib sie wie 7:30." else { fehler = null; setze(alle + Routine(z, tage, satz.trim())); satz = ""; uhr = "" }
        }
    }
    alle.forEach { r -> key(r) { Karte {
        Schalter(r.an, "${r.uhr}  ${r.satz}", if (r.tage.size == 7) "Jeden Tag" else r.tage.sorted().joinToString { TAGE[it - 1] }) { an -> setze(alle.map { if (it === r) r.copy(an = an) else it }) }
        Knopf("Löschen", Modifier.padding(top = 8.dp), Rot) { setze(alle.filter { it !== r }) }
    } } }
}

/** Eigene Playlists: Name und geteilter Link. */
@Composable internal fun PlaylistKarten() {
    val e = Assistent.e; var alle by remember { mutableStateOf(e.playlists) }
    var name by remember { mutableStateOf("") }; var link by remember { mutableStateOf("") }; var fehler by remember { mutableStateOf<String?>(null) }
    fun setze(m: Map<String, String>) { alle = m; e.playlists = m }
    val ctx = LocalContext.current; var auf by remember { mutableStateOf(false) }
    if (!Lauscher.erlaubt(ctx)) Karte(Gelb) {
        T("Fernbedienung für Spotify", Hell, 18, fett = true)
        T("Damit startet Musik zuverlässig und oft, ohne dass Spotify aufgeht. Android nennt diese Erlaubnis „Zugriff auf Benachrichtigungen“. Gelesen werden sie dadurch nicht, das schaltest du getrennt ein. Ist sie ausgegraut, tippe in den App-Einstellungen oben rechts auf „Eingeschränkte Einstellungen zulassen“.", Grau, 15)
        Knopf("Einschalten", Modifier.padding(top = 10.dp), Gelb, true) { auf = runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.isFailure }
        if (auf) T("Diese Einstellung gibt es auf deinem Handy nicht.", Rot, 15)
    }
    Karte {
        T("Damit „Spiel Playlist Sommer“ genau deine startet: In der Musik-App auf Teilen, Link kopieren, hier einfügen. „Spiel meine Lieblingssongs“ geht bei Spotify ohne Link.", Grau, 15, Modifier.padding(bottom = 8.dp))
        Feld(name, "Name, z. B. Sommer") { name = it }; Spacer(Modifier.height(8.dp)); Feld(link, "Link zur Playlist") { link = it }
        fehler?.let { T(it, Rot, 15, Modifier.padding(top = 8.dp)) }
        Knopf("Speichern", Modifier.padding(top = 10.dp), Rot, true, name.isNotBlank() && link.isNotBlank()) {
            val a = de.simpleagent.kern.Playlists.adresse(link)
            if (a == null) fehler = "Das ist kein Link. Er beginnt mit https://" else { fehler = null; setze(alle + (name.trim() to a)); name = ""; link = "" }
        }
    }
    alle.keys.forEach { n -> key(n) { Karte { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, androidx.compose.ui.Alignment.CenterVertically) { T(n, Hell, 18, Modifier.weight(1f), fett = true); Knopf("Löschen", farbe = Rot) { setze(alle - n) } } } } }
}

/** Welche Apps vorgelesen werden dürfen. */
@Composable internal fun VorleseKarte(oeffne: (Intent) -> Unit) = Karte {
    val ctx = LocalContext.current; val e = Assistent.e
    if (!Lauscher.erlaubt(ctx)) {
        T("„Lies meine Nachrichten vor“ braucht zusätzlich eine Erlaubnis von Android. Ist sie ausgegraut, tippe in den App-Einstellungen oben rechts auf „Eingeschränkte Einstellungen zulassen“.", Grau, 15)
        Knopf("Erlauben", Modifier.padding(top = 10.dp)) { oeffne(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        return@Karte
    }
    T("Nur eingeschaltete Apps werden gelesen. Hier stehen die, die gerade eine Benachrichtigung zeigen.", Grau, 15)
    var an by remember { mutableStateOf(e.vorleseApps) }
    val namen = remember { Lauscher.apps() + e.vorleseApps.map { p -> p to runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) } }.distinctBy { it.first }
    if (namen.isEmpty()) T("Gerade keine da.", Grau, 15, Modifier.padding(top = 6.dp))
    namen.forEach { (p, n) -> Schalter(p in an, n, "") { ja -> an = if (ja) an + p else an - p; e.vorleseApps = an } }
    var sofort by remember { mutableStateOf(e.sofortVorlesen) }
    Schalter(sofort, "Neue sofort vorlesen", "Nur wenn der Zugriff auf „Erlaubt“ steht und das Handy nicht lautlos ist.") { sofort = it; e.sofortVorlesen = it }
}
