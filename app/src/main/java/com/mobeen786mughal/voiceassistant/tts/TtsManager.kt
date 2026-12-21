package com.mobeen786mughal.voiceassistant.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsManager(context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                try {
                    tts?.language = Locale.getDefault()
                } catch (_: Exception) {
                }

                pendingText?.let { text ->
                    pendingText = null
                    speak(text)
                }
            }
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        mainHandler.post {
            if (!ready) {
                pendingText = clean
                return@post
            }
            tts?.speak(
                clean,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "va_${System.currentTimeMillis()}"
            )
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
