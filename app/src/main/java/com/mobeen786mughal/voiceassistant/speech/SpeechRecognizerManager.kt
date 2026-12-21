package com.mobeen786mughal.voiceassistant.speech

import android.content.Context

class SpeechRecognizerManager(
    private val context: Context,
    private val localeTag: String = "en-IN",
    private val onPartial: (String) -> Unit = {},
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    fun startListening() {
        MyraVoiceEngine.listenForCommand(context, localeTag, onPartial, onResult, onError)
    }
    fun stopListening() {
        MyraVoiceEngine.stopCommandListeningAndResumeWake(400L)
    }
    fun destroy() {}
}
