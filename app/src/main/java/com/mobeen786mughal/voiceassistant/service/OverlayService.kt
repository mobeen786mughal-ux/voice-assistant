package com.mobeen786mughal.voiceassistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mobeen786mughal.voiceassistant.MainActivity
import com.mobeen786mughal.voiceassistant.VoiceAssistantApp
import com.mobeen786mughal.voiceassistant.actions.ActionExecutor
import com.mobeen786mughal.voiceassistant.brain.CommandParser
import com.mobeen786mughal.voiceassistant.brain.ProviderRouter
import com.mobeen786mughal.voiceassistant.data.ApiKeyStore
import com.mobeen786mughal.voiceassistant.speech.SpeechRecognizerManager
import com.mobeen786mughal.voiceassistant.tts.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: TextView? = null

    private lateinit var store: ApiKeyStore
    private lateinit var router: ProviderRouter
    private lateinit var executor: ActionExecutor
    private lateinit var tts: TtsManager

    private val parser = CommandParser()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var speechManager: SpeechRecognizerManager? = null
    private var listening = false
    private var processing = false

    override fun onCreate() {
        super.onCreate()

        val app = application as VoiceAssistantApp
        store = app.apiKeyStore
        router = ProviderRouter(store)
        executor = ActionExecutor(this)
        tts = TtsManager(this)

        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()

        if (!Settings.canDrawOverlays(this)) {
            openOverlayPermissionSettings()
            stopSelf()
            return START_NOT_STICKY
        }

        setupOverlay()
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)

            if (nm.getNotificationChannel(VoiceAssistantApp.CHANNEL_OVERLAY) == null) {
                val channel = NotificationChannel(
                    VoiceAssistantApp.CHANNEL_OVERLAY,
                    "Floating Voice Assistant",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps floating mic active"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun startForegroundCompat() {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            VoiceAssistantApp.CHANNEL_OVERLAY
        )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Assistant")
            .setContentText("Floating mic active")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun openOverlayPermissionSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun setupOverlay() {
        if (overlayView != null) return

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val size = dp(60)

        val params = WindowManager.LayoutParams(
            size,
            size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(16)
            y = dp(180)
        }

        val button = TextView(this).apply {
            text = "🎙️"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#4F46E5"))
                setStroke(dp(2), Color.WHITE)
            }
            setOnClickListener { toggleListening() }
        }

        try {
            windowManager?.addView(button, params)
            overlayView = button
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Overlay add fail: ${e.localizedMessage}",
                Toast.LENGTH_SHORT
            ).show()
            stopSelf()
        }
    }

    private fun toggleListening() {
        if (processing) return

        if (listening) {
            speechManager?.stopListening()
            listening = false
            updateButton("🎙️")
            return
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                this,
                "Mic permission app mein grant karo",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        speechManager?.destroy()

        speechManager = SpeechRecognizerManager(
            context = this,
            localeTag = store.speechLocale,
            onPartial = {},
            onResult = { text ->
                listening = false
                updateButton("⏳")
                handleUtterance(text)
            },
            onError = { err ->
                listening = false
                updateButton("🎙️")
                Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
            }
        )

        listening = true
        updateButton("🔴")
        speechManager?.startListening()
    }

    private fun handleUtterance(text: String) {
        processing = true
        val clean = text.trim()

        if (clean.isEmpty()) {
            finishWithReply("Kuch sunai nahi diya")
            return
        }

        val localCommand = parser.parse(clean)
        if (localCommand != null) {
            val reply = executor.execute(localCommand)
            finishWithReply(reply)
            return
        }

        if (!store.isProviderConfigured(store.selectedProvider)) {
            finishWithReply("API key set nahi hai. App Settings mein key daalo.")
            return
        }

        scope.launch {
            val result = router.complete(clean)

            if (!result.success || result.text.isNullOrBlank()) {
                finishWithReply(result.error ?: "AI se jawab nahi mila")
                return@launch
            }

            val parsed = parser.parseLlmJsonOrText(result.text)
            val reply = if (parsed != null) {
                executor.execute(parsed)
            } else {
                result.text
            }

            finishWithReply(reply)
        }
    }

    private fun finishWithReply(reply: String) {
        processing = false
        listening = false
        updateButton("🎙️")

        Toast.makeText(this, reply, Toast.LENGTH_LONG).show()

        if (store.autoSpeak) {
            tts.speak(reply)
        }
    }

    private fun updateButton(text: String) {
        overlayView?.text = text
    }

    override fun onDestroy() {
        speechManager?.destroy()
        speechManager = null

        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null

        tts.shutdown()
        scope.cancel()

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val NOTIF_ID = 1001
    }
}
