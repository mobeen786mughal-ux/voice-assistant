package com.mobeen786mughal.voiceassistant.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null

    @Volatile
    var privateMode: Boolean = false

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                try { tts?.language = Locale.getDefault() } catch (_: Exception) {}
                pendingText?.let {
                    pendingText = null
                    speak(it, privateMode)
                }
            }
        }
    }

    fun speak(text: String, stealth: Boolean = privateMode) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        mainHandler.post {
            if (!ready) {
                pendingText = clean
                return@post
            }

            val engine = tts ?: return@post
            if (stealth) {
                try {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    engine.setAudioAttributes(attrs)
                } catch (_: Exception) {}
            } else {
                try {
                    audioManager.mode = AudioManager.MODE_NORMAL
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    engine.setAudioAttributes(attrs)
                } catch (_: Exception) {}
            }

            engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "myra_${System.currentTimeMillis()}")
        }
    }

    fun shutdown() {
        mainHandler.post {
            tts?.stop()
            tts?.shutdown()
            tts = null
            ready = false
        }
    }
}
