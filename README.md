# 🎙️ Voice Assistant (Android)

Open-source, voice-controlled Android assistant with a **pluggable AI brain**.
Bring your own API key — **Gemini**, **Groq**, **OpenAI**, or **Claude** — and control your phone with natural language.

## ✨ Features

- 🎤 Voice input via Android SpeechRecognizer
- 🧠 Multi-provider AI brain (Gemini / Groq / OpenAI / Claude)
- 🔐 API keys stored with Android Keystore (AES-256-GCM)
- ⚡ Real actions: open apps, calls, SMS, alarms, settings
- ♿ AccessibilityService for UI automation
- 🎈 Floating mic overlay
- 🔊 TTS feedback
- 📱 Kotlin + Jetpack Compose, min SDK 26

## 🚀 Supported Providers

| Provider | Models | Key |
|---|---|---|
| Gemini | `gemini-2.5-pro`, `gemini-2.5-flash` | [AI Studio](https://aistudio.google.com/apikey) |
| Groq | `llama-3.3-70b-versatile`, `llama-3.1-8b-instant` | [Groq Console](https://console.groq.com/keys) |
| OpenAI | `gpt-4o`, `gpt-4o-mini` | [Platform](https://platform.openai.com/api-keys) |
| Claude | `claude-sonnet-4-20250514`, `claude-3-5-haiku-20241022` | [Anthropic](https://console.anthropic.com/settings/keys) |

> Model IDs update hote rehte hain — Settings mein list editable hai, latest model ID manually daal sakte ho.

## 🛠️ Setup

```bash
git clone https://github.com/mobeen786mughal-ux/voice-assistant.git
