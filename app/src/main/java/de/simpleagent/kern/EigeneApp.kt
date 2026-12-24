package de.simpleagent.kern

/** Ein Befehl, den eine selbst programmierte App anbietet. "*" im Satz steht für freien Text. */
data class EigenerBefehl(val name: String, val beschreibung: String, val saetze: List<String>) {
    /** Null: passt nicht. Sonst der Text, der für "*" gesagt wurde. */
    fun passt(gesagt: String): String? {
        val t = Regeln.glatt(gesagt)
        for (s in saetze) {
            val muster = Regeln.glatt(s).split("*").joinToString("(.+)") { Regex.escape(it) }
            Regex("^$muster$").find(t)?.let { return it.groupValues.getOrElse(1) { "" }.trim() }
        }
        return null
    }

    companion object {
        /** Eine Zeile: name | Beschreibung | Satz 1 | Satz 2 ... */
        fun lese(zeile: String): EigenerBefehl? {
            val t = zeile.split("|").map { it.trim() }
            if (t.size < 3 || !Regex("[a-z0-9_]{1,40}").matches(t[0])) return null
            return EigenerBefehl(t[0], t[1].take(200), t.drop(2).filter { it.isNotEmpty() && it != "*" && it.count { c -> c == '*' } <= 1 })
                .takeIf { it.saetze.isNotEmpty() }
        }
    }
}

data class EigeneApp(val paket: String, val klasse: String, val name: String, val signatur: String, val befehle: List<EigenerBefehl>) {
    /** Mit Signatur: Eine fremde App mit gleichem Paketnamen erbt die Freigabe nicht. */
    val zugriff get() = Zugriff("app:$paket:$signatur", name, befehle.joinToString(", ") { it.beschreibung.ifEmpty { it.name } })
}
