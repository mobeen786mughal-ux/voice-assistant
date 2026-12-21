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
            "alarm" to "com.google.android.desk
