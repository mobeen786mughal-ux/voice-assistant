package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore

class GroqProvider(
    apiKey: String,
    model: String
) : OpenAiCompatibleProvider(
    apiKey = apiKey,
    model = model,
    providerId = ApiKeyStore.PROVIDER_GROQ,
    baseUrl = "https://api.groq.com/openai/v1"
)
