package com.ultron.assistant

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(ctx.applicationContext, this)
    @Volatile private var ready = false
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val pending = ArrayList<Pair<String, () -> Unit>>()
    private var counter = 0

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) return
        val r = t.setLanguage(Locale("hi", "IN"))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale.US)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { finish(id) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { finish(id) }
            override fun onStop(id: String?, interrupted: Boolean) { finish(id) }
        })
        synchronized(pending) {
            ready = true
            pending.forEach { speak(it.first, it.second) }
            pending.clear()
        }
    }

    private fun finish(id: String?) {
        if (id == null) return
        callbacks.remove(id)?.invoke()
    }

    fun speak(raw: String, done: () -> Unit) {
        val text = raw.replace(Regex("[*_`#]"), "").trim()
        if (text.isEmpty()) { done(); return }
        synchronized(pending) {
            if (!ready) { pending.add(raw to done); return }
        }
        val t = tts ?: run { done(); return }
        t.setSpeechRate(UltronCore.rate)
        t.setPitch(if (UltronCore.core == "male") 0.75f else 1.2f)
        val id = "u" + (counter++)
        callbacks[id] = done
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, UltronCore.volume) }
        if (t.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) finish(id)
    }

    fun stop() {
        try { tts?.stop() } catch (_: Throwable) {}
    }
}
