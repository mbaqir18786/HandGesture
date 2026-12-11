# Touchless – Technical Architecture & Source Code Analysis

> **Scope Note:** This document is strictly derived from inspecting the Android application source code inside `android_app/` (`package com.touchless.voice`, `compileSdk = 35`, `targetSdk = 35`, `minSdk = 24`, `versionName = 1.0.13`, `versionCode = 13`). No claims are extrapolated beyond verified source files.

---

## 1. Overall Android Application Architecture

Touchless is built as an **Android foreground-service-driven voice assistant** integrated with Android's **`SpeechRecognizer` API**, **`AccessibilityService`** (`ScreenInteractionService`), **System Alert Window (`TYPE_APPLICATION_OVERLAY`)** floating overlays, and **Android system `Intent` / `AudioManager` / `CameraManager` / `ContactsContract` APIs**.

At runtime, user speech is captured locally through the device microphone via Android's Speech Recognition subsystem, normalized, matched in-memory by `FastCommandRouter`, and dispatched either through direct Android Intents/Hardware Managers or via Accessibility gesture/UI node actions—without requiring an external cloud reasoning roundtrip in the active voice pipeline (`ConversationalAgentService.processUserInput`).

---

## 2. Core Kotlin Components and Responsibilities

| Package / Class | File Path | Verified Responsibility |
| :--- | :--- | :--- |
| `MyApplication` | `MyApplication.kt` | Application subclass (`onCreate`). Calls `FastCommandRouter.preloadApps(this)` and `FastCommandRouter.preloadContacts(this)` to cache launchable apps and phone contacts in memory. Registers `IntentRegistry` intents (`DialIntent`, `ViewUrlIntent`, `ShareTextIntent`, `EmailComposeIntent`). |
| `MainActivity` | `MainActivity.kt` | Primary entry launcher Activity (`MAIN` / `LAUNCHER`). Manages onboarding gate, permission launcher initialization (`PermissionManager.requestPhoneAndContactsIfNeeded()`), default assistant role picker (`RoleManager.ROLE_ASSISTANT`), UI state via `PandaStateManager`, and starts/resets `ConversationalAgentService`. |
| `AssistEntryActivity` | `AssistEntryActivity.kt` | Headless Activity handling `android.intent.action.ASSIST`. Launches `ConversationalAgentService` (or broadcasts `ACTION_SHOW_OVERLAY` if already running) and calls `finish()`. |
| `ConversationalAgentService` | `ConversationalAgentService.kt` | Foreground service (`foregroundServiceType="microphone"`, `START_NOT_STICKY`). Orchestrates voice listening turns, handles partial & final STT callbacks, invokes `FastCommandRouter.tryExecute()`, hides blocking input overlays during external app interaction, manages timeout retries (`consecutiveTimeouts < 3`), parks to `FloatingPandaButtonService` after extended silence, and performs complete teardown via `forceFullStop()` and `onTaskRemoved()`. |
| `FastCommandRouter` | `utilities/FastCommandRouter.kt` | Singleton on-device command matcher and dispatcher. Normalizes transcripts (`normalize()`), checks partial completion (`isInstantPartialCommand()`), caches launchable apps (`installedAppCache`, `launchIntentCache`) and phone contacts (`contactsCache`), resolves active context (`resolveActiveContextPackage()`), and dispatches actions across apps, browser, YouTube, Slides/PowerPoint, Accessibility, media, volume, calls, and flashlight. |
| `ScreenInteractionService` | `ScreenInteractionService.kt` | Subclass of `android.accessibilityservice.AccessibilityService`. Exposes singleton `instance` for reading active windows (`rootInActiveWindow`, `windows`), determining foreground package (`getForegroundAppPackageName()`), dispatching gestures (`clickOnPoint`, `swipe`, `longClickOnPoint`, `fastScrollDown`, `fastScrollUp`, `fastSwipeNext`, `fastSwipePrev`), global actions (`Home`, `Back`, `Recents`, `Notifications`, `QuickSettings`, `TakeScreenshot`), text/ordinal node clicking (`clickByText`, `clickOrdinalItem`), `inAppSearchViaUi`, `presentSlideshow`, and focused text entry (`typeTextInFocusedField`). |
| `FloatingPandaButtonService` | `services/FloatingPandaButtonService.kt` | Foreground service (`foregroundServiceType="specialUse"`, `START_NOT_STICKY`) drawing a draggable `"Hey TL"` `Button` overlay (`TYPE_APPLICATION_OVERLAY`). Single-tap launches `ConversationalAgentService` with `ACTION_TRIGGER_LISTEN` and stops itself; dragging repositions `(x, y)` via `WindowManager.updateViewLayout()`. |
| `STTManager` | `utilities/STTManager.kt` | Wraps Android `android.speech.SpeechRecognizer`. Serializes start/stop operations onto `mainHandler`, uses a `listenGeneration` counter to discard stale callbacks, inserts a `120ms` unbind gap before recreating the recognizer, recovers partial text on timeout/no-match, and enforces a `2.5s` ready watchdog + `10s` session watchdog. |
| `SpeechCoordinator` | `utilities/SpeechCoordinator.kt` | Singleton coordinator synchronizing `TTSManager` and `STTManager` under a Kotlin `Mutex` (`speechMutex`) with bounded `4500ms` TTS timeouts (`withTimeoutOrNull`) so TTS never deadlocks STT. |
| `STTVisualizer` & `AudioWaveView` | `utilities/STTVisualizer.kt`, `AudioWaveView.kt` | Displays a non-touchable bottom audio-wave overlay during active `STTManager` sessions and feeds RMS dB values (`onRmsChanged`). |
| `VisualFeedbackManager` | `utilities/VisualFeedbackManager.kt` | Manages overlay views (`speakingOverlay`, `smallDeltaGlowView`, `transcriptionView`, `inputBoxView`, `thinkingIndicatorView`) in `WindowManager` and listens to `PandaStateManager`. |
| `PandaStateManager` & `PandaState` | `utilities/PandaStateManager.kt`, `utilities/PandaState.kt` | Observable state tracker with five enum states: `IDLE`, `LISTENING`, `PROCESSING`, `SPEAKING`, `ERROR`. |
| `PermissionManager` & `ServicePermissionManager` | `utilities/PermissionManager.kt`, `utilities/ServicePermissionManager.kt` | Checks and requests `RECORD_AUDIO`, `POST_NOTIFICATIONS` (API 33+), `READ_CONTACTS`, `CALL_PHONE`, `SYSTEM_ALERT_WINDOW`, and Accessibility enablement (`Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`). |

> **Unclear / Dormant Modules Identified in Codebase:** The repository still contains inherited or dormant modules from earlier development stages—such as `v2/AgentService.kt` (multi-step vision/XML planning loop), `api/GeminiApi.kt`, `utilities/GeminiModelResolver.kt`, `agents/ClarificationAgent.kt`, `services/EnhancedWakeWordService.kt` / `PorcupineWakeWordDetector.kt` (requiring Porcupine access keys), and `FirebaseGuard.kt` (null-safe wrapper when `google-services.json` is absent). In the current active voice loop (`ConversationalAgentService.processUserInput`), cloud `GeminiApi` reasoning calls are bypassed and replaced by offline fallback feedback (`"Didn't understand that. Try again."`). Similarly, `OnboardingPermissionsActivity`, `PermissionsActivity`, `SettingsActivity`, `TriggersActivity`, `ChatActivity`, `MemoriesActivity`, `MomentsActivity`, `PandaWidgetProvider`, and `BootReceiver` remain in the codebase as supporting activities/receivers, though core voice commands run through `ConversationalAgentService` -> `FastCommandRouter`.

---

## 3. Speech Recognition & Command Processing Pipeline

1. **Audio Capture (`STTManager`):**
   - Requests `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` (`LANGUAGE_MODEL_FREE_FORM`, `EXTRA_PARTIAL_RESULTS = true`, `EXTRA_MAX_RESULTS = 1`, silence length hints `1400ms` / `1200ms`).
   - Delivers incremental text to `onPartialResult` and final recognition results to `onResult`.
   - If `ERROR_NO_MATCH` or `ERROR_SPEECH_TIMEOUT` occurs *after* partial speech was already heard (`lastPartialText`), `STTManager` recovers `lastPartialText` and invokes `onResult` instead of discarding it.
2. **Command Normalization & Instant Partial Execution (`FastCommandRouter`):**
   - `normalize(raw)` lowercases input, preserves internal domain dots (e.g., `github.com`), strips wake words (`hey`/`ok`/`okay` + `touchless`/`tl`/`assistant`/`google`/`siri`), strips polite prefixes/suffixes (`can you`, `please`, `now`, `quickly`), and normalizes common STT misrecognitions (`you too` -> `youtube`, `whats app` -> `whatsapp`, `prev pg` -> `prev page`, `next stage`/`next speech` -> `next page`, `dot com` -> `.com`, etc.).
   - On `onPartialResult`, `tryFastExecute(partialText, fromPartial = true)` checks `isInstantPartialCommand()` against an explicit `INSTANT_EXACT_COMMANDS` set or unambiguously complete app launches (with a `1200ms` partial debounce window via `lastFastActionTime`).
   - On `onResult`, `processUserInput()` runs `tryFastExecute(userInput, fromPartial = false)`.
3. **Context-Aware Routing:**
   - Queries `resolveActiveContextPackage(a11y, myPkg)` using `ScreenInteractionService.instance?.getForegroundAppPackageName()`, falling back to `recentAppPackage` if launched within the last `15,000ms` (bridging app launch transitions).
   - Routes `"search <query>"` to YouTube (`https://www.youtube.com/results?search_query=...` with package `com.google.android.youtube`), Google/Chrome (`https://www.google.com/search?q=...`), or in-app `inAppSearchViaUi(query)` fallback.
4. **Unsupported-Command & Silence Behavior:**
   - Unrecognized speech outputs `"Didn't understand that. Try again."` via `speakAndThenListen()` and resumes listening locally.
   - Silence timeouts retry up to 3 windows (`consecutiveTimeouts < 3`) and then invoke `parkToFloatingButton()`, which starts `FloatingPandaButtonService` (when overlay permission is granted) and stops `ConversationalAgentService`.

---

## 4. Accessibility Service Implementation Details

Configured via `res/xml/accessibility_service_config.xml`:
- **Event types:** `typeWindowStateChanged | typeViewClicked | typeViewFocused`
- **Flags:** `flagDefault | flagIncludeNotImportantViews | flagReportViewIds | flagRetrieveInteractiveWindows`
- **Capabilities:** `canRetrieveWindowContent="true"`, `canPerformGestures="true"`, `canTakeScreenshot="true"`

Key implemented mechanisms inside `ScreenInteractionService.kt`:
- **Gesture Injection:** `dispatchGesture` with `GestureDescription.StrokeDescription` for taps (`10ms`), long press (`2000ms`), vertical scroll (`fastScrollDown` / `fastScrollUp`, `180ms`), and horizontal slide swipes (`fastSwipeNext` / `fastSwipePrev`, `220ms` across `0.84w ↔ 0.16w`).
- **Multi-Window Node Matching (`clickByText`):** Collects `rootInActiveWindow` plus all `windows` roots; executes Pass 1 (exact match on `text` or `contentDescription`) followed by Pass 2 (substring match), then performs `ACTION_CLICK` on the clickable ancestor or taps screen bounds center.
- **Ordinal Item Selection (`clickOrdinalItem`):** Collects visible clickable non-`EditText` nodes within content viewport bounds (`13–16%` to `90%` screen height), filters top navigation tabs/chips (`all`, `images`, `videos`, `shorts`, `subscriptions`, etc.), sorts top-to-bottom/left-to-right, deduplicates overlapping/nested nodes within vertical proximity bands, and clicks item `ordinal - 1` (or `last` for `-1`).
- **Two-Stage Slideshow Start (`presentSlideshow`):** Clicks `"present"` / `"start slideshow"` / `"slideshow"` and schedules delayed follow-up checks (`260ms`, `580ms`, `950ms`, `1400ms`) across windows to automatically click `"present on this device"`, `"on this device"`, `"from current slide"`, or `"from beginning"`.

---

## 5. Android Permissions & System-Level Integrations

Declared in `AndroidManifest.xml`:
- **Audio & Assistant:** `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `android.intent.action.ASSIST` (`AssistEntryActivity`), `RoleManager.ROLE_ASSISTANT` (`RoleRequestActivity`).
- **Overlay & Notifications:** `SYSTEM_ALERT_WINDOW`, `POST_NOTIFICATIONS`.
- **Device & Telephony:** `READ_CONTACTS`, `CALL_PHONE`, `QUERY_ALL_PACKAGES`, `INTERNET`, `ACCESS_NETWORK_STATE`, `CameraManager` (`setTorchMode`), `AudioManager` (`adjustStreamVolume`, `dispatchMediaKeyEvent`).
- **Receivers / Background Declarations:** `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`, `BIND_NOTIFICATION_LISTENER_SERVICE` (`PandaNotificationListenerService` — inherited trigger infrastructure).

---

## 6. External Application Interaction Mechanisms

Touchless interacts with external Android apps (e.g., YouTube, Chrome, Google App, Google Slides, Microsoft PowerPoint, Phone Dialer) strictly through standard Android OS boundaries:
1. **Explicit Package / URI Intents:** `PackageManager.getLaunchIntentForPackage`, `ACTION_VIEW` for YouTube search URIs (`setPackage("com.google.android.youtube")`) and web search/website URLs, `INTENT_ACTION_STILL_IMAGE_CAMERA`, `Settings.ACTION_SETTINGS`, `ACTION_CALL` / `ACTION_DIAL`.
2. **Android MediaSession Dispatch:** `AudioManager.dispatchMediaKeyEvent` (`KEYCODE_MEDIA_PAUSE`, `KEYCODE_MEDIA_PLAY`, `KEYCODE_MEDIA_PLAY_PAUSE`, `KEYCODE_MEDIA_NEXT`, `KEYCODE_MEDIA_PREVIOUS`).
3. **Accessibility UI Hierarchy & Gesture Dispatch:** Reading visible window trees and injecting click/swipe/text actions inside third-party apps without root privileges or modifying target applications.

---

## 7. Items Requiring Physical Device Confirmation

- Actual real-world command recognition latency under varying microphone hardware and network STT vs. offline Android STT engines.
- Exact UI node hierarchy compatibility across specific device OEM skins (e.g., Samsung One UI, Xiaomi HyperOS/MIUI, Pixel Android) and app versions of YouTube, Chrome, Google Slides, and Microsoft PowerPoint.
- OEM battery-optimization / background-restriction effects on `SpeechRecognizer` binding from foreground services.
