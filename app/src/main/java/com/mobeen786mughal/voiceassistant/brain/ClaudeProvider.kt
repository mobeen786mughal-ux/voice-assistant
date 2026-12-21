package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class ClaudeProvider(
    private val apiKey: String,
    override val model: String
) : LlmProvider {

    override val providerId: String = ApiKeyStore.PROVIDER_CLAUDE

    override suspend fun complete(systemPrompt: String, userPrompt: String): LlmResult =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject().apply {
                    put("model", model)
                    put("max_tokens", 512)
                    put("system", systemPrompt)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", userPrompt)
                        )
                    )
                }

                val request = Request.Builder()
                    .url("https://api.anthropic.com/v1/messages")
                    .addHeader("x-api-key", apiKey)
                    .addHeader("anthropic-version", "2023-06-01")
                    .post(body.toString().toRequestBody(HttpClient.mediaTypeJson))
                    .build()

                HttpClient.client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext LlmResult(
                            success = false,
                            error = HttpClient.errorMessage(raw, response.code)
                        )
                    }

                    val text = JSONObject(raw)
                        .optJSONArray("content")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?.trim()

                    if (text.isNullOrBlank()) {
                        LlmResult(false, error = "Empty response")
                    } else {
                        LlmResult(true, text = text)
                    }
                }
            } catch (e: Exception) {
                LlmResult(false, error = e.localizedMessage ?: "Network error")
            }
        }

    override suspend fun testConnection(): LlmResult =
        complete("You are a connectivity test.", "Reply with OK only.")
}
