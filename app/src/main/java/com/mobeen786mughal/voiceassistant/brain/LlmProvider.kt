package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore

data class LlmResult(
    val success: Boolean,
    val text: String? = null,
    val error: String? = null
)

interface LlmProvider {
    val providerId: String
    val model: String

    suspend fun complete(systemPrompt: String, userPrompt: String): LlmResult
    suspend fun testConnection(): LlmResult
}

object ProviderCatalog {
    val modelsByProvider: Map<String, List<String>> = mapOf(
        ApiKeyStore.PROVIDER_GEMINI to listOf(
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.0-flash",
            "gemini-2.0-flash-lite"
        ),
        ApiKeyStore.PROVIDER_GROQ to listOf(
            "llama-3.3-70b-versatile",
            "llama-3.1-8b-instant",
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "qwen/qwen3-32b"
        ),
        ApiKeyStore.PROVIDER_OPENAI to listOf(
            "gpt-4o-mini",
            "gpt-4o",
            "gpt-4.1-mini",
            "gpt-4.1"
        ),
        ApiKeyStore.PROVIDER_CLAUDE to listOf(
            "claude-sonnet-4-20250514",
            "claude-opus-4-20250514",
            "claude-3-5-haiku-20241022",
            "claude-3-7-sonnet-20250219"
        )
    )

    fun displayName(provider: String): String = when (provider) {
        ApiKeyStore.PROVIDER_GEMINI -> "Google Gemini"
        ApiKeyStore.PROVIDER_GROQ -> "Groq"
        ApiKeyStore.PROVIDER_OPENAI -> "OpenAI"
        ApiKeyStore.PROVIDER_CLAUDE -> "Anthropic Claude"
        else -> provider
    }
}
