package com.mobeen786mughal.voiceassistant.brain

import org.json.JSONObject

sealed class Command {
    data class OpenApp(val appName: String) : Command()
    data class Call(val target: String) : Command()
    data class SendSms(val target: String, val message: String) : Command()
    data class SetAlarm(val hour: Int, val minute: Int) : Command()
    data class ToggleSetting(val setting: String, val enable: Boolean) : Command()
    data class TapText(val text: String) : Command()
    data class TypeText(val text: String) : Command()
    data class Scroll(val forward: Boolean) : Command()
    data class Swipe(val direction: String) : Command()
    data class TapPoint(val x: Float, val y: Float) : Command()
    data class GlobalAction(val action: String) : Command()
    data class MediaControl(val action: String) : Command()
    data class VolumeControl(val up: Boolean) : Command()
    data class Navigate(val destination: String) : Command()
    data class StealthMode(val enable: Boolean) : Command()
    object WhereAmI : Command()
    object StopNavigation : Command()
    object ReadScreen : Command()
    object Stop : Command()
    data class Chat(val reply: String) : Command()
}

class CommandParser {

    private val openPrefix = Regex("""^(?:open|launch|start|kholo|khol do|chalao)\s+(.+)$""")
    private val openSuffix = Regex("""^(.+?)\s+(?:kholo|khol do|open karo|chalao|start karo)$""")
    private val callPrefix = Regex("""^(?:call|dial|phone)\s+(.+)$""")
    private val smsRegex = Regex("""^(?:send\s+)?(?:sms|message|text)\s+(?:to\s+)?(.+?)\s+(?:saying|message|likho|bolo)\s+(.+)$""")
    private val alarmRegex = Regex("""alarm.*?(\d{1,2})(?:[: ](\d{2}))?""")
    private val tapRegex = Regex("""^(?:tap|click|press|dabao)\s+(?:on\s+)?(.+)$""")
    private val typeRegex = Regex("""^(?:type|write|likho|enter)\s+(.+)$""")
    private val swipeRegex = Regex("""swipe\s+(up|down|left|right|upar|neeche)""")
    private val navRegex1 = Regex("""^(?:navigate\s+to|go\s+to|take\s+me\s+to|route\s+to|location\s+set\s+karo|jana\s+hai)\s+(.+)$""")
    private val navRegex2 = Regex("""^(.+?)\s+(?:jana\s+hai|jane\s+ka\s+rasta|ka\s+route|ki\s+location\s+set\s+karo)$""")

    fun parse(input: String): Command? {
        val q = input.lowercase().trim()
        if (q.isEmpty()) return null

        // Location commands
        if (q.contains("kahan hoon") || q.contains("kahan pouncha") || q.contains("kahan houn") ||
            q.contains("where am i") || q.contains("meri location") || q.contains("location batao") ||
            q.contains("abhi kahan")
        ) {
            return Command.WhereAmI
        }

        if (q.contains("navigation band") || q.contains("stop navigation") || q.contains("route band")) {
            return Command.StopNavigation
        }

        if (q.contains("stealth mode") || q.contains("private mode") || q.contains("chupke se")) {
            val enable = !(q.contains("off") || q.contains("band"))
            return Command.StealthMode(enable)
        }

        navRegex1.find(q)?.let { return Command.Navigate(it.groupValues[1].trim()) }
        navRegex2.find(q)?.let { return Command.Navigate(it.groupValues[1].trim()) }

        if (q == "back" || q == "wapas" || q == "piche") return Command.GlobalAction("BACK")
        if (q == "home" || q == "main screen") return Command.GlobalAction("HOME")
        if (q == "recents" || q == "recent apps") return Command.GlobalAction("RECENTS")
        if (q.contains("notification")) return Command.GlobalAction("NOTIFICATIONS")
        if (q.contains("quick settings") || q.contains("shade")) return Command.GlobalAction("QUICK_SETTINGS")
        if (q == "stop" || q == "ruk" || q == "ruk jao" || q == "band karo") return Command.Stop

        if (q.contains("read screen") || q.contains("screen padho") || q.contains("kya hai screen pe")) return Command.ReadScreen

        if (q.contains("scroll up") || q.contains("upar scroll")) return Command.Scroll(false)
        if (q.contains("scroll down") || q.contains("neeche scroll")) return Command.Scroll(true)
        swipeRegex.find(q)?.let {
            val dir = when (it.groupValues[1]) {
                "upar" -> "UP"
                "neeche" -> "DOWN"
                else -> it.groupValues[1].uppercase()
            }
            return Command.Swipe(dir)
        }

        if (q.contains("play music") || q.contains("play song") || q.contains("music play")) return Command.MediaControl("PLAY")
        if (q.contains("pause") || q.contains("music stop")) return Command.MediaControl("PAUSE")
        if (q.contains("next song") || q.contains("next track")) return Command.MediaControl("NEXT")
        if (q.contains("previous song") || q.contains("pichla gana")) return Command.MediaControl("PREVIOUS")

        if (q.contains("volume up") || q.contains("awaaz badhao")) return Command.VolumeControl(true)
        if (q.contains("volume down") || q.contains("awaaz kam")) return Command.VolumeControl(false)

        openPrefix.find(q)?.let { return Command.OpenApp(it.groupValues[1].trim()) }
        openSuffix.find(q)?.let { return Command.OpenApp(it.groupValues[1].trim()) }
        callPrefix.find(q)?.let { return Command.Call(it.groupValues[1].trim()) }
        smsRegex.find(q)?.let { return Command.SendSms(it.groupValues[1].trim(), it.groupValues[2].trim()) }

        alarmRegex.find(q)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            val min = m.groupValues[2].toIntOrNull() ?: 0
            return Command.SetAlarm(h, min)
        }

        if (q.contains("wifi") || q.contains("wi-fi")) {
            val enable = !(q.contains("off") || q.contains("band") || q.contains("disable"))
            return Command.ToggleSetting("wifi", enable)
        }
        if (q.contains("bluetooth")) {
            val enable = !(q.contains("off") || q.contains("band") || q.contains("disable"))
            return Command.ToggleSetting("bluetooth", enable)
        }
        if (q.contains("flashlight") || q.contains("torch") || q.contains("batti")) {
            val enable = !(q.contains("off") || q.contains("band") || q.contains("bujhao"))
            return Command.ToggleSetting("flashlight", enable)
        }

        typeRegex.find(q)?.let { return Command.TypeText(it.groupValues[1].trim()) }
        tapRegex.find(q)?.let { return Command.TapText(it.groupValues[1].trim()) }

        return null
    }

    fun parseLlmJsonOrText(raw: String): Command? {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        return try {
            val obj = JSONObject(text.substring(start, end + 1))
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

            fun enabled(def: Boolean): Boolean {
                if (args.has("enable")) return args.optBoolean("enable", def)
                if (args.has("on")) return args.optBoolean("on", def)
                val state = args.optString("state").lowercase()
                if (state.isNotBlank()) {
                    return !(state.contains("off") || state.contains("band") || state.contains("disable"))
                }
                return def
            }

            when (action) {
                "WHERE_AM_I" -> Command.WhereAmI
                "NAVIGATE" -> {
                    val dest = arg("destination", "place", "location", "target")
                    if (dest.isBlank()) Command.Chat(reply.ifBlank { "Destination batao" }) else Command.Navigate(dest)
                }
                "STOP_NAVIGATION" -> Command.StopNavigation
                "STEALTH_MODE" -> Command.StealthMode(enabled(true))
                "OPEN_APP" -> {
                    val app = arg("app", "name", "package")
                    if (app.isBlank()) Command.Chat(reply.ifBlank { "App name missing" }) else Command.OpenApp(app)
                }
                "CALL" -> {
                    val t = arg("contact", "name", "number", "target")
                    if (t.isBlank()) Command.Chat(reply.ifBlank { "Contact missing" }) else Command.Call(t)
                }
                "SMS" -> {
                    val t = arg("contact", "name", "number", "target")
                    val m = arg("message", "text")
                    if (t.isBlank() || m.isBlank()) Command.Chat(reply.ifBlank { "SMS details missing" }) else Command.SendSms(t, m)
                }
                "ALARM" -> {
                    val h = args.optInt("hour", -1)
                    val min = args.optInt("minute", 0)
                    if (h in 0..23 && min in 0..59) Command.SetAlarm(h, min) else Command.Chat(reply.ifBlank { "Alarm time invalid" })
                }
                "WIFI" -> Command.ToggleSetting("wifi", enabled(true))
                "BLUETOOTH" -> Command.ToggleSetting("bluetooth", enabled(true))
                "FLASHLIGHT" -> Command.ToggleSetting("flashlight", enabled(true))
                "TAP_TEXT", "CLICK_TEXT" -> {
                    val t = arg("text", "label", "target")
                    if (t.isBlank()) Command.Chat(reply.ifBlank { "Text missing" }) else Command.TapText(t)
                }
                "TYPE_TEXT", "INPUT_TEXT" -> {
                    val t = arg("text", "value")
                    if (t.isBlank()) Command.Chat(reply.ifBlank { "Text missing" }) else Command.TypeText(t)
                }
                "SCROLL" -> {
                    val dir = arg("direction", "dir").lowercase()
                    Command.Scroll(!(dir == "up" || dir == "backward"))
                }
                "SWIPE" -> Command.Swipe(arg("direction", "dir").uppercase().ifBlank { "UP" })
                "TAP_POINT" -> Command.TapPoint(
                    args.optDouble("x", 0.5).toFloat(),
                    args.optDouble("y", 0.5).toFloat()
                )
                "BACK" -> Command.GlobalAction("BACK")
                "HOME" -> Command.GlobalAction("HOME")
                "RECENTS" -> Command.GlobalAction("RECENTS")
                "NOTIFICATIONS" -> Command.GlobalAction("NOTIFICATIONS")
                "QUICK_SETTINGS" -> Command.GlobalAction("QUICK_SETTINGS")
                "MEDIA" -> Command.MediaControl(arg("control", "cmd").uppercase().ifBlank { "PLAY" })
                "VOLUME" -> Command.VolumeControl(arg("direction").uppercase() != "DOWN")
                "READ_SCREEN" -> Command.ReadScreen
                "STOP", "DONE" -> Command.Stop
                "CHAT" -> Command.Chat(reply.ifBlank { raw })
                else -> Command.Chat(reply.ifBlank { raw })
            }
        } catch (_: Exception) {
            null
        }
    }
}
