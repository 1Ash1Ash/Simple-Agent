package de.simpleagent

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.KeyEvent
import de.simpleagent.kern.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Macht aus einem [Befehl] einen fertigen [Plan]. Ausgeführt wird erst über das Gehirn, nach der Freigabe. */
class Aktionen(private val ctx: Context) {
    private val zone get() = ZoneId.systemDefault()

    private val kalender = Kalender(ctx)

    fun plane(b: Befehl): Plan {
        val z = Zugriffe.fuer(b.aktion) ?: throw Hinweis("Das kann ich nicht.")
        if (z.systemrechte.any { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED })
            throw Hinweis("Android erlaubt mir ${z.name} noch nicht. Öffne die App und tippe den Zugriff noch einmal an.")
        val jetzt = LocalDateTime.now()
        return when (b.aktion) {
            "timer" -> {
                val s = Zeit.dauer(b.zeit) ?: throw Hinweis("Wie lange der Timer laufen soll, habe ich nicht verstanden.")
                val name = b.text.takeIf { it.isNotEmpty() }?.let { " für $it" }.orEmpty()
                Plan(z, "Timer über ${Zeit.sagDauer(s)}$name stellen") {
                    starte(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .apply { if (b.text.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, b.text) }, "Timer über ${Zeit.sagDauer(s)}$name läuft.", "eine Uhr-App", AppArt.UHR)
                }
            }
            "wecker" -> {
                val p = Zeit.zeitpunkt(b.zeit, jetzt); val uhr = p?.uhr ?: throw Hinweis("Die Uhrzeit für den Wecker habe ich nicht verstanden.")
                // Android-Wecker kennen kein Datum, sie klingeln beim nächsten Mal dieser Uhrzeit.
                val tag = if (uhr > jetzt.toLocalTime()) jetzt.toLocalDate() else jetzt.toLocalDate().plusDays(1)
                if (p.tagGenannt && p.tag != tag) throw Hinweis("Wecker gehen nur für die nächsten 24 Stunden. Für später kann ich einen Termin eintragen.")
                val wann = "${Zeit.sag(tag, jetzt.toLocalDate())} um ${Zeit.sag(uhr)}"
                Plan(z, "Wecker für $wann stellen") {
                    starte(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, uhr.hour).putExtra(AlarmClock.EXTRA_MINUTES, uhr.minute)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Wecker für $wann ist gestellt.", "eine Uhr-App", AppArt.UHR)
                }
            }
            "termin_neu" -> termin(z, b, jetzt)
            "termine_lesen" -> {
                val heute = jetzt.toLocalDate()
                val t = b.zeit.lowercase(); val tag = Zeit.nurTag(b.zeit, heute)
                val montag = heute.minusDays(heute.dayOfWeek.value - 1L); val samstag = montag.plusDays(5)
                when {
                    tag != null -> Zeit.sag(tag, heute).let { s -> Plan(z, "Deine Termine für $s vorlesen") { kalender.lies(tag, tag, s) } }
                    Regex("nächste[nr]? termin|als nächstes").containsMatchIn(t) -> Plan(z, "Deinen nächsten Termin vorlesen") { kalender.naechster() }
                    Regex("(?:nächste[rn]?|kommende[rn]?) woche").containsMatchIn(t) -> Plan(z, "Deine Termine der nächsten Woche vorlesen") { kalender.lies(montag.plusDays(7), montag.plusDays(13), "nächste Woche") }
                    "woche" in t && "wochenende" !in t -> Plan(z, "Deine Termine dieser Woche vorlesen") { kalender.lies(heute, montag.plusDays(6), "diese Woche") }
                    "wochenende" in t -> Plan(z, "Deine Termine am Wochenende vorlesen") { kalender.lies(maxOf(heute, samstag), samstag.plusDays(1), "am Wochenende") }
                    else -> Plan(z, "Deine Termine für heute vorlesen") { kalender.lies(heute, heute, "heute") }
                }
            }
            "app_oeffnen" -> {
                val (name, start) = findeApp(b.text) ?: throw Hinweis("Eine App namens ${b.text} finde ich nicht.")
                Plan(z, "$name öffnen") { starte(start, "$name ist offen.", name) }
            }
            "lampe" -> { val an = b.wert != "aus"; Plan(z, "Taschenlampe ${if (an) "an" else "aus"}schalten") { lampe(an) } }
            "lautstaerke" -> laut(z, b.wert)
            "musik" -> if (b.wert == "fortsetzen") {
                // „Weiter“ heißt: Ist sie aus, wieder an. Läuft sie, das nächste Lied.
                if (musik.laeuft()) plane(b.copy(wert = "weiter")) else Plan(z, "Musik fortsetzen") {
                    musik.taste(KeyEvent.KEYCODE_MEDIA_PLAY)
                    if (musik.warte(3_000)) "Musik läuft weiter." else musikAn()
                }
            } else if (b.text.isNotBlank() && b.wert in setOf("", "start")) Plan(z, "${gross(b.text)} spielen") { spiele(b.text) }
            else if (b.wert !in setOf("pause", "weiter", "zurück")) Plan(z, "Musik starten") { if (musik.laeuft()) "Die Musik läuft schon." else musikAn() } else {
                val (taste, was, danach) = when (b.wert) {
                    "pause" -> Triple(KeyEvent.KEYCODE_MEDIA_PAUSE, "Musik anhalten", "Pause.")
                    "weiter" -> Triple(KeyEvent.KEYCODE_MEDIA_NEXT, "Nächstes Lied spielen", "Nächstes Lied.")
                    else -> Triple(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Voriges Lied spielen", "Voriges Lied.")
                }
                Plan(z, was) { musik.taste(taste); danach }
            }
            "navigation" -> {
                val ziel = if (b.text.lowercase() in setOf("hause", "nach hause")) "Zuhause" else b.text
                if (ziel.isBlank()) throw Hinweis("Das Ziel habe ich nicht verstanden.")
                Plan(z, "Route zu $ziel starten") {
                    val q = Uri.encode(ziel)
                    // Nicht jede Karten-App kennt den Navigations-Link von Google, aber alle den Orts-Link.
                    Assistent.e.app(AppArt.KARTEN)?.let { p ->
                        for (l in listOf("google.navigation:q=$q", "geo:0,0?q=$q")) {
                            val i = Intent(Intent.ACTION_VIEW, Uri.parse(l)).setPackage(p)
                            if (i.resolveActivity(ctx.packageManager) != null) return@Plan starte(i, "Route zu $ziel.", "eine Karten-App")
                        }
                    }
                    val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q"))
                    val i = if (maps.resolveActivity(ctx.packageManager) != null) maps else Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))
                    starte(i, "Route zu $ziel.", "eine Karten-App")
                }
            }
            // Android kennt zum Ausschalten nur "den nächsten oder gerade klingelnden". Den Rest zeigt die Uhr-App zur Auswahl.
            "wecker_aus" -> Plan(z, "Den nächsten Wecker ausschalten") {
                starte(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT), "Die Uhr-App schaltet den nächsten Wecker aus.", "eine passende Uhr-App", AppArt.UHR)
            }
            "timer_aus" -> Plan(z, "Timer beenden") {
                val i = Intent("android.intent.action.DISMISS_TIMER") // Erst ab Android 9, ältere Uhren zeigen die Liste.
                if (i.resolveActivity(ctx.packageManager) != null) starte(i, "Die Uhr-App beendet den Timer.", "eine Uhr-App", AppArt.UHR)
                else starte(Intent(AlarmClock.ACTION_SHOW_TIMERS), "Hier sind deine Timer.", "eine passende Uhr-App", AppArt.UHR)
            }
            "wecker_zeigen" -> Plan(z, "Wecker zeigen") { starte(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Hier sind deine Wecker.", "eine Uhr-App", AppArt.UHR) }
            "timer_zeigen" -> Plan(z, "Timer zeigen") { starte(Intent(AlarmClock.ACTION_SHOW_TIMERS), "Hier sind deine Timer.", "eine passende Uhr-App", AppArt.UHR) }
            "wetter" -> {
                val ort = b.text.ifBlank { Assistent.e.wetterort }.ifBlank { throw Hinweis("Für welchen Ort? Sag zum Beispiel: Wetter in Köln. Oder trag deinen Ort in der App unter Einstellungen, Wetter ein.") }
                val heute = jetzt.toLocalDate(); val tag = Zeit.nurTag(b.zeit, heute) ?: heute
                Plan(z, "Das Wetter für $ort abrufen") { WetterQuelle.sag(ort, tag) }
            }
            "anrufen" -> {
                val nummer = b.text.filter { it.isDigit() || it == '+' }.takeIf { n -> n.length >= 3 && b.text.all { it.isDigit() || it in "+ -/()" } }
                val k = if (nummer != null) Kontakt(b.text, nummer) else Kontakte.finde(b.text, kontakte())
                // Notrufe darf nur die Telefon-App selbst wählen. Sie öffnet sich mit der Nummer.
                val i = Intent(if (k.nummer in setOf("110", "112")) Intent.ACTION_DIAL else Intent.ACTION_CALL, Uri.fromParts("tel", k.nummer, null))
                Plan(z, "${k.name} anrufen") { starte(i, "Ich rufe ${k.name} an.", "eine Telefon-App") }
            }
            "nachricht" -> {
                val wer = b.wert.substringBefore("|"); val k = Kontakte.finde(wer, kontakte()); val t = b.text.ifBlank { throw Hinweis("Was ich schreiben soll, habe ich nicht verstanden.") }
                if (b.wert.endsWith("|whatsapp")) Plan(z, "WhatsApp an ${k.name} vorbereiten: $t") {
                    // WhatsApp lässt fremde Apps nichts abschicken, das Senden bleibt beim Nutzer.
                    starte(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${Kontakte.international(k.nummer)}?text=${Uri.encode(t)}")).setPackage("com.whatsapp"), "Tippe in WhatsApp noch auf Senden.", "WhatsApp")
                } else Plan(z, "SMS an ${k.name} schicken: $t") {
                    @Suppress("DEPRECATION") val sms = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.telephony.SmsManager::class.java) else android.telephony.SmsManager.getDefault()
                    try { sms.sendMultipartTextMessage(k.nummer, null, sms.divideMessage(t), null, null) } catch (_: RuntimeException) { throw Hinweis("Die SMS ließ sich nicht schicken.") }
                    "Die SMS an ${k.name} ist unterwegs."
                }
            }
            "nachrichten_lesen" -> {
                val apps = Assistent.e.vorleseApps
                if (!Lauscher.erlaubt(ctx)) throw Hinweis("Dafür fehlt noch eine Erlaubnis von Android. Du findest sie in der App unter Einstellungen, Nachrichten vorlesen.")
                if (apps.isEmpty()) throw Hinweis("Schalte zuerst in der App unter Einstellungen, Nachrichten vorlesen ein, welche Apps ich vorlesen darf.")
                Plan(z, "Deine Benachrichtigungen vorlesen") {
                    val l = Lauscher.texte(apps) ?: throw Hinweis("Ich komme gerade nicht an die Benachrichtigungen. Versuch es gleich noch einmal.")
                    if (l.isEmpty()) "Nichts Neues." else l.take(5).joinToString(" ") { if (it.last() in ".!?") it else "$it." } + if (l.size > 5) " Und ${l.size - 5} weitere." else ""
                }
            }
            "liste_dazu", "liste_weg", "liste_lesen", "liste_leeren" -> liste(z, b)
            "merken" -> { val t = b.text.ifBlank { throw Hinweis("Was soll ich mir merken?") }
                Plan(z, "Mir merken: $t") { Speicher.aendere { it.copy(gemerkt = it.gemerkt + t) }; "Gemerkt." } }
            "erinnern" -> Plan(z, if (b.text.isEmpty()) "Vorlesen, was ich mir gemerkt habe" else "Nachsehen, was ich mir gemerkt habe") {
                val l = if (b.text.isEmpty()) Speicher.jetzt.gemerkt.takeLast(5) else Speicher.jetzt.suche(b.text)
                if (l.isEmpty()) "Dazu habe ich mir nichts gemerkt." else l.joinToString(" ") { if (it.startsWith("dass ")) "Du hast gesagt, $it." else "Du hast gesagt: $it." }
            }
            "vergessen" -> {
                val weg = if (b.text.isEmpty()) Speicher.jetzt.gemerkt else Speicher.jetzt.suche(b.text)
                if (weg.isEmpty()) throw Hinweis("Dazu habe ich mir nichts gemerkt.")
                Plan(z, if (weg.size == 1) "Vergessen: ${weg[0]}" else "${weg.size} gemerkte Dinge vergessen") { Speicher.aendere { it.copy(gemerkt = it.gemerkt - weg.toSet()) }; "Vergessen." }
            }
            else -> throw Hinweis("Das kann ich nicht.")
        }
    }

    private fun kontakte(): List<Kontakt> {
        val p = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        return ctx.contentResolver.query(p, arrayOf("display_name", "data1", "data2", "is_super_primary"), null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(Kontakt(c.getString(0) ?: continue, c.getString(1) ?: continue, c.getInt(2) == android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, c.getInt(3) != 0)) }
        }.orEmpty()
    }

    private fun liste(z: Zugriff, b: Befehl): Plan {
        val n = Merker.liste(b.wert); val da = Speicher.jetzt.listen[n].orEmpty(); val dinge = Merker.teile(b.text); val was = Merker.aufzaehlen(dinge)
        if (b.aktion.endsWith("dazu") || b.aktion.endsWith("weg")) if (dinge.isEmpty()) throw Hinweis("Was genau, habe ich nicht verstanden.")
        return when (b.aktion) {
            "liste_dazu" -> Plan(z, "$was auf die $n setzen") { Speicher.aendere { it.dazu(n, dinge) }; "$was steht auf der $n." }
            "liste_weg" -> {
                val rest = Speicher.jetzt.streiche(n, dinge).listen[n].orEmpty(); val weg = da - rest.toSet()
                if (weg.isEmpty()) throw Hinweis("$was steht nicht auf der $n.")
                Plan(z, "${Merker.aufzaehlen(weg)} von der $n streichen") { Speicher.aendere { it.streiche(n, dinge) }; "${Merker.aufzaehlen(weg)} ist gestrichen." }
            }
            "liste_leeren" -> { if (da.isEmpty()) throw Hinweis("Die $n ist schon leer."); Plan(z, "Die $n mit ${da.size} Einträgen leeren") { Speicher.aendere { it.leere(n) }; "Die $n ist leer." } }
            else -> Plan(z, "Die $n vorlesen") { if (da.isEmpty()) "Die $n ist leer." else "Auf der $n: ${Merker.aufzaehlen(da)}." }
        }
    }

    fun planeSchritt(s: Schritt): Plan {
        val t = s.inhalt.trim()
        return when (s.art) {
            Schritt.Art.LINK -> {
                val u = Uri.parse(t)
                if (u.scheme == null || u.scheme in setOf("file", "content", "intent", "javascript")) throw Hinweis("Der Link in deinem Befehl ist ungültig.")
                Plan(Zugriffe.LINKS, "${u.host ?: u.scheme} öffnen") { starte(Intent(Intent.ACTION_VIEW, u), Gehirn.ERLEDIGT, "eine passende App", AppArt.BROWSER) }
            }
            Schritt.Art.WEB -> {
                val u = runCatching { URL(t) }.getOrNull()?.takeIf { it.protocol in setOf("http", "https") } ?: throw Hinweis("Die Web-Adresse in deinem Befehl ist ungültig.")
                Plan(Zugriffe.WEB, "${u.host} aufrufen") {
                    try {
                        val c = (u.openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
                        val r = c.responseCode; c.disconnect()
                        if (r in 200..399) Gehirn.ERLEDIGT else "${u.host} meldet Fehler $r."
                    } catch (_: java.io.IOException) { "${u.host} ist nicht erreichbar." }
                }
            }
            else -> throw IllegalArgumentException()
        }
    }

    /**
     * Android lässt Apps aus dem Hintergrund nichts öffnen, außer mit "Über anderen Apps anzeigen".
     * Fehlt das Recht, kommt eine Benachrichtigung zum Antippen statt einer falschen Erfolgsmeldung.
     */
    private fun starte(i: Intent, gut: String, wer: String, art: AppArt? = null): String {
        // Die gewählte App nur, wenn sie noch da ist und das kann. Sonst entscheidet Android.
        art?.let { Assistent.e.app(it) }?.let { p -> i.setPackage(p); if (i.resolveActivity(ctx.packageManager) == null) i.setPackage(null) }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i.resolveActivity(ctx.packageManager) == null) throw Hinweis("Dafür fehlt $wer auf dem Handy.")
        if (MainActivity.sichtbar || Settings.canDrawOverlays(ctx)) {
            return try { ctx.startActivity(i); gut } catch (_: Exception) { throw Hinweis("Android hat das nicht zugelassen.") }
        }
        val pi = PendingIntent.getActivity(ctx, gut.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ctx.getSystemService(NotificationManager::class.java).notify(3, Notification.Builder(ctx, Assistent.KANAL_FRAGE)
            .setSmallIcon(R.drawable.ic_mic).setContentTitle("Zum Ausführen antippen").setContentText(gut).setContentIntent(pi).setAutoCancel(true).build())
        throw Hinweis("Tippe zum Ausführen auf die Benachrichtigung.")
    }

    private fun gross(t: String) = t.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    // ---------- Musik ----------

    private val musik = Musik(ctx)
    private fun appName(p: String) = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault("Die Musik-App")
    /** Die gewählte Musik-App, sonst Spotify, sonst die zuletzt benutzte oder die einzige. */
    private fun musikApp(): String? {
        fun da(p: String) = ctx.packageManager.getLaunchIntentForPackage(p) != null
        return Assistent.e.app(AppArt.MUSIK)?.takeIf(::da) ?: Playlists.SPOTIFY.takeIf(::da) ?: musik.letzteApp()?.takeIf(::da) ?: auswahl(AppArt.MUSIK).singleOrNull()?.first
    }
    private val tipp get() = if (Lauscher.erlaubt(ctx)) "" else " Zuverlässiger wird es mit der Fernbedienung, die du in der App unter Playlists einschaltest."

    private fun musikAn(): String {
        val p = musikApp(); val start = p?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
        return when (musik.spieleWeiter(p, start?.let { i -> { starte(i, "Musik startet.", appName(p)) } })) {
            Musik.Ergebnis.STUMM -> throw Hinweis(if (p == null) "Ich finde keine Musik-App. Wähle sie in der App unter Standard-Apps aus." else "${appName(p)} spielt nicht los. Starte dort einmal ein Lied von Hand, dann geht es." + tipp)
            else -> "Musik läuft."
        }
    }

    /** Sagt ehrlich, was herausgekommen ist. */
    private fun wunsch(name: String, p: String?, bitte: (android.media.session.MediaController.TransportControls) -> Unit, oeffne: () -> Unit): String {
        val app = p?.let(::appName) ?: "Die Musik-App"
        return when (musik.wuensche(p, bitte, oeffne)) {
            Musik.Ergebnis.WUNSCH -> "$name läuft."
            Musik.Ergebnis.IRGENDWAS -> throw Hinweis("$app spielt, hat $name aber vielleicht nicht angenommen.$tipp")
            Musik.Ergebnis.STUMM -> throw Hinweis("$app ist offen, spielt aber nicht los. Tippe dort auf Abspielen.$tipp")
        }
    }

    private fun playlist(adresse: String, name: String): String {
        val spotify = adresse.startsWith("spotify:"); val p = if (spotify) Playlists.SPOTIFY else null
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(adresse)).setPackage(p)
        return wunsch(name, p, { it.playFromUri(Uri.parse(adresse.removeSuffix(":play")), null) }) { starte(i, "$name startet.", if (spotify) "Spotify" else "eine passende App") }
    }

    private fun spiele(titel: String): String {
        Playlists.finde(titel, Assistent.e.playlists)?.let { (n, a) -> return playlist(a, n) }
        val p = musikApp()
        if (Playlists.lieblinge(titel) && p == Playlists.SPOTIFY) return playlist(Playlists.LIEBLINGE, "Deine Lieblingsmusik")
        val liste = Playlists.name(titel); val suche = liste ?: titel
        val i = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(android.app.SearchManager.QUERY, suche)
            .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, if (liste != null) "vnd.android.cursor.item/playlist" else "vnd.android.cursor.item/*")
        if (liste != null) i.putExtra("android.intent.extra.playlist", liste)
        // Kann die App keine Wünsche, entscheidet Android, welche es kann.
        val kann = p?.takeIf { Intent(i).setPackage(it).resolveActivity(ctx.packageManager) != null }
        return wunsch(if (liste != null) "Playlist ${gross(liste)}" else gross(titel), kann, { it.playFromSearch(suche, i.extras) }) {
            starte(i.setPackage(kann), "${gross(suche)} startet.", "eine Musik-App, die Wünsche annimmt,") }
    }

    /** Apps, die für [a] infrage kommen: Paketname und Name. */
    fun auswahl(a: AppArt): List<Pair<String, String>> {
        val pm = ctx.packageManager
        fun fenster(i: Intent) = pm.queryIntentActivities(i, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }
        val l = when (a) {
            AppArt.MUSIK -> fenster(Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)) +
                pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0).map { it.activityInfo.packageName } + fenster(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
            AppArt.KARTEN -> fenster(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=Berlin"))) + fenster(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=Berlin")))
            AppArt.UHR -> fenster(Intent(AlarmClock.ACTION_SET_ALARM)) + fenster(Intent(AlarmClock.ACTION_SET_TIMER))
            AppArt.BROWSER -> fenster(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE))
        }
        return l.distinct().filter { it != ctx.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { it to pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.sortedBy { it.second.lowercase() }
    }

    // ---------- Kalender ----------

    private fun termin(z: Zugriff, b: Befehl, jetzt: LocalDateTime): Plan {
        val p = Zeit.zeitpunkt(b.zeit, jetzt) ?: throw Hinweis("Wann der Termin ist, habe ich nicht verstanden.")
        val titel = b.text.replaceFirstChar { it.uppercase() }.ifBlank { throw Hinweis("Wie der Termin heißt, habe ich nicht verstanden.") }
        val (id, kalender) = schreibbar() ?: throw Hinweis("Auf dem Handy ist kein Kalender eingerichtet.")
        val wann = Zeit.sag(p.tag, jetzt.toLocalDate()) + (p.uhr?.let { " um ${Zeit.sag(it)}" } ?: ", ganztägig")
        return Plan(z, "Termin $titel, $wann, eintragen") {
            val w = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, id); put(CalendarContract.Events.TITLE, titel)
                val uhr = p.uhr
                if (uhr == null) {
                    // Ganztägige Termine verlangt Android in UTC.
                    put(CalendarContract.Events.ALL_DAY, 1); put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                    put(CalendarContract.Events.DTSTART, p.tag.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                    put(CalendarContract.Events.DTEND, p.tag.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                } else {
                    val s = p.tag.atTime(uhr).atZone(zone).toInstant().toEpochMilli()
                    put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                    put(CalendarContract.Events.DTSTART, s); put(CalendarContract.Events.DTEND, s + 3_600_000)
                }
            }
            if (ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, w) == null) throw Hinweis("Der Kalender hat den Termin nicht angenommen.")
            "$titel ist eingetragen, $wann, im Kalender $kalender."
        }
    }

    private fun schreibbar(): Pair<Long, String>? = ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
        arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME),
        "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${CalendarContract.Calendars.VISIBLE} = 1", null,
        "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID}")?.use { if (it.moveToFirst()) it.getLong(0) to (it.getString(1) ?: "") else null }

    // ---------- Apps ----------

    private fun findeApp(gesagt: String): Pair<String, Intent>? {
        fun k(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val g = k(gesagt); if (g.isEmpty()) return null
        if (g == "einstellungen") return "Einstellungen" to Intent(Settings.ACTION_SETTINGS)
        val pm = ctx.packageManager
        val alle = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.loadLabel(pm).toString() to it.activityInfo }
        val a = alle.find { k(it.first) == g }
            ?: alle.filter { k(it.first).let { n -> n.length >= 3 && (n.startsWith(g) || g.startsWith(n)) } }.minByOrNull { kotlin.math.abs(k(it.first).length - g.length) }
            ?: alle.filter { g.length >= 4 && g in k(it.first) }.minByOrNull { it.first.length }
            ?: alle.filter { g.length >= 5 }.minByOrNull { Weckwort.abstand(k(it.first), g) }?.takeIf { Weckwort.abstand(k(it.first), g) <= g.length / 4 }
        if (a != null) return a.first to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(a.second.packageName, a.second.name)).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        // Namen, die auf jedem Handy anders heißen
        return when (g) {
            "kamera" -> "Kamera" to Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "wlan", "wlaneinstellungen", "wifi" -> "WLAN" to Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
            "bluetooth", "bluetootheinstellungen" -> "Bluetooth" to Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "akkueinstellungen", "energiesparen" -> "Akku" to Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "browser", "internet" -> "Browser" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
            "taschenrechner", "rechner" -> "Rechner" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
            "kalender" -> "Kalender" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
            "galerie", "fotos" -> "Fotos" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
            else -> null
        }
    }

    // ---------- Gerät ----------

    private fun lampe(an: Boolean): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: throw Hinweis("Dieses Handy hat keine Taschenlampe.")
        return try { cm.setTorchMode(id, an); if (an) "Licht ist an." else "Licht ist aus." } catch (_: Exception) { throw Hinweis("Die Lampe wird gerade von einer anderen App benutzt.") }
    }

    private fun laut(z: Zugriff, wert: String): Plan {
        val am = ctx.getSystemService(AudioManager::class.java); val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s); val ist = am.getStreamVolume(s); val stufe = maxOf(1, max / 8)
        val (ziel, was) = when (wert) {
            "lauter" -> minOf(max, ist + stufe) to "Lauter stellen"
            "leiser" -> maxOf(0, ist - stufe) to "Leiser stellen"
            "stumm" -> 0 to "Ton ausschalten"
            else -> wert.toIntOrNull()?.takeIf { it in 0..100 }?.let { Math.round(max * it / 100f) to "Lautstärke auf $it Prozent stellen" }
                ?: throw Hinweis("Welche Lautstärke du willst, habe ich nicht verstanden.")
        }
        return Plan(z, was) { am.setStreamVolume(s, ziel, AudioManager.FLAG_SHOW_UI); "Lautstärke ${ziel * 100 / max} Prozent." }
    }

    // ---------- Selbst programmierte Apps ----------

    /** Findet Empfänger für [AKTION]. Aufbau siehe docs/EIGENE_APPS.md. */
    fun eigeneApps(): List<EigeneApp> {
        val pm = ctx.packageManager
        return pm.queryBroadcastReceivers(Intent(AKTION), PackageManager.GET_META_DATA).mapNotNull { r ->
            val a = r.activityInfo; val id = a.metaData?.getInt(AKTION) ?: 0
            // Nur Empfänger, die sich selbst schützen. Sonst könnte jede App die Befehle auslösen.
            if (id == 0 || a.permission != RECHT) return@mapNotNull null
            val b = runCatching { pm.getResourcesForApplication(a.applicationInfo).getStringArray(id) }.getOrNull()?.mapNotNull(EigenerBefehl::lese).orEmpty()
            if (b.isEmpty()) null else EigeneApp(a.packageName, a.name, a.applicationInfo.loadLabel(pm).toString(), signatur(a.packageName), b)
        }.sortedBy { it.name }
    }

    @Suppress("DEPRECATION")
    private fun signatur(paket: String): String {
        val pm = ctx.packageManager
        val s = if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(paket, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        else pm.getPackageInfo(paket, PackageManager.GET_SIGNATURES).signatures
        return MessageDigest.getInstance("SHA-256").digest(s!!.first().toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String) = Plan(app.zugriff,
        "In ${app.name}: ${b.beschreibung.ifEmpty { b.name }}" + if (text.isNotEmpty()) ", $text," else "") {
        val f = CompletableFuture<String>()
        val i = Intent(AKTION).setComponent(ComponentName(app.paket, app.klasse)).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra("befehl", b.name).putExtra("text", text)
        ctx.sendOrderedBroadcast(i, null, object : BroadcastReceiver() {
            override fun onReceive(c: Context?, x: Intent?) { f.complete(resultData?.take(500) ?: Gehirn.ERLEDIGT) }
        }, Handler(Looper.getMainLooper()), 0, null, null as Bundle?)
        try { f.get(12, TimeUnit.SECONDS) } catch (_: TimeoutException) { "${app.name} antwortet nicht." }
    }

    companion object {
        const val AKTION = "de.simpleagent.BEFEHL"
        const val RECHT = "de.simpleagent.STEUERN"
    }
}
