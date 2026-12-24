package de.simpleagent.kern

/** Ein vollständig geprüfter Schritt. [frage] sagt genau, was [tu] machen wird. */
class Plan(val zugriff: Zugriff, val frage: String, val tu: () -> String)

/** Fehler, der dem Nutzer so vorgelesen wird. */
class Hinweis(text: String) : Exception(text) { val text get() = message!! }

interface Umgebung {
    fun stufe(z: Zugriff): Stufe
    /** Blockiert bis zur Antwort. Keine Antwort zählt als Nein. */
    fun frage(text: String): Boolean
    /** Prüft und bereitet vor, führt aber noch nichts aus. */
    fun plane(b: Befehl): Plan
    fun eigeneApps(): List<EigeneApp>
    fun planeEigene(app: EigeneApp, b: EigenerBefehl, text: String): Plan
    fun eigeneBefehle(): List<EigenerSatz>
    fun planeSchritt(s: Schritt): Plan
    /** Winziger eingebauter Erkenner. Null heißt: unsicher, weitergeben. */
    fun erkenne(satz: String): Befehl?
    /** Null, wenn kein Helfer eingestellt ist. */
    fun helfer(): Helfer?
}

interface Helfer {
    /** Gesetzt, wenn die Anfrage das Handy verlässt. */
    val zugriff: Zugriff?
    fun hilf(satz: String, apps: List<EigeneApp>): Hilfe
}

/**
 * Eigene Befehle -> Regeln -> winziger Erkenner -> Helfer. Jede Aktion geht durch [ausfuehren];
 * es gibt keinen anderen Weg, egal welches Modell sie vorgeschlagen hat.
 */
class Gehirn(private val u: Umgebung) {

    fun verarbeite(satz: String): String = try { denke(satz) } catch (h: Hinweis) { h.text }

    private fun denke(satz: String): String {
        for (e in u.eigeneBefehle()) e.passt(satz)?.let { frei ->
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
        for (a in apps) for (b in a.befehle) b.passt(satz)?.let { return ausfuehren(u.planeEigene(a, b, it), u.stufe(a.zugriff)) }

        (Regeln.finde(satz) ?: u.erkenne(satz))?.let { return befehl(it) }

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
        fun kennung(a: EigeneApp, b: EigenerBefehl) = "${a.paket}/${b.name}"

        private val ja = setOf("ja", "jo", "jep", "klar", "gerne", "genau", "ok", "okay", "mach", "bestätigen", "jawohl")
        private val nein = setOf("nein", "nee", "ne", "nicht", "stopp", "stop", "abbrechen", "abbruch", "lass", "niemals")

        /** Null: weder Ja noch Nein. Ein Nein im Satz gewinnt immer. */
        fun jaNein(text: String): Boolean? {
            val w = Zeit.saeubern(text).replace(".", " ").split(" ").filter { it.isNotEmpty() }
            return when {
                w.any { it in nein } -> false
                w.size <= 4 && w.any { it in ja } -> true
                else -> null
            }
        }
    }
}
