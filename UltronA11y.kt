package com.ultron.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UltronA11y : AccessibilityService() {

    companion object {
        @Volatile var instance: UltronA11y? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    val screenW: Int get() = resources.displayMetrics.widthPixels
    val screenH: Int get() = resources.displayMetrics.heightPixels

    // ---------- gestures (call from a background thread) ----------
    private fun gesture(p: Path, dur: Long): Boolean {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur.coerceAtLeast(1))).build()
        val latch = CountDownLatch(1)
        var ok = false
        val posted = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, Handler(Looper.getMainLooper()))
        if (!posted) return false
        latch.await(dur + 3000, TimeUnit.MILLISECONDS)
        return ok
    }

    fun tap(x: Float, y: Float, dur: Long = 60): Boolean = gesture(Path().apply { moveTo(x, y); lineTo(x, y) }, dur)
    fun longPress(x: Float, y: Float): Boolean = tap(x, y, 800)
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long = 350): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, dur)

    fun scroll(direction: String): Boolean {
        val w = screenW.toFloat(); val h = screenH.toFloat()
        return when (direction) {
            "down" -> swipe(w / 2, h * 0.72f, w / 2, h * 0.28f)   // content moves up
            "up" -> swipe(w / 2, h * 0.28f, w / 2, h * 0.72f)
            "left" -> swipe(w * 0.2f, h / 2, w * 0.8f, h / 2)
            "right" -> swipe(w * 0.8f, h / 2, w * 0.2f, h / 2)
            else -> false
        }
    }

    // ---------- global keys ----------
    fun press(key: String): Boolean = when (key) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock_screen" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        "screenshot" -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        "power_menu" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        "enter" -> pressEnter()
        else -> false
    }

    private fun pressEnter(): Boolean {
        val root = rootInActiveWindow ?: return false
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root) ?: return false
        return if (Build.VERSION.SDK_INT >= 30)
            f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        else false
    }

    // ---------- reading ----------
    fun dumpScreen(): String {
        val root = rootInActiveWindow ?: return "screen unavailable"
        val sb = StringBuilder()
        sb.append("app: ").append(root.packageName).append("\n")
        sb.append("screen: ${screenW}x$screenH\n")
        var n = 0
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || n >= 150) return
            val t = node.text?.toString()
            val d = node.contentDescription?.toString()
            val id = node.viewIdResourceName?.substringAfter(":id/")
            if (!t.isNullOrBlank() || !d.isNullOrBlank() || node.isClickable || node.isEditable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                val kind = when {
                    node.isEditable -> "input"
                    node.isClickable -> "button"
                    else -> "text"
                }
                val label = (t ?: d ?: id ?: "").replace("\n", " ").take(80)
                if (label.isNotBlank() || node.isEditable) {
                    sb.append("$kind \"$label\" @(${r.centerX()},${r.centerY()})\n")
                    n++
                }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)
        return sb.toString().take(7000)
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = n
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    fun tapText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(text)
        val node = nodes.firstOrNull { it.isVisibleToUser } ?: return false
        val c = clickableAncestor(node)
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect(); node.getBoundsInScreen(r)
        return tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    /** Finds a quick-settings tile by label, reads its state and clicks it if needed. */
    fun toggleTile(names: List<String>, want: Boolean?): String {
        val root = rootInActiveWindow ?: return "ERROR: screen unavailable"
        for (nm in names) {
            for (n in root.findAccessibilityNodeInfosByText(nm)) {
                if (!n.isVisibleToUser) continue
                val c = clickableAncestor(n) ?: continue
                val sd = if (Build.VERSION.SDK_INT >= 30) (c.stateDescription?.toString() ?: "") else ""
                val info = (sd + " " + (c.contentDescription?.toString() ?: "") + " " + (n.text?.toString() ?: "")).lowercase()
                val isOn = c.isChecked || Regex("\\bon\\b").containsMatchIn(info)
                val isOff = !isOn && Regex("\\boff\\b").containsMatchIn(info)
                val known = isOn || isOff
                if (want != null && known && isOn == want) return "already " + (if (want) "on" else "off")
                return if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    "tile '$nm' tapped (was " + (if (!known) "unknown" else if (isOn) "on" else "off") + ")"
                else "ERROR: tile tap fail"
            }
        }
        return "ERROR: tile not found"
    }

    fun clickViewId(id: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val n = root.findAccessibilityNodeInfosByViewId(id).firstOrNull() ?: return false
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun clickDescription(descs: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        for (d in descs) {
            val n = root.findAccessibilityNodeInfosByText(d).firstOrNull { it.contentDescription?.toString()?.equals(d, true) == true }
            if (n != null) {
                val c = clickableAncestor(n) ?: n
                if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
        }
        return false
    }

    private fun findEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable) return n
        for (i in 0 until n.childCount) findEditable(n.getChild(i))?.let { return it }
        return null
    }

    fun typeText(text: String, clear: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root) ?: return false
        val existing = if (clear || target.isShowingHintText) "" else (target.text?.toString() ?: "")
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun screenshot(): Bitmap? {
        if (Build.VERSION.SDK_INT < 30) return null
        val latch = CountDownLatch(1)
        var out: Bitmap? = null
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) {
                try {
                    val hb = r.hardwareBuffer
                    out = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    hb.close()
                } catch (_: Throwable) {}
                latch.countDown()
            }
            override fun onFailure(code: Int) { latch.countDown() }
        })
        latch.await(6, TimeUnit.SECONDS)
        return out
    }
}
