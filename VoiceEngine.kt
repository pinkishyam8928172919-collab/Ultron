package com.ultron.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class VoiceEngine(private val ctx: Context) {
    enum class Mode { OFF, WAKE, COMMAND }

    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null

    @Volatile var mode = Mode.OFF
    @Volatile var wakeEnabled = false
    @Volatile var lastError = 0

    var onState: (String, String) -> Unit = { _, _ -> }
    var onFinal: (String) -> Unit = {}
    var onWake: () -> Unit = {}
    var onLevel: (Float) -> Unit = {}

    private val wakeWords = listOf(
        "ultron", "altron", "ultran", "alteron", "oltron",
        "अल्ट्रॉन", "अल्ट्रान", "अल्ट्रोन", "अल्ट्रों", "अल्ट्रॉन"
    )

    fun startCommand() { main.post { begin(Mode.COMMAND) } }
    fun startWake() { main.post { if (mode != Mode.COMMAND) begin(Mode.WAKE) } }
    fun stopWake() { main.post { if (mode == Mode.WAKE) { destroy(); mode = Mode.OFF } } }
    fun stop() { main.post { destroy(); mode = Mode.OFF } }

    private fun destroy() {
        rec?.let {
            try { it.cancel() } catch (_: Throwable) {}
            try { it.destroy() } catch (_: Throwable) {}
        }
        rec = null
    }

    private fun begin(m: Mode) {
        destroy()
        mode = m
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            mode = Mode.OFF
            onState("idle", "")
            return
        }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(listener)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 300L)
        }
        try { r.startListening(i) } catch (_: Throwable) { mode = Mode.OFF; onState("idle", "") }
    }

    private fun first(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun restartWake(delayMs: Long) {
        destroy()
        main.postDelayed({ if (mode == Mode.WAKE) begin(Mode.WAKE) }, delayMs)
    }

    /** Returns true if a wake word was found and handled. */
    private fun checkWake(text: String): Boolean {
        val lower = text.lowercase()
        var idx = -1
        var len = 0
        for (w in wakeWords) {
            val i = lower.indexOf(w)
            if (i >= 0 && (idx < 0 || i < idx)) { idx = i; len = w.length }
        }
        if (idx < 0) return false
        val after = text.substring(idx + len).trim().trimStart(',', '.', ' ', '!')
        destroy()
        onWake()
        if (after.length >= 3) {
            mode = Mode.OFF
            onFinal(after)
        } else {
            begin(Mode.COMMAND)
        }
        return true
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) { if (mode == Mode.COMMAND) onState("listening", "Listening...") }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {
            if (mode == Mode.COMMAND) onLevel(((v + 2f) / 12f).coerceIn(0f, 1f))
        }
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, p: Bundle?) {}

        override fun onPartialResults(b: Bundle?) {
            val t = first(b) ?: return
            if (mode == Mode.COMMAND) onState("listening", t)
        }

        override fun onResults(b: Bundle?) {
            val t = first(b) ?: ""
            when (mode) {
                Mode.COMMAND -> { mode = Mode.OFF; destroy(); onFinal(t) }
                Mode.WAKE -> { if (!checkWake(t)) restartWake(300) }
                else -> {}
            }
        }

        override fun onError(e: Int) {
            lastError = e
            when (mode) {
                Mode.COMMAND -> { mode = Mode.OFF; destroy(); onFinal("") }
                Mode.WAKE -> restartWake(if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 400)
                else -> {}
            }
        }
    }
}
