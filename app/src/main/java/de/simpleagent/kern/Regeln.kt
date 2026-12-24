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
        m("nächstes lied|nächster titel|lied überspringen")?.let { return Befehl("musik", wert = "weiter") }
        m("voriges lied|letztes lied|lied zurück")?.let { return Befehl("musik", wert = "zurück") }

        m("(?:(?:stell|stelle|mach|mache|schalt|schalte) )?(?:den |die |meinen |alle )?(wecker|timer) (?:aus|ab|stoppen|abbrechen|löschen|ausschalten|ausstellen)|(?:stopp|stoppe|beende|lösch|lösche) (?:den |die |meinen |alle )?(wecker|timer)")
            ?.let { g -> return Befehl(g[1].ifEmpty { g[2] } + "_aus") }
        m("(?:zeig|zeige)(?: mir)? (?:den |die |meine |meinen |alle )?(wecker|timer)|(?:welche|wann (?:ist|geht|klingelt)) (?:der |mein |meine )?(wecker)(?: habe ich| sind an| gestellt| ist gestellt)?")
            ?.let { g -> return Befehl(g[1].ifEmpty { g[2] } + "_zeigen") }

        // Ab hier freier Text im Befehl. "und" kann zwei Befehle bedeuten: nicht raten.
        if (Regex("\\b(und|dann)\\b").containsMatchIn(t)) return null

        m("(?:weck|wecke) mich (.+)|(?:(?:stell|stelle) )?(?:mir )?(?:einen |den )?wecker ((?:auf|um|für) .+)")?.let { g ->
            val z = g[1].ifEmpty { g[2] }
            if (Zeit.uhrzeit(z) != null || Zeit.dauer(z) != null) return Befehl("wecker", zeit = z)
        }
        m("was steht (.+) an|(?:was für|welche) termine (?:habe|hab) ich (.+)|(?:habe|hab) ich (.+) termine|was (?:habe|hab) ich (.+) vor")
            ?.let { g -> return Befehl("termine_lesen", zeit = g.drop(1).first { it.isNotEmpty() }) }
        m("(?:navigiere|navigier|bring mich|route|navigation)(?: mich)? (?:nach|zur|zum|zu) (.+)")?.let { return Befehl("navigation", text = it[1]) }
        wetter(t)?.let { return it }
        m("(?:öffne|öffnet|starte) (?:die |den |das )?(?:app )?(.+?)(?: app)?")?.let { g ->
            if (!Regex("timer|wecker|musik|lied|stoppuhr|navigation|playlist").containsMatchIn(g[1])) return Befehl("app_oeffnen", text = g[1])
        }
        return null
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
            else -> null
        }
    }
}
