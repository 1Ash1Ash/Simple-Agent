package de.simpleagent

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import de.simpleagent.kern.Gehirn
import de.simpleagent.kern.Regeln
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
        if (i?.action == RUF) {
            // Wer das Zuhören eingeschaltet hat, will es nach dem Befehl behalten. Nur sonst geht es danach wieder aus.
            ruf = true; if (Assistent.e.sollHoeren) einmal = false else if (faden == null) einmal = true
        } else { einmal = false; Assistent.e.sollHoeren = true }
        val n = hinweis()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY } // Android verbietet den Start aus dem Hintergrund.
        if (faden == null) {
            an = true; laeuft = true; Assistent.zeige()
            wach = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SimpleAgent:hoeren").apply { setReferenceCounted(false); acquire() }
            faden = Thread(::hoere, "hoeren").also { it.start() }
        }
        return START_NOT_STICKY
    }

    /** Ohne ihn schläft der Prozessor bei ausgeschaltetem Bildschirm auf manchen Handys trotz laufender Aufnahme ein. */
    private var wach: PowerManager.WakeLock? = null

    private fun hinweis(problem: String? = null): Notification = Notification.Builder(this, Assistent.KANAL_DIENST).setSmallIcon(R.drawable.ic_mic).setContentTitle("Simple-Agent hört zu")
            .setContentText(problem ?: if (einmal) "Nur für diesen einen Befehl" else "Weckwort: ${Assistent.e.rufname}").setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, "Ausschalten",
                PendingIntent.getService(this, 1, Intent(this, Dienst::class.java).setAction(STOPP), PendingIntent.FLAG_IMMUTABLE)).build()).build()

    override fun onDestroy() { an = false; laeuft = false; wach?.release(); Assistent.beantworte(false); Assistent.redest = false; Assistent.ohr = false; Assistent.mitschrift = ""; Assistent.zeige(); super.onDestroy() }

    private fun hoere() {
        while (true) {
            neuesWort = false; lausche()
            if (!neuesWort || !an) return
            wach?.acquire(); getSystemService(android.app.NotificationManager::class.java).notify(1, hinweis())
        }
    }

    private fun lausche() {
        var modell: WeckwortModell? = null; var mik: Mikrofon? = null; val zu = mutableListOf<() -> Unit>()
        // Im Hintergrund zählt das: Mit normalem Vorrang käme die Erkennung auf langsamen Kernen nicht hinterher.
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        try {
            val vad = Hoeren.vad(this).also { zu += it::release }; val satz = Satz(Hoeren.erkenner(this)).also { zu += it::close }
            Assistent.stimmeBereit()
            val wort = Weckwort(Assistent.e.weckwort)
            val datei = Assistent.e.weckwortDatei?.let { datei(this) }
            // Ohne eigene Datei ist das Modell nur eine Hilfe: Lädt es nicht, hört die Spracherkennung allein zu.
            val m = try { WeckwortModell(this, datei, Assistent.e.weckwortAb, Assistent.e.weckwortBreite, if (datei == null) Einsprechen.lies(this) else null) } catch (f: Throwable) {
                if (datei != null) throw IllegalStateException("Die Weckwort-Datei lässt sich nicht laden")
                android.util.Log.e("SimpleAgent", "Wort-Modell", f); null
            }
            modell = m
            // Für das voreingestellte Wort hilft das eingebaute Modell der Spracherkennung. Jedes andere Wort erkennt sie allein.
            val eingebaut = datei == null && Assistent.e.weckwort.lowercase().removePrefix("hey ").trim() == "computer"
            val vorlauf = ArrayDeque<FloatArray>() // Die Pause-Erkennung merkt Sprache erst kurz nach dem Anfang.
            var aktiv = false; var ruhe = 0; var gerufenBis = 0L; var fehler = 0; var taub = false
            var nein = 0f; var ruheBis = 0L
            var stumm = false; var takt = 0; var umsteigen = 0; var zweifel = false; var fast = 0f
            var ohneRuf = false // Das offene Ohr folgt auf eine andere Frage, nicht auf das Weckwort.

            val strom = getSystemService(PowerManager::class.java)
            fun melde(t: String?) = getSystemService(android.app.NotificationManager::class.java).notify(1, hinweis(t))
            /** Bildschirm aus und so eingestellt. Ein laufender Befehl und eine offene Rückfrage gehen noch zu Ende. */
            fun schlaeft() = !Assistent.e.hoertDunkel && !strom.isInteractive && !einmal && !ruf && gerufenBis == 0L && !satz.gerufen &&
                !Assistent.wartetAufJa && !Assistent.beschaeftigt && !Assistent.nachhaken && !Assistent.weiter

            fun ruhig() { vad.reset(); vad.clear(); vorlauf.clear(); if (aktiv) satz.ende(); aktiv = false; m?.vergiss(); nein = 0f }
            fun gerufen() { gerufenBis = System.currentTimeMillis() + 7000; ohneRuf = false; zweifel = false; Assistent.zweifel = false; Assistent.ohrFolgt = false; Assistent.ohr = true; Assistent.piep(); Assistent.bereite(); Obenauf.zeige() }
            fun naechste() { gerufenBis = System.currentTimeMillis() + NAECHSTE; ohneRuf = true; Assistent.ohrFolgt = true; Assistent.ohr = true }
            // Unsicher, ob ich gemeint war. Ich höre zu, führe aber nur aus, was ohne KI eindeutig ein Befehl ist.
            fun vielleicht() { naechste(); zweifel = true; Assistent.zweifel = true; if (Mikrofone.jetzt != "Handy") Assistent.piep(); Obenauf.zeige() }
            fun ohrZu() { gerufenBis = 0; ohneRuf = false; zweifel = false; Assistent.zweifel = false; Assistent.ohr = false; if (!aktiv) Assistent.mitschrift = "" }
            fun text(t: String, imSatz: Boolean) {
                val n = nein; nein = 0f
                if (Assistent.wartetAufJa) {
                    // Ein einzelnes „Nein“ überhört die Spracherkennung manchmal, dann hilft das Wort-Modell. Für „Ja“ ist es
                    // nicht sicher genug: Es verwechselt „Na“ und „Jan“ damit, und ein falsches Ja führt etwas aus.
                    val r = Gehirn.jaNein(t) ?: if (t.count { it == ' ' } <= 1 && n >= NEIN_AB) false else null
                    if (r != null) Assistent.beantworte(r) else Assistent.unklar(); return
                }
                val unsicher = satz.nachVielleicht.takeIf { !imSatz && gerufenBis == 0L && wort.nachWeckwort(t) == null }
                if (unsicher != null) {
                    // „Computer, mach lauter“ in einem Atemzug, oder erst nur das undeutliche Weckwort.
                    if (unsicher.count { it.isLetter() } > 2) { Assistent.frage(unsicher, true, ohneRuf = true, nurSicher = true) } else vielleicht()
                    return
                }
                if (t.isEmpty() && !imSatz) return
                val offen = System.currentTimeMillis() < gerufenBis
                val rest = if (offen) wort.nachWeckwort(t) ?: t.ifEmpty { null } else if (datei != null) null else wort.nachWeckwort(t) ?: if (imSatz) satz.nachRuf else null
                when {
                    rest == null -> {}
                    rest.isBlank() -> gerufen()
                    else -> {
                        Obenauf.zeige()
                        val folgt = offen && ohneRuf && wort.nachWeckwort(t) == null
                        val sicher = zweifel && folgt
                        ohrZu(); Assistent.frage(rest, true, folgt, sicher)
                        if (Assistent.e.hintereinander && !sicher) naechste()
                    }
                }
            }

            while (an) {
                if (neuesWort && !Assistent.beschaeftigt && !Assistent.wartetAufJa) { ruhig(); ohrZu(); break }
                if (Mikro.verliehen) { mik?.close(); mik = null; if (!taub) { taub = true; ruhig() }; Thread.sleep(150); continue }
                if (takt % 10 == 0 && schlaeft()) {
                    // Mikrofon wirklich zu, und das Handy darf schlafen.
                    mik?.close(); mik = null; ruhig(); melde("Pausiert, solange der Bildschirm aus ist"); wach?.release()
                    while (an && schlaeft()) Thread.sleep(200)
                    if (!an) break
                    wach?.acquire(); stumm = false; melde(null)
                }
                val a = try { (mik ?: Mikrofon(this).also { mik = it }).lies() } catch (f: RuntimeException) { android.util.Log.w("SimpleAgent", "Mikrofon", f); null }
                if (a == null) {
                    // Belegt, zum Beispiel durch einen Anruf oder die Kamera. Dranbleiben, statt das Zuhören zu beenden.
                    mik?.close(); mik = null; fehler++
                    if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) throw IllegalStateException("Das Mikrofon ist nicht mehr erlaubt")
                    if (einmal && fehler > 20) throw IllegalStateException("Mikrofon nicht verfügbar")
                    if (fehler == 6) { ruhig(); melde("Pausiert: Das Mikrofon ist gerade belegt") }
                    Thread.sleep(if (fehler < 20) 500 else 2000); continue
                }
                if (fehler >= 6) melde(null)
                fehler = 0
                if (++takt % 60 == 0 && mik?.stumm != stumm) {
                    stumm = !stumm
                    melde(if (stumm) "Pausiert: Eine andere App benutzt das Mikrofon" else null)
                }
                // Zweimal nacheinander gleich, damit ein kurzer Ton in einer anderen App nicht hin und her schaltet.
                if (takt % 45 == 0 && !aktiv && gerufenBis == 0L && !Assistent.wartetAufJa && !Assistent.beschaeftigt) {
                    if (mik?.wechseln() != true) umsteigen = 0 else if (++umsteigen >= 2) { umsteigen = 0; mik?.close(); mik = null; ruhig(); continue }
                }
                // Die eigene Stimme nicht mithören.
                if (Assistent.spricht) { if (!taub) { taub = true; ruhig() }; ohrZu(); Assistent.redest = false; continue }
                taub = false
                if (Einsprechen.neu) { Einsprechen.neu = false; if (datei == null) m?.setzeMuster(Einsprechen.lies(this) ?: FloatArray(0)) }
                if (Assistent.ohr || Assistent.wartetAufJa) Assistent.pegel = pegel(a)
                if (ruf || Assistent.nachhaken) { ruf = false; Assistent.nachhaken = false; Assistent.weiter = false; ruhig(); gerufen(); continue }
                if (Assistent.weiter) { Assistent.weiter = false; if (gerufenBis == 0L && !aktiv && !Assistent.wartetAufJa) naechste() }
                if (gerufenBis in 1..System.currentTimeMillis() && !aktiv) {
                    ohrZu()
                }
                if (einmal && gerufenBis == 0L && !Assistent.weiter && !Assistent.nachhaken && !aktiv && !Assistent.beschaeftigt && !Assistent.wartetAufJa) { stopSelf(); break }
                val wartet = gerufenBis == 0L && !Assistent.wartetAufJa
                m?.hoere(a)?.let { w ->
                    nein = maxOf(nein, w.nein); if (eingebaut && !einmal) fast = w.computer
                    if (!wartet || einmal || System.currentTimeMillis() < ruheBis) return@let
                    if (datei != null && w.eigenes >= 0.5f) { ruheBis = System.currentTimeMillis() + 1500; ruhig(); gerufen() }
                    // Die Spracherkennung läuft schon mit und kennt den Rest des Satzes. Sie erfährt nur, wo er anfängt.
                    // Nur am Satzanfang: Mitten im Gespräch ist „Computer“ kein Ruf.
                    else if (eingebaut && w.ruf && (!aktiv || satz.sekunden < 2.5f)) {
                        ruheBis = System.currentTimeMillis() + 1500
                        if (aktiv) { satz.rufHier(); Assistent.ohrFolgt = false; Assistent.ohr = true; Assistent.bereite(); Obenauf.zeige() } else { ruhig(); gerufen() }
                    }
                }
                if (wartet && gerufenBis != 0L) continue
                if (wartet && fast >= VIELLEICHT_AB && aktiv && !satz.gerufen && satz.sekunden < 2.5f) satz.vielleichtHier()
                fast = 0f
                vad.acceptWaveform(a); val sprache = vad.isSpeechDetected(); while (!vad.empty()) vad.pop()
                // Mit eigener Weckwort-Datei bleibt die Spracherkennung bis zum Ruf ganz aus.
                if (datei != null && gerufenBis == 0L && !Assistent.wartetAufJa && !aktiv) continue
                if (!aktiv) {
                    vorlauf.addLast(a); if (vorlauf.size > 16) vorlauf.removeFirst()
                    if (!sprache) continue
                    aktiv = true; ruhe = 0; Assistent.redest = gerufenBis > 0
                    val v = vorlauf.toList(); vorlauf.clear()
                    v.forEach { x -> satz.fuettere(x)?.let { text(it, false) } }
                    continue
                }
                val imSatz = satz.gerufen
                val pause = when {
                    Assistent.wartetAufJa -> if (Gehirn.jaNein(satz.bisher) != null) 0.45 else 0.75
                    gerufenBis > 0 || imSatz || wort.nachWeckwort(satz.bisher) != null -> Regeln.pause(wort.nachWeckwort(satz.bisher) ?: satz.bisher)
                    else -> 0.75
                }
                val t = satz.fuettere(a, pause > 1)
                if (gerufenBis > 0 || Assistent.wartetAufJa || imSatz) Assistent.mitschrift = satz.bisher
                fun fertig(x: String) { aktiv = false; Assistent.redest = false; if (gerufenBis == 0L) ohrZu(); text(x, imSatz) }
                if (satz.gerufen) Assistent.redest = true
                if (t != null) { fertig(t); continue }
                ruhe = if (sprache) 0 else ruhe + 1
                if (!sprache && Hoeren.VAD_STILLE + ruhe * Mikrofon.STUECK / Hoeren.RATE.toDouble() >= pause) fertig(satz.ende())
            }
        } catch (f: Throwable) {
            android.util.Log.e("SimpleAgent", "Zuhören", f)
            if (an) Assistent.fehler("Zuhören beendet: ${f.message}")
            stopSelf()
        } finally { mik?.close(); modell?.close(); zu.forEach { it() }; wach?.release() }
    }

    /** Leises Sprechen soll schon sichtbar ausschlagen, darum Dezibel: -50 bis -12. */
    private fun pegel(a: FloatArray): Float {
        var s = 0f; for (x in a) s += x * x
        return ((10 * kotlin.math.log10(s / a.size + 1e-9f) + 50) / 38).coerceIn(0f, 1f)
    }

    companion object {
        const val STOPP = "stopp"
        const val RUF = "ruf"
        /** Zwischen diesem Wert und dem sicheren Ruf ([WeckwortModell.Werte.ruf]) frage ich nach: rettet bei Lärm etwa jeden zehnten Ruf. */
        const val VIELLEICHT_AB = 0.5f
        /** So lange darf die nächste Frage ohne Weckwort kommen. */
        const val NAECHSTE = 5000L
        const val NEIN_AB = 0.7f
        @Volatile var laeuft = false; private set
        /** Das Weckwort hat sich geändert. Das Zuhören fängt damit von selbst neu an. */
        @Volatile var neuesWort = false
        fun datei(c: android.content.Context) = File(c.filesDir, "weckwort.onnx")
    }
}
