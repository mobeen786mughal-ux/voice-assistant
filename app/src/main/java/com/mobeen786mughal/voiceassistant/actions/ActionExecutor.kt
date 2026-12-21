package com.mobeen786mughal.voiceassistant.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.mobeen786mughal.voiceassistant.brain.Command
import com.mobeen786mughal.voiceassistant.service.AccessibilityBridge
import com.mobeen786mughal.voiceassistant.tts.TtsManager

class ActionExecutor(
    private val context: Context,
    private val tts: TtsManager? = null
) {
    var onToggleStealth: ((Boolean) -> Unit)? = null
    @Volatile
    var stealthMode: Boolean = false

    fun execute(cmd: Command, onLocationReply: ((String) -> Unit)? = null): String = when (cmd) {
        is Command.OpenApp -> openApp(cmd.appName)
        is Command.Call -> call(cmd.target)
        is Command.SendSms -> sendSms(cmd.target, cmd.message)
        is Command.SetAlarm -> setAlarm(cmd.hour, cmd.minute)
        is Command.ToggleSetting -> toggleSetting(cmd.setting, cmd.enable)
        is Command.TapText -> tapText(cmd.text)
        is Command.TypeText -> typeText(cmd.text)
        is Command.Scroll -> scroll(cmd.forward)
        is Command.Swipe -> swipe(cmd.direction)
        is Command.TapPoint -> tapPoint(cmd.x, cmd.y)
        is Command.GlobalAction -> globalAction(cmd.action)
        is Command.MediaControl -> mediaControl(cmd.action)
        is Command.VolumeControl -> volumeControl(cmd.up)
        is Command.Navigate -> "Navigation set kar rahi hoon: ${cmd.destination}"
        Command.WhereAmI -> "Location check kar rahi hoon..."
        Command.StopNavigation -> "Navigation band kar di"
        is Command.StealthMode -> {
            stealthMode = cmd.enable
            onToggleStealth?.invoke(cmd.enable)
            if (cmd.enable) "Stealth mode on. Ab aawaz dheemi earpiece se aayegi" else "Stealth mode off"
        }
        Command.ReadScreen -> AccessibilityBridge.getScreenContext()
        Command.Stop -> "Theek hai, ruk gayi"
        is Command.Chat -> cmd.reply
    }

    private fun openApp(appName: String): String {
        val q = appName.lowercase().trim()
        if (q.isBlank()) return "App ka naam batao"
        val aliases = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "camera" to "com.android.camera2",
            "settings" to "com.android.settings",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "spotify" to "com.spotify.music",
            "clock" to "com.google.android.deskclock",
            "alarm" to "com.google.android.deskclock",
            "calculator" to "com.google.android.calculator",
            "gallery" to "com.google.android.apps.photos",
            "photos" to "com.google.android.apps.photos",
            "phone" to "com.google.android.dialer",
            "messages" to "com.google.android.apps.messaging"
        )
        val pm = context.packageManager
        val pkg = aliases.entries.firstOrNull { q.contains(it.key) || it.key.contains(q) }?.value
        if (pkg != null) {
            pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(this)
                return "$appName khol rahi hoon"
            }
        }
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val match = pm.queryIntentActivities(intent, 0).firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(q)
            }
            if (match != null) {
                val launch = Intent().setClassName(match.activityInfo.packageName, match.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                "${match.loadLabel(pm)} khol rahi hoon"
            } else "$appName nahi mila"
        } catch (e: Exception) {
            "App open fail: ${e.localizedMessage}"
        }
    }

    private fun call(target: String): String {
        val number = resolveNumber(target) ?: return "Contact nahi mila: $target"
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return try {
            context.startActivity(Intent(action, Uri.parse("tel:${Uri.encode(number)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (granted) "Call kar rahi hoon $target ko" else "Dialer khol diya $target ke liye"
        } catch (e: Exception) {
            "Call fail: ${e.localizedMessage}"
        }
    }

    private fun sendSms(target: String, message: String): String {
        val number = resolveNumber(target) ?: target.takeIf { it.filter(Char::isDigit).length >= 5 }
            ?: return "Contact nahi mila: $target"
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                SmsManager.getDefault().sendTextMessage(number, null, message, null, null)
                return "SMS bhej diya $target ko"
            } catch (_: Exception) {}
        }
        return try {
            context.startActivity(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
                    putExtra("sms_body", message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            "SMS draft khol diya"
        } catch (e: Exception) {
            "SMS fail: ${e.localizedMessage}"
        }
    }

    private fun setAlarm(hour: Int, minute: Int): String {
        if (hour !in 0..23 || minute !in 0..59) return "Alarm time galat hai"
        return try {
            context.startActivity(
                Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            "Alarm set: ${"%02d:%02d".format(hour, minute)}"
        } catch (e: Exception) {
            "Alarm fail: ${e.localizedMessage}"
        }
    }

    private fun toggleSetting(setting: String, enable: Boolean): String = when (setting) {
        "flashlight" -> toggleTorch(enable)
        "wifi" -> openSettingsPanel("wifi")
        "bluetooth" -> openSettingsPanel("bluetooth")
        else -> "Setting samajh nahi aayi"
    }

    private fun openSettingsPanel(type: String): String = try {
        val intent = if (type == "wifi" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else if (type == "wifi") {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        } else {
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (type == "wifi") "WiFi panel khol diya" else "Bluetooth settings khol di"
    } catch (_: Exception) {
        "Settings open nahi hui"
    }

    private fun toggleTorch(enable: Boolean): String = try {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Flashlight nahi hai"
        cm.setTorchMode(id, enable)
        if (enable) "Flashlight on" else "Flashlight off"
    } catch (e: Exception) {
        "Flashlight fail: ${e.localizedMessage}"
    }

    private fun tapText(text: String): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.clickByText(text)) "Tap kiya: $text"
        else "Screen pe nahi mila: $text"

    private fun typeText(text: String): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.typeText(text)) "Type kar diya: $text"
        else "Koi input field nahi mila"

    private fun scroll(forward: Boolean): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.scroll(forward)) if (forward) "Scroll down" else "Scroll up"
        else "Scroll fail"

    private fun swipe(direction: String): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.swipe(direction)) "Swipe $direction"
        else "Swipe fail"

    private fun tapPoint(x: Float, y: Float): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.tapAt(x, y)) "Tap at (${(x * 100).toInt()}%, ${(y * 100).toInt()}%)"
        else "Tap fail"

    private fun globalAction(action: String): String =
        if (!AccessibilityBridge.isServiceEnabled(context)) "Accessibility service enable karo"
        else if (AccessibilityBridge.globalAction(action)) "Action: $action"
        else "Global action fail"

    private fun mediaControl(action: String): String {
        val keyCode = when (action.uppercase()) {
            "PLAY" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "PAUSE" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREVIOUS" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            "Media $action"
        } catch (e: Exception) {
            "Media fail: ${e.localizedMessage}"
        }
    }

    private fun volumeControl(up: Boolean): String {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
            if (up) "Volume up" else "Volume down"
        } catch (e: Exception) {
            "Volume fail: ${e.localizedMessage}"
        }
    }

    private fun resolveNumber(target: String): String? {
        val digits = target.filter { it.isDigit() || it == '+' }
        if (digits.length >= 5) return digits
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            context.contentResolver.query(uri, projection, selection, arrayOf("%$target%"), null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}q
