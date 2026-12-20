package com.ultron.assistant

import org.json.JSONArray
import org.json.JSONObject

object Tools {
    private fun p(type: String, desc: String, enum: List<String>? = null): JSONObject {
        val o = JSONObject().put("type", type).put("description", desc)
        if (enum != null) o.put("enum", JSONArray(enum))
        return o
    }

    private fun fn(name: String, desc: String, props: Map<String, JSONObject> = emptyMap(), req: List<String> = emptyList()): JSONObject {
        val o = JSONObject().put("name", name).put("description", desc)
        if (props.isNotEmpty()) {
            val pr = JSONObject()
            props.forEach { (k, v) -> pr.put(k, v) }
            o.put("parameters", JSONObject().put("type", "OBJECT").put("properties", pr).put("required", JSONArray(req)))
        }
        return o
    }

    fun declarations(): JSONArray {
        val s = "STRING"; val i = "INTEGER"; val b = "BOOLEAN"; val n = "NUMBER"
        return JSONArray().apply {
            put(fn("open_app", "Open an installed app by its name (e.g. YouTube, WhatsApp, Camera, Settings).", mapOf("name" to p(s, "App name")), listOf("name")))
            put(fn("read_screen", "Read everything visible on the phone screen: texts, buttons, input fields with their tap coordinates. Use before tapping."))
            put(fn("screen_vision", "Take a screenshot and answer a visual question about it (images, layout, things not readable as text).", mapOf("question" to p(s, "What to look for")), listOf("question")))
            put(fn("tap", "Tap the screen at pixel coordinates (get them from read_screen).", mapOf("x" to p(i, "x pixel"), "y" to p(i, "y pixel")), listOf("x", "y")))
            put(fn("long_press", "Long press at pixel coordinates.", mapOf("x" to p(i, "x pixel"), "y" to p(i, "y pixel")), listOf("x", "y")))
            put(fn("tap_text", "Tap the on-screen element whose text or description matches.", mapOf("text" to p(s, "Visible text of the element")), listOf("text")))
            put(fn("swipe", "Swipe from one point to another.", mapOf(
                "x1" to p(i, "start x"), "y1" to p(i, "start y"), "x2" to p(i, "end x"), "y2" to p(i, "end y"),
                "duration_ms" to p(i, "duration in ms, default 350")
            ), listOf("x1", "y1", "x2", "y2")))
            put(fn("scroll", "Scroll the current screen. 'down' reveals content further down the page.", mapOf("direction" to p(s, "direction", listOf("up", "down", "left", "right"))), listOf("direction")))
            put(fn("type_text", "Type text into the focused (or first) input field.", mapOf("text" to p(s, "Text to type"), "clear" to p(b, "Replace existing text instead of appending")), listOf("text")))
            put(fn("press_key", "Press a system key or action.", mapOf("key" to p(s, "key", listOf("back", "home", "recents", "notifications", "quick_settings", "lock_screen", "screenshot", "power_menu", "enter"))), listOf("key")))
            put(fn("send_whatsapp", "Send a WhatsApp message to a contact name or phone number. Sends it immediately.", mapOf("to" to p(s, "Contact name or number"), "message" to p(s, "Message text")), listOf("to", "message")))
            put(fn("send_sms", "Send an SMS to a contact name or phone number.", mapOf("to" to p(s, "Contact name or number"), "message" to p(s, "Message text")), listOf("to", "message")))
            put(fn("make_call", "Call a contact name or phone number.", mapOf("to" to p(s, "Contact name or number")), listOf("to")))
            put(fn("web_search", "Search Google in the browser.", mapOf("query" to p(s, "Search query")), listOf("query")))
            put(fn("open_url", "Open a website in the browser.", mapOf("url" to p(s, "URL")), listOf("url")))
            put(fn("set_alarm", "Set an alarm (24h clock).", mapOf("hour" to p(i, "0-23"), "minute" to p(i, "0-59"), "label" to p(s, "label")), listOf("hour", "minute")))
            put(fn("set_timer", "Start a countdown timer.", mapOf("seconds" to p(i, "duration in seconds")), listOf("seconds")))
            put(fn("torch", "Turn the flashlight on or off.", mapOf("on" to p(b, "true=on")), listOf("on")))
            put(fn("volume", "Change media volume.", mapOf("action" to p(s, "action", listOf("up", "down", "mute", "set")), "percent" to p(i, "0-100, for set")), listOf("action")))
            put(fn("media", "Control media playback.", mapOf("action" to p(s, "action", listOf("play_pause", "next", "previous"))), listOf("action")))
            put(fn("get_battery", "Get battery level and charging state."))
            put(fn("look_camera", "Take a photo with the phone camera and answer a question about what it shows (e.g. what is in front of me, describe me, read this text).", mapOf(
                "question" to p(s, "What to look at / answer"),
                "camera" to p(s, "front = selfie camera (use when user says 'me', 'mujhe', 'mera'), back = rear camera", listOf("front", "back"))
            ), listOf("question")))
            put(fn("camera_live", "Turn live camera mode on or off. When on, the camera preview stays visible and Ultron keeps describing what it sees.", mapOf("on" to p(b, "true=start"), "camera" to p(s, "camera", listOf("front", "back"))), listOf("on")))
            put(fn("remember", "Save a fact about the user to long-term memory.", mapOf("fact" to p(s, "The fact")), listOf("fact")))
            put(fn("open_settings", "Open a system settings page (use for wifi/bluetooth, which cannot be toggled directly).", mapOf("page" to p(s, "page", listOf("main", "wifi", "bluetooth", "display", "sound", "apps", "battery", "location", "accessibility"))), listOf("page")))
            put(fn("web_research", "Search the live web (Google) and get a short, source-backed answer. Use for any current/factual question, news, prices, comparisons, research. Never invent facts.", mapOf("query" to p(s, "What to research")), listOf("query")))
            put(fn("write_code", "Generate a complete source file (html, css, js, py, kt, json, md, any text) from a description and save it in Downloads/Ultron on the phone. Use for building websites, apps, scripts, docs. One call per file.", mapOf("filename" to p(s, "File name with extension, e.g. index.html"), "description" to p(s, "Detailed spec of what the file must contain")), listOf("filename", "description")))
            put(fn("create_note", "Save a note or to-do item.", mapOf("text" to p(s, "Note text")), listOf("text")))
            put(fn("list_notes", "Read back the saved notes and to-dos."))
            put(fn("add_calendar_event", "Open a prefilled calendar event form. After this, tap_text 'Save' to finish and verify.", mapOf(
                "title" to p(s, "Event title"), "year" to p(i, "year"), "month" to p(i, "1-12"), "day" to p(i, "day of month"),
                "hour" to p(i, "0-23"), "minute" to p(i, "0-59"), "duration_min" to p(i, "duration in minutes"), "notes" to p(s, "description")
            ), listOf("title", "year", "month", "day", "hour", "minute")))
            put(fn("search_contacts", "Find contacts by name and get their numbers.", mapOf("name" to p(s, "Name or part of it")), listOf("name")))
            put(fn("compose_email", "Open an email draft (does not send it).", mapOf("to" to p(s, "Recipient email, may be empty"), "subject" to p(s, "Subject"), "body" to p(s, "Body")), listOf("subject", "body")))
            put(fn("copy_text", "Copy text to the clipboard.", mapOf("text" to p(s, "Text")), listOf("text")))
            put(fn("share_text", "Open the share sheet with some text.", mapOf("text" to p(s, "Text")), listOf("text")))
            put(fn("device_info", "Phone model, Android version, free RAM, free storage, internet status."))
            put(fn("quick_toggle", "Turn a phone setting on/off by tapping its Quick Settings tile (works for wifi, bluetooth, hotspot, data, airplane, dnd, rotation, location, battery_saver, nfc). Result says the previous state; if unsure, call read_screen to verify.", mapOf(
                "tile" to p(s, "which setting", listOf("wifi", "bluetooth", "hotspot", "data", "airplane", "dnd", "rotation", "location", "battery_saver", "nfc")),
                "on" to p(b, "true=turn on, false=turn off")
            ), listOf("tile", "on")))
            put(fn("dnd", "Turn Do Not Disturb on or off.", mapOf("on" to p(b, "true=on")), listOf("on")))
            put(fn("update_app", "Download and install the latest version of the Ultron app itself (opens the installer)."))
            put(fn("wake_screen", "Switch the screen on."))
            put(fn("brightness", "Set screen brightness percent.", mapOf("percent" to p(i, "0-100")), listOf("percent")))
            put(fn("answer_call", "Answer the ringing phone call."))
            put(fn("end_call", "End the current phone call."))
            put(fn("wait", "Wait a few seconds for a screen to load.", mapOf("seconds" to p(n, "1-10")), listOf("seconds")))
        }
    }
}
