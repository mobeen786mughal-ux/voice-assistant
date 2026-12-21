package com.mobeen786mughal.voiceassistant.ui

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mobeen786mughal.voiceassistant.VoiceAssistantApp
import com.mobeen786mughal.voiceassistant.actions.ActionExecutor
import com.mobeen786mughal.voiceassistant.brain.Command
import com.mobeen786mughal.voiceassistant.brain.CommandParser
import com.mobeen786mughal.voiceassistant.brain.LlmResult
import com.mobeen786mughal.voiceassistant.brain.ProviderRouter
import com.mobeen786mughal.voiceassistant.location.LocationEngine
import com.mobeen786mughal.voiceassistant.service.AccessibilityBridge
import com.mobeen786mughal.voiceassistant.service.OverlayService
import com.mobeen786mughal.voiceassistant.speech.SpeechRecognizerManager
import com.mobeen786mughal.voiceassistant.speech.WakeWordManager
import com.mobeen786mughal.voiceassistant.tts.TtsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatEntry(
    val id: Long = System.currentTimeMillis(),
    val fromUser: Boolean,
    val text: String
)

data class AssistantUiState(
    val isListening: Boolean = false,
    val isProcessing: Boolean = false,
    val isSpeaking: Boolean = false,
    val wakeWordActive: Boolean = false,
    val stealthMode: Boolean = false,
    val statusText: String = "Bolo 'Myra' ya tap 3D model",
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
    private val tts = TtsManager(application)
    private val executor = ActionExecutor(application, tts)
    private val locationEngine = LocationEngine(application)
    private var speechManager: SpeechRecognizerManager? = null
    private var wakeManager: WakeWordManager? = null

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            selectedProvider = store.selectedProvider,
            providerConfigured = store.isProviderConfigured(store.selectedProvider)
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    init {
        refreshEnvironmentStatus()
        locationEngine.onGuidance = { guidance ->
            viewModelScope.launch(Dispatchers.Main) {
                addHistory(false, guidance)
                _uiState.update { it.copy(isSpeaking = true, statusText = guidance) }
                tts.speak(guidance, stealth = _uiState.value.stealthMode)
                delay(1500)
                _uiState.update { it.copy(isSpeaking = false) }
            }
        }
        executor.onToggleStealth = { enabled ->
            tts.privateMode = enabled
            _uiState.update { it.copy(stealthMode = enabled) }
        }
    }

    fun refreshEnvironmentStatus() {
        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                selectedProvider = store.selectedProvider,
                providerConfigured = store.isProviderConfigured(store.selectedProvider),
                overlayEnabled = Settings.canDrawOverlays(ctx),
                accessibilityEnabled = AccessibilityBridge.isServiceEnabled(ctx)
            )
        }
    }

    fun toggleWakeWord() {
        val active = !_uiState.value.wakeWordActive
        _uiState.update { it.copy(wakeWordActive = active) }
        if (active) {
            wakeManager?.stop()
            wakeManager = WakeWordManager(
                context = getApplication(),
                localeTag = store.speechLocale,
                onWakeWord = { cmd ->
                    if (cmd.isBlank()) {
                        _uiState.update { it.copy(statusText = "Haan bolo...") }
                        tts.speak("Haan bolo", stealth = _uiState.value.stealthMode)
                        startListening()
                    } else {
                        handleUserUtterance(cmd)
                    }
                }
            )
            wakeManager?.start()
        } else {
            wakeManager?.stop()
            wakeManager = null
        }
    }

    fun startListening() {
        if (_uiState.value.isListening || _uiState.value.isProcessing) return
        wakeManager?.pause()
        speechManager?.destroy()
        speechManager = SpeechRecognizerManager(
            context = getApplication(),
            localeTag = store.speechLocale,
            onPartial = { p -> _uiState.update { it.copy(partialText = p) } },
            onResult = { text ->
                _uiState.update { it.copy(isListening = false, partialText = "") }
                handleUserUtterance(text)
            },
            onError = { err ->
                _uiState.update { it.copy(isListening = false, isProcessing = false, statusText = err) }
                wakeManager?.resume()
            }
        )
        _uiState.update { it.copy(isListening = true, statusText = "Listening...", errorMessage = null) }
        speechManager?.startListening()
    }

    fun stopListening() {
        speechManager?.stopListening()
        _uiState.update { it.copy(isListening = false, statusText = "Stopped") }
        wakeManager?.resume()
    }

    fun handleUserUtterance(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        addHistory(true, clean)
        _uiState.update { it.copy(isProcessing = true, statusText = "Myra thinking...", errorMessage = null) }

        viewModelScope.launch {
            try {
                // Location specific handling
                if (clean.lowercase().contains("kahan") && (clean.lowercase().contains("hoon") || clean.lowercase().contains("pouncha") || clean.lowercase().contains("where am i"))) {
                    locationEngine.getWhereAmI { reply ->
                        finishWithReply(reply)
                    }
                    return@launch
                }

                val local = parser.parse(clean)
                if (local != null) {
                    when (local) {
                        Command.WhereAmI -> {
                            locationEngine.getWhereAmI { reply -> finishWithReply(reply) }
                            return@launch
                        }
                        is Command.Navigate -> {
                            locationEngine.startNavigation(local.destination) { reply ->
                                finishWithReply(reply)
                            }
                            return@launch
                        }
                        Command.StopNavigation -> {
                            locationEngine.stopNavigation()
                            finishWithReply("Navigation band kar di")
                            return@launch
                        }
                        else -> {
                            val reply = withContext(Dispatchers.IO) { executor.execute(local) }
                            finishWithReply(reply)
                            return@launch
                        }
                    }
                }

                // AI Brain with screen + location context
                if (!store.isProviderConfigured(store.selectedProvider)) {
                    finishWithReply("API key set nahi hai. Settings mein key daalo.")
                    return@launch
                }

                var finalReply = ""
                var step = 0
                val maxSteps = 5
                var currentPrompt = clean

                while (step < maxSteps) {
                    step++
                    val screenCtx = withContext(Dispatchers.IO) { AccessibilityBridge.getScreenContext() }
                    val agentPrompt = buildString {
                        appendLine("User command: $currentPrompt")
                        appendLine("Step: $step / $maxSteps")
                        appendLine("Current screen nodes: $screenCtx")
                        appendLine("Use screen text exactly for CLICK_TEXT/TAP_TEXT. For location use WHERE_AM_I or NAVIGATE. Reply strictly in JSON.")
                    }

                    val result: LlmResult = router.complete(agentPrompt)
                    if (!result.success || result.text.isNullOrBlank()) {
                        finalReply = result.error ?: "AI response nahi mila"
                        break
                    }

                    val parsed = parser.parseLlmJsonOrText(result.text)
                    if (parsed == null) {
                        finalReply = result.text
                        break
                    }

                    if (parsed is Command.Chat) {
                        finalReply = parsed.reply
                        break
                    }

                    val reply = withContext(Dispatchers.IO) { executor.execute(parsed) }
                    finalReply = reply

                    if (parsed is Command.Stop) break
                    if (reply.startsWith("Tap kiya") || reply.startsWith("Type kar") ||
                        reply.startsWith("Scroll") || reply.startsWith("Swipe") || reply.startsWith("Action:")
                    ) {
                        delay(650)
                        continue
                    }
                    break
                }

                finishWithReply(finalReply)
            } catch (e: Exception) {
                finishWithReply("Error: ${e.localizedMessage ?: "Unknown"}")
            }
        }
    }

    private fun finishWithReply(reply: String) {
        addHistory(false, reply)
        _uiState.update { it.copy(isProcessing = false, isSpeaking = true, statusText = reply) }
        if (store.autoSpeak) {
            tts.speak(reply, stealth = _uiState.value.stealthMode)
        }
        viewModelScope.launch {
            delay(1300)
            _uiState.update { it.copy(isSpeaking = false) }
            wakeManager?.resume()
        }
    }

    private fun addHistory(fromUser: Boolean, text: String) {
        _uiState.update { state ->
            state.copy(history = (state.history + ChatEntry(fromUser = fromUser, text = text)).takeLast(60))
        }
    }

    fun saveProviderSettings(provider: String, apiKey: String, model: String, makeActive: Boolean) {
        store.setApiKey(provider, apiKey)
        store.setModel(provider, model)
        if (makeActive) store.selectedProvider = provider
        refreshEnvironmentStatus()
    }

    fun updateSpeechLocale(locale: String) { store.speechLocale = locale }
    fun updateSystemPrompt(prompt: String) { store.systemPrompt = prompt }
    fun toggleStealth() {
        val newVal = !_uiState.value.stealthMode
        executor.stealthMode = newVal
        tts.privateMode = newVal
        _uiState.update { it.copy(stealthMode = newVal) }
        tts.speak(if (newVal) "Private stealth mode on" else "Stealth mode off", stealth = newVal)
    }

    suspend fun testProvider(provider: String, apiKey: String, model: String): LlmResult =
        router.testConnection(provider, apiKey, model)

    fun launchOverlayService() {
        val ctx = getApplication<Application>()
        ctx.startForegroundService(Intent(ctx, OverlayService::class.java))
        refreshEnvironmentStatus()
    }

    fun stopOverlayService() {
        val ctx = getApplication<Application>()
        ctx.stopService(Intent(ctx, OverlayService::class.java))
        refreshEnvironmentStatus()
    }

    override fun onCleared() {
        super.onCleared()
        wakeManager?.stop()
        speechManager?.destroy()
        tts.shutdown()
        locationEngine.stopNavigation()
    }
}
