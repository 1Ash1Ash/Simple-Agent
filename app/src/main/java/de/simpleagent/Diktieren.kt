package de.simpleagent

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Context
import de.simpleagent.kern.Diktattext

private fun Context.darfHoeren() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
private val haupt = Handler(Looper.getMainLooper())

private const val ROT = 0xFFFF3B4E.toInt()
private const val CYAN = 0xFF2FE6F2.toInt()
private const val NACHT = 0xFF07080A.toInt()

private fun Context.schrift(id: Int): Typeface = androidx.core.content.res.ResourcesCompat.getFont(this, id) ?: Typeface.MONOSPACE

private fun Context.knopf(t: String, farbe: Int, tu: () -> Unit) = Button(this).apply {
    text = t; setTextColor(farbe); typeface = schrift(R.font.rajdhani_700); isAllCaps = true; textSize = 17f; letterSpacing = .05f; stateListAnimator = null
    background = RippleDrawable(ColorStateList.valueOf(farbe and 0x55FFFFFF), GradientDrawable().apply { setColor(0xFF14161B.toInt()); setStroke((resources.displayMetrics.density + .5f).toInt(), farbe) }, null)
    setOnClickListener { tu() }
}

/** Diktat als Tastatur: schreibt in jedes Textfeld, in jeder App. */
class DiktatTastatur : InputMethodService() {
    private var d: Diktat? = null
    private lateinit var anzeige: TextView
    private lateinit var start: Button

    override fun onCreateInputView(): View {
        val dp = resources.displayMetrics.density
        anzeige = TextView(this).apply { setTextColor(CYAN); textSize = 16f; typeface = schrift(R.font.share_tech_mono); gravity = Gravity.CENTER; minHeight = (72 * dp).toInt() }
        start = knopf("● Diktieren", ROT) { if (d == null) hoere() else d?.stopp() }
        val reihe = LinearLayout(this).apply {
            fun rein(v: View, g: Float) = addView(v, LinearLayout.LayoutParams(0, (56 * dp).toInt(), g).apply { setMargins(4, 4, 4, 4) })
            rein(knopf("⌨", CYAN) { wechsle() }, 1f)
            rein(start, 3f)
            rein(knopf("⌫", CYAN) { wortWeg() }, 1f)
            rein(knopf("⏎", CYAN) { sendDefaultEditorAction(true).let { ok -> if (!ok) currentInputConnection?.commitText("\n", 1) } }, 1f)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(NACHT); val r = (12 * dp).toInt(); setPadding(r, r, r, r * 3)
            addView(anzeige); addView(reihe)
        }
    }

    private fun wechsle() {
        if (android.os.Build.VERSION.SDK_INT >= 28 && switchToPreviousInputMethod()) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun wortWeg() {
        val c = currentInputConnection ?: return
        if (!c.getSelectedText(0).isNullOrEmpty()) { c.commitText("", 1); return }
        val v = c.getTextBeforeCursor(60, 0)?.toString().orEmpty()
        if (v.isNotEmpty()) c.deleteSurroundingText(v.length - v.trimEnd().dropLastWhile { !it.isWhitespace() }.length, 0)
    }

    private fun hoere() {
        if (!darfHoeren()) { anzeige.text = "Bitte zuerst in Simple-Agent das Mikrofon erlauben."; return }
        start.text = "■ Stopp"; anzeige.text = "…"
        d = Diktat(this, true, { t -> haupt.post { anzeige.text = t } }, { t -> haupt.post { schreibe(t) } },
            { f -> haupt.post { d = null; start.text = "● Diktieren"; anzeige.text = f.orEmpty() } })
    }

    private fun schreibe(t: String) {
        val c = currentInputConnection ?: return
        anzeige.text = "…"
        if (t == Diktattext.LOESCHEN) { c.deleteSurroundingText(Diktattext.letzterSatz(c.getTextBeforeCursor(1000, 0)?.toString().orEmpty()), 0); return }
        c.commitText(Diktattext.abstand(c.getTextBeforeCursor(1, 0), t) + t, 1)
    }

    override fun onFinishInputView(ende: Boolean) { d?.stopp(); super.onFinishInputView(ende) }
    override fun onDestroy() { d?.abbruch(); d = null; super.onDestroy() }
}

/** Android-Spracherkennung für andere Apps (SpeechRecognizer). Das Mikrofonrecht der anfragenden App prüft Android. */
class ErkennungsDienst : RecognitionService() {
    private var d: Diktat? = null

    override fun onStartListening(i: Intent?, cb: Callback) {
        if (!darfHoeren()) { cb.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS); return }
        if (d != null) { cb.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY); return }
        val teile = i?.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false) == true
        fun paket(t: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(t)) }
        var gut = false; var begonnen = false
        fun beginn() { if (!begonnen) { begonnen = true; cb.beginningOfSpeech() } }
        cb.readyForSpeech(Bundle())
        d = Diktat(this, false,
            { t -> haupt.post { runCatching { beginn(); if (teile) cb.partialResults(paket(t)) } } },
            { t -> if (t != Diktattext.LOESCHEN) haupt.post { gut = true; runCatching { beginn(); cb.endOfSpeech(); cb.results(paket(t)) } } },
            { f -> haupt.post { d = null; if (!gut) runCatching { cb.error(if (f == null) SpeechRecognizer.ERROR_NO_MATCH else SpeechRecognizer.ERROR_AUDIO) } } })
    }
    override fun onStopListening(cb: Callback) { d?.stopp() }
    override fun onCancel(cb: Callback) { d?.abbruch(); d = null }
    override fun onDestroy() { d?.abbruch(); d = null; super.onDestroy() }
}

/** Fenster für Apps, die "Jetzt sprechen" per Intent anfordern. */
class DiktatFenster : Activity() {
    private var d: Diktat? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (!darfHoeren()) { startActivity(Intent(this, MainActivity::class.java)); setResult(RecognizerIntent.RESULT_AUDIO_ERROR); finish(); return }
        val t = TextView(this).apply {
            text = "Ich höre …"; textSize = 22f; setTextColor(CYAN); setBackgroundColor(NACHT); typeface = schrift(R.font.share_tech_mono); gravity = Gravity.CENTER
            minHeight = (180 * resources.displayMetrics.density).toInt(); setPadding(48, 48, 48, 48); setOnClickListener { d?.stopp() }
        }
        setContentView(t)
        var gut = false
        d = Diktat(this, false, { x -> runOnUiThread { t.text = x } }, { x -> if (x != Diktattext.LOESCHEN) runOnUiThread {
            gut = true; setResult(RESULT_OK, Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(x))); finish()
        } }, { runOnUiThread { if (!gut) { setResult(RecognizerIntent.RESULT_NO_MATCH); finish() } } })
    }
    override fun onStop() { super.onStop(); d?.abbruch(); if (!isFinishing) finish() }
}
