package com.mobeen786mughal.voiceassistant.brain

import org.json.JSONObject

sealed class Command {
    data class OpenApp(val appName: String) : Command()
    data class Call(val target: String) : Command()
    data class SendSms(val target: String, val message: String) : Command()
    data class SetAlarm(val hour: Int, val minute: Int) : Command()
    data class ToggleSetting(val setting: String, val enable: Boolean) : Command()
    data class TapText(val text: String) : Command()
    data class GlobalAction(val action: String) : Command()
    object Stop : Command()
    data class Chat(val reply: String) : Command()
}

class CommandParser {

    private val openPrefix =
        Regex("""^(?:open|launch|start|kholo|khol do|chalao)\s+(.+)$""")
    private val openSuffix =
        Regex("""^(.+?)\s+(?:kholo|khol do|open karo|chalao|start karo)$""")
    private val callPrefix =
        Regex("""^(?:call|dial|phone)\s+(.+)$""")
    private val callSuffix =
        Regex("""^(.+?)\s+ko\s+call\s+karo$""")
    private val smsRegex1 =
        Regex("""^(?:send\s+)?(?:sms|message|text)\s+(?:to\s+)?(.+?)\s+(?:saying|message|likho|bolo)\s+(.+)$""")
    private val smsRegex2 =
        Regex("""^(.+?)\s+ko\s+(?:sms|message|text)\s+(?:bhejo|karo)\s+(.+)$""")
    private val alarmRegex =
        Regex("""alarm.*?(\d{1,2})(?:[: ](\d{2}))?""")
    private val timeBajeAlarm =
        Regex("""^(\d{1,2})(?:[: ](\d{2}))?\s+(?:baje|bajay).*alarm.*$""")
    private val tapRegex =
        Regex("""^(?:tap|click|press|dabao)\s+(?:on\s+)?(.+)$""")

    fun parse(input: String): Command? {
        val q = input.lowercase().trim()
        if (q.isEmpty()) return null

        // Global navigation / stop
        if (q == "back" || q == "wapas" || q == "piche") return Command.GlobalAction("BACK")
        if (q == "home" || q == "main screen") return Command.GlobalAction("HOME")
        if (q == "recents" || q == "recent apps" || q == "recent") {
            return Command.GlobalAction("RECENTS")
        }
        if (q == "stop" || q == "ruk" || q == "ruk jao" || q == "band karo") {
            return Command.Stop
        }

        // Open app
        openPrefix.find(q)?.let { return Command.OpenApp(it.groupValues[1].trim()) }
        openSuffix.find(q)?.let { return Command.OpenApp(it.groupValues[1].trim()) }

        // Call
        callPrefix.find(q)?.let { return Command.Call(it.groupValues[1].trim()) }
        callSuffix.find(q)?.let { return Command.Call(it.groupValues[1].trim()) }

        // SMS
        smsRegex1.find(q)?.let {
            return Command.SendSms(it.groupValues[1].trim(), it.groupValues[2].trim())
        }
        smsRegex2.find(q)?.let {
            return Command.SendSms(it.groupValues[1].trim(), it.groupValues[2].trim())
        }

        // Alarm
        timeBajeAlarm.find(q)?.let { m ->
            val h = m.groupValues[1].toIntOrNull()
            if (h != null) {
                val min = m.groupValues[2].toIntOrNull() ?: 0
                return Command.SetAlarm(h, min)
            }
        }
        alarmRegex.find(q)?.let { m ->
            val h = m.groupValues[1].toIntOrNull()
            if (h != null) {
                val min = m.groupValues[2].toIntOrNull() ?: 0
                return Command.SetAlarm(h, min)
            }
        }

        // WiFi
        if (q.contains("wifi") || q.contains("wi-fi")) {
            val enable = !(q.contains("off") || q.contains("band") || q.contains("disable"))
            return Command.ToggleSetting("wifi", enable)
        }

        // Bluetooth
        if (q.contains("bluetooth")) {
            val enable = !(q.contains("off") || q.contains("band") || q.contains("disable"))
            return Command.ToggleSetting("bluetooth", enable)
        }

        // Flashlight / Torch
        if (q.contains("flashlight") || q.contains("torch") || q.contains("batti")) {
            val enable = when {
                q.contains("off") || q.contains("band") ||
                    q.contains("bujhao") || q.contains("disable") -> false
                else -> true
            }
            return Command.ToggleSetting("flashlight", enable)
        }

        // Tap by text
        tapRegex.find(q)?.let { return Command.TapText(it.groupValues[1].trim()) }

        return null
    }

    fun parseLlmJsonOrText(raw: String): Command? {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }

        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        val jsonPart = text.substring(start, end + 1)

        return try {
            val obj = JSONObject(jsonPart)
            val action = obj.optString("action").trim().uppercase()
            val args = obj.optJSONObject("args") ?: JSONObject()
            val reply = obj.optString("reply").trim()

            fun arg(vararg names: String): String {
                for (n in names) {
                    val v = args.optString(n).trim()
                    if (v.isNotBlank()) return v
                }
                return ""
            }

            fun enabled(defaultVal: Boolean): Boolean {
                if (args.has("enable")) return args.optBoolean("enable", defaultVal)
                if (args.has("on")) return args.optBoolean("on", defaultVal)
                val state = args.optString("state").lowercase()
                if (state.isNotBlank()) {
                    return !(state.contains("off") || state.contains("band") ||
                        state.contains("disable"))
                }
                return defaultVal
            }

            when (action) {
                "OPEN_APP" -> {
                    val app = arg("app", "name", "package")
                    if (app.isBlank()) Command.Chat(reply.ifBlank { "App ka naam nahi mila" })
                    else Command.OpenApp(app)
                }

                "CALL" -> {
                    val target = arg("contact", "name", "number", "target")
                    if (target.isBlank()) Command.Chat(reply.ifBlank { "Contact nahi mila" })
                    else Command.Call(target)
                }

                "SMS" -> {
                    val target = arg("contact", "name", "number", "target")
                    val message = arg("message", "text")
                    if (target.isBlank() || message.isBlank()) {
                        Command.Chat(reply.ifBlank { "SMS details adhoori hain" })
                    } else {
                        Command.SendSms(target, message)
                    }
                }

                "ALARM" -> {
                    val hour = args.optInt("hour", -1)
                    val minute = args.optInt("minute", 0)
                    if (hour in 0..23 && minute in 0..59) {
                        Command.SetAlarm(hour, minute)
                    } else {
                        Command.Chat(reply.ifBlank { "Alarm time samajh nahi aaya" })
                    }
                }

                "WIFI" -> Command.ToggleSetting("wifi", enabled(true))
                "BLUETOOTH" -> Command.ToggleSetting("bluetooth", enabled(true))
                "FLASHLIGHT" -> Command.ToggleSetting("flashlight", enabled(true))

                "TAP_TEXT" -> {
                    val t = arg("text", "label")
                    if (t.isBlank()) Command.Chat(reply.ifBlank { "Text nahi mila" })
                    else Command.TapText(t)
                }

                "BACK" -> Command.GlobalAction("BACK")
                "HOME" -> Command.GlobalAction("HOME")
                "RECENTS" -> Command.GlobalAction("RECENTS")
                "STOP" -> Command.Stop
                "CHAT" -> Command.Chat(reply.ifBlank { raw })
                else -> Command.Chat(reply.ifBlank { raw })
            }
        } catch (_: Exception) {
            null
        }
    }
}
