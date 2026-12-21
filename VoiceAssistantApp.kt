package com.mobeen786mughal.voiceassistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.mobeen786mughal.voiceassistant.data.ApiKeyStore

class VoiceAssistantApp : Application() {

    lateinit var apiKeyStore: ApiKeyStore
        private set

    override fun onCreate() {
        super.onCreate()
        apiKeyStore = ApiKeyStore(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val overlayChannel = NotificationChannel(
                CHANNEL_OVERLAY,
                "Floating Voice Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps floating mic active"
                setShowBadge(false)
            }

            manager.createNotificationChannel(overlayChannel)
        }
    }

    companion object {
        const val CHANNEL_OVERLAY = "voice_assistant_overlay"
    }
}
