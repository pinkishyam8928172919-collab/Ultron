package com.ultron.assistant

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface UiSink {
    fun voiceState(state: String, transcript: String)
    fun response(reply: String, engine: String, action: String, online: Boolean)
    fun memoryAdded(text: String)
    fun permission(id: String, granted: Boolean)
    fun toast(msg: String)
    fun audioLevel(level: Float)
}

interface CameraSink {
    fun capture(front: Boolean, cb: (ByteArray?) -> Unit)
    fun setPreview(front: Boolean, on: Boolean)
}

data class BrainResult(val reply: String, val engine: String, val action: String)

object UltronCore {
    lateinit var app: Context
    lateinit var prefs: SharedPreferences
    @Volatile var tStart = 0L
    @Volatile var tBrain = 0L
    fun onFirstAudio() {
        if (!prefs.getBoolean("timing", false) || tBrain == 0L) return
        val now = System.currentTimeMillis()
        ui?.toast("AI: ${tBrain - tStart}ms, voice: ${now - tBrain}ms")
        tBrain = 0L
    }
    lateinit var voice: VoiceEngine
    lateinit var speaker: Speaker
    lateinit var brain: Brain

    private val exec = Executors.newCachedThreadPool()
    private var inited = false

    @Volatile var ui: UiSink? = null
    @Volatile var camera: CameraSink? = null
    @Volatile var live = false
    @Volatile var muted = false
    @Volatile var camMode = false
    @Volatile var camFront = false
    @Volatile var convo = false   // mic toggle ON: keep listening until the user turns it off

    @Volatile var core = "male"
    @Volatile var rate = 1.0f
    @Volatile var volume = 1.0f
    @Volatile var wakeEnabled = false
    @Volatile var memoryEnabled = true
    var memories: MutableList<Pair<String, String>> = mutableListOf() // id to text

    @Synchronized
    fun init(ctx: Context) {
        if (inited) return
        inited = true
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("ultron", Context.MODE_PRIVATE)
        core = prefs.getString("core", "male") ?: "male"
        rate = prefs.getFloat("rate", 1.0f)
        volume = prefs.getFloat("volume", 1.0f)
        wakeEnabled = prefs.getBoolean("wake", true)
        memoryEnabled = prefs.getBoolean("memEnabled", true)
        loadMemories()

        speaker = Speaker(app)
        voice = VoiceEngine(app)
        brain = Brain()
        voice.wakeEnabled = wakeEnabled
        voice.onState = { s, t -> ui?.voiceState(s, t) }
        voice.onFinal = { text -> handleText(text) }
        voice.onLevel = { l -> ui?.audioLevel(l) }
        voice.onWake = {
            speaker.stop()
            ui?.voiceState("listening", "Listening...")
        }
    }

    // ---------- settings ----------
    fun apiKey(): String = prefs.getString("gemini_key", "") ?: ""
    fun saveApiKey(k: String) { prefs.edit().putString("gemini_key", k.trim()).apply() }

    fun setVoice(c: String, r: Float, v: Float) {
        core = c; rate = r; volume = v
        prefs.edit().putString("core", c).putFloat("rate", r).putFloat("volume", v).apply()
    }

    fun setWake(on: Boolean) {
        wakeEnabled = on
        voice.wakeEnabled = on
        prefs.edit().putBoolean("wake", on).apply()
        if (on) voice.startWake() else voice.stopWake()
    }

    fun saveEleven(key: String, male: String, female: String) {
        prefs.edit().putString("el_key", key.trim()).putString("el_male", male.trim()).putString("el_female", female.trim()).apply()
    }
    private const val EL_KEY = "sk_df96505521a7b4c0fcf1265f340c83550304f7317ea70ee0"
    private const val EL_MALE = "JknbGokqTlVNjq5ipABy"
    private const val EL_FEMALE = "GatQafAxauPy4OcraPrW"
    fun elevenKey(): String = (prefs.getString("el_key", "") ?: "").ifBlank { EL_KEY }
    fun elevenVoiceId(c: String): String =
        (prefs.getString(if (c == "male") "el_male" else "el_female", "") ?: "").ifBlank { if (c == "male") EL_MALE else EL_FEMALE }
    fun elevenReady(): Boolean = elevenKey().isNotBlank() && elevenVoiceId(core).isNotBlank()

    fun isOnline(): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---------- memory ----------
    private fun loadMemories() {
        memories.clear()
        try {
            val arr = JSONArray(prefs.getString("memories", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                memories.add(o.optString("id") to o.optString("text"))
            }
        } catch (_: Throwable) {}
    }

    private fun saveMemories() {
        val arr = JSONArray()
        memories.forEach { arr.put(JSONObject().put("id", it.first).put("text", it.second)) }
        prefs.edit().putString("memories", arr.toString()).putBoolean("memEnabled", memoryEnabled).apply()
    }

    /** Called from the UI whenever its state is saved: UI list is the source of truth. */
    @Synchronized
    fun syncState(json: String) {
        try {
            val o = JSONObject(json)
            val arr = o.optJSONArray("memories") ?: JSONArray()
            val list = mutableListOf<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                list.add(m.optString("id") to m.optString("text"))
            }
            memories = list
            memoryEnabled = o.optBoolean("memoryEnabled", true)
            saveMemories()
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun remember(fact: String) {
        val id = "m_" + System.currentTimeMillis()
        memories.add(0, id to fact)
        saveMemories()
        val u = ui
        if (u != null) u.memoryAdded(fact) else {
            val p = JSONArray(prefs.getString("pending_mem", "[]"))
            p.put(fact)
            prefs.edit().putString("pending_mem", p.toString()).apply()
        }
    }

    fun attachUi(sink: UiSink) {
        ui = sink
        val p = JSONArray(prefs.getString("pending_mem", "[]"))
        if (p.length() > 0) {
            for (i in 0 until p.length()) sink.memoryAdded(p.getString(i))
            prefs.edit().putString("pending_mem", "[]").apply()
        }
    }

    fun memoryContext(): String =
        if (memoryEnabled && memories.isNotEmpty()) memories.joinToString("; ") { it.second } else ""

    // ---------- voice / commands ----------
    fun startCommand() {
        convo = true
        speaker.stop()
        voice.startCommand()
    }

    fun stopAll() {
        convo = false
        live = false
        speaker.stop()
        voice.stop()
        ui?.voiceState("mic_off", "")
        resumeWake()
    }

    private fun listenAgain(delayMs: Long) {
        exec.execute {
            Thread.sleep(delayMs)
            if (convo) {
                ui?.voiceState("listening", "")
                voice.startCommand()
            }
        }
    }

    fun resumeWake() {
        if (wakeEnabled) voice.startWake()
    }

    fun onOrbTap() {
        if (convo) { stopAll(); return }
        ui?.voiceState("mic_on", "")
        startCommand()
    }

    fun onFilePicked(name: String) {
        speaker.speak("File select ho gayi: $name") { }
    }

    fun handleText(text: String) {
        if (text.isBlank()) {
            if (convo) {
                if (voice.lastError == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { stopAll(); return }
                listenAgain(350)
                return
            }
            ui?.voiceState("idle", "")
            resumeWake()
            return
        }
        ui?.voiceState("thinking", text)
        tStart = System.currentTimeMillis(); tBrain = 0L
        exec.execute {
            val r = try {
                brain.process(text)
            } catch (e: Throwable) {
                BrainResult("Kuch gadbad ho gayi: ${e.message}", "ERROR", "NONE")
            }
            tBrain = System.currentTimeMillis()
            ui?.response(r.reply, r.engine, r.action, isOnline())
            speaker.speak(r.reply) {
                if (convo) {
                    ui?.voiceState("idle", "")
                    listenAgain(120)
                } else {
                    ui?.voiceState("idle", "")
                    resumeWake()
                }
            }
        }
    }

    // ---------- camera ----------
    /** Returns the camera sink, bringing the app to the front if needed. */
    fun ensureCamera(): CameraSink? {
        camera?.let { return it }
        try {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (_: Throwable) {}
        var waited = 0
        while (camera == null && waited < 8000) { Thread.sleep(250); waited += 250 }
        return camera
    }

    fun captureFrame(front: Boolean): ByteArray? {
        val cam = ensureCamera() ?: return null
        var out: ByteArray? = null
        val latch = CountDownLatch(1)
        cam.capture(front) { out = it; latch.countDown() }
        latch.await(10, TimeUnit.SECONDS)
        return out
    }

    fun applyMuted(m: Boolean) {
        muted = m
        if (m) speaker.stop()
        ui?.voiceState(if (m) "muted" else "unmuted", "")
    }

    fun setCameraMode(on: Boolean): Boolean {
        if (on) {
            val cam = ensureCamera() ?: return false
            camMode = true
            cam.setPreview(camFront, true)
        } else {
            camMode = false
            camera?.setPreview(true, false)
        }
        ui?.voiceState(if (camMode) "cam_on" else "cam_off", "")
        return camMode
    }

    fun flipCamera() {
        camFront = !camFront
        if (camMode) camera?.setPreview(camFront, true)
    }

    fun startLive(front: Boolean) {
        if (live) return
        live = true
        camera?.setPreview(front, true)
        Thread {
            var last = ""
            while (live) {
                val cam = camera
                if (cam == null) { live = false; break }
                val frame = captureFrame(front)
                if (frame != null) {
                    val prompt = "Ek chhote vakya me batao ki abhi camera me kya dikh raha hai. " +
                        "Agar pichhle jaisa hi hai (pichhla: \"$last\") to sirf SAME likho."
                    val d = brain.describeImage(frame, prompt).trim()
                    if (d.isNotEmpty() && !d.startsWith("SAME", true) && !d.startsWith("ERROR")) {
                        last = d
                        ui?.response(d, "VISION", "camera_live", true)
                        val l = CountDownLatch(1)
                        speaker.speak(d) { l.countDown() }
                        l.await(30, TimeUnit.SECONDS)
                    }
                }
                var w = 0
                while (live && w < 5000) { Thread.sleep(250); w += 250 }
            }
        }.start()
    }

    fun stopLive() {
        live = false
        camera?.setPreview(true, false)
    }
}
