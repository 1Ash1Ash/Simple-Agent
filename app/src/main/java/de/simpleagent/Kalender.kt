package de.simpleagent

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Instances
import de.simpleagent.kern.Hinweis
import de.simpleagent.kern.Zeit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Liest den Kalender des Handys. Welche Kalender zählen, wählt der Nutzer; ohne Wahl sind es die eingeblendeten. */
class Kalender(private val ctx: Context) {
    class Einer(val id: Long, val name: String, val konto: String, val sichtbar: Boolean, val abgeglichen: Boolean)
    class Termin(val tag: LocalDate, val sagt: String, val beginn: Long, val kalender: Long)

    fun erlaubt() = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun alle(): List<Einer> {
        val l = mutableListOf<Einer>()
        ctx.contentResolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.VISIBLE, Calendars.SYNC_EVENTS), null, null, Calendars._ID)?.use { c ->
            while (c.moveToNext()) l += Einer(c.getLong(0), c.getString(1)?.ifBlank { null } ?: "Ohne Namen", c.getString(2).orEmpty(), c.getInt(3) == 1, c.getInt(4) == 1)
        } ?: throw Hinweis("Android lässt mich gerade nicht an den Kalender. Versuch es gleich noch einmal.")
        return l
    }
    fun zaehlt(k: Einer) = Assistent.e.kalenderWahl[k.id] ?: k.sichtbar

    /** Alle Termine der Tage, aus allen Kalendern. */
    fun termine(von: LocalDate, bis: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Termin> {
        val a = von.atStartOfDay(zone).toInstant().toEpochMilli(); val e = bis.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = Instances.CONTENT_URI.buildUpon().let { ContentUris.appendId(it, a); ContentUris.appendId(it, e - 1) }.build()
        val l = mutableListOf<Termin>()
        ctx.contentResolver.query(uri, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.ALL_DAY, Instances.END, Instances.CALENDAR_ID), null, null, Instances.BEGIN)?.use { c ->
            while (c.moveToNext()) {
                val titel = c.getString(0)?.ifBlank { null } ?: "Ohne Titel"; val beginn = c.getLong(1); val i = Instant.ofEpochMilli(beginn); val k = c.getLong(4)
                if (c.getInt(2) == 1) {
                    // Ganztägiges steht in UTC im Kalender und ragt je nach Zeitzone in die Nachbartage.
                    val t = i.atZone(ZoneOffset.UTC).toLocalDate(); val ende = Instant.ofEpochMilli(c.getLong(3)).atZone(ZoneOffset.UTC).toLocalDate()
                    if (t <= bis && (ende > von || t >= von)) l += Termin(maxOf(t, von), "ganztägig $titel", if (t < von) Long.MIN_VALUE else t.atStartOfDay(zone).toInstant().toEpochMilli() - 1, k)
                } else { val s = i.atZone(zone); l += if (s.toLocalDate() < von) Termin(von, "weiterhin $titel", beginn, k) else Termin(s.toLocalDate(), "um ${Zeit.sag(s.toLocalTime())} $titel", beginn, k) }
            }
        } ?: throw Hinweis("Android lässt mich gerade nicht an den Kalender. Versuch es gleich noch einmal.")
        return l.sortedWith(compareBy({ it.tag }, { it.beginn }))
    }

    /** Vorlesen, was von [von] bis [bis] ansteht. [sagt] ist der Zeitraum in Worten. */
    fun lies(von: LocalDate, bis: LocalDate, sagt: String): String {
        val kalender = alle(); val gilt = kalender.filter(::zaehlt).map { it.id }.toSet(); val da = termine(von, bis)
        val l = da.filter { it.kalender in gilt }; val anfang = sagt.replaceFirstChar { it.uppercase() }
        if (l.isEmpty()) {
            // Lieber etwas zu viel sagen als einen Termin verschweigen. Selbst abgeschaltete Kalender bleiben still.
            val aus = kalender.filter { it.id !in gilt && it.id !in Assistent.e.kalenderWahl }.associateBy { it.id }; val versteckt = da.filter { it.kalender in aus }
            if (versteckt.isNotEmpty()) return "In einem ausgeblendeten Kalender, ${aus.getValue(versteckt[0].kalender).name}: " + aufzaehlen(anfang, versteckt, von == bis)
            return if (da.isEmpty() && ohneTermine()) NICHTS_DA else "$anfang steht nichts im Kalender."
        }
        return aufzaehlen(anfang, l, von == bis)
    }
    private fun aufzaehlen(anfang: String, l: List<Termin>, einTag: Boolean): String {
        val heute = LocalDate.now(); fun s(x: Termin) = if (einTag) x.sagt else "${Zeit.sag(x.tag, heute)} ${x.sagt}"
        val rest = if (l.size > 8) " Und ${l.size - 8} weitere." else ""
        return if (l.size == 1) "$anfang: ${s(l[0])}." else "$anfang sind es ${l.size} Termine: ${l.take(8).joinToString(if (einTag) ", " else "; ") { s(it) }}.$rest"
    }

    fun naechster(): String {
        val heute = LocalDate.now(); val gilt = alle().filter(::zaehlt).map { it.id }.toSet(); val jetzt = System.currentTimeMillis()
        val x = termine(heute, heute.plusDays(365)).firstOrNull { it.kalender in gilt && it.beginn >= jetzt } ?: return if (ohneTermine()) NICHTS_DA else "Im nächsten Jahr steht nichts im Kalender."
        return "Dein nächster Termin ist ${Zeit.sag(x.tag, heute)} ${x.sagt}."
    }

    /** Dann speichert die Kalender-App ihre Termine woanders, und „nichts“ wäre gelogen. */
    fun ohneTermine() = LocalDate.now().let { termine(it.minusDays(180), it.plusDays(365)).isEmpty() }

    companion object {
        const val NICHTS_DA = "Ich sehe auf diesem Handy gar keine Termine. Wahrscheinlich behält deine Kalender-App sie für sich. Mehr dazu steht in der App unter Einstellungen, Kalender."
    }
}
