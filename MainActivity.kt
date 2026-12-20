package com.ultron.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var preview: PreviewView
    private var imageCapture: ImageCapture? = null
    private var boundFront: Boolean? = null
    private val main = Handler(Looper.getMainLooper())

    private var pendingAfter: (() -> Unit)? = null
    private var grantStage = -1
    private var awaitingSettings = false

    // ---------- activity results ----------
    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) UltronCore.onFilePicked(displayName(uri))
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        res.forEach { (perm, ok) ->
            when (perm) {
                Manifest.permission.RECORD_AUDIO -> sink.permission("mic", ok)
                Manifest.permission.CAMERA -> sink.permission("camera", ok)
                Manifest.permission.POST_NOTIFICATIONS -> sink.permission("notifications", ok)
            }
        }
        if (granted(Manifest.permission.RECORD_AUDIO)) ensureService()
        if (grantStage == 1) nextGrantStep()
        else {
            val a = pendingAfter
            pendingAfter = null
            if (a != null && granted(Manifest.permission.RECORD_AUDIO)) a.invoke()
        }
    }

    // ---------- UI sink: native -> JS ----------
    private fun js(fn: String, payload: JSONObject) {
        runOnUiThread { web.evaluateJavascript("window.$fn && window.$fn(${payload})", null) }
    }

    private val sink = object : UiSink {
        override fun voiceState(state: String, transcript: String) =
            js("onVoiceState", JSONObject().put("state", state).put("transcript", transcript))

        override fun response(reply: String, engine: String, action: String, online: Boolean) =
            js("onUltronResponse", JSONObject().put("reply", reply).put("engine", engine).put("action", action).put("online", online))

        override fun memoryAdded(text: String) {
            runOnUiThread { web.evaluateJavascript("window.onMemoryAdded && window.onMemoryAdded(${JSONObject.quote(text)})", null) }
        }

        override fun permission(id: String, granted: Boolean) =
            js("onPermissionUpdate", JSONObject().put("permission", id).put("granted", granted))

        override fun audioLevel(level: Float) {
            web.post { web.evaluateJavascript("window.onAudioLevel && window.onAudioLevel($level)", null) }
        }

        override fun toast(msg: String) {
            runOnUiThread { web.evaluateJavascript("window.onToast && window.onToast(${JSONObject.quote(msg)})", null) }
        }
    }

    // ---------- camera sink ----------
    private val camSink = object : CameraSink {
        override fun capture(front: Boolean, cb: (ByteArray?) -> Unit) { runOnUiThread { doCapture(front, cb) } }
        override fun setPreview(front: Boolean, on: Boolean) {
            runOnUiThread { if (on) bindCamera(front) {} else unbindCamera() }
        }
    }

    // ---------- lifecycle ----------
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UltronCore.init(this)

        val root = FrameLayout(this)
        web = WebView(this).apply { setBackgroundColor(Color.parseColor("#030305")) }
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val d = resources.displayMetrics.density
        preview = PreviewView(this).apply {
            visibility = View.GONE
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, 18 * d) }
            }
            clipToOutline = true
        }
        root.addView(
            preview,
            FrameLayout.LayoutParams((110 * d).toInt(), (150 * d).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                .apply { topMargin = (72 * d).toInt() }
        )
        setContentView(root)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) { UltronCore.attachUi(sink) }
        }
        web.addJavascriptInterface(Bridge(), "UltronNative")
        web.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })

        if (granted(Manifest.permission.RECORD_AUDIO)) ensureService()
    }

    override fun onResume() {
        super.onResume()
        UltronCore.camera = camSink
        if (granted(Manifest.permission.RECORD_AUDIO)) { ensureService(); if (UltronCore.wakeEnabled && !UltronCore.convo) UltronCore.resumeWake() }
        if (awaitingSettings) {
            awaitingSettings = false
            nextGrantStep()
        }
    }

    override fun onPause() {
        UltronCore.camera = null
        super.onPause()
    }

    override fun onDestroy() {
        UltronCore.ui = null
        web.destroy()
        super.onDestroy()
    }

    // ---------- permissions ----------
    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun ensureService() {
        try { ContextCompat.startForegroundService(this, Intent(this, UltronService::class.java)) } catch (_: Throwable) {}
    }

    private fun requestPerms(perms: List<String>, after: (() -> Unit)? = null) {
        val need = perms.filter { !granted(it) }
        if (need.isEmpty()) { after?.invoke(); return }
        pendingAfter = after
        permLauncher.launch(need.toTypedArray())
    }

    private fun handlePermission(id: String) {
        when (id) {
            "mic" -> requestPerms(listOf(Manifest.permission.RECORD_AUDIO)) { sink.permission("mic", true) }
            "camera" -> requestPerms(listOf(Manifest.permission.CAMERA)) { sink.permission("camera", true) }
            "notifications" ->
                if (Build.VERSION.SDK_INT >= 33) requestPerms(listOf(Manifest.permission.POST_NOTIFICATIONS))
                else sink.permission("notifications", true)
            "wakeword" -> requestPerms(listOf(Manifest.permission.RECORD_AUDIO)) {
                UltronCore.setWake(true)
                ensureService()
                Toast.makeText(this, "Wake word ON: \"Ultron\" bolo", Toast.LENGTH_SHORT).show()
            }
            "all" -> { grantStage = 0; nextGrantStep() }
        }
    }

    private fun nextGrantStep() {
        grantStage++
        when (grantStage) {
            1 -> {
                val list = mutableListOf(
                    Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA,
                    Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS,
                    Manifest.permission.ANSWER_PHONE_CALLS
                )
                if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
                val need = list.filter { !granted(it) }
                if (need.isEmpty()) nextGrantStep() else permLauncher.launch(need.toTypedArray())
            }
            2 -> if (!Settings.canDrawOverlays(this)) {
                awaitingSettings = true
                Toast.makeText(this, "\"Display over other apps\" allow karo", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else nextGrantStep()
            3 -> if (UltronA11y.instance == null) {
                awaitingSettings = true
                Toast.makeText(this, "Accessibility me \"Ultron Phone Control\" ON karo", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else nextGrantStep()
            else -> {
                grantStage = -1
                ensureService()
                sink.toast("ALL PERMISSIONS READY")
            }
        }
    }

    // ---------- camera ----------
    private fun bindCamera(front: Boolean, onBound: () -> Unit) {
        if (!granted(Manifest.permission.CAMERA)) { onBound(); return }
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            try {
                val p = f.get()
                p.unbindAll()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                imageCapture = ic
                val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.bindToLifecycle(this, sel, pv, ic)
                boundFront = front
                preview.visibility = View.VISIBLE
            } catch (_: Throwable) {
                imageCapture = null
            }
            onBound()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun unbindCamera() {
        try { ProcessCameraProvider.getInstance(this).get().unbindAll() } catch (_: Throwable) {}
        imageCapture = null
        boundFront = null
        preview.visibility = View.GONE
    }

    private fun doCapture(front: Boolean, cb: (ByteArray?) -> Unit) {
        if (!granted(Manifest.permission.CAMERA)) { cb(null); return }
        if (boundFront != front || imageCapture == null) {
            bindCamera(front) { main.postDelayed({ takePicture(cb) }, 900) }
        } else takePicture(cb)
    }

    private fun takePicture(cb: (ByteArray?) -> Unit) {
        val ic = imageCapture
        if (ic == null) { cb(null); return }
        ic.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bytes: ByteArray? = try {
                    val bmp = image.toBitmap()
                    val m = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                    val rot = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    Img.toJpeg(rot)
                } catch (_: Throwable) { null }
                image.close()
                cb(bytes)
            }
            override fun onError(e: ImageCaptureException) { cb(null) }
        })
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) return c.getString(i)
        }
        return uri.lastPathSegment ?: "file"
    }

    // ---------- JS bridge: window.UltronNative ----------
    inner class Bridge {
        @JavascriptInterface fun isOnline(): Boolean = UltronCore.isOnline()
        @JavascriptInterface fun hasApiKey(): Boolean = UltronCore.apiKey().isNotBlank()
        @JavascriptInterface fun saveApiKey(k: String) { UltronCore.saveApiKey(k) }
        @JavascriptInterface fun saveElevenLabs(key: String, male: String, female: String) { UltronCore.saveEleven(key, male, female) }
        @JavascriptInterface fun toggleMute(): Boolean { UltronCore.applyMuted(!UltronCore.muted); return UltronCore.muted }
        @JavascriptInterface fun toggleCamera(): Boolean {
            if (!UltronCore.camMode && !granted(Manifest.permission.CAMERA)) {
                requestPermission("camera")
                UltronCore.ui?.toast("Camera permission do, phir dobara dabao")
                return false
            }
            return UltronCore.setCameraMode(!UltronCore.camMode)
        }
        @JavascriptInterface fun flipCamera() { UltronCore.flipCamera() }
        @JavascriptInterface fun updateApp() {
            Thread {
                val r = Actions.run("update_app", JSONObject())
                UltronCore.ui?.toast(r.removePrefix("ERROR: "))
            }.start()
        }
        @JavascriptInterface fun hasElevenLabs(): Boolean = UltronCore.elevenKey().isNotBlank()
        @JavascriptInterface fun setVoice(core: String, rate: Double, vol: Double) {
            UltronCore.setVoice(core, rate.toFloat(), vol.toFloat())
        }

        // Memory is mirrored through syncState(); these are kept so the UI can call them safely.
        @JavascriptInterface fun addMemory(text: String) {}
        @JavascriptInterface fun deleteMemory(id: String) {}
        @JavascriptInterface fun clearMemories() {}
        @JavascriptInterface fun setMemoryEnabled(on: Boolean) {}
        @JavascriptInterface fun syncState(json: String) { UltronCore.syncState(json) }

        @JavascriptInterface fun startMic() {
            runOnUiThread {
                requestPerms(listOf(Manifest.permission.RECORD_AUDIO)) { UltronCore.startCommand() }
                if (granted(Manifest.permission.RECORD_AUDIO)) ensureService()
            }
        }

        @JavascriptInterface fun stopMic() { UltronCore.stopAll() }
        @JavascriptInterface fun sendText(text: String) { UltronCore.handleText(text) }

        @JavascriptInterface fun executeControl(action: String, arg: String) {
            when (action) {
                "open_url" -> Thread { Actions.run("open_url", JSONObject().put("url", arg)) }.start()
                "pick_file" -> runOnUiThread { filePicker.launch("*/*") }
                "share" -> runOnUiThread {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, arg)
                    startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }

        @JavascriptInterface fun requestPermission(id: String) { runOnUiThread { handlePermission(id) } }
    }
}
