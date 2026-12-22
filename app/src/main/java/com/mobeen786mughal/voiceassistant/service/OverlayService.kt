package com.mobeen786mughal.voiceassistant.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.mobeen786mughal.voiceassistant.MainActivity
import com.mobeen786mughal.voiceassistant.VoiceAssistantApp
import com.mobeen786mughal.voiceassistant.actions.ActionExecutor
import com.mobeen786mughal.voiceassistant.brain.Command
import com.mobeen786mughal.voiceassistant.brain.CommandParser
import com.mobeen786mughal.voiceassistant.brain.ProviderRouter
import com.mobeen786mughal.voiceassistant.data.ApiKeyStore
import com.mobeen786mughal.voiceassistant.location.LocationEngine
import com.mobeen786mughal.voiceassistant.render.MyraGLView
import com.mobeen786mughal.voiceassistant.speech.MyraVoiceEngine
import com.mobeen786mughal.voiceassistant.tts.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var container: FrameLayout? = null
    private var glView: MyraGLView? = null
    private var statusBadge: TextView? = null

    private lateinit var store: ApiKeyStore
    private lateinit var router: ProviderRouter
    private lateinit var executor: ActionExecutor
    private lateinit var tts: TtsManager
    private lateinit var locationEngine: LocationEngine

    private val parser = CommandParser()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var listening = false
    private var processing = false
    private var stealth = false

    override fun onCreate() {
        super.onCreate()
        val app = application as VoiceAssistantApp
        store = app.apiKeyStore
        router = ProviderRouter(store)
        tts = TtsManager(this)
        executor = ActionExecutor(this, tts)
        locationEngine = LocationEngine(this)

        executor.onToggleStealth = { enabled -> stealth = enabled; tts.privateMode = enabled }
        locationEngine.onGuidance = { guidance ->
            scope.launch {
                showSubtleBadge(if (stealth) "•••" else guidance.take(60))
                tts.speak(guidance, stealth = stealth)
            }
        }
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (!Settings.canDrawOverlays(this)) {
            openOverlayPermissionSettings()
            stopSelf()
            return START_NOT_STICKY
        }
        setupFloating3D()
        MyraVoiceEngine.enableWakeWord(this, store.speechLocale) { cmd ->
            if (cmd.isBlank()) {
                tts.speak("Haan bolo", stealth = stealth)
                startOneShotListening()
            } else {
                handleUtterance(cmd)
            }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(VoiceAssistantApp.CHANNEL_OVERLAY) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        VoiceAssistantApp.CHANNEL_OVERLAY,
                        "Myra Floating 3D Assistant",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    private fun startForegroundCompat() {
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, VoiceAssistantApp.CHANNEL_OVERLAY)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Myra 3D Assistant")
            .setContentText("Say 'Myra' or tap 3D model")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun openOverlayPermissionSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloating3D() {
        if (container != null) return
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val widthPx = dp(230)
        val heightPx = dp(330)

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx + dp(24),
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
            x = dp(8)
            y = dp(230)
        }

        val root = FrameLayout(this)
        val gl = MyraGLView(this).apply {
            setVisualState(false, false, false)
            onResumeView()
        }
        root.addView(gl, FrameLayout.LayoutParams(widthPx, heightPx))

        val badge = TextView(this).apply {
            text = "Myra"
            textSize = 11f
            setTextColor(0xFFE0F2FE.toInt())
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
        }
        root.addView(
            badge,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(24),
                Gravity.BOTTOM
            )
        )

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 14 || abs(dy) > 14) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try { windowManager?.updateViewLayout(root, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleListening()
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(root, params)
            container = root
            glView = gl
            statusBadge = badge
        } catch (e: Exception) {
            Toast.makeText(this, "3D Overlay fail: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            stopSelf()
        }
    }

    private fun updateVisual(l: Boolean, p: Boolean) {
        glView?.setVisualState(l, p, false)
        statusBadge?.text = if (stealth) "•••" else when {
            l -> "Listening..."
            p -> "Thinking..."
            else -> "Myra"
        }
    }

    private fun showSubtleBadge(text: String) {
        if (stealth) {
            statusBadge?.text = "•••"
        } else {
            statusBadge?.text = text
            scope.launch {
                kotlinx.coroutines.delay(4500)
                if (!listening && !processing) statusBadge?.text = "Myra"
            }
        }
    }

    private fun toggleListening() {
        if (processing) return
        if (listening) {
            listening = false
            updateVisual(false, false)
            MyraVoiceEngine.stopCommandListeningAndResumeWake(400L)
            return
        }
        startOneShotListening()
    }

    private fun startOneShotListening() {
        if (processing) return
        listening = true
        updateVisual(true, false)
        MyraVoiceEngine.listenForCommand(
            context = this,
            locale = store.speechLocale,
            onPartial = {},
            onResult = { text ->
                listening = false
                updateVisual(false, true)
                handleUtterance(text)
            },
            onError = { err ->
                listening = false
                updateVisual(false, false)
                if (!stealth) Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
                MyraVoiceEngine.stopCommandListeningAndResumeWake(600L)
            }
        )
    }

    private fun handleUtterance(text: String) {
        processing = true
        updateVisual(false, true)
        val clean = text.trim()
        if (clean.isEmpty()) {
            processing = false
            updateVisual(false, false)
            MyraVoiceEngine.stopCommandListeningAndResumeWake(500L)
            return
        }
        if (clean.lowercase().contains("kahan") &&
            (clean.lowercase().contains("hoon") || clean.lowercase().contains("pouncha") || clean.lowercase().contains("where am i"))
        ) {
            locationEngine.getWhereAmI { reply -> finishWithReply(reply) }
            return
        }
        val local = parser.parse(clean)
        if (local != null) {
            when (local) {
                Command.WhereAmI -> locationEngine.getWhereAmI { reply -> finishWithReply(reply) }
                is Command.Navigate -> locationEngine.startNavigation(local.destination) { reply -> finishWithReply(reply) }
                Command.StopNavigation -> {
                    locationEngine.stopNavigation()
                    finishWithReply("Navigation band kar di")
                }
                else -> finishWithReply(executor.execute(local))
            }
            return
        }
        if (!store.isProviderConfigured(store.selectedProvider)) {
            finishWithReply("API key set nahi hai. Settings mein key daalo.")
            return
        }
        scope.launch {
            val screenCtx = AccessibilityBridge.getScreenContext()
            val prompt = "User command: $clean\nCurrent screen: $screenCtx\nReply strictly in JSON."
            val result = router.complete(prompt)
            if (!result.success || result.text.isNullOrBlank()) {
                finishWithReply(result.error ?: "AI response nahi mila")
                return@launch
            }
            val parsed = parser.parseLlmJsonOrText(result.text)
            finishWithReply(if (parsed != null) executor.execute(parsed) else result.text)
        }
    }

    private fun finishWithReply(reply: String) {
        processing = false
        listening = false
        updateVisual(false, false)
        showSubtleBadge(reply)
        if (store.autoSpeak) tts.speak(reply, stealth = stealth)
        scope.launch {
            kotlinx.coroutines.delay(900)
            MyraVoiceEngine.stopCommandListeningAndResumeWake(500L)
        }
    }

    override fun onDestroy() {
        MyraVoiceEngine.disableWakeWord()
        locationEngine.stopNavigation()
        glView?.onPauseView()
        container?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        container = null
        glView = null
        tts.shutdown()
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val NOTIF_ID = 1001
    }
}
