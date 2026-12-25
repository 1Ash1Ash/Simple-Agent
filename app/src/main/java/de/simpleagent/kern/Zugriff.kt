package de.simpleagent.kern

enum class Stufe(val name_: String) { AUS("Aus"), FRAGEN("Fragen"), ERLAUBT("Erlaubt") }

/** Eine einzeln freigebbare Fähigkeit. [id] ist zugleich der Speicherschlüssel. */
data class Zugriff(val id: String, val name: String, val erklaerung: String, val systemrechte: List<String> = emptyList(),
    /** Zu heikel für "Erlaubt": wird immer bestätigt. */
    val immerFragen: Boolean = false)

object Zugriffe {
    val WECKER = Zugriff("wecker", "Wecker und Timer", "Stellt Wecker und Timer in deiner Uhr-App")
    val KALENDER_LESEN = Zugriff("kalender_lesen", "Kalender lesen", "Liest dir Termine vor. Termine verlassen das Handy nicht",
        listOf("android.permission.READ_CALENDAR"))
    val KALENDER_SCHREIBEN = Zugriff("kalender_schreiben", "Kalender eintragen", "Legt neue Termine an. Kann nichts löschen",
        listOf("android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"))
    val APPS = Zugriff("apps", "Apps öffnen", "Startet installierte Apps")
    val LAMPE = Zugriff("lampe", "Taschenlampe", "Schaltet das Licht an und aus")
    val LAUTSTAERKE = Zugriff("lautstaerke", "Lautstärke", "Ändert die Medien-Lautstärke")
    val MUSIK = Zugriff("musik", "Musik", "Start, Pause, vor und zurück, und bestimmte Lieder in deiner Musik-App")
    val NAVIGATION = Zugriff("navigation", "Navigation", "Startet die Route in deiner Karten-App")
    val CLOUD = Zugriff("cloud", "Cloud-KI", "Schickt deinen erkannten Satz an Claude, wenn das Handy nicht weiterweiß")

    val WETTER = Zugriff("wetter", "Wetter", "Fragt den Deutschen Wetterdienst (Bright Sky). Gesendet wird nur der Ort, den du nennst oder einträgst, nie dein Standort")

    val ANRUFEN = Zugriff("anrufen", "Anrufen", "Ruft Kontakte an. Jeder Anruf wird bestätigt", listOf("android.permission.READ_CONTACTS", "android.permission.CALL_PHONE"), immerFragen = true)
    val NACHRICHT_SENDEN = Zugriff("nachricht_senden", "Nachrichten senden", "Schickt SMS und bereitet WhatsApp vor. Jede Nachricht wird vorgelesen und bestätigt. SMS können Geld kosten",
        listOf("android.permission.READ_CONTACTS", "android.permission.SEND_SMS"), immerFragen = true)
    val NACHRICHTEN_LESEN = Zugriff("nachrichten_lesen", "Benachrichtigungen vorlesen", "Nur von Apps, die du in den Einstellungen einzeln einschaltest. Gespeichert wird nichts")

    val LISTEN = Zugriff("listen", "Listen", "Einkaufsliste und andere Listen. Alles bleibt auf dem Handy")
    val GEDAECHTNIS = Zugriff("gedaechtnis", "Gedächtnis", "Merkt sich, was du mir sagst, und antwortet später daraus. Alles bleibt auf dem Handy")

    val LINKS = Zugriff("links", "Links öffnen", "Für deine eigenen Befehle: öffnet die Adresse, die du eingetragen hast")
    val WEB = Zugriff("web", "Web-Aufrufe", "Für deine eigenen Befehle: ruft eine Adresse im Hintergrund auf, z. B. fürs Smart Home")

    val FEST = listOf(WECKER, KALENDER_LESEN, KALENDER_SCHREIBEN, APPS, LAMPE, LAUTSTAERKE, MUSIK, NAVIGATION, WETTER, ANRUFEN, NACHRICHT_SENDEN, NACHRICHTEN_LESEN, LISTEN, GEDAECHTNIS, LINKS, WEB, CLOUD)

    fun fuer(aktion: String): Zugriff? = when (aktion) {
        "timer", "wecker", "wecker_aus", "timer_aus", "wecker_zeigen", "timer_zeigen" -> WECKER
        "termin_neu" -> KALENDER_SCHREIBEN
        "termine_lesen" -> KALENDER_LESEN
        "app_oeffnen" -> APPS
        "lampe" -> LAMPE
        "lautstaerke" -> LAUTSTAERKE
        "musik" -> MUSIK
        "navigation" -> NAVIGATION
        "wetter" -> WETTER
        "anrufen" -> ANRUFEN
        "nachricht" -> NACHRICHT_SENDEN
        "nachrichten_lesen" -> NACHRICHTEN_LESEN
        "liste_dazu", "liste_weg", "liste_lesen", "liste_leeren" -> LISTEN
        "merken", "erinnern", "vergessen" -> GEDAECHTNIS
        else -> null
    }
}
