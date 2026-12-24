package de.simpleagent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import de.simpleagent.kern.EigenerSatz
import de.simpleagent.kern.Stufe
import de.simpleagent.kern.Zugriff
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class HelferArt { KEINER, HANDY, CLOUD }

class Einstellungen(ctx: Context) {
    private val p = ctx.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    // Unbekannt oder kaputt zählt immer als AUS.
    fun stufe(z: Zugriff) = Stufe.entries.find { it.name == p.getString("stufe_${z.id}", null) } ?: Stufe.AUS
    fun setze(z: Zugriff, s: Stufe) = p.edit { putString("stufe_${z.id}", s.name) }

    var weckwort: String
        get() = p.getString("weckwort", null) ?: "Computer"
        set(v) = p.edit { putString("weckwort", v.trim().ifEmpty { "Computer" }) }

    /** Name der eigenen Weckwort-Datei, oder null. */
    var weckwortDatei: String?
        get() = p.getString("weckwort_datei", null)
        set(v) = p.edit { putString("weckwort_datei", v) }

    var wetterort: String
        get() = p.getString("wetterort", null).orEmpty()
        set(v) = p.edit { putString("wetterort", v.trim()) }

    /** Einmal am Tag beim Öffnen der App nach einer neuen Version sehen. */
    var updatesSuchen: Boolean
        get() = p.getBoolean("updates_suchen", true)
        set(v) = p.edit { putBoolean("updates_suchen", v) }
    var letzteSuche: Long
        get() = p.getLong("letzte_suche", 0)
        set(v) = p.edit { putLong("letzte_suche", v) }

    /** Lief das Zuhören zuletzt? Dann erinnert die App nach einem Neustart daran. */
    var sollHoeren: Boolean
        get() = p.getBoolean("soll_hoeren", false)
        set(v) = p.edit { putBoolean("soll_hoeren", v) }

    var helfer: HelferArt
        get() = HelferArt.entries.find { it.name == p.getString("helfer", null) } ?: HelferArt.KEINER
        set(v) = p.edit { putString("helfer", v.name) }

    var saetze: List<EigenerSatz>
        get() = p.getString("saetze", null)?.let { runCatching { EigenerSatz.ausJson(it) }.getOrNull() } ?: emptyList()
        set(v) = p.edit { putString("saetze", EigenerSatz.zuJson(v)) }

    /** Der Cloud-Schlüssel liegt nur verschlüsselt auf dem Handy; der Hauptschlüssel verlässt den Android-Keystore nie. */
    var cloudSchluessel: String?
        get() = p.getString("cloud", null)?.let { s -> runCatching {
            val b = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance(ART).apply { init(Cipher.DECRYPT_MODE, haupt(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrNull() }
        set(v) = if (v.isNullOrBlank()) p.edit { remove("cloud") } else {
            val c = Cipher.getInstance(ART).apply { init(Cipher.ENCRYPT_MODE, haupt()) }
            p.edit { putString("cloud", Base64.encodeToString(c.iv + c.doFinal(v.trim().toByteArray()), Base64.NO_WRAP)) }
        }

    private fun haupt(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("haupt", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("haupt", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private companion object { const val ART = "AES/GCM/NoPadding" }
}
