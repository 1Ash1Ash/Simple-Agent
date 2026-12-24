package de.simpleagent

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import de.simpleagent.kern.Gehirn
import de.simpleagent.kern.Weckwort
import java.io.File

/**
 * Hört dauerhaft zu, mit sichtbarer Benachrichtigung. Der Ton bleibt im Arbeitsspeicher:
 * nichts wird gespeichert oder verschickt. Die Spracherkennung läuft nur, wenn jemand spricht.
 */
class Dienst : Service() {
    @Volatile private var an = false
    @Volatile private var ruf = false
    /** Per Knopf gerufen, ohne dauerhaftes Zuhören: nach der Antwort wieder aus. */
    @Volatile private var einmal = false
    private var faden: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == STOPP) { Assistent.e.sollHoeren = false; stopSelf(); return START_NOT_STICKY }
        if (i?.action == RUF) { ruf = true; if (faden == null) einmal = true } else { einmal = false; Assistent.e.sollHoeren = true }
        val n = Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle("Simple-Agent hört zu")
            .setContentText(if (einmal) "Nur für diesen einen Befehl" else "Weckwort: ${Assistent.e.weckwortDatei ?: Assistent.e.weckwort}").setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, "Ausschalten",
                PendingIntent.getService(this, 1, Intent(this, Dienst::class.java).setAction(STOPP), PendingIntent.FLAG_IMMUTABLE)).build()).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY } // Android verbietet den Start aus dem Hintergrund.
        if (faden == null) { an = true; laeuft = true; Assistent.zustand = Assistent.Zustand.WARTET; faden = Thread(::hoere, "hoeren").also { it.start() } }
        return START_NOT_STICKY
    }

    override fun onDestroy() { an = false; laeuft = false; Assistent.beantworte(false); Assistent.zustand = Assistent.Zustand.AUS; super.onDestroy() }

    private fun hoere() {
        var modell: WeckwortModell? = null
        try {
            val vad = Hoeren.vad(this); val satz = Satz(Hoeren.erkenner(this))
            val wort = Weckwort(Assistent.e.weckwort)
            val datei = Assistent.e.weckwortDatei?.let { datei(this) }
            val m = WeckwortModell(this, datei); modell = m
            // Für „Computer“ hilft das eingebaute Modell der Spracherkennung. Jedes andere Wort erkennt sie allein.
            val eingebaut = datei == null && Assistent.e.weckwort.lowercase().removePrefix("hey ").trim() == "computer"
            var mik: Mikrofon? = Mikrofon()
            val vorlauf = ArrayDeque<FloatArray>() // Die Pause-Erkennung merkt Sprache erst kurz nach dem Anfang.
            var aktiv = false; var ruhe = 0; var gerufenBis = 0L; var fehler = 0; var taub = false
            var ja = 0f; var nein = 0f; var ruheBis = 0L

            fun ruhig() { vad.reset(); vad.clear(); vorlauf.clear(); if (aktiv) satz.ende(); aktiv = false; m.vergiss(); ja = 0f; nein = 0f }
            fun gerufen() { gerufenBis = System.currentTimeMillis() + 7000; Assistent.zustand = Assistent.Zustand.HOERT; Assistent.piep() }
            fun text(t: String, imSatz: Boolean) {
                val j = ja; val n = nein; ja = 0f; nein = 0f
                if (Assistent.wartetAufJa) {
                    // Ein einzelnes "Ja" überhört die Spracherkennung oft. Dann entscheidet das eigene Wort-Modell, im Zweifel für Nein.
                    val r = Gehirn.jaNein(t) ?: if (t.count { it == ' ' } > 1) null else if (n >= NEIN_AB) false else if (j >= JA_AB && n < NEIN_AB / 2) true else null
                    r?.let(Assistent::beantworte); return
                }
                if (t.isEmpty() && !imSatz || Assistent.beschaeftigt) return
                val offen = System.currentTimeMillis() < gerufenBis
                val rest = if (offen) wort.nachWeckwort(t) ?: t.ifEmpty { null } else if (datei != null) null else wort.nachWeckwort(t) ?: if (imSatz) satz.nachRuf else null
                when {
                    rest == null -> {}
                    rest.isBlank() -> gerufen()
                    else -> { gerufenBis = 0; Assistent.frage(rest, true) }
                }
            }

            while (an) {
                if (Mikro.verliehen) { mik?.close(); mik = null; if (!taub) { taub = true; ruhig() }; Thread.sleep(150); continue }
                val a = (mik ?: Mikrofon().also { mik = it }).lies()
                if (a == null) { mik?.close(); mik = null; if (++fehler > 20) throw IllegalStateException("Mikrofon verloren"); Thread.sleep(500); continue }
                fehler = 0
                // Die eigene Stimme nicht mithören.
                if (Assistent.spricht) { if (!taub) { taub = true; ruhig() }; if (gerufenBis > 0) gerufenBis = 0; continue }
                taub = false
                if (ruf || Assistent.nachhaken) { ruf = false; Assistent.nachhaken = false; ruhig(); gerufen(); continue }
                if (gerufenBis in 1..System.currentTimeMillis() && !aktiv) {
                    gerufenBis = 0; if (Assistent.zustand == Assistent.Zustand.HOERT && !Assistent.wartetAufJa) Assistent.zustand = Assistent.Zustand.WARTET
                }
                if (einmal && gerufenBis == 0L && !aktiv && !Assistent.beschaeftigt && !Assistent.wartetAufJa) { stopSelf(); break }
                val wartet = gerufenBis == 0L && !Assistent.wartetAufJa
                m.hoere(a)?.let { w ->
                    ja = maxOf(ja, w.ja); nein = maxOf(nein, w.nein)
                    if (!wartet || einmal || Assistent.beschaeftigt || System.currentTimeMillis() < ruheBis) return@let
                    if (datei != null && w.eigenes >= 0.5f) { ruheBis = System.currentTimeMillis() + 1500; ruhig(); gerufen() }
                    // Die Spracherkennung läuft schon mit und kennt den Rest des Satzes. Sie erfährt nur, wo er anfängt.
                    // Nur am Satzanfang: Mitten im Gespräch ist „Computer“ kein Ruf.
                    else if (eingebaut && w.computer >= COMPUTER_AB && (!aktiv || satz.sekunden < 2.5f)) {
                        ruheBis = System.currentTimeMillis() + 1500
                        if (aktiv) { satz.rufHier(); Assistent.zustand = Assistent.Zustand.HOERT } else { ruhig(); gerufen() }
                    }
                }
                if (wartet && gerufenBis != 0L) continue
                vad.acceptWaveform(a); val sprache = vad.isSpeechDetected(); while (!vad.empty()) vad.pop()
                // Mit eigener Weckwort-Datei bleibt die Spracherkennung bis zum Ruf ganz aus.
                if (datei != null && gerufenBis == 0L && !Assistent.wartetAufJa && !aktiv) continue
                if (!aktiv) {
                    vorlauf.addLast(a); if (vorlauf.size > 16) vorlauf.removeFirst()
                    if (!sprache) continue
                    aktiv = true; ruhe = 0
                    val v = vorlauf.toList(); vorlauf.clear()
                    v.forEach { x -> satz.fuettere(x)?.let { text(it, false) } }
                    continue
                }
                val imSatz = satz.gerufen
                val t = satz.fuettere(a)
                if (gerufenBis > 0 || Assistent.wartetAufJa || imSatz) Assistent.mitschrift = satz.bisher
                if (t != null) { aktiv = false; text(t, imSatz); continue }
                ruhe = if (sprache) 0 else ruhe + 1
                if (ruhe > 20) { aktiv = false; text(satz.ende(), imSatz) }
            }
            mik?.close(); satz.close(); vad.release()
        } catch (f: Exception) {
            android.util.Log.e("SimpleAgent", "Zuhören", f)
            if (an) Assistent.fehler("Zuhören beendet: ${f.message}")
            stopSelf()
        } finally { modell?.close() }
    }

    companion object {
        const val STOPP = "stopp"
        const val RUF = "ruf"
        // Gemessen mit tools/weckwort_training. Ein falsches Ja führt etwas aus, darum ist es am strengsten.
        const val COMPUTER_AB = 0.7f
        const val JA_AB = 0.9f
        const val NEIN_AB = 0.6f
        @Volatile var laeuft = false; private set
        fun datei(c: android.content.Context) = File(c.filesDir, "weckwort.onnx")
    }
}
