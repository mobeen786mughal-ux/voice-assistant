package com.mobeen786mughal.voiceassistant.brain

import com.mobeen786mughal.voiceassistant.data.ApiKeyStore

class OpenAiProvider(
    apiKey: String,
    model: String
) : OpenAiCompatibleProvider(
    apiKey = apiKey,
    model = model,
    providerId = ApiKeyStore.PROVIDER_OPENAI,
    baseUrl = "https://api.openai.com/v1"
)
