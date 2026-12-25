package de.simpleagent.kern

/** Ein vollständig geprüfter Schritt. [frage] sagt genau, was [tu] machen wird. */
class Plan(val zugriff: Zugriff, val frage: String, val tu: () -> String)

/** Fehler, der dem Nutzer so vorgelesen wird. */
class Hinweis(text: String) : Exception(text) { val text get() = message!! }

/** Offene Rückfrage nach einer fehlenden Angabe. [bau] liefert null, wenn die Antwort keine war. */
class Nachfrage(val frage: String, val bau: (String) -> Befehl?)

/** [offen] gesetzt: Der nächste Satz ist wahrscheinlich die Antwort darauf. */
class Antwort(val text: String, val offen: Nachfrage? = null, val wege: List<Weg> = emptyList())

/** Wer den Satz verstanden hat. Steht im Verlauf bei jeder Antwort. */
enum class Weg(val text: String) {
    EIGENER("Eigener Befehl"), EIGENE_APP("Eigene App"), SOFORT("Sofortantwort, ohne KI"), REGEL("Feste Regel, ohne KI"), SCHNELL("Schnelles Modell"),
    HANDY("Handy-Modell"), CLOUD("Cloud-Modell"), NACHFRAGE("Nachfrage"), KEINER("Nicht erkannt")
}

interface Umgebung {
    fun stufe(z: Zugriff): Stufe
    /** Blockiert bis zur Antwort. Keine Antwort zählt als Nein. */
    fun frage(text: String): Boolean
    /** Prüft und bereitet vor, führt aber noch nichts aus. */
    fun plane(b: Befehl): Plan
    fun eigeneApps(): List<EigeneApp>
    fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String): Plan
    /** Antwort ohne Freigabe, weil sie nichts verändert und nichts verschickt (Uhrzeit, Rechnen ...). */
    fun sofort(satz: String): String?
    fun eigeneBefehle(): List<EigenerSatz>
    fun planeSchritt(s: Schritt): Plan
    /** Winziger eingebauter Erkenner. Null heißt: unsicher, weitergeben. */
    fun erkenne(satz: String): Befehl?
    /** Null, wenn kein Helfer eingestellt ist. */
    fun helfer(): Helfer?
}

interface Helfer {
    val weg: Weg
    /** Gesetzt, wenn die Anfrage das Handy verlässt. */
    val zugriff: Zugriff?
    fun hilf(satz: String, apps: List<EigeneApp>): Hilfe
}

/**
 * Eigene Befehle -> Regeln -> winziger Erkenner -> Helfer. Jede Aktion geht durch [ausfuehren];
 * es gibt keinen anderen Weg, egal welches Modell sie vorgeschlagen hat.
 */
class Gehirn(private val u: Umgebung) {

    private val wege = LinkedHashSet<Weg>()

    fun verarbeite(satz: String): String = antworte(satz).text

    fun antworte(satz: String, offen: Nachfrage? = null): Antwort {
        wege.clear()
        val a = versuche(satz, offen)
        return Antwort(a.text, a.offen, wege.ifEmpty { setOf(if (a.offen != null || offen != null) Weg.NACHFRAGE else Weg.KEINER) }.toList())
    }

    private fun versuche(satz: String, offen: Nachfrage?): Antwort = try {
        val b = offen?.bau?.invoke(satz)
        if (b != null) Antwort(befehl(b))
        else if (offen != null && jaNein(satz) == false) Antwort("Okay, ich lasse es.")
        else (if (eigener(satz)) null else Regeln.nachfrage(satz))?.let { Antwort(it.frage, it) } ?: Antwort(denke(satz))
    } catch (h: Hinweis) { Antwort(h.text) }

    private fun eigener(satz: String) = u.eigeneBefehle().any { it.passt(satz) != null } || u.eigeneApps().any { a -> a.befehle.any { it.passt(satz) != null } }

    private fun denke(satz: String): String {
        for (e in u.eigeneBefehle()) e.passt(satz)?.let { frei ->
            wege += Weg.EIGENER
            val teile = mutableListOf<String>()
            for (s in e.schritte) {
                // Schritte rufen keine eigenen Befehle auf, sonst könnten sie sich endlos selbst starten.
                val r = s.mit(frei)
                teile += try {
                    when (r.art) {
                        Schritt.Art.BEFEHL -> verstehe(r.inhalt)
                        Schritt.Art.SAGEN -> r.inhalt
                        else -> u.planeSchritt(r).let { ausfuehren(it, u.stufe(it.zugriff)) }
                    }
                } catch (h: Hinweis) { h.text }
            }
            return teile.filter { it.isNotBlank() }.joinToString(" ")
        }
        return verstehe(satz)
    }

    private fun verstehe(satz: String): String {
        val apps = u.eigeneApps()
        for (a in apps) for (b in a.befehle) b.passt(satz)?.let { wege += Weg.EIGENE_APP; return ausfuehren(u.planeEigene(a, b, it), u.stufe(a.zugriff)) }

        u.sofort(satz)?.let { wege += Weg.SOFORT; return it }
        Regeln.finde(satz)?.let { wege += Weg.REGEL; return befehl(it) }
        mehrere(satz)?.let { l -> return l.joinToString(" ") { try { it() } catch (h: Hinweis) { h.text } } }
        u.erkenne(satz)?.let { wege += Weg.SCHNELL; return befehl(it) }

        val helfer = u.helfer()
            ?: return "Das kenne ich nicht. Für schwierigere Sachen kannst du in der App ein stärkeres Modell einschalten."

        helfer.zugriff?.let { z ->
            when (u.stufe(z)) {
                Stufe.AUS -> return gesperrt(z)
                Stufe.FRAGEN -> if (!u.frage("Dafür brauche ich ${z.name}. Darf ich deinen Satz dorthin schicken?")) return "Okay, ich lasse es."
                Stufe.ERLAUBT -> {}
            }
        }
        val sichtbar = apps.filter { u.stufe(it.zugriff) != Stufe.AUS }
        wege += helfer.weg
        val h = helfer.hilf(satz, sichtbar)
        val ergebnisse = h.befehle.take(MAX_SCHRITTE).map { b ->
            try {
                val eigen = sichtbar.firstNotNullOfOrNull { a -> a.befehle.find { b.aktion == kennung(a, it) }?.let { a to it } }
                if (eigen != null) ausfuehren(u.planeEigene(eigen.first, eigen.second, b.text), u.stufe(eigen.first.zugriff))
                else befehl(b)
            } catch (f: Hinweis) { f.text }
        }
        return (listOf(h.antwort) + ergebnisse).filter { it.isNotBlank() }.joinToString(" ")
            .ifEmpty { "Dazu habe ich leider keine Antwort." }
    }

    /** "Mach das Licht an und öffne Spotify". Nur wenn jeder Teil für sich sicher ein Befehl ist, sonst null. */
    private fun mehrere(satz: String): List<() -> String>? {
        val teile = Regeln.glatt(satz).split(Regex("\\s+(?:und danach|und dann|und|danach|dann)\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (teile.size !in 2..MAX_SCHRITTE) return null
        return teile.map { t ->
            // "Eine Stunde und zehn Minuten" sind keine zwei Befehle.
            if (Zeit.dauer(t, streng = true) != null || t.split(" ").size == 1 && t !in EINWORT) return null
            val (weg, b) = Regeln.finde(t)?.let { Weg.REGEL to it } ?: (Weg.SCHNELL to u.erkenne(t))
            if (b != null) ({ wege += weg; befehl(b) }) else u.sofort(t)?.let { a -> { wege += Weg.SOFORT; a } } ?: return null
        }
    }

    private fun befehl(b: Befehl): String {
        val z = Zugriffe.fuer(b.aktion) ?: throw Hinweis("Das kann ich nicht.")
        // Vor dem Planen prüfen: Ist der Zugriff aus, wird auch nichts nachgeschlagen.
        if (u.stufe(z) == Stufe.AUS) return gesperrt(z)
        val plan = u.plane(b)
        return ausfuehren(plan, u.stufe(plan.zugriff))
    }

    private fun ausfuehren(p: Plan, stufe: Stufe): String = when (stufe) {
        Stufe.AUS -> gesperrt(p.zugriff)
        Stufe.FRAGEN -> if (u.frage(p.frage + "?")) p.tu() else "Okay, ich lasse es."
        Stufe.ERLAUBT -> p.tu()
    }

    private fun gesperrt(z: Zugriff) = "Der Zugriff ${z.name} ist aus. Du kannst ihn in der App freigeben."

    companion object {
        const val MAX_SCHRITTE = 5
        private val EINWORT = setOf("lauter", "leiser", "stumm", "musik")
        fun kennung(a: EigeneApp, b: EigenerBefehl) = "${a.paket}/${b.name}"

        private val ja = setOf("ja", "jo", "jep", "klar", "gerne", "genau", "ok", "okay", "mach", "bestätigen", "jawohl", "einverstanden", "einverstand")
        private val nein = setOf("nein", "nee", "ne", "nicht", "stopp", "stop", "abbrechen", "abbruch", "lass", "niemals")

        /** Null: weder Ja noch Nein. Ein Nein im Satz gewinnt immer. */
        fun jaNein(text: String): Boolean? {
            val w = Zeit.saeubern(text).replace(".", " ").replace(Regex("\\bein? verstanden"), "einverstanden").split(" ").filter { it.isNotEmpty() }
            return when {
                w.any { it in nein } -> false
                w.size <= 4 && w.any { it in ja } -> true
                else -> null
            }
        }
    }
}
