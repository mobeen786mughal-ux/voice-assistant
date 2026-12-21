package com.mobeen786mughal.voiceassistant.brain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

open class OpenAiCompatibleProvider(
    private val apiKey: String,
    override val model: String,
    override val providerId: String,
    private val baseUrl: String
) : LlmProvider {

    override suspend fun complete(systemPrompt: String, userPrompt: String): LlmResult =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject().apply {
                    put("model", model)
                    put("temperature", 0.4)
                    put("max_tokens", 512)
                    put(
                        "messages",
                        JSONArray().apply {
                            put(JSONObject().put("role", "system").put("content", systemPrompt))
                            put(JSONObject().put("role", "user").put("content", userPrompt))
                        }
                    )
                }

                val request = Request.Builder()
                    .url("$baseUrl/chat/completions")
                    .addHeader("Authorization", "Bearer $apiKey")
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
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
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
