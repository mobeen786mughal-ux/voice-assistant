package com.mobeen786mughal.voiceassistant.ui

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mobeen786mughal.voiceassistant.VoiceAssistantApp
import com.mobeen786mughal.voiceassistant.actions.ActionExecutor
import com.mobeen786mughal.voiceassistant.brain.CommandParser
import com.mobeen786mughal.voiceassistant.brain.LlmResult
import com.mobeen786mughal.voiceassistant.brain.ProviderRouter
import com.mobeen786mughal.voiceassistant.service.AccessibilityBridge
import com.mobeen786mughal.voiceassistant.speech.SpeechRecognizerManager
import com.mobeen786mughal.voiceassistant.tts.TtsManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatEntry(
    val id: Long = System.currentTimeMillis(),
    val fromUser: Boolean,
    val text: String
)

data class AssistantUiState(
    val isListening: Boolean = false,
    val isProcessing: Boolean = false,
    val statusText: String = "Tap mic and speak",
    val partialText: String = "",
    val history: List<ChatEntry> = emptyList(),
    val selectedProvider: String = "gemini",
    val providerConfigured: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val errorMessage: String? = null
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VoiceAssistantApp
    val store = app.apiKeyStore

    private val router = ProviderRouter(store)
    private val parser = CommandParser()
    private val executor = ActionExecutor(application)
    private val tts = TtsManager(application)

    private var speechManager: SpeechRecognizerManager? = null

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            selectedProvider = store.selectedProvider,
            providerConfigured = store.isProviderConfigured(store.selectedProvider)
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    init {
        refreshEnvironmentStatus()
    }

    fun refreshEnvironmentStatus() {
        val ctx = getApplication<Application>()
        val overlay = Settings.canDrawOverlays(ctx)
        val accessibility = AccessibilityBridge.isServiceEnabled(ctx)
        _uiState.update {
            it.copy(
                selectedProvider = store.selectedProvider,
                providerConfigured = store.isProviderConfigured(store.selectedProvider),
                overlayEnabled = overlay,
                accessibilityEnabled = accessibility
            )
        }
    }

    fun startListening() {
        if (_uiState.value.isListening || _uiState.value.isProcessing) return

        speechManager?.destroy()
        speechManager = SpeechRecognizerManager(
            context = getApplication(),
            localeTag = store.speechLocale,
            onPartial = { partial ->
                _uiState.update { it.copy(partialText = partial) }
            },
            onResult = { text ->
                _uiState.update { it.copy(isListening = false, partialText = "") }
                handleUserUtterance(text)
            },
            onError = { err ->
                _uiState.update {
                    it.copy(isListening = false, isProcessing = false, statusText = err)
                }
            }
        )

        _uiState.update {
            it.copy(isListening = true, statusText = "Listening...", errorMessage = null)
        }
        speechManager?.startListening()
    }

    fun stopListening() {
        speechManager?.stopListening()
        _uiState.update { it.copy(isListening = false, statusText = "Stopped") }
    }

    fun handleUserUtterance(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        addHistory(true, clean)
        _uiState.update {
            it.copy(isProcessing = true, statusText = "Thinking...", errorMessage = null)
        }

        viewModelScope.launch {
            try {
                // 1) Fast local command parser (offline/instant)
                val localCommand = parser.parse(clean)
                if (localCommand != null) {
                    val reply = executor.execute(localCommand)
                    finishWithReply(clean, reply, speakIt = true)
                    return@launch
                }

                // 2) Cloud LLM brain
                if (!store.isProviderConfigured(store.selectedProvider)) {
                    finishWithReply(
                        clean,
                        "API key set nahi hai. Settings mein provider key daalo.",
                        speakIt = true,
                        isError = true
                    )
                    return@launch
                }

                val result = router.complete(clean)
                handleLlmResult(result)
            } catch (e: Exception) {
                finishWithReply(
                    clean,
                    "Error: ${e.localizedMessage ?: "Unknown error"}",
                    speakIt = true,
                    isError = true
                )
            }
        }
    }

    private suspend fun handleLlmResult(result: LlmResult) {
        if (!result.success || result.text.isNullOrBlank()) {
            finishWithReply(
                "",
                result.error ?: "AI se jawab nahi mila",
                speakIt = true,
                isError = true
            )
            return
        }

        val parsed = parser.parseLlmJsonOrText(result.text)
        val reply = if (parsed != null) {
            executor.execute(parsed)
        } else {
            result.text
        }
        finishWithReply("", reply, speakIt = true)
    }

    private fun finishWithReply(
        userText: String,
        reply: String,
        speakIt: Boolean,
        isError: Boolean = false
    ) {
        addHistory(false, reply)
        _uiState.update {
            it.copy(
                isProcessing = false,
                statusText = reply,
                errorMessage = if (isError) reply else null
            )
        }
        if (speakIt && store.autoSpeak) {
            tts.speak(reply)
        }
    }

    private fun addHistory(fromUser: Boolean, text: String) {
        _uiState.update { state ->
            state.copy(history = (state.history + ChatEntry(fromUser = fromUser, text = text)).takeLast(50))
        }
    }

    fun saveProviderSettings(provider: String, apiKey: String, model: String, makeActive: Boolean) {
        store.setApiKey(provider, apiKey)
        store.setModel(provider, model)
        if (makeActive) {
            store.selectedProvider = provider
        }
        refreshEnvironmentStatus()
    }

    fun updateSpeechLocale(locale: String) {
        store.speechLocale = locale
    }

    fun updateSystemPrompt(prompt: String) {
        store.systemPrompt = prompt
    }

    suspend fun testProvider(provider: String, apiKey: String, model: String): LlmResult {
        return router.testConnection(provider, apiKey, model)
    }

    fun speakTest(text: String) {
        tts.speak(text)
    }

    fun launchOverlayService() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, com.mobeen786mughal.voiceassistant.service.OverlayService::class.java)
        ctx.startForegroundService(intent)
        refreshEnvironmentStatus()
    }

    fun stopOverlayService() {
        val ctx = getApplication<Application>()
        ctx.stopService(Intent(ctx, com.mobeen786mughal.voiceassistant.service.OverlayService::class.java))
        refreshEnvironmentStatus()
    }

    override fun onCleared() {
        super.onCleared()
        speechManager?.destroy()
        tts.shutdown()
    }
}
