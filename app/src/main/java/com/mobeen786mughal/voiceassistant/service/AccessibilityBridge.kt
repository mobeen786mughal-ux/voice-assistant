package com.mobeen786mughal.voiceassistant.service

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

object AccessibilityBridge {
    fun isServiceEnabled(context: Context): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        if (!am.isEnabled) return false
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val expected = ComponentName(context, VoiceAccessibilityService::class.java)
        return enabled.split(':').any { raw ->
            val cn = ComponentName.unflattenFromString(raw.trim())
            cn != null && cn.packageName == expected.packageName && cn.className == expected.className
        }
    }
    fun getScreenContext(): String = VoiceAccessibilityService.instance?.getScreenText() ?: "Accessibility service off"
    fun clickByText(text: String): Boolean = VoiceAccessibilityService.instance?.clickByText(text) ?: false
    fun typeText(text: String): Boolean = VoiceAccessibilityService.instance?.typeText(text) ?: false
    fun scroll(forward: Boolean): Boolean = VoiceAccessibilityService.instance?.scroll(forward) ?: false
    fun swipe(direction: String): Boolean = VoiceAccessibilityService.instance?.swipe(direction) ?: false
    fun tapAt(x: Float, y: Float): Boolean = VoiceAccessibilityService.instance?.tapAt(x, y) ?: false
    fun globalAction(action: String): Boolean = VoiceAccessibilityService.instance?.performGlobal(action) ?: false
}
