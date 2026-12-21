package com.mobeen786mughal.voiceassistant.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mobeen786mughal.voiceassistant.speech.SpeechRecognizerManager

class WakeWordManager(
    private val context: Context,
    private val localeTag: String = "en-IN",
    private val onWakeWord: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speech: SpeechRecognizerManager? = null
    private var enabled = false
    private var paused = false
    private var listening = false

    private val wakeRegex = Regex("""\b(myra|maira|meera|myraa)\b""", RegexOption.IGNORE_CASE)

    fun start() {
        enabled = true
        paused = false
        restartListening()
    }

    fun stop() {
        enabled = false
        listening = false
        speech?.destroy()
        speech = null
    }

    fun pause() {
        paused = true
        listening = false
        speech?.stopListening()
    }

    fun resume() {
        if (!enabled) return
        paused = false
        restartListening()
    }

    private fun restartListening() {
        if (!enabled || paused) return
        mainHandler.postDelayed({
            if (!enabled || paused) return@postDelayed
            speech?.destroy()
            speech = SpeechRecognizerManager(
                context = context,
                localeTag = localeTag,
                onPartial = { partial -> handleText(partial) },
                onResult = { text ->
                    listening = false
                    handleText(text)
                    if (enabled && !paused) restartListening()
                },
                onError = {
                    listening = false
                    if (enabled && !paused) restartListening()
                }
            )
            listening = true
            speech?.startListening()
        }, 250)
    }

    private fun handleText(text: String) {
        val match = wakeRegex.find(text) ?: return
        val raw = text.trim()
        val after = raw.substring(match.range.last + 1).trim().trimStart(',', '.', ' ', ':')
        if (after.length >= 2) {
            // Same utterance contains command: "Myra open youtube"
            paused = true
            listening = false
            speech?.stopListening()
            onWakeWord(after)
        } else if (raw.length <= 16) {
            // Only "Myra" said; wait for command
            onWakeWord("")
        }
    }
}
