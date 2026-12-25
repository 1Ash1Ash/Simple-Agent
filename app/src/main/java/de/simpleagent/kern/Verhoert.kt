package de.simpleagent.kern

/** Berichtigt, was die Spracherkennung bei Befehlen oft falsch schreibt. Bekommt und liefert Kleingeschriebenes ohne Satzzeichen. */
internal object Verhoert {
    private val RICHTIG = listOf(
        // „Schreib Tom“ und „Schreibt Tom“ klingen gleich.
        "^(schreib|lösch|brich|spiel|stell|zeig|sag|setz|streich|start|such|merk|leg|schalt|pack|stopp|navigier|trag|weck|ruf|dreh|schick|mach)t (?!man\\b|ihr\\b|er\\b|sie\\b|es\\b|das nicht)" to "$1 ",
        "^starte? " to "starte ", "^zeich(?:en)?(?= (?:mir|meine|die|den|alle))" to "zeig", "^(?:hof|rufe?|huf|ruft)(?= \\S+(?: \\S+)? an$)" to "ruf", "^(?:merkt ihr|merkte|merk ihr|merkt dir|merk die)(?= )" to "merk dir",
        "^(?:dies|liess?|ließ)(?= (?:mir )?(?:die |meine )?(?:neuen )?nachrichten)" to "lies", "^machen (?=foto|bild|selfie)" to "mach ein ", "^man (?=klingelt|ist mein|geht mein)" to "wann ",
        // Verschluckte Lücken
        "^(lösch|streich)(?!t\\b|e\\b|en\\b|et\\b|hölzer)(\\p{L}{3,}) (?=von |aus )" to "$1 $2 ", "^(?:deck|seck|seg|weg|steck) mich (?=.*\\b(?:uhr|um|halb|viertel)\\b)" to "weck mich ", "^bäcker (?=(?:morgen |um |für ).*uhr)" to "wecker ", "^(?:ruthe|rute|rote|boote|rohde) (?=(?:nach|zum|zur) )" to "route ",
        "^ein lieb zurück$" to "ein lied zurück", "^trat (?=.* ein$)" to "trag ", "^nim (?=\\S)" to "nimm ", "^spielde " to "spiel die ", "^spiel(?!t|e|en|er|zeug|zeit|platz|stand|film|brett|regel|feld)(\\p{L}{4,})(?= )" to "spiel $1",
        "^wetter(morgen|heute|übermorgen)$" to "wetter $1", "\\b(hundert|tausend)geteilt\\b" to "$1 geteilt", "\\bplaylist-" to "playlist ", "\\burwecken\\b" to "uhr wecken",
        "\\b(?:thema|themer|teimer|taimer|teamer|teime|team|tima|timmer|teima)(?= (?:auf|für|von|über|aus|ab|an|stellen|stoppen|starten|abbrechen|\\S+ (?:minuten?|sekunden?|stunden?)))(?= (?:aus|ab|an|stellen|stoppen|starten|abbrechen)$|.*\\b(?:minuten?|sekunden?|stunden?)\\b)" to "timer",
        "\\beier ?(?:thema|teimer|team)\\b" to "timer", "(?<=minuten |minute |stunde |stunden )(?:thema|team|teimer)$" to "timer",
        "^(?:wecke|weck|wecken)(?= (?:aus|ab|an|auf|um|für)\\b)" to "wecker", "^(den |einen |stell (?:den |einen |mir einen ))wecke\\b" to "$1wecker",
        "^(?:schneid|schneidet|schneite?)(?= es\\b)" to "schneit", "^regnet?e?(?= es\\b)" to "regnet", "^(\\S+(?: \\S+)?) anruf$" to "$1 anrufen",
        "\\b(?:warzapp|warzab|wats ?app|wotsapp|whats ?ab|watsab|whats-app|what's ?app)\\b" to "whatsapp", "\\b(?:spotifei|spotifi|spottify|spotifa[iy]|sportify|spotti ?fei|spotify's)\\b" to "spotify", "\\b(?:wie viel|wieviele) uhr\\b" to "wie viel uhr",
        "^den \\S*(?:vi|wie?v)\\S*ten (?=haben wir)" to "den wievielten ",
    ).map { (a, b) -> Regex(a) to b }

    fun richte(t: String) = RICHTIG.fold(t) { x, (a, b) -> a.replace(x, b) }
}
