package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore

class ProviderRouter(
    private val store: ApiKeyStore
) {

    suspend fun complete(userPrompt: String): LlmResult {
        val provider = store.selectedProvider
        val key = store.getApiKey(provider).trim()
        val model = store.getModel(provider).trim()

        if (key.isBlank()) {
            return LlmResult(
                false,
                error = "API key missing for ${ProviderCatalog.displayName(provider)}"
            )
        }
        if (model.isBlank()) {
            return LlmResult(
                false,
                error = "Model missing for ${ProviderCatalog.displayName(provider)}"
            )
        }

        return try {
            create(provider, key, model).complete(store.systemPrompt, userPrompt)
        } catch (e: Exception) {
            LlmResult(false, error = e.localizedMessage ?: "Provider error")
        }
    }

    suspend fun testConnection(provider: String, apiKey: String, model: String): LlmResult {
        val key = apiKey.trim()
        val m = model.trim()

        if (key.isBlank()) return LlmResult(false, error = "API key empty")
        if (m.isBlank()) return LlmResult(false, error = "Model empty")

        return try {
            create(provider, key, m).testConnection()
        } catch (e: Exception) {
            LlmResult(false, error = e.localizedMessage ?: "Provider error")
        }
    }

    private fun create(provider: String, key: String, model: String): LlmProvider {
        return when (provider) {
            ApiKeyStore.PROVIDER_GEMINI -> GeminiProvider(key, model)
            ApiKeyStore.PROVIDER_GROQ -> GroqProvider(key, model)
            ApiKeyStore.PROVIDER_OPENAI -> OpenAiProvider(key, model)
            ApiKeyStore.PROVIDER_CLAUDE -> ClaudeProvider(key, model)
            else -> throw IllegalArgumentException("Unknown provider: $provider")
        }
    }
}
