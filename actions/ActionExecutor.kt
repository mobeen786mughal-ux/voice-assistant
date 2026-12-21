package com.mobeen786mughal.voiceassistant.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.mobeen786mughal.voiceassistant.brain.Command
import com.mobeen786mughal.voiceassistant.service.AccessibilityBridge

class ActionExecutor(
    private val context: Context
) {

    private var torchOn = false

    fun execute(cmd: Command): String {
        return when (cmd) {
            is Command.OpenApp -> openApp(cmd.appName)
            is Command.Call -> call(cmd.target)
            is Command.SendSms -> sendSms(cmd.target, cmd.message)
            is Command.SetAlarm -> setAlarm(cmd.hour, cmd.minute)
            is Command.ToggleSetting -> toggleSetting(cmd.setting, cmd.enable)
            is Command.TapText -> tapText(cmd.text)
            is Command.GlobalAction -> globalAction(cmd.action)
            Command.Stop -> "Theek hai, ruk gaya"
            is Command.Chat -> cmd.reply
        }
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

        val aliasPkg = aliases.entries.firstOrNull {
            q.contains(it.key) || it.key.contains(q)
        }?.value

        if (aliasPkg != null) {
            val launch = pm.getLaunchIntentForPackage(aliasPkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return "$appName khol raha hoon"
            }
        }

        return try {
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)

            val activities = pm.queryIntentActivities(launcherIntent, 0)

            val match = activities.firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(q)
            }

            if (match != null) {
                val launch = Intent()
                    .setClassName(
                        match.activityInfo.packageName,
                        match.activityInfo.name
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                context.startActivity(launch)
                "${match.loadLabel(pm)} khol raha hoon"
            } else {
                "$appName nahi mila"
            }
        } catch (e: Exception) {
            "App open nahi ho saka: ${e.localizedMessage}"
        }
    }

    private fun call(target: String): String {
        val number = resolveNumber(target)
        if (number.isNullOrBlank()) return "Contact nahi mila: $target"

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val action = if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL

        return try {
            val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)

            if (granted) {
                "Call kar raha hoon $target ko"
            } else {
                "Dialer khol diya $target ke liye"
            }
        } catch (e: Exception) {
            "Call fail: ${e.localizedMessage}"
        }
    }

    private fun sendSms(target: String, message: String): String {
        val number = resolveNumber(target)
            ?: target.takeIf { it.filter(Char::isDigit).length >= 5 }

        if (number.isNullOrBlank()) return "Contact nahi mila: $target"

        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                @Suppress("DEPRECATION")
                val sms = SmsManager.getDefault()
                sms.sendTextMessage(number, null, message, null, null)
                return "SMS bhej diya $target ko"
            } catch (_: Exception) {
            }
        }

        return try {
            val intent = Intent(
                Intent.ACTION_SENDTO,
                Uri.parse("smsto:${Uri.encode(number)}")
            ).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(intent)
            "SMS draft khol diya $target ke liye"
        } catch (e: Exception) {
            "SMS fail: ${e.localizedMessage}"
        }
    }

    private fun setAlarm(hour: Int, minute: Int): String {
        if (hour !in 0..23 || minute !in 0..59) return "Alarm time galat hai"

        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(intent)
            "Alarm set: ${"%02d:%02d".format(hour, minute)}"
        } catch (e: Exception) {
            "Alarm fail: ${e.localizedMessage}"
        }
    }

    private fun toggleSetting(setting: String, enable: Boolean): String {
        return when (setting) {
            "flashlight" -> toggleTorch(enable)
            "wifi" -> openSettingsPanel("wifi")
            "bluetooth" -> openSettingsPanel("bluetooth")
            else -> "Setting samajh nahi aayi"
        }
    }

    private fun openSettingsPanel(type: String): String {
        return try {
            val intent = if (type == "wifi" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else if (type == "wifi") {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            } else {
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            }

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)

            if (type == "wifi") {
                "WiFi panel khol diya, yahan toggle karo"
            } else {
                "Bluetooth settings khol di"
            }
        } catch (e: Exception) {
            try {
                val fallback = if (type == "wifi") {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                } else {
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                }

                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallback)
                "Settings khol di"
            } catch (_: Exception) {
                "Settings open nahi hui"
            }
        }
    }

    private fun toggleTorch(enable: Boolean): String {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

            val id = cm.cameraIdList.firstOrNull { cameraId ->
                cm.getCameraCharacteristics(cameraId)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Is device mein flashlight nahi hai"

            cm.setTorchMode(id, enable)
            torchOn = enable

            if (enable) "Flashlight on" else "Flashlight off"
        } catch (e: Exception) {
            "Flashlight control fail: ${e.localizedMessage}"
        }
    }

    private fun tapText(text: String): String {
        if (!AccessibilityBridge.isServiceEnabled(context)) {
            return "Accessibility service enable karo (Settings > Accessibility)"
        }

        return if (AccessibilityBridge.clickByText(text)) {
            "Tap kiya: $text"
        } else {
            "Screen pe text nahi mila: $text"
        }
    }

    private fun globalAction(action: String): String {
        if (!AccessibilityBridge.isServiceEnabled(context)) {
            return "Accessibility service enable karo (Settings > Accessibility)"
        }

        return if (AccessibilityBridge.globalAction(action)) {
            when (action) {
                "BACK" -> "Back"
                "HOME" -> "Home"
                "RECENTS" -> "Recent apps"
                else -> "Action done"
            }
        } else {
            "Global action fail"
        }
    }

    private fun resolveNumber(target: String): String? {
        val digits = target.filter { it.isDigit() || it == '+' }
        if (digits.length >= 5) return digits

        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val selection =
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$target%")

            context.contentResolver
                .query(uri, projection, selection, args, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }
}
