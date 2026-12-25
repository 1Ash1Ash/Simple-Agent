package de.simpleagent

import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import de.simpleagent.kern.EigenerSatz
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriffe
import org.json.JSONArray
import org.json.JSONObject

/** Alles, was der Nutzer eingestellt hat, in einer Datei. Modelle sind nicht dabei, die lädt die App neu. */
object Sicherung {
    private const val ART = "simple-agent-sicherung"
    // Bleibt auf dem Gerät: Der Schlüssel ist an den Android-Keystore dieses Handys gebunden, der Rest ist nur Zwischenstand.
    private val NICHT = setOf("cloud", "letzte_suche", "soll_hoeren", "routine_um")

    fun schreibe(ctx: Context, mitSchluessel: Boolean): String {
        val e = Assistent.e
        return JSONObject().put("art", ART).put("version", 1).put("app", BuildConfig.VERSION_NAME)
            .put("einstellungen", JSONObject(e.alles().filterKeys { it !in NICHT }))
            .put("verlauf", Eintrag.zuJson(Assistent.verlauf.toList())).put("merker", Speicher.jetzt.zuJson()).apply {
                Dienst.datei(ctx).takeIf { e.weckwortDatei != null && it.exists() }?.let { put("weckwort_inhalt", Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
                Einsprechen.datei(ctx).takeIf { it.exists() }?.let { put("stimme", Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
                if (mitSchluessel) e.cloudSchluessel?.let { put("cloud_schluessel", it) }
            }.toString(1)
    }

    class Inhalt internal constructor(internal val o: JSONObject) {
        private val s = o.getJSONObject("einstellungen")
        private val saetze = s.optString("saetze").ifEmpty { null }?.let { EigenerSatz.ausJson(it).size } ?: 0
        private val frei = s.keys().asSequence().count { it.startsWith("stufe_") && s.optString(it) != Stufe.AUS.name }
        val text = "Eigene Befehle: $saetze. Freigegebene Zugriffe: $frei. Einträge im Verlauf: ${o.optJSONArray("verlauf")?.length() ?: 0}." +
            (if (o.has("weckwort_inhalt")) " Eigene Weckwort-Datei." else "") + (if (o.has("stimme")) " Eingesprochenes Weckwort." else "") + (if (o.has("cloud_schluessel")) " API-Schlüssel." else "")
    }

    /** Prüft alles, bevor etwas geändert wird. */
    fun lies(t: String): Inhalt = try {
        val o = JSONObject(t); require(o.getString("art") == ART && o.getInt("version") == 1); Inhalt(o)
    } catch (_: Exception) { throw IllegalArgumentException("Das ist keine Sicherung von Simple-Agent.") }

    /** Ersetzt alles Eingestellte. Liefert die Namen der Zugriffe, für die Android hier noch gefragt werden muss. */
    fun spieleEin(ctx: Context, i: Inhalt): List<String> {
        val e = Assistent.e; val s = i.o.getJSONObject("einstellungen")
        // Erst die Datei prüfen: Ist sie kaputt, bleibt alles beim Alten.
        val wort = i.o.optString("weckwort_inhalt").ifEmpty { null }?.let { Base64.decode(it, Base64.NO_WRAP) }
        wort?.let { b -> val p = java.io.File(ctx.cacheDir, "probe.onnx"); try { p.writeBytes(b); WeckwortModell(ctx, p).close() } finally { p.delete() } }
        val stimme = i.o.optString("stimme").ifEmpty { null }?.let { Base64.decode(it, Base64.NO_WRAP) }?.takeIf { Einsprechen.ausBytes(it) != null }
        e.ersetze(s.keys().asSequence().filter { it !in NICHT }.associateWith { s.get(it) }, NICHT)
        if (wort != null) Dienst.datei(ctx).writeBytes(wort) else { e.weckwortDatei = null; Dienst.datei(ctx).delete() }
        Einsprechen.setze(ctx, stimme)
        i.o.optString("cloud_schluessel").ifEmpty { null }?.let { e.cloudSchluessel = it }
        Assistent.ersetzeVerlauf(i.o.optJSONArray("verlauf") ?: JSONArray())
        val m = i.o.optJSONObject("merker")?.let(de.simpleagent.kern.Merker::ausJson) ?: de.simpleagent.kern.Merker(); Speicher.aendere { m }; Routinen.stelle(ctx)
        return Zugriffe.FEST.filter { z -> e.stufe(z) != Stufe.AUS && z.systemrechte.any { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } }
            .onEach { e.setze(it, Stufe.AUS) }.map { it.name }
    }
}
