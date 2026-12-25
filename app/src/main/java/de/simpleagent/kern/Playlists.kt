package de.simpleagent.kern

import org.json.JSONObject

/** Playlists, die der Nutzer mit Namen und Link eingetragen hat, und die Lieblingssongs von Spotify. */
object Playlists {
    const val SPOTIFY = "com.spotify.music"
    /** Dafür gibt es keinen Link zum Teilen. Die Endung ":play" startet, statt nur zu öffnen. */
    const val LIEBLINGE = "spotify:collection:tracks:play"

    private fun glatt(t: String) = t.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        .replace(Regex("^(?:(?:meine|die|der|den|das|mir) )+"), "").replace(Regex(" (?:auf|bei|in|von) spotify$"), "")
    private fun eng(t: String) = name(t)?.let { glatt(it).replace(" ", "") } ?: glatt(t).replace(" ", "")

    fun lieblinge(t: String) = eng(t) in setOf("lieblingssongs", "lieblingslieder", "lieblingssong", "lieblingslied", "lieblingstitel", "lieblingsmusik", "likedsongs", "gelikesongs", "gelikte", "geliktesongs", "gelikteliedern", "geliktelieder")
    /** "meine Playlist Sommer" -> "sommer". Null, wenn keine Playlist genannt ist. */
    fun name(t: String): String? = glatt(t).let { g -> Regex("^(?:playlist|playliste|wiedergabeliste) (?:namens |mit dem namen )?(.+)$|^(.+?) (?:playlist|playliste|wiedergabeliste)$").find(g)?.groupValues?.drop(1)?.first { it.isNotEmpty() } }
    fun finde(t: String, alle: Map<String, String>) = alle.entries.firstOrNull { eng(it.key) == eng(t) }?.toPair()

    /** Macht aus dem geteilten Link eine Adresse, die sofort abspielt. Null: kein Link. */
    fun adresse(eingabe: String): String? {
        val e = eingabe.trim()
        Regex("open\\.spotify\\.com/(?:intl-\\w+/)?(playlist|album|artist|track)/(\\w+)").find(e)?.let { return "spotify:${it.groupValues[1]}:${it.groupValues[2]}:play" }
        Regex("^spotify:[\\w:]+$").find(e)?.let { return if (e.endsWith(":play")) e else "$e:play" }
        return e.takeIf { Regex("^https://\\S+\\.\\S+$").matches(it) }
    }
    fun zuJson(m: Map<String, String>) = JSONObject(m).toString()
    fun ausJson(t: String) = JSONObject(t).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
}
