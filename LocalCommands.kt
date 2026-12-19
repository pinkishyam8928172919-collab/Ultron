package com.ultron.assistant

import org.json.JSONObject

/** Fast offline commands. Returns null when the text should go to Gemini instead. */
object LocalCommands {
    private fun r(msg: String, action: String) = BrainResult(msg, "LOCAL", action)
    private fun has(t: String, vararg w: String) = w.any { t.contains(it) }

    fun tryHandle(raw: String): BrainResult? {
        val t = raw.trim().lowercase().trimEnd('.', '!', '?', '।')
        if (t.split(" ").size > 6) return null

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
