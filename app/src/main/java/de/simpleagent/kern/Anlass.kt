package de.simpleagent.kern

/**
 * Handelt der Satz überhaupt von dieser Aktion? Modelle müssen sich immer für etwas entscheiden und greifen bei Unbekanntem daneben:
 * Aus „Mach die Heizung an“ wurde die Taschenlampe. Was ein Modell vorschlägt, läuft deshalb nur mit einem passenden Wort im Satz.
 * Im Zweifel nein, dann gibt es eine Antwort statt einer falschen Aktion. Geprüft mit tools/fremd.txt.
 */
internal object Anlass {
    private const val TUN = "\\b(?:an|aus|ein|mach\\w*|schalt\\w*|brauch\\w*|gib|geb\\w*|kannst|könntest|will|möchte|bitte|weg)\\b|(?:an|aus|ein)(?:mach|schalt|knips)"
    private const val DAUER = "(?:sekunden?|minuten?|stunden?|viertelstunde)\\b"
    private val WORTE: Map<String, Regex> = mapOf(
        "lampe" to "\\bleuchte\\w* mir|\\bmir .*leuchte|^(?=.*(?:\\blicht|lampe|leucht|funzel))(?=.*(?:$TUN))|\\b(?:zu|so|ganz|ziemlich|stock|echt|voll) ?(?:dunkel|finster)|\\b(?:sehe?|erkenne?) (?:hier |gerade |gar |überhaupt )*nichts",
        "lautstaerke" to "\\b(?:über)?laut|lautstärke|leise|\\bton\\b|stumm|lärm|\\bruhe\\b|^dreh .*\\bauf$|(?:höre?|verstehe?) (?:.* )?(?:nichts|nicht|kaum|schlecht)",
        "musik" to "musik|\\bmucke|\\blied|\\bsongs?\\b|\\btitel|\\btrack|playlist|album|spotify|\\bradio|\\bspiel(?:e|en)?\\b(?! im| mit)|abspielen|\\bpaus|^stopp?\\b|^halt$|\\bskip|überspring|^(?:das )?(?:nächste|vorige|vorherige|letzte)[sr]?$|^(?:mach )?weiter$",
        "navigation" to "navi|\\broute|\\bweg (?:nach|zu)|(?:bring|fahr|führ|leit)\\w* (?:mich|uns)|wie (?:komme?|gelange?|fahre?|laufe?) (?:ich|wir)|wo (?:ist (?!mein|dein)|sind|finde|gibt|liegt|geht|gehts) |wie ich (?:nach|zur|zum) |\\b(?:ich|wir) (?:will|möchte|muss|wollen|möchten|müssen) .*\\b(?:nach|zur|zum|zu)\\b|lass uns .*\\b(?:nach|zur|zum)\\b|^(?:los |ab )?(?:nach|zur|zum) ",
        "app_oeffnen" to "öffne|^hol |\\bstarte?\\b|starten$|aufmachen$|\\bapp\\b|\\b(?:mach|mache|ruf|rufe) (?!.*\\b(?:tür|fenster|augen|licht)\\b).+ auf$|\\b(?:geh|gehe|wechsel|wechsle|spring) (?:in|auf|zu|zur|zum|rüber)\\b|\\b(?:zeig|zeige) mir\\b|\\bich (?:brauche?|will|möchte) (?:den|die|das|zu|in|auf|mal|jetzt)?\\b|\\bfoto|\\bselfie",
        "wetter" to "wetter|regn|regen|schnei|schnee|gewitter|sturm|stürm|\\bgrad\\b|temperatur|\\bschirm|\\bbrauche? .*\\bjacke|(?:wie|wird|ist|bleibt|soll) es .*(?:warm|kalt|heiß|kühl|schön|sonnig|windig|trocken|nass)|wie (?:warm|kalt|heiß|kühl)|scheint .*sonne",
        "termine_lesen" to "termin|kalender|\\bsteht .*\\ban\\b|\\bliegt .*\\ban\\b|\\b(?:habe?|haben) (?:ich|wir) .*\\b(?:vor|frei|geplant|was)\\b|\\blos\\b|was mache? ich |wie voll ist mein|geplant|\\bplän|\\bplan\\b|verabred|anste|\\bvorhabe",
        "termin_neu" to "termin|kalender|vergiss nicht|\\btrag|eintrag|\\bnotier|erinner|\\bmerke?\\b|\\bspeicher|\\bplan|vormerk|\\bschreib|\\bsetze? (?!dich)|\\bleg",
        "timer" to "timer|countdown|\\buhr stellen|eieruhr|bescheid|zeichen|erinner|\\b(?:klingel|weck|ruf|sag|meld|warn|stopp|stell|gib|zähl)\\w*\\b.*$DAUER|$DAUER.*\\b(?:klingel|weck|meld|warn)|^(?!(?:wie|was|wer|wann|ich|das|es|der|die|er|sie|wir) )(?:\\S+ ){1,5}?$DAUER(?:$| für )|^mach .*$DAUER|$DAUER.* für (?:die|den|das|meine[nr]?) ",
        "wecker" to "weck|klingel|alarm|aufsteh|auf stehen|\\braus\\b|\\bwach|\\bmuss ich um .*\\bhoch$|aus dem bett|aus den federn",
    ).mapValues { Regex(it.value) }
    init { check(WORTE.keys.all { it in Befehl.AKTIONEN }) }

    fun passt(b: Befehl, satz: String): Boolean {
        val t = Regeln.glatt(satz)
        val r = WORTE[b.aktion] ?: when { b.aktion.startsWith("wecker") -> WORTE.getValue("wecker"); b.aktion.startsWith("timer") -> WORTE.getValue("timer"); else -> return true }
        if (FREMD.containsMatchIn(t) && b.aktion in setOf("lampe", "lautstaerke", "musik") && !EIGEN.containsMatchIn(t)) return false
        return r.containsMatchIn(t)
    }
    /** Geräte, die der Assistent nicht steuern kann. „Mach den Fernseher leiser“ meint nicht das Handy. */
    private val FREMD = Regex("^sing\\b|fernseh|heizung|\\bofen|\\bherd\\b|backofen|wlan|bluetooth|flugmodus|internet|computer|\\bpc\\b|maschine|staubsauger|ventilator|klimaanlage|rollo|jalousie|\\btür|haustür|fenster|\\bauto\\b|bildschirm|display|drucker|konsole|nachttisch|stehlampe|deckenlampe|(?:im|in der|in dem|vom) (?:bad|küche|flur|keller|wohnzimmer|schlafzimmer|kinderzimmer|garten|garage|auto)\\b")
    private val EIGEN = Regex("taschenlampe|\\bhandy|spotify")
}
