package com.ultron.assistant

import org.json.JSONObject

/** Fast offline commands. Returns null when the text should go to Gemini instead. */
object LocalCommands {
    private fun r(msg: String, action: String) = BrainResult(msg, "LOCAL", action)
    private fun has(t: String, vararg w: String) = w.any { t.contains(it) }

    fun tryHandle(raw: String): BrainResult? {
        val t = raw.trim().lowercase().trimEnd('.', '!', '?', '।')
        if (t.split(" ").size > 6) return null

        if (has(t, "timing on", "timing chalu")) { UltronCore.prefs.edit().putBoolean("timing", true).apply(); return r("Timing on.", "timing") }
        if (has(t, "timing off", "timing band")) { UltronCore.prefs.edit().putBoolean("timing", false).apply(); return r("Timing off.", "timing") }
        if (has(t, "update karo", "app update", "update app", "naya version", "ultron update", "apdate")) {
            val res = Actions.run("update_app", JSONObject())
            return r(if (res.startsWith("ERROR")) res.removePrefix("ERROR: ") else "Update download ho raha hai.", "update_app")
        }
        if (has(t, "unmute", "awaaz chalu", "awaz chalu", "voice on", "bolna shuru")) { UltronCore.applyMuted(false); return r("Awaaz chalu.", "unmute") }
        if (has(t, "mute", "awaaz band", "awaz band", "voice off", "chup")) { UltronCore.applyMuted(true); return r("Mute kar diya.", "mute") }
        val tile = when {
            has(t, "wifi", "wi-fi", "वाईफाई", "वाई-फाई") -> "wifi"
            has(t, "bluetooth", "ब्लूटूथ") -> "bluetooth"
            has(t, "hotspot", "हॉटस्पॉट") -> "hotspot"
            has(t, "mobile data", "net on", "net off", "internet on", "internet off", "data on", "data off", "डेटा") -> "data"
            has(t, "airplane", "flight mode", "एयरप्लेन") -> "airplane"
            has(t, "do not disturb", "dnd", "डू नॉट डिस्टर्ब") -> "dnd"
            has(t, "auto rotate", "rotation") -> "rotation"
            has(t, "location on", "location off", "gps") -> "location"
            else -> null
        }
        if (tile != null) {
            val off = has(t, " off", "band", "बंद", "disable")
            val on = has(t, " on", "chalu", "start", "चालू", "enable", "shuru")
            if (off || on) {
                val res = if (tile == "dnd") Actions.run("dnd", JSONObject().put("on", !off))
                          else Actions.run("quick_toggle", JSONObject().put("tile", tile).put("on", !off))
                if (res.startsWith("ERROR")) return r(res.removePrefix("ERROR: "), "quick_toggle")
                if (res.contains("Screen abhi")) return null
                return r(if (off) "Band kar diya, Boss." else "Chalu kar diya, Boss.", "quick_toggle")
            }
        }
        if (has(t, "mic band", "mic off", "stop listening", "bas karo", "ruk jao", "बस करो", "चुप हो जाओ")) {
            UltronCore.stopAll()
            return r("Theek hai, Boss.", "stop_mic")
        }
        if (has(t, "call utha", "call receive", "phone utha")) { Actions.run("answer_call", JSONObject()); return r("Call utha li.", "answer_call") }
        if (has(t, "call kaat", "call cut", "phone kaat")) { Actions.run("end_call", JSONObject()); return r("Call kaat di.", "end_call") }
        Regex("^(.{2,25}?)\\s+(?:ko\\s+)?(?:call|phone)\\s*(?:karo|kar do|lagao|lagana|kar)$").find(t)?.let { m ->
            val who = m.groupValues[1].trim()
            val res = Actions.run("make_call", JSONObject().put("to", who))
            if (!res.startsWith("ERROR")) return r("$who ko call laga di.", "make_call")
        }
        if (has(t, "torch", "flashlight", "टॉर्च")) {
            val off = has(t, "off", "band", "bujha", "बंद", "बुझा")
            Actions.run("torch", JSONObject().put("on", !off))
            return r(if (off) "Torch band kar di." else "Torch chalu kar di.", "torch")
        }
        if (has(t, "battery", "बैटरी")) return r(Actions.battery().replace("battery", "Battery"), "get_battery")

        when (t) {
            "back", "go back", "peeche jao", "पीछे जाओ" -> return press("back", "Peeche aa gaya.")
            "home", "go home", "home screen", "होम" -> return press("home", "Home par aa gaya.")
            "recents", "recent apps" -> return press("recents", "Recent apps khol diye.")
            "scroll down", "neeche scroll karo", "नीचे स्क्रॉल करो" -> return scroll("down")
            "scroll up", "upar scroll karo", "ऊपर स्क्रॉल करो" -> return scroll("up")
            "screenshot", "screenshot lo", "स्क्रीनशॉट लो" -> return press("screenshot", "Screenshot le liya.")
            "lock", "lock screen", "phone lock karo" -> return press("lock_screen", "Phone lock kar diya.")
            "notifications", "notification dikhao" -> return press("notifications", "Notifications khol di.")
            "quick settings" -> return press("quick_settings", "Quick settings khol di.")
            "play", "pause", "play pause", "gaana roko", "gaana chalao" -> { Actions.run("media", JSONObject().put("action", "play_pause")); return r("Ho gaya.", "media") }
            "next", "next song", "agla gaana" -> { Actions.run("media", JSONObject().put("action", "next")); return r("Agla gaana.", "media") }
            "previous song", "pichla gaana" -> { Actions.run("media", JSONObject().put("action", "previous")); return r("Pichla gaana.", "media") }
            "mute" -> { Actions.volume("mute", 0); return r("Mute kar diya.", "volume") }
            "wifi", "wifi settings" -> { Actions.run("open_settings", JSONObject().put("page", "wifi")); return r("Wi-Fi settings khol di.", "open_settings") }
            "bluetooth" -> { Actions.run("open_settings", JSONObject().put("page", "bluetooth")); return r("Bluetooth settings khol di.", "open_settings") }
            "volume up", "volume badhao", "वॉल्यूम बढ़ाओ" -> { Actions.volume("up", 0); return r("Volume badha diya.", "volume") }
            "volume down", "volume kam karo", "वॉल्यूम कम करो" -> { Actions.volume("down", 0); return r("Volume kam kar diya.", "volume") }
        }

        val open = Regex("^(?:open|launch|start)\\s+(.{2,30})$").find(t)?.groupValues?.get(1)
            ?: Regex("^(.{2,30}?)\\s+(?:kholo|khol do|open karo|chalu karo|खोलो|खोल दो)$").find(t)?.groupValues?.get(1)
        if (open != null && Actions.findPackage(open) != null) {
            val res = Actions.openApp(open)
            if (!res.startsWith("ERROR")) return r("$open khol diya.", "open_app")
        }
        return null
    }

    private fun press(key: String, msg: String): BrainResult {
        val res = Actions.run("press_key", JSONObject().put("key", key))
        return r(if (res.startsWith("ERROR")) res.removePrefix("ERROR: ") else msg, "press_key")
    }

    private fun scroll(dir: String): BrainResult {
        val res = Actions.run("scroll", JSONObject().put("direction", dir))
        return r(if (res.startsWith("ERROR")) res.removePrefix("ERROR: ") else "Scroll kar diya.", "scroll")
    }
}
