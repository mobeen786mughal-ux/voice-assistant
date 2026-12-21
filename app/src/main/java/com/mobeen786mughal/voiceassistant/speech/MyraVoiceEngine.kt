package com.mobeen786mughal.voiceassistant.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

object MyraVoiceEngine {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var appContext: Context? = null
    private var localeTag: String = "en-IN"

    @Volatile private var mode: String = "IDLE"
    @Volatile private var wakeEnabled: Boolean = false
    @Volatile private var retryCount: Int = 0

    private var onWakeCallback: ((String) -> Unit)? = null
    private var onPartialCallback: ((String) -> Unit)? = null
    private var onCommandCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var pendingRestart: Runnable? = null

    private val wakeRegex = Regex("""\b(myra|maira|meera|myraa|mira)\b""", RegexOption.IGNORE_CASE)

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    retryCount = 0
                    scheduleRestart(300L)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    retryCount++
                    if (retryCount <= 2) {
                        scheduleRestart(900L)
                    } else {
                        retryCount = 0
                        mainHandler.post { onErrorCallback?.invoke("Suno... phir se bolo") }
                        stopAndResumeWake(1000L)
                    }
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    mainHandler.post { onErrorCallback?.invoke("Mic permission chahiye") }
                }
                else -> scheduleRestart(600L)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            if (text.isBlank()) { scheduleRestart(300L); return }

            if (mode == "WAKE") {
                val match = wakeRegex.find(text)
                if (match != null) {
                    val trailing = text.substring(match.range.last + 1).trim().trimStart(',', '.', ' ', ':', '-')
                    mode = "PROCESSING"
                    if (trailing.length >= 2) mainHandler.post { onWakeCallback?.invoke(trailing) }
                    else mainHandler.post { onWakeCallback?.invoke("") }
                } else scheduleRestart(250L)
            } else if (mode == "COMMAND") {
                mode = "PROCESSING"
                retryCount = 0
                mainHandler.post { onCommandCallback?.invoke(text) }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (mode == "COMMAND") {
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (p.isNotBlank()) mainHandler.post { onPartialCallback?.invoke(p) }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun ensureRecognizer(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (recognizer == null) {
            try {
                recognizer = SpeechRecognizer.createSpeechRecognizer(ctx).also {
                    it.setRecognitionListener(listener)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun cancelPending() {
        pendingRestart?.let { mainHandler.removeCallbacks(it) }
        pendingRestart = null
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelPending()
        val ctx = appContext ?: return
        val targetMode = mode
        if (targetMode != "WAKE" && targetMode != "COMMAND") return
        val r = Runnable {
            if (mode == targetMode) startListeningInternal(ctx, targetMode)
        }
        pendingRestart = r
        mainHandler.postDelayed(r, delayMs)
    }

    fun enableWakeWord(context: Context, locale: String = "en-IN", onWake: (String) -> Unit) {
        mainHandler.post {
            wakeEnabled = true
            localeTag = locale
            onWakeCallback = onWake
            ensureRecognizer(context)
            if (mode != "COMMAND" && mode != "PROCESSING") {
                mode = "WAKE"
                retryCount = 0
                cancelPending()
                recognizer?.cancel()
                scheduleRestart(250L)
            }
        }
    }

    fun disableWakeWord() {
        mainHandler.post {
            wakeEnabled = false
            if (mode == "WAKE") {
                mode = "IDLE"
                cancelPending()
                recognizer?.cancel()
            }
        }
    }

    fun pauseWakeOnly() {
        mainHandler.post {
            if (mode == "WAKE") {
                mode = "PROCESSING"
                cancelPending()
                recognizer?.cancel()
            }
        }
    }

    fun listenForCommand(context: Context, locale: String = "en-IN", onPartial: (String) -> Unit, onResult: (String) -> Unit, onError: (String) -> Unit) {
        mainHandler.post {
            localeTag = locale
            onPartialCallback = onPartial
            onCommandCallback = onResult
            onErrorCallback = onError
            ensureRecognizer(context)
            mode = "COMMAND"
            retryCount = 0
            cancelPending()
            recognizer?.cancel()
            scheduleRestart(220L)
        }
    }

    fun stopCommandListeningAndResumeWake(delayMs: Long = 500L) {
        mainHandler.post {
            cancelPending()
            recognizer?.cancel()
            if (wakeEnabled) {
                mode = "WAKE"
                retryCount = 0
                scheduleRestart(delayMs)
            } else mode = "IDLE"
        }
    }

    private fun stopAndResumeWake(delayMs: Long) {
        mainHandler.post {
            cancelPending()
            recognizer?.cancel()
            if (wakeEnabled) {
                mode = "WAKE"
                retryCount = 0
                scheduleRestart(delayMs)
            } else mode = "IDLE"
        }
    }

    private fun startListeningInternal(ctx: Context, targetMode: String) {
        val sr = recognizer ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, targetMode == "COMMAND")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try { sr.startListening(intent) } catch (_: Throwable) { scheduleRestart(800L) }
    }
}
