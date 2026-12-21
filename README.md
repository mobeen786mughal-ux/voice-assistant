# 🎙️ Voice Assistant (Android)

An open-source, voice-controlled Android assistant with a **pluggable AI brain**.
Bring your own API key — pick **Gemini**, **Groq**, **OpenAI**, or **Claude** — and control your phone with natural language.

## ✨ Features

- 🎤 Voice input via Android SpeechRecognizer
- 🧠 Multi-provider AI brain (Gemini / Groq / OpenAI / Claude)
- 🔐 API keys stored securely (EncryptedSharedPreferences)
- ⚡ Action executor: open apps, calls, SMS, alarms, settings
- 🔊 TTS feedback
- 📱 Kotlin + Jetpack Compose, min SDK 26

## 🚀 Supported AI Providers

| Provider | Latest Models | Get API Key |
|---|---|---|
| **Gemini** | `gemini-4-argon`, `gemini-3.8-flash` | [AI Studio](https://aistudio.google.com/apikey) |
| **Groq** | `openai/gpt-oss-120b`, `llama-3.3-70b-versatile` | [Groq Console](https://console.groq.com/keys) |
| **OpenAI** | `gpt-6.3-astra`, `gpt-6.2-sol` | [OpenAI Platform](https://platform.openai.com/api-keys) |
| **Claude** | `claude-opus-5-5`, `claude-sonnet-5-5` | [Anthropic Console](https://console.anthropic.com/settings/keys) |

## 🛠️ Setup

1. Clone the repo:
   ```bash
   git clone https://github.com/mobeen786mughal-ux/voice-assistant.git
