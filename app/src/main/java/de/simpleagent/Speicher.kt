package de.simpleagent

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.simpleagent.kern.Merker
import org.json.JSONObject
import java.io.File

/** Listen und Gemerktes auf dem Handy. */
object Speicher {
    var jetzt by mutableStateOf(Merker()); private set
    private lateinit var datei: File

    fun start(ctx: Context) {
        datei = File(ctx.filesDir, "merker.json")
        jetzt = runCatching { Merker.ausJson(JSONObject(datei.readText())) }.getOrDefault(Merker())
    }

    /** Erst wenn es sicher auf dem Speicher liegt, gilt es. */
    @Synchronized fun aendere(tu: (Merker) -> Merker) {
        val m = tu(jetzt); val neu = File(datei.path + ".neu")
        neu.writeText(m.zuJson().toString()); check(neu.renameTo(datei)) { "Speichern fehlgeschlagen" }
        jetzt = m
    }
}
