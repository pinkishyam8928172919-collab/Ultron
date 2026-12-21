package com.ultron.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import android.media.audiofx.BassBoost
import android.media.audiofx.PresetReverb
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
    private val session: Int = try {
        (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
    } catch (_: Throwable) { 0 }
    private var bass: BassBoost? = null
    private var reverb: PresetReverb? = null

    init {
        // Ultron "metal" voice: bass boost + a little hall on the TTS audio session
        if (session > 0) {
            try { bass = BassBoost(0, session).apply { if (strengthSupported) setStrength(750.toShort()); enabled = false } } catch (_: Throwable) {}
            try { reverb = PresetReverb(0, session).apply { preset = PresetReverb.PRESET_SMALLROOM; enabled = false } } catch (_: Throwable) {}
        }
    }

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

    // ---------- ElevenLabs (streamed PCM, falls back to Android TTS on any problem) ----------
    private class ElJob {
        @Volatile var stopped = false
        @Volatile var conn: HttpURLConnection? = null
        @Volatile var track: AudioTrack? = null
    }
    @Volatile private var job: ElJob? = null
    @Volatile private var elWarned = false

    private fun stopJob(j: ElJob?) {
        if (j == null) return
        j.stopped = true
        try { j.conn?.disconnect() } catch (_: Throwable) {}
        try { j.track?.pause(); j.track?.flush() } catch (_: Throwable) {}
    }

    private fun speakEleven(text: String, done: () -> Unit, fallback: () -> Unit) {
        stopJob(job)
        val j = ElJob()
        job = j
        val fired = AtomicBoolean(false)
        Thread {
            var played = false
            var err = ""
            var track: AudioTrack? = null
            try {
                val id = UltronCore.elevenVoiceId(UltronCore.core)
                val conn = URL("https://api.elevenlabs.io/v1/text-to-speech/$id/stream?output_format=pcm_24000")
                    .openConnection() as HttpURLConnection
                j.conn = conn
                conn.requestMethod = "POST"
                conn.connectTimeout = 8000
                conn.readTimeout = 30000
                conn.doOutput = true
                conn.setRequestProperty("xi-api-key", UltronCore.elevenKey())
                conn.setRequestProperty("Content-Type", "application/json")
                val body = JSONObject().put("text", text).put("model_id", "eleven_flash_v2_5")
                    .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75)
                        .put("style", 0.15).put("use_speaker_boost", true)
                        .put("speed", (UltronCore.rate * 1.12).coerceIn(0.7, 1.2)))
                if (Regex("[\\u0900-\\u097F]").containsMatchIn(text)) body.put("language_code", "hi")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val msg = try { conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Throwable) { "" }
                    throw RuntimeException("ElevenLabs error $code " + msg.take(120))
                }
                val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val tr = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(24000)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(maxOf(min, 24000))
                    .setTransferMode(AudioTrack.MODE_STREAM).build()
                track = tr
                j.track = tr
                tr.setVolume(UltronCore.volume.coerceIn(0f, 1f))
                tr.play()
                val buf = ByteArray(8192)
                var have = 0
                var frames = 0L
                conn.inputStream.use { s ->
                    while (!j.stopped) {
                        val n = s.read(buf, have, buf.size - have)
                        if (n < 0) break
                        val tot = have + n
                        val even = tot and 1.inv()
                        if (even > 0) { tr.write(buf, 0, even); frames += even / 2; if (!played) UltronCore.onFirstAudio(); played = true }
                        if (tot > even) { buf[0] = buf[even]; have = 1 } else have = 0
                    }
                }
                if (!j.stopped && played) {
                    tr.stop()
                    var waited = 0
                    while (!j.stopped && tr.playbackHeadPosition < frames && waited < 20000) { Thread.sleep(40); waited += 40 }
                }
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            } finally {
                try { track?.release() } catch (_: Throwable) {}
                try { j.conn?.disconnect() } catch (_: Throwable) {}
            }
            if (fired.compareAndSet(false, true)) {
                if (j.stopped) done()
                else if (!played) {
                    if (!elWarned && err.isNotBlank()) { elWarned = true; UltronCore.ui?.toast(err.take(90)) }
                    fallback()
                } else done()
            }
        }.start()
    }

    fun speak(raw: String, done: () -> Unit) = speakInternal(raw, done, true)

    private fun speakInternal(raw: String, done: () -> Unit, allowEleven: Boolean) {
        val text = raw.replace(Regex("[*_`#]"), "").trim()
        if (text.isEmpty() || UltronCore.muted) { done(); return }
        if (allowEleven && UltronCore.elevenReady() && UltronCore.isOnline()) {
            speakEleven(text, done) { speakInternal(raw, done, false) }
            return
        }
        synchronized(pending) {
            if (!ready) { pending.add(raw to done); return }
        }
        val t = tts ?: run { done(); return }
        val male = UltronCore.core == "male"
        pickVoice(t, male)
        t.setSpeechRate((UltronCore.rate * if (male) 1.0f else 1.08f).coerceIn(0.5f, 2.0f))
        t.setPitch(if (male) 0.55f else 1.1f)
        try { bass?.enabled = male; reverb?.enabled = male } catch (_: Throwable) {}
        val id = "u" + (counter++)
        callbacks[id] = done
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, UltronCore.volume)
            if (session > 0) putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, session)
        }
        if (t.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) finish(id)
    }

    private fun isFemale(n: String) = n.contains("female") || Regex("-(hia|hib|cfn|dfc)-").containsMatchIn(n)
    private fun isMale(n: String) = (n.contains("male") && !n.contains("female")) || Regex("-(hic|hid|hie)-").containsMatchIn(n)

    private fun pickVoice(t: TextToSpeech, male: Boolean) {
        try {
            val online = UltronCore.isOnline()
            val all = t.voices?.filter {
                (it.locale.language == "hi" || (it.locale.language == "en" && it.locale.country == "IN")) &&
                    (online || !it.isNetworkConnectionRequired)
            } ?: return
            val hi = all.filter { it.locale.language == "hi" }.ifEmpty { all }
            val pool = hi.filter { if (male) isMale(it.name.lowercase()) else isFemale(it.name.lowercase()) }.ifEmpty { hi }
            pool.maxByOrNull { it.quality }?.let { t.voice = it }
        } catch (_: Throwable) {}
    }

    fun stop() {
        stopJob(job)
        try { tts?.stop() } catch (_: Throwable) {}
    }
}
