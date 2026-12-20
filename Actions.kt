package com.ultron.assistant

import android.Manifest
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.app.NotificationManager
import android.telecom.TelecomManager
import android.os.Environment
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

object Actions {
    private val ctx: Context get() = UltronCore.app
    const val NEED_A11Y = "ERROR: Accessibility service band hai. Settings > Accessibility > Ultron Phone Control enable karna padega."

    fun run(name: String, a: JSONObject): String =
        try { dispatch(name, a) } catch (e: Throwable) { "ERROR: ${e.javaClass.simpleName}: ${e.message}" }

    private inline fun a11y(block: (UltronA11y) -> String): String {
        val s = UltronA11y.instance ?: return NEED_A11Y
        return block(s)
    }

    private fun ok(b: Boolean, good: String, bad: String) = if (b) good else "ERROR: $bad"

    private fun dispatch(name: String, a: JSONObject): String = when (name) {
        "open_app" -> openApp(a.optString("name"))
        "read_screen" -> a11y { it.dumpScreen() }
        "screen_vision" -> screenVision(a.optString("question", "Screen par kya dikh raha hai?"))
        "tap" -> a11y { ok(it.tap(a.optDouble("x").toFloat(), a.optDouble("y").toFloat()), "tapped", "tap fail") }
        "long_press" -> a11y { ok(it.longPress(a.optDouble("x").toFloat(), a.optDouble("y").toFloat()), "long pressed", "fail") }
        "tap_text" -> a11y { ok(it.tapText(a.optString("text")), "tapped '${a.optString("text")}'", "text screen par nahi mila") }
        "swipe" -> a11y {
            ok(
                it.swipe(
                    a.optDouble("x1").toFloat(), a.optDouble("y1").toFloat(),
                    a.optDouble("x2").toFloat(), a.optDouble("y2").toFloat(),
                    a.optLong("duration_ms", 350)
                ), "swiped", "swipe fail"
            )
        }
        "scroll" -> a11y { ok(it.scroll(a.optString("direction", "down")), "scrolled", "scroll fail") }
        "type_text" -> a11y { ok(it.typeText(a.optString("text"), a.optBoolean("clear", false)), "typed", "koi input field focus me nahi mila") }
        "press_key" -> a11y { ok(it.press(a.optString("key")), "done", "key fail") }
        "send_whatsapp" -> sendWhatsApp(a.optString("to"), a.optString("message"))
        "send_sms" -> sendSms(a.optString("to"), a.optString("message"))
        "make_call" -> makeCall(a.optString("to"))
        "web_search" -> openUrl("https://www.google.com/search?q=" + Uri.encode(a.optString("query")))
        "open_url" -> openUrl(a.optString("url"))
        "set_alarm" -> setAlarm(a.optInt("hour"), a.optInt("minute"), a.optString("label", "Ultron"))
        "set_timer" -> setTimer(a.optInt("seconds"))
        "torch" -> torch(a.optBoolean("on", true))
        "volume" -> volume(a.optString("action"), a.optInt("percent", 50))
        "media" -> media(a.optString("action"))
        "get_battery" -> battery()
        "look_camera" -> lookCamera(a.optString("question", "Kya dikh raha hai?"), a.optString("camera", "front") != "back")
        "camera_live" -> cameraLive(a.optBoolean("on", true), a.optString("camera", "front") != "back")
        "remember" -> { UltronCore.remember(a.optString("fact")); "saved" }
        "open_settings" -> openSettings(a.optString("page", "main"))
        "web_research" -> UltronCore.brain.research(a.optString("query"))
        "write_code" -> writeCode(a.optString("filename"), a.optString("description"))
        "create_note" -> createNote(a.optString("text"))
        "list_notes" -> listNotes()
        "add_calendar_event" -> addEvent(a)
        "search_contacts" -> searchContacts(a.optString("name"))
        "compose_email" -> composeEmail(a.optString("to"), a.optString("subject"), a.optString("body"))
        "copy_text" -> copyText(a.optString("text"))
        "share_text" -> shareText(a.optString("text"))
        "device_info" -> deviceInfo()
        "quick_toggle" -> quickToggle(a.optString("tile"), a.optBoolean("on", true))
        "dnd" -> dnd(a.optBoolean("on", true))
        "update_app" -> Updater.start(ctx)
        "wake_screen" -> wakeScreen()
        "brightness" -> brightness(a.optInt("percent", 50))
        "answer_call" -> telecom(true)
        "end_call" -> telecom(false)
        "wait" -> { Thread.sleep(a.optInt("seconds", 1).coerceIn(1, 10) * 1000L); "waited" }
        else -> "ERROR: unknown tool $name"
    }

    // ---------- apps ----------
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")

    private val aliases = mapOf(
        "insta" to "instagram", "yt" to "youtube", "fb" to "facebook", "wa" to "whatsapp",
        "gpay" to "googlepay", "pay" to "googlepay", "dialer" to "phone", "message" to "messages",
        "messaging" to "messages", "photos" to "photos", "snap" to "snapchat", "tg" to "telegram"
    )

    fun findPackage(name: String): String? {
        val pm = ctx.packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        var q = norm(name)
        q = aliases[q] ?: q
        if (q.isEmpty()) return null
        val labeled = list.map { norm(it.loadLabel(pm).toString()) to it.activityInfo.packageName }
        labeled.firstOrNull { it.first == q }?.let { return it.second }
        labeled.firstOrNull { it.first.contains(q) }?.let { return it.second }
        labeled.firstOrNull { q.contains(it.first) && it.first.length > 3 }?.let { return it.second }
        return list.map { it.activityInfo.packageName }.firstOrNull { it.lowercase().contains(q) }
    }

    fun openApp(name: String): String {
        val n = norm(name)
        val special: Intent? = when (n) {
            "camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "gallery" -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            "phone", "dialer" -> Intent(Intent.ACTION_DIAL)
            else -> null
        }
        if (special != null) {
            try {
                ctx.startActivity(special.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "opened $name"
            } catch (_: Throwable) {}
        }
        val pkg = findPackage(name) ?: return "ERROR: '$name' naam ka app nahi mila"
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "ERROR: app launch nahi ho sakta"
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(600)
        return "opened $name"
    }

    fun openUrl(raw: String): String {
        val u = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(400)
        return "opened $u"
    }

    private fun openSettings(page: String): String {
        val action = when (page) {
            "wifi" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(400)
        return "settings opened: $page"
    }

    // ---------- contacts / messaging ----------
    private fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    private fun resolveNumber(target: String): Pair<String, String>? {
        val t = target.trim()
        if (Regex("^[+0-9][0-9 \\-()]{5,}$").matches(t)) return t to t.filter { it.isDigit() || it == '+' }
        if (!granted(Manifest.permission.READ_CONTACTS)) return null
        ctx.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$t%"), null
        )?.use { c -> if (c.moveToFirst()) return c.getString(0) to c.getString(1).filter { it.isDigit() || it == '+' } }
        return null
    }

    private fun withCountry(n: String): String {
        val d = n.filter { it.isDigit() || it == '+' }
        if (d.startsWith("+")) return d.substring(1)
        if (d.length == 10) return "91$d"      // default country code: India
        return d.trimStart('0')
    }

    private fun isInstalled(pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Throwable) { false }

    private fun sendWhatsApp(to: String, message: String): String {
        val svc = UltronA11y.instance ?: return NEED_A11Y
        val (name, number) = resolveNumber(to) ?: return "ERROR: '$to' contact nahi mila (contacts permission check karo)"
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { isInstalled(it) } ?: return "ERROR: WhatsApp installed nahi hai"
        val uri = Uri.parse("https://wa.me/${withCountry(number)}?text=${Uri.encode(message)}")
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        repeat(48) {
            Thread.sleep(250)
            if (svc.clickViewId("$pkg:id/send") || svc.clickDescription(listOf("Send", "भेजें"))) {
                return "WhatsApp message $name ko bhej diya"
            }
        }
        return "ERROR: chat khul gayi par send button nahi mila, read_screen se check karo"
    }

    private fun sendSms(to: String, message: String): String {
        if (!granted(Manifest.permission.SEND_SMS)) return "ERROR: SMS permission nahi hai (Settings > Grant All)"
        val (name, number) = resolveNumber(to) ?: return "ERROR: '$to' contact nahi mila"
        val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
        sms.sendMultipartTextMessage(number, null, sms.divideMessage(message), null, null)
        return "SMS $name ko bhej diya"
    }

    private fun makeCall(to: String): String {
        if (!granted(Manifest.permission.CALL_PHONE)) return "ERROR: Call permission nahi hai (Settings > Grant All)"
        val (name, number) = resolveNumber(to) ?: return "ERROR: '$to' contact nahi mila"
        ctx.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "$name ko call laga diya"
    }

    // ---------- device ----------
    private fun setAlarm(h: Int, m: Int, label: String): String {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "alarm set %02d:%02d".format(h, m)
    }

    private fun setTimer(sec: Int): String {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, sec)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "timer set $sec sec"
    }

    fun torch(on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            val c = cm.getCameraCharacteristics(it)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return "ERROR: flash nahi mila"
        cm.setTorchMode(id, on)
        return "torch ${if (on) "on" else "off"}"
    }

    fun volume(action: String, percent: Int): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when (action) {
            "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            "set" -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max * percent.coerceIn(0, 100) / 100, AudioManager.FLAG_SHOW_UI)
            }
            else -> return "ERROR: bad action"
        }
        return "volume $action"
    }

    private fun media(action: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (action) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "media $action"
    }

    fun battery(): String {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "ERROR: battery info nahi mili"
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return "battery ${level * 100 / scale}%, ${if (charging) "charging" else "not charging"}"
    }

    // ---------- settings toggles ----------
    private val tileNames = mapOf(
        "wifi" to listOf("Wi-Fi", "WiFi", "Internet", "वाई-फ़ाई", "वाई-फाई"),
        "bluetooth" to listOf("Bluetooth", "ब्लूटूथ"),
        "hotspot" to listOf("Hotspot", "Mobile Hotspot", "Personal Hotspot", "हॉटस्पॉट"),
        "data" to listOf("Mobile data", "Mobile Data", "Cellular data", "मोबाइल डेटा"),
        "airplane" to listOf("Airplane mode", "Flight mode", "Airplane", "एयरप्लेन मोड", "फ़्लाइट मोड"),
        "dnd" to listOf("Do Not Disturb", "Do not disturb", "DND", "डू नॉट डिस्टर्ब"),
        "rotation" to listOf("Auto-rotate", "Auto rotate", "Rotation", "ऑटो-रोटेट"),
        "location" to listOf("Location", "लोकेशन"),
        "battery_saver" to listOf("Battery Saver", "Battery saver", "Power saving", "बैटरी सेवर"),
        "nfc" to listOf("NFC")
    )

    fun quickToggle(tile: String, on: Boolean): String {
        val names = tileNames[tile] ?: return "ERROR: unknown tile"
        val s = UltronA11y.instance ?: return NEED_A11Y
        s.press("quick_settings")
        Thread.sleep(650)
        var res = s.toggleTile(names, on)
        if (res.startsWith("ERROR: tile not found")) { Thread.sleep(500); res = s.toggleTile(names, on) }
        if (res.startsWith("ERROR")) { s.press("back"); return res }
        val needsLook = tile == "wifi" || tile == "data" || res.contains("unknown")
        Thread.sleep(450)
        if (needsLook) return res + ". Panel/dialog khula rakha hai. Screen abhi: " + s.dumpScreen().take(1500) + " (agar switch dikhe to tap_text/tap se on/off karo, phir back)"
        s.press("back")
        return res
    }

    fun dnd(on: Boolean): String {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.isNotificationPolicyAccessGranted) {
            nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_NONE else NotificationManager.INTERRUPTION_FILTER_ALL)
            return "do not disturb " + (if (on) "on" else "off")
        }
        return quickToggle("dnd", on)
    }

    private fun wakeScreen(): String {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        @Suppress("DEPRECATION")
        val wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "ultron:wake")
        wl.acquire(5000)
        return "screen on (lock screen unlock karna user ko padega)"
    }

    private fun brightness(pct: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "ERROR: Modify system settings permission allow karni padegi, settings page khol diya"
        }
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, pct.coerceIn(0, 100) * 255 / 100)
        return "brightness $pct%"
    }

    @Suppress("MissingPermission")
    private fun telecom(answer: Boolean): String {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) return "ERROR: call answer permission nahi hai"
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return if (answer) { tm.acceptRingingCall(); "call utha liya" } else { if (tm.endCall()) "call kat diya" else "ERROR: koi active call nahi mili" }
    }

    // ---------- productivity / dev ----------
    private fun createNote(text: String): String {
        val arr = JSONArray(UltronCore.prefs.getString("notes", "[]"))
        val stamp = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.ENGLISH).format(java.util.Date())
        arr.put("$stamp - $text")
        UltronCore.prefs.edit().putString("notes", arr.toString()).apply()
        return "note saved"
    }

    private fun listNotes(): String {
        val arr = JSONArray(UltronCore.prefs.getString("notes", "[]"))
        if (arr.length() == 0) return "koi note nahi hai"
        val sb = StringBuilder()
        for (i in maxOf(0, arr.length() - 20) until arr.length()) sb.append(i + 1).append(". ").append(arr.getString(i)).append('\n')
        return sb.toString()
    }

    private fun addEvent(a: JSONObject): String {
        val c = Calendar.getInstance()
        c.set(a.optInt("year"), a.optInt("month", 1) - 1, a.optInt("day", 1), a.optInt("hour", 9), a.optInt("minute", 0), 0)
        val start = c.timeInMillis
        val end = start + a.optInt("duration_min", 60) * 60000L
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, a.optString("title"))
            .putExtra(CalendarContract.Events.DESCRIPTION, a.optString("notes"))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return "calendar form khul gaya, abhi saved nahi hai. tap_text 'Save' karke verify karo."
    }

    private fun searchContacts(q: String): String {
        if (!granted(Manifest.permission.READ_CONTACTS)) return "ERROR: contacts permission nahi hai"
        val out = ArrayList<String>()
        ctx.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            Phone.DISPLAY_NAME + " LIKE ?", arrayOf("%$q%"), null
        )?.use { c -> while (c.moveToNext() && out.size < 8) out.add(c.getString(0) + ": " + c.getString(1)) }
        return if (out.isEmpty()) "koi contact nahi mila" else out.joinToString("\n")
    }

    private fun composeEmail(to: String, subject: String, body: String): String {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (to.isNotBlank()) i.putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        ctx.startActivity(i)
        return "email draft khul gaya, bheja nahi gaya"
    }

    private fun copyText(t: String): String {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Ultron", t))
        return "copied"
    }

    private fun shareText(t: String): String {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "share sheet khul gayi"
    }

    private fun deviceInfo(): String {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
        val st = StatFs(Environment.getDataDirectory().path)
        return "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, RAM free ${mi.availMem shr 20}/${mi.totalMem shr 20} MB, " +
            "storage free ${st.availableBytes shr 30}/${st.totalBytes shr 30} GB, internet ${if (UltronCore.isOnline()) "on" else "off"}"
    }

    private fun writeCode(fileName: String, spec: String): String {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "ultron_file.txt" }
        val code = UltronCore.brain.generateFile(safe, spec)
        if (code.startsWith("ERROR")) return code
        return "file saved at " + saveToDownloads(safe, code) + " (" + code.length + " chars). Code run/build nahi kiya gaya."
    }

    private fun saveToDownloads(name: String, text: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Ultron")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw RuntimeException("save fail")
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            return "Downloads/Ultron/$name"
        }
        val dir = java.io.File(ctx.getExternalFilesDir(null), "Ultron"); dir.mkdirs()
        val f = java.io.File(dir, name); f.writeText(text)
        return f.path
    }

    // ---------- vision ----------
    private fun screenVision(q: String): String {
        val s = UltronA11y.instance ?: return NEED_A11Y
        val bmp = s.screenshot() ?: return "ERROR: screenshot nahi mila (Android 11+ chahiye)"
        return UltronCore.brain.describeImage(Img.toJpeg(bmp), q)
    }

    private fun lookCamera(q: String, front: Boolean): String {
        if (!granted(Manifest.permission.CAMERA)) return "ERROR: camera permission nahi hai (Settings > Grant All)"
        val frame = UltronCore.captureFrame(front) ?: return "ERROR: camera frame nahi mila"
        return UltronCore.brain.describeImage(frame, q)
    }

    private fun cameraLive(on: Boolean, front: Boolean): String {
        if (!on) { UltronCore.stopLive(); return "camera live band" }
        if (!granted(Manifest.permission.CAMERA)) return "ERROR: camera permission nahi hai"
        if (UltronCore.ensureCamera() == null) return "ERROR: camera app screen par nahi khul paya"
        UltronCore.startLive(front)
        return "camera live shuru, main har kuch second me bataunga ki kya dikh raha hai"
    }
}
