# Touchless (TL) — Android Voice Agent

**Touchless (TL)** is a standalone Android AI voice assistant and device-automation operator powered by Google Gemini and Android Accessibility Services.

## Features
- **Hands-Free Voice Control:** Speak natural commands to navigate, open apps, search, message, and automate multi-step tasks.
- **On-Screen Vision & Accessibility:** Understands the active screen and performs taps, scrolling, and typing directly via `ScreenInteractionService`.
- **In-App Configuration:** Paste your Google AI Studio Gemini API key directly in **Settings → Gemini AI Key** (or configure `GEMINI_API_KEYS` in `local.properties`).
- **Triggers & Shortcuts:** Time-based, notification-based, home widget, and floating **Hey TL** quick-trigger support.

## Building from Source
1. Ensure Android SDK (API 35) and JDK are configured (`local.properties` sets `sdk.dir`).
2. Run:
   ```powershell
   .\gradlew.bat assembleDebug
   ```
3. Install the generated `Touchless.apk`.
