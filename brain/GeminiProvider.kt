package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class GeminiProvider(
    private val apiKey: String,
    override val model: String
) : LlmProvider {

    override val providerId: String = ApiKeyStore.PROVIDER_GEMINI

    override suspend fun complete(systemPrompt: String, userPrompt: String): LlmResult =
        withContext(Dispatchers.IO) {
            try {
                val url =
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

                val body = JSONObject().apply {
                    put(
                        "system_instruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", systemPrompt))
                        )
                    )
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", userPrompt))
                                )
                            }
                        )
                    )
                    put(
                        "generationConfig",
                        JSONObject().apply {
                            put("temperature", 0.4)
                            put("maxOutputTokens", 512)
                        }
                    )
                }

                val request = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", apiKey)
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
                        .optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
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
