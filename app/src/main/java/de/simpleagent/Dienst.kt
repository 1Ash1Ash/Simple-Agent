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
    private var faden: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == STOPP) { stopSelf(); return START_NOT_STICKY }
        val n = Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle("Simple-Agent hört zu")
            .setContentText("Weckwort: ${Assistent.e.weckwortDatei ?: Assistent.e.weckwort}").setOngoing(true)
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
            if (Assistent.e.weckwortDatei != null) modell = WeckwortModell(this, datei(this))
            var mik: Mikrofon? = Mikrofon()
            val vorlauf = ArrayDeque<FloatArray>() // Die Pause-Erkennung merkt Sprache erst kurz nach dem Anfang.
            var aktiv = false; var ruhe = 0; var gerufenBis = 0L; var fehler = 0; var taub = false

            fun ruhig() { vad.reset(); vad.clear(); vorlauf.clear(); if (aktiv) satz.ende(); aktiv = false; modell?.vergiss() }
            fun gerufen() { gerufenBis = System.currentTimeMillis() + 7000; Assistent.zustand = Assistent.Zustand.HOERT; Assistent.piep() }
            fun text(t: String) {
                if (t.isEmpty()) return
                val offen = System.currentTimeMillis() < gerufenBis
                if (Assistent.wartetAufJa) { Gehirn.jaNein(t)?.let(Assistent::beantworte); return }
                if (Assistent.zustand == Assistent.Zustand.DENKT) return
                val rest = if (offen) wort.nachWeckwort(t) ?: t else if (modell == null) wort.nachWeckwort(t) else null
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
                if (gerufenBis in 1..System.currentTimeMillis() && !aktiv) {
                    gerufenBis = 0; if (Assistent.zustand == Assistent.Zustand.HOERT && !Assistent.wartetAufJa) Assistent.zustand = Assistent.Zustand.WARTET
                }
                if (modell?.hoere(a) == true && gerufenBis == 0L && !Assistent.wartetAufJa) { ruhig(); gerufen(); continue }
                vad.acceptWaveform(a); val sprache = vad.isSpeechDetected(); while (!vad.empty()) vad.pop()
                // Mit eigener Weckwort-Datei bleibt die Spracherkennung bis zum Ruf ganz aus.
                if (modell != null && gerufenBis == 0L && !Assistent.wartetAufJa && !aktiv) continue
                if (!aktiv) {
                    vorlauf.addLast(a); if (vorlauf.size > 16) vorlauf.removeFirst()
                    if (!sprache) continue
                    aktiv = true; ruhe = 0
                    val v = vorlauf.toList(); vorlauf.clear()
                    v.forEach { x -> satz.fuettere(x)?.let(::text) }
                    continue
                }
                val t = satz.fuettere(a)
                if (gerufenBis > 0 || Assistent.wartetAufJa) Assistent.mitschrift = satz.bisher
                if (t != null) { aktiv = false; text(t); continue }
                ruhe = if (sprache) 0 else ruhe + 1
                if (ruhe > 20) { aktiv = false; text(satz.ende()) }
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
        @Volatile var laeuft = false; private set
        fun datei(c: android.content.Context) = File(c.filesDir, "weckwort.onnx")
    }
}
