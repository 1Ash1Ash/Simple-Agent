package de.simpleagent.kern

/**
 * Eindeutige Standardsätze ohne KI: sofort und immer gleich.
 * Im Zweifel null, dann entscheidet der Erkenner.
 */
object Regeln {
    private val hoeflich = Regex("\\b(bitte|mal|doch|kannst du|könntest du)\\b")

    fun glatt(text: String) = Zeit.saeubern(text).replace(hoeflich, " ").replace(Regex("\\s+"), " ").trim()

    fun finde(text: String): Befehl? {
        val t = glatt(text)
        fun m(muster: String) = Regex("^(?:$muster)$").find(t)?.groupValues
        val mach = "(?:(?:mach|mache|macht|schalt|schalte|stell|stelle|dreh) )?"

        m("(?:(?:stell|stelle|starte|start|mach|mache|setz|setze) )?(?:mir )?(?:einen |den |ein )?timer (?:(?:auf|für|von) )?(.+?)(?: (?:stellen|starten|ein))?")?.let { g ->
            val teile = Regex("^(.*?) für (?:die |den |das )?([a-zäöüß ]+)$").find(g[1])
            Zeit.dauer(g[1], streng = true)?.let { return Befehl("timer", zeit = g[1]) }
            if (teile != null && Zeit.dauer(teile.groupValues[1], streng = true) != null)
                return Befehl("timer", zeit = teile.groupValues[1], text = teile.groupValues[2])
        }
        m("$mach(?:die |das )?(?:taschenlampe|lampe) (an|aus|ein)")?.let { return Befehl("lampe", wert = if (it[1] == "aus") "aus" else "an") }
        m("$mach(?:etwas |ein bisschen )?(lauter|leiser|stumm)")?.let { return Befehl("lautstaerke", wert = it[1]) }
        m("$mach(?:die )?lautstärke auf ([a-zäöüß0-9]+) ?(?:prozent|%)?")?.let { g ->
            Zahlen.zahl(g[1])?.takeIf { it <= 100 }?.let { return Befehl("lautstaerke", wert = "$it") }
        }
        m("(?:(?:spiel|spiele|starte|mach|mache) )?(?:die )?musik(?: (?:an|ab|starten|abspielen))?")?.let { return Befehl("musik", wert = "start") }
        m("(?:(?:mach|mache|stopp|stoppe|pausiere|halte) )?(?:die )?musik (?:aus|an halten|anhalten|stopp|pause|stoppen|pausieren)|(?:stopp|stoppe|pausiere) (?:die )?musik")
            ?.let { return Befehl("musik", wert = "pause") }
        m("(?:(?:mach|mache|spiel|spiele) )?(?:die |das )?(?:musik |lied )?(?:jetzt |wieder )?(?:weiter|weiter musik|weiterspielen|weiter spielen|weitermachen|fortsetzen|weiter abspielen)|weiter (?:mit der musik|gehts|geht es)|(?:setz|setze) die musik fort|(?:mach|mache) (?:die )?musik wieder an")
            ?.let { return Befehl("musik", wert = "fortsetzen") }
        m("(?:spiel |spiele |mach )?(?:das |den )?nächste[sr]? (?:lied|titel|song)(?: spielen)?|(?:lied |song |das lied |den song )?überspring(?:en|e)?(?: das lied| den song)?")?.let { return Befehl("musik", wert = "weiter") }
        m("(?:spiel |spiele |mach )?(?:das |den )?(?:vorige|vorherige|letzte)[sr]? (?:lied|titel|song)(?: spielen)?|(?:ein )?lied zurück")?.let { return Befehl("musik", wert = "zurück") }

        m("(?:(?:stell|stelle|mach|mache|schalt|schalte) )?(?:den |die |meinen |alle )?(wecker|timer) (?:aus|ab|stoppen|abbrechen|löschen|ausschalten|ausstellen)|(?:stopp|stoppe|beende|lösch|lösche) (?:den |die |meinen |alle )?(wecker|timer)")
            ?.let { g -> return Befehl(g[1].ifEmpty { g[2] } + "_aus") }
        m("(?:zeig|zeige)(?: mir)? (?:den |die |meine |meinen |alle )?(wecker|timer)|(?:welche|wann (?:ist|geht|klingelt)) (?:der |mein |meine )?(wecker)(?: habe ich| sind an| gestellt| ist gestellt)?")
            ?.let { g -> return Befehl(g[1].ifEmpty { g[2] } + "_zeigen") }

        merker(t)?.let { b ->
            // Groß- und Kleinschreibung aus dem Gesagten zurückholen: „Mein Fahrrad“ statt „mein fahrrad“.
            val so = text.split(Regex("[^\\p{L}\\p{N}]+")).associateBy { it.lowercase() }
            return b.copy(text = b.text.split(" ").joinToString(" ") { so[it] ?: it })
        }

        nachricht(t)?.let { b ->
            val so = text.split(Regex("[^\\p{L}\\p{N}]+")).associateBy { it.lowercase() }; fun g(x: String) = x.split(" ").joinToString(" ") { so[it] ?: it }
            return b.copy(text = g(b.text).let { if (it.startsWith("dass ")) Kontakte.hauptsatz(it.drop(5)) else it.replaceFirstChar { c -> c.uppercase() } }, wert = b.wert.split("|").let { listOf(g(it[0])) + it.drop(1) }.joinToString("|"))
        }

        // Ab hier freier Text im Befehl. "und" kann zwei Befehle bedeuten: nicht raten.
        if (Regex("\\b(und|dann)\\b").containsMatchIn(t)) return null

        m("(?:weck|wecke) mich (.+)|(?:(?:stell|stelle) )?(?:mir )?(?:einen |den )?wecker ((?:auf|um|für) .+)")?.let { g ->
            val z = g[1].ifEmpty { g[2] }
            if (Zeit.uhrzeit(z) != null || Zeit.dauer(z) != null) return Befehl("wecker", zeit = z)
        }
        m("was steht (.+) an|(?:was für|welche) termine (?:habe|hab) ich (.+)|(?:habe|hab) ich (.+) termine|was (?:habe|hab) ich (.+) vor")
            ?.let { g -> return Befehl("termine_lesen", zeit = g.drop(1).first { it.isNotEmpty() }) }
        m("(?:navigiere|navigier|bring mich|route|navigation)(?: mich)? (?:nach|zur|zum|zu) (.+)")?.let { return Befehl("navigation", text = it[1]) }
        m("(?:ruf|rufe) (?:doch |jetzt |schnell )?(.+?) an|((?!(?:erinner|termin|neue|trag|merk|schreib|stell|setz|wann|wie|was|warum|wer|soll|muss|ich|morgen|heute|kannst))\\S+(?: \\S+){0,2}) anrufen|(?:wähle|wähl) (?:die nummer )?([0-9 +/-]{3,})")?.let { g ->
            return Befehl("anrufen", text = g.drop(1).first { it.isNotEmpty() }.removePrefix("bei ").replace(Regex(" (?:auf dem|am) (?:handy|telefon)$| (?:mobil|zu hause|zuhause)$"), "")) }
        m("(?:lies|lese|sag)(?: mir)? (?:bitte )?(?:die |meine |alle )?(?:neuen |neueste[nr]? |letzten? )?(?:nachricht(?:en)?|benachrichtigung(?:en)?|mitteilung(?:en)?)(?: vor)?|(?:habe|hab|gibt es|gibts|sind) (?:ich )?(?:neue |irgendwelche )(?:nachrichten|benachrichtigungen|mitteilungen)(?: da| bekommen)?|wer hat (?:mir )?geschrieben")
            ?.let { return Befehl("nachrichten_lesen") }
        wetter(t)?.let { return it }
        lied(t)?.let { return Befehl("musik", text = it, wert = "start") }
        m("(?:mach|mache|schieß|schieße|nimm) (?:ein |schnell ein )?(?:foto|selfie|bild)(?: auf)?")?.let { return Befehl("app_oeffnen", text = "kamera") }
        m("(?:öffne|öffnet|starte) (?:die |den |das )?(?:app )?(.+?)(?: app)?")?.let { g ->
            if (!Regex("timer|wecker|musik|lied|stoppuhr|navigation|playlist").containsMatchIn(g[1])) return Befehl("app_oeffnen", text = g[1])
        }
        return null
    }

    private const val KANAL = "(?:sms|nachricht|whatsapp|whats app|whatsapp nachricht)"
    /** "Schreib Mama, dass ich später komme". wert = Empfänger, danach "|whatsapp", wenn so gewünscht. */
    private fun nachricht(t: String): Befehl? {
        val g = Regex("^(?:schreib|schreibe|schick|schicke|sende|sag|sage) (?:(?:eine |ne )?$KANAL )?(?:an )?((?:(?!dass\\b)\\S+ ){1,3}?)(?:(?:eine |ne |per |über |auf )?$KANAL )?(dass .+|(?:mit dem text|folgendes|den text) .+)$").find(t)?.groupValues
            // „Schreib Tom ich bin gleich da“: ohne „dass“ nur bei einem einzelnen Namen, sonst ist unklar, wo er endet.
            ?: Regex("^(?:schreib|schreibe|schick|schicke|sende) (?:(?:eine |ne )?$KANAL )?(?:an )?(\\S+ )(?:(?:eine |ne |per |über |auf )?$KANAL )?((?:ich|wir|bin|sind|komme|kommst|bist|hast|kannst) .+)$").find(t)?.groupValues ?: return null
        val wer = g[1].trim(); if (wer in setOf("mir", "dir", "ihm", "ihr", "mal", "uns", "es", "auf", "eine", "das", "was")) return null
        return Befehl("nachricht", text = g[2].replace(Regex("^(?:mit dem text|folgendes|den text) "), ""), wert = wer + if ("whats" in t.substringBefore(g[2])) "|whatsapp" else "")
    }

    private const val LISTE = "((?:einkaufs?|aufgaben|pack|wunsch|to-? ?do-? ?|geschenke|urlaubs|film|bücher)?-?(?:liste|zettel))"
    /** Listen und Gemerktes. "und" trennt hier Einträge, keine Befehle. */
    private fun merker(t: String): Befehl? {
        fun m(muster: String) = Regex("^(?:$muster)$").find(t)?.groupValues
        val die = "(?:die |der |den |dem |das |meine |meiner |meinen |unsere |unserer )?"
        m("(?:leere|lösche?|lösch) $die$LISTE(?: komplett| ganz)?|(?:mach )?$die$LISTE leeren")?.let { g -> return Befehl("liste_leeren", wert = Merker.liste(g[1].ifEmpty { g[2] })) }
        m("(?:streich|streiche|lösch|lösche|entferne|nimm) (.+?) (?:von|aus) $die$LISTE(?: runter| weg)?")?.let { g -> return Befehl("liste_weg", text = g[1], wert = Merker.liste(g[2])) }
        m("(?:was steht (?:alles |noch )?|was (?:ist|haben wir|habe ich|hab ich) (?:alles |noch )?)(?:auf|in) $die$LISTE(?: drauf)?|(?:lies|zeig|zeige|sag)(?: mir)? $die$LISTE(?: vor)?|was (?:muss|müssen|soll) (?:ich|wir) (?:noch )?(einkaufen|kaufen)")
            ?.let { g -> return Befehl("liste_lesen", wert = Merker.liste(g[1].ifEmpty { g[2] })) }
        m("(?:(?:wir brauchen noch|ich brauche noch|setz|setze|schreib|schreibe|pack|packe|tu|füg|füge|nimm|mach|notier|notiere)(?: mir)? )?(.+?) (?:auf|zu|zur|in) $die$LISTE(?: hinzu| dazu| drauf| setzen| schreiben| packen)?")
            ?.let { g -> if (!Regex("\\b(?:was|wie|steht|öffne|geh|suche?)\\b").containsMatchIn(g[1])) return Befehl("liste_dazu", text = g[1], wert = Merker.liste(g[2])) }
        m("(?:wir brauchen|ich brauche) noch (.+?)(?: (?:auf|zu|zur) $die$LISTE)?")?.let { g ->
            if (!Regex("\\b(?:zeit|hilfe|moment|minuten?|stunden?|sekunden?|lange|mal|dich|euch|pause|infos?|was|jemand(?:en)?)\\b").containsMatchIn(g[1])) return Befehl("liste_dazu", text = g[1], wert = Merker.liste(g[2].ifEmpty { "einkaufsliste" })) }
        m("(?:merk|merke) dir(?: bitte)?(?: mal)?,? (.+)")?.let { g -> if (g[1] !in setOf("das", "es", "was")) return Befehl("merken", text = g[1]) }
        m("was (?:hast|sollst|solltest) du dir (?:alles )?(?:gemerkt|merken)(?: über (.+))?|(?:was|erinnerst du dich) weißt du (?:noch )?über (.+)|erinnerst du dich an (.+)")
            ?.let { g -> val w = g.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty(); return if (w.isNotEmpty() && !w.startsWith("mein")) if (g[1].isNotEmpty()) Befehl("erinnern", text = w) else null else Befehl("erinnern", text = w) }
        m("vergiss (?:alles|was du dir gemerkt hast|alles was du dir gemerkt hast)")?.let { return Befehl("vergessen") }
        m("vergiss (?!nicht |bitte nicht )(?:das mit |die sache mit )?(.+)")?.let { g -> if (g[1] !in setOf("es", "das", "nicht", "mich nicht")) return Befehl("vergessen", text = g[1]) }
        return null
    }

    private val fertig = Regex("^(?:sag mir )?(?:wie spät (?:ist es|haben wir es)|wie ?viel uhr (?:ist es|haben wir)|welcher (?:wochen)?tag ist heute|welches datum haben wir)$")
    private val haengt = Regex("(?:^|\\s)(?:und|oder|dann|der|die|das|den|dem|ein|eine|einen|mein|meine|meinen|auf|für|von|vom|in|im|nach|um|am|an die|bis|zu|zum|zur|mit|bei|mir|mich|bitte|timer|wecker|termin|spiel|spiele|öffne|starte|navigiere|weck|stell|stelle|mach|schalte|wie|was|wer|wo|wann|warum|ist)$")

    /**
     * So viele Sekunden Stille beenden den Satz. Ist er sicher vollständig, geht es sofort los;
     * hört er mitten drin auf, darf man noch überlegen.
     */
    fun pause(text: String): Double {
        val t = glatt(text)
        if (t.isEmpty()) return 0.6
        val b = finde(t)
        return when {
            fertig.matches(t) || b != null && (b.aktion in setOf("lampe", "lautstaerke", "wecker_aus", "timer_aus", "wecker_zeigen", "timer_zeigen") || b.aktion == "musik" && b.wert != "start") -> 0.4
            haengt.containsMatchIn(t) -> 1.4
            else -> 0.75
        }
    }

    private val keinTitel = Regex("(?:nächste[ns]?|letzte[ns]?|vorherige[ns]?|vorige[ns]?|andere[ns]?|davor|eben|vorhin|weiter|nochmal|was|etwas|musik|lied|song|ein|eins)")
    /** "Spiel Bohemian Rhapsody von Queen", "ich will das Lied Westerland hören". Liefert Titel und Interpret. */
    private fun lied(alles: String): String? {
        // Welche App spielt, steht in den Einstellungen.
        val t = alles.replace(Regex(" (?:auf|mit|in|über|bei) (?:spotify|youtube music|youtube|amazon music|apple music|deezer|tidal|soundcloud)(?= (?:ab|an|vor|hören)$|$)"), "")
        val g = Regex("^(?:spiel|spiele|spielt)(?: mir| uns)?(?: jetzt)? (.+?)(?: ab| an| vor)?$").find(t)?.groupValues
            ?: Regex("^(?:ich (?:will|möchte)|lass (?:mich|uns)) (?:gerne |jetzt )?((?:das lied|den song|die band|das album|musik von|(?:et)?was von) .+?) hören$").find(t)?.groupValues ?: return null
        val rest = g[1].replace(Regex("^(?:(?:das |ein )?(?:lied|stück)|(?:den |einen )?(?:song|titel)|(?:das )?album|(?:die )?band|(?:musik|(?:et)?was|lieder|songs) von) "), "").trim()
        // "spiel ein Spiel mit mir" ist kein Lied, "spiel das nächste Lied" kein Titel.
        if (rest.isEmpty() || Regex("\\b(?:spiel|quiz|schach|karten|mit mir)\\b").containsMatchIn(rest)) return null
        if (rest.split(" ").all { keinTitel.matches(it) || it in setOf("das", "den", "die", "von", "bisschen", "irgend", "irgendwas") }) return null
        if (Regex("^(?:das |den )?(?:nächste|letzte|vorherige|vorige|andere)[ns]? (?:lied|song|titel|stück)").containsMatchIn(rest) || Regex("^(?:davor|von eben|von vorhin)\\b").containsMatchIn(rest)) return null
        return rest
    }

    private val wetterfrage = Regex("^(?:" + listOf(
        "(?:wie (?:wird|ist|soll) |sag mir |was sagt )?(?:das |der |den )?wetter(?:bericht|vorhersage)?(?: werden)?",
        "(?:wird|ist|bleibt|soll) es(?= (?:.+ )?(?:kalt|warm|heiß|trocken|schön|sonnig|windig|regnen|schneien|gewittern|stürmen)(?: werden)?$)", "wie (?:warm|kalt|heiß) (?:ist|wird) es(?: draußen)?",
        "(?:regnet|schneit|gewittert|stürmt) es", "kommt (?:heute |morgen )?(?:noch )?(?:regen|schnee)",
        "(?:brauche|brauch) ich (?:heute |morgen )?(?:einen |nen |eine |ne )?(?:regenschirm|schirm|regenjacke|jacke)", "scheint die sonne",
    ).joinToString("|") { "(?:$it)" } + ")(?: |$)")

    private val fuell = ("heute morgen übermorgen früh abend nachmittag vormittag mittag nacht noch denn so werden draußen jetzt gerade am wochenende " +
        "montag dienstag mittwoch donnerstag freitag samstag sonntag an aus regnen schneien gewittern stürmen sonnig warm kalt heiß trocken schön windig").split(" ").toSet()

    /** Nur wenn nach der Frage höchstens Tag und Ort übrig sind. "wetter app öffnen" ist keine Wetterfrage. */
    private fun wetter(t: String): Befehl? {
        val w = wetterfrage.find(t) ?: return null
        var rest = t.substring(w.range.last + 1).trim()
        var ort = ""
        Regex("(?:^| )(?:in|für|auf) ((?!den |dem |der |die |das )[a-zäöüß\\- ]+?)(?= (?:heute|morgen|übermorgen|am|werden|an|aus)\\b|$)").find(rest)?.let { ort = it.groupValues[1]; rest = rest.removeRange(it.range).trim() }
        val tag = (w.value + rest)
        if (rest.split(" ").any { it.isNotEmpty() && it !in fuell }) return null
        return Befehl("wetter", zeit = Regex("übermorgen|morgen|wochenende|(?:mon|diens|donners|frei|sams|sonn)tag|mittwoch").find(tag)?.value?.replace("wochenende", "samstag") ?: "heute", text = ort)
    }

    /** Ein Satz, dem das Wichtigste fehlt. Der Assistent fragt nach, statt aufzugeben. */
    fun nachfrage(text: String): Nachfrage? {
        val t = glatt(text); val st = "(?:(?:stell|stelle|starte|start|mach|mache|setz|setze) )?(?:mir )?(?:einen |den |ein |neuen |neuer )?"
        return when {
            Regex("^${st}timer(?: stellen| starten| an)?$").matches(t) -> Nachfrage("Wie lange soll der Timer laufen?") { a -> if (Zeit.dauer(a) != null) Befehl("timer", zeit = Zeit.saeubern(a)) else null }
            Regex("^(?:${st}wecker(?: stellen| an)?|weck mich|wecke mich)$").matches(t) -> Nachfrage("Für wann?") { a -> if (Zeit.uhrzeit(a) != null) Befehl("wecker", zeit = Zeit.saeubern(a)) else null }
            Regex("^(?:navigation|navigiere|navigier|route|starte (?:die |eine )?(?:navigation|route)|(?:die )?navigation starten)$").matches(t) ->
                Nachfrage("Wohin?") { a -> glatt(a).removePrefix("nach ").removePrefix("zum ").removePrefix("zur ").removePrefix("zu ").takeIf { it.isNotBlank() }?.let { Befehl("navigation", text = it) } }
            else -> Regex("^(?:schreib|schreibe|schick|schicke|sende) (?:(?:eine |ne )?$KANAL an (.+)|(.+?) (?:eine |ne )?$KANAL)$").find(t)?.groupValues?.let { g ->
                val wer = g[1].ifEmpty { g[2] }; if (wer in setOf("mir", "eine", "per") || " dass " in t) return null
                Nachfrage("Was soll ich schreiben?") { a -> if (a.isBlank()) null else Befehl("nachricht", text = a.trim(), wert = wer + if ("whats" in t) "|whatsapp" else "") }
            }
        }
    }
}
