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

        // Ab hier freier Text im Befehl. "und" kann zwei Befehle bedeuten: nicht raten.
        if (Regex("\\b(und|dann)\\b").containsMatchIn(t)) return null

        m("(?:weck|wecke) mich (.+)|(?:(?:stell|stelle) )?(?:mir )?(?:einen |den )?wecker ((?:auf|um|für) .+)")?.let { g ->
            val z = g[1].ifEmpty { g[2] }
            if (Zeit.uhrzeit(z) != null || Zeit.dauer(z) != null) return Befehl("wecker", zeit = z)
        }
        m("was steht (.+) an|(?:was für|welche) termine (?:habe|hab) ich (.+)|(?:habe|hab) ich (.+) termine|was (?:habe|hab) ich (.+) vor")
            ?.let { g -> return Befehl("termine_lesen", zeit = g.drop(1).first { it.isNotEmpty() }) }
        m("(?:navigiere|navigier|bring mich|route|navigation)(?: mich)? (?:nach|zur|zum|zu) (.+)")?.let { return Befehl("navigation", text = it[1]) }
        m("(?:öffne|öffnet|starte) (?:die |den |das )?(?:app )?(.+?)(?: app)?")?.let { g ->
            if (!Regex("timer|wecker|musik|lied|stoppuhr|navigation|playlist").containsMatchIn(g[1])) return Befehl("app_oeffnen", text = g[1])
        }
        return null
    }
}
