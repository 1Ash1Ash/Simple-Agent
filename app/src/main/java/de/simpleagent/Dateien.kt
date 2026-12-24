package de.simpleagent

import android.content.Context
import java.io.File

/** Packt mitgelieferte Dateien aus, wenn eine Bibliothek echte Pfade braucht. Einmal je App-Version. */
object Dateien {
    @Synchronized fun auspacken(ctx: Context, pfad: String): File {
        val basis = File(ctx.noBackupFilesDir, "aus-${BuildConfig.VERSION_CODE}")
        if (!basis.exists()) ctx.noBackupFilesDir.listFiles { f -> f.name.startsWith("aus-") }?.forEach { it.deleteRecursively() }
        val ziel = File(basis, pfad); val fertig = File(basis, "$pfad.ok")
        if (!fertig.exists()) { kopiere(ctx, pfad, ziel); fertig.writeText("") }
        return ziel
    }

    private fun kopiere(ctx: Context, von: String, nach: File) {
        val kinder = ctx.assets.list(von).orEmpty()
        if (kinder.isEmpty()) {
            nach.parentFile!!.mkdirs()
            ctx.assets.open(von).use { e -> nach.outputStream().use { e.copyTo(it) } }
        } else kinder.forEach { kopiere(ctx, "$von/$it", File(nach, it)) }
    }
}
