package com.mobeen786mughal.voiceassistant.speech

import android.content.Context

class WakeWordManager(
    private val context: Context,
    private val localeTag: String = "en-IN",
    private val onWakeWord: (String) -> Unit
) {
    fun start() = MyraVoiceEngine.enableWakeWord(context, localeTag, onWakeWord)
    fun stop() = MyraVoiceEngine.disableWakeWord()
    fun pause() = MyraVoiceEngine.pauseWakeOnly()
    fun resume() = MyraVoiceEngine.stopCommandListeningAndResumeWake(400L)
}
