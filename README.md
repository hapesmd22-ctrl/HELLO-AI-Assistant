# Hello — Native Android Voice AI

**Founder, creator and owner:** নাঈম ভাই  
**Origin:** Patharghata, Barguna, Bangladesh  
**Primary language:** বাংলা  
**Platform:** Native Android (Kotlin)

## Current MVP
- Dark Hello voice-assistant interface
- Bengali speech recognition through Android's speech service
- Bengali text-to-speech where the device supports it
- Microphone permission handling
- Basic voice commands for opening Android Settings and Wi-Fi Settings, telling the time, and identifying Hello

## Build an APK
A GitHub Actions workflow builds a debug APK on every push to the main branch and can also be started manually.

1. Open the repository's Actions tab.
2. Select Hello Android APK.
3. Open a successful workflow run.
4. Download the Hello-Android-debug-APK artifact.
5. Extract the ZIP to get app-debug.apk.

## Important limitations
This is an initial MVP, not the completed all-agent phone controller. Speech recognition and Bengali TTS depend on Android services and installed language support. The first version listens after the user taps the microphone; always-on wake-word listening, multi-agent orchestration, broad app control, and background execution are not implemented yet.

The app does not silently record audio. Microphone access is requested at runtime.


## Gemini and Groq provider connections
- Add Gemini and Groq API keys from **AI Provider Settings** inside the app.
- Choose either provider as the default.
- Voice commands can switch the active provider: say "Gemini ব্যবহার করো" or "Groq ব্যবহার করো".
- Keys are encrypted at rest with AES-GCM using a non-exportable Android Keystore key. Keys are not committed to this repository.
- Provider requests are sent directly from the device to the selected provider over HTTPS. Device encryption protects stored keys but cannot make a client-side API key impossible to extract from a compromised/rooted device. For a public production release, use a trusted backend proxy and per-user authentication/rate limits.

Current model defaults:
- Gemini: `gemini-3.8-flash`
- Groq: `openai/gpt-oss-120b`

The provider models/endpoints can change; verify availability against the official provider documentation before release.
