package com.mobeen786mughal.voiceassistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class ApiKeyStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                appContext,
                "secure_voice_assistant_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Rare fallback agar device ke keystore mein masla ho
            appContext.getSharedPreferences("fallback_voice_assistant_prefs", Context.MODE_PRIVATE)
        }
    }

    var selectedProvider: String
        get() = prefs.getString(KEY_SELECTED_PROVIDER, PROVIDER_GEMINI) ?: PROVIDER_GEMINI
        set(value) = prefs.edit().putString(KEY_SELECTED_PROVIDER, value).apply()

    var speechLocale: String
        get() = prefs.getString(KEY_SPEECH_LOCALE, "en-IN") ?: "en-IN"
        set(value) = prefs.edit().putString(KEY_SPEECH_LOCALE, value).apply()

    var autoSpeak: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SPEAK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SPEAK, value).apply()

    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value).apply()

    fun getApiKey(provider: String): String =
        prefs.getString("key_$provider", "") ?: ""

    fun setApiKey(provider: String, key: String) {
        prefs.edit().putString("key_$provider", key.trim()).apply()
    }

    fun getModel(provider: String): String {
        val saved = prefs.getString("model_$provider", null)
        if (!saved.isNullOrBlank()) return saved
        return defaultModelFor(provider)
    }

    fun setModel(provider: String, model: String) {
        prefs.edit().putString("model_$provider", model.trim()).apply()
    }

    fun isProviderConfigured(provider: String): Boolean =
        getApiKey(provider).isNotBlank() && getModel(provider).isNotBlank()

    fun defaultModelFor(provider: String): String = when (provider) {
        PROVIDER_GEMINI -> "gemini-2.5-flash"
        PROVIDER_GROQ -> "llama-3.3-70b-versatile"
        PROVIDER_OPENAI -> "gpt-4o-mini"
        PROVIDER_CLAUDE -> "claude-sonnet-4-20250514"
        else -> "gemini-2.5-flash"
    }

    companion object {
        const val PROVIDER_GEMINI = "gemini"
        const val PROVIDER_GROQ = "groq"
        const val PROVIDER_OPENAI = "openai"
        const val PROVIDER_CLAUDE = "claude"

        val PROVIDER_LIST = listOf(
            PROVIDER_GEMINI,
            PROVIDER_GROQ,
            PROVIDER_OPENAI,
            PROVIDER_CLAUDE
        )

        const val DEFAULT_SYSTEM_PROMPT =
            "You are an Android voice assistant. Reply briefly in the user's language (Roman Urdu/English). " +
            "When an action is needed, output strict JSON: " +
            "{\"action\":\"OPEN_APP|CALL|SMS|ALARM|WIFI|BLUETOOTH|FLASHLIGHT|TAP_TEXT|BACK|HOME|RECENTS|STOP|CHAT\",\"args\":{...},\"reply\":\"short spoken reply\"}. " +
            "For normal talk use action CHAT."

        private const val KEY_SELECTED_PROVIDER = "selected_provider"
        private const val KEY_SPEECH_LOCALE = "speech_locale"
        private const val KEY_AUTO_SPEAK = "auto_speak"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
    }
}
