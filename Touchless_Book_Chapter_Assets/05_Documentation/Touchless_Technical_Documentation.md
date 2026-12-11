# Touchless – Voice-Controlled Smart Classroom Assistant: Technical Documentation

> **Document Purpose:** Formal technical reference prepared from source-code inspection of `android_app/` (`com.touchless.voice`) to support drafting an academic book chapter. All descriptions reflect verified codebase behavior; items needing empirical testing are marked explicitly.

---

## 1. Project Overview

**Touchless (`TL`)** is an Android voice-controlled assistant application (`com.touchless.voice`, `minSdk = 24`, `targetSdk = 35`) designed to enable hands-free operation of Android-powered smart classroom displays and personal mobile devices. Instead of relying on remote cloud-reasoning roundtrips for routine device control, Touchless combines Android's native speech recognition (`SpeechRecognizer`), an in-memory local command router (`FastCommandRouter`), a persistent foreground overlay trigger (`FloatingPandaButtonService`), and an Android `AccessibilityService` (`ScreenInteractionService`) to launch applications, search multimedia or web content, control presentations, navigate system screens, and interact with third-party applications.

---

## 2. Problem Addressed

In smart classrooms equipped with Android-based interactive flat panels or connected mobile/tablet screens, instructors frequently move away from the display podium while lecturing. Physical touch interaction requires walking back to the board to switch slides, open reference materials, pause educational videos, or search web resources. Conversely, handheld clicker remotes provide only limited button mappings (next/previous) and cannot launch applications, dictate text, or select items inside browsers or video apps. Conventional cloud-dependent voice assistants often introduce network dependency, external API configuration errors, interruption of continuous command flows after opening a target app, and lack targeted automation for classroom presentation dialogs (such as selecting *"Present on this device"*).

---

## 3. Objectives

1. **Hands-Free Classroom & Mobile Control:** Allow teachers and mobile users to open applications, navigate slides, search content, and operate system controls entirely via spoken natural-language commands.
2. **Local Deterministic Routing:** Resolve supported commands locally in memory via rule-based normalization and Intent/Accessibility dispatch without blocking on external cloud LLM requests.
3. **Continuous Cross-Application Workflow:** Preserve listening readiness after launching an application and provide a draggable floating `"Hey TL"` overlay trigger over third-party apps.
4. **System-Wide UI Automation Without Root:** Use official Android `AccessibilityService` APIs to scroll viewports, tap items by text or ordinal position, inject text, and advance presentations across unmodified external applications.
5. **Lifecycle & Privacy Discipline:** Enforce explicit user-granted permissions (`RECORD_AUDIO`, `SYSTEM_ALERT_WINDOW`, `READ_CONTACTS`, `CALL_PHONE`, `AccessibilityService`) and cleanly terminate all listeners, overlays, and foreground notifications when instructed (`"stop listen"`) or cleared from recent apps.

---

## 4. System Architecture Explanation

Touchless adopts a **layered service-oriented Android architecture** anchored around foreground services and an active accessibility bridge:

1. **Application Initialization Layer (`MyApplication`):** Preloads installed launchable application packages/intents and authorized device phone contacts into concurrent in-memory collections upon process creation.
2. **Presentation & Entry Layer (`MainActivity`, `AssistEntryActivity`, `OnboardingPermissionsActivity`, `PermissionsActivity`):** Handles runtime permission verification, accessibility activation checks, default-assistant role setup (`ACTION_ASSIST` / `ROLE_ASSISTANT`), and manual voice-mode activation.
3. **Orchestration & Feedback Layer (`ConversationalAgentService`, `VisualFeedbackManager`, `PandaStateManager`, `FloatingPandaButtonService`):** Coordinates active listening sessions as a `microphone`-typed foreground service (`START_NOT_STICKY`), updates UI state (`IDLE`, `LISTENING`, `PROCESSING`, `SPEAKING`, `ERROR`), displays transcription/wave overlays, parks to a floating `"Hey TL"` quick-trigger overlay (`specialUse` foreground service) after extended silence, and tears down all services cleanly on exit.
4. **Speech Processing Layer (`SpeechCoordinator`, `STTManager`, `STTVisualizer`, `TTSManager`):** Serializes Android `SpeechRecognizer` and `TextToSpeech` operations using a coroutine `Mutex`, generation counters, unbind gaps, and stall watchdogs.
5. **Local Command Routing Layer (`FastCommandRouter`):** Normalizes raw transcripts, applies foreground application context resolution, matches exact or patterned commands, and dispatches execution to OS APIs or Accessibility actions.
6. **System Execution Layer (`ScreenInteractionService`, Android System Managers):** Translates selected commands into Android `Intent` launches, `AudioManager` media/volume calls, `CameraManager` torch toggles, `ContactsContract` queries, or `AccessibilityService` gestures and node clicks across target apps.

---

## 5. Component Descriptions

- **`FastCommandRouter`:** Singleton Kotlin `object` containing pre-mapped application shortcuts (`FAST_APPS`), domain shortcuts (`COMMON_WEBSITES`), dynamic app cache (`installedAppCache`, `launchIntentCache`), dynamic contact cache (`contactsCache`), recent foreground context tracking (`recentAppPackage` with `15,000ms` transition fallback window), text normalization, partial-command safety gating (`isInstantPartialCommand`), and main command matching (`tryExecute`).
- **`ScreenInteractionService`:** Subclass of `AccessibilityService` exposing an active singleton reference (`instance`). Queries `rootInActiveWindow` and `windows`, checks foreground package names, dispatches `GLOBAL_ACTION_*` system commands, executes coordinate gestures via `GestureDescription`, locates UI nodes across multiple windows (`clickByText`), selects content cards by ordinal rank (`clickOrdinalItem`), interacts with in-app search fields (`inAppSearchViaUi`), enters text into focused inputs (`typeTextInFocusedField`), and automates two-step presentation launch (`presentSlideshow`).
- **`ConversationalAgentService`:** Central runtime foreground service (`FOREGROUND_SERVICE_MICROPHONE`). Starts listening immediately on launch (`startImmediateListening`), checks fast-path matches on both partial (`onPartialResult`) and final (`onResult`) transcripts, hides obscuring overlays when external apps open, continues follow-up listening across up to three silence timeout windows (`consecutiveTimeouts < 3`), and stops all listeners/notifications cleanly via `forceFullStop()` and `onTaskRemoved()`.
- **`FloatingPandaButtonService`:** Foreground service (`FOREGROUND_SERVICE_SPECIAL_USE`) managing an always-on-top draggable pill button (`"Hey TL"`). Supports touch drag gestures to reposition over any third-party UI and single-tap activation to restart `ConversationalAgentService` with `ACTION_TRIGGER_LISTEN`.
- **`STTManager` & `SpeechCoordinator`:** `STTManager` enforces sequential `mainHandler` execution, a `listenGeneration` token to discard stale recognizer callbacks, a `120ms` destroy-to-recreate gap, partial speech recovery on timeout, a `2.5s` ready watchdog, and a `10s` active session watchdog. `SpeechCoordinator` protects `STTManager` and `TTSManager` transitions under `speechMutex` with a `4500ms` TTS wait bound.

---

## 6. Speech Recognition Workflow

1. `ConversationalAgentService` calls `SpeechCoordinator.startListening(...)`.
2. `STTManager` clears pending watchdogs, increments `listenGeneration`, and (if an earlier recognizer existed) destroys it and waits `120ms` before creating a fresh `SpeechRecognizer`.
3. `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` (`LANGUAGE_MODEL_FREE_FORM`, `EXTRA_PARTIAL_RESULTS = true`, `EXTRA_MAX_RESULTS = 1`, `1400ms` / `1200ms` silence parameters) starts audio capture alongside the `STTVisualizer` waveform overlay.
4. During capture, **Ready Watchdog (`2.5s`)** guards against silent binder hangs before `onReadyForSpeech`, and **Session Watchdog (`10s`)** recovers from frozen sessions.
5. `onPartialResults` feeds incremental hypotheses into `FastCommandRouter.isInstantPartialCommand()` for zero-wait execution of unambiguous exact commands or known app names.
6. `onResults` (or timeout recovery of `lastPartialText`) forwards finalized speech to `processUserInput()`, which checks `FastCommandRouter.tryExecute()`, executes `"stop"`/`"exit"`, or prompts `"Didn't understand that. Try again."` locally.

---

## 7. Command-Processing Methodology

`FastCommandRouter` applies a deterministic **normalize -> prioritize -> context-resolve -> dispatch** pipeline:

1. **Normalization (`normalize`):** Converts input to lowercase, strips trailing punctuation while preserving internal domain dots (e.g., `github.com`), removes optional wake/politeness wrappers (`hey TL`, `please`, `can you`), converts `" dot com"`/`" dot org"` phrases to dotted domains, and corrects common STT homophones (`"you too"` -> `"youtube"`, `"prev pg"` -> `"prev page"`, `"next stage"`/`"next speech"` -> `"next page"`).
2. **Priority Matching (`tryExecute`):**
   - Step 0: Greetings, date/time queries, and immediate assistant stop commands (`"stop listen"`, `"bye"`).
   - Step 1: Global Android system navigation (`"home"`, `"back"`, `"recent apps"`, `"notifications"`, `"quick settings"`, `"screenshot"`).
   - Step 2: Scrolling (`"scroll down"`, `"scroll up"`), presentation slide turns (`"next page"`, `"prev pg"`, context-aware `"next"`/`"prev"`), and two-step `"present"`.
   - Step 3–4: Hardware flashlight toggle, volume adjustment, and idempotent media transport keys (`KEYCODE_MEDIA_PAUSE` vs. `KEYCODE_MEDIA_PLAY`).
   - Step 5: Dynamic phone calling via in-memory `ContactsContract` lookup or numeric parsing.
   - Step 6: Ordinal screen selection (`"open second video"`, `"open second website"`, `"open this slide file"`).
   - Step 7: Explicit screen tap (`"click <text>"`) and text entry (`"type <text>"`).
   - Step 8: Context-aware search routing (`resolveActiveContextPackage` differentiates YouTube vs. Google/Chrome vs. other apps).
   - Step 9: Cascading `"open <target>"` resolution: (a) installed app launch -> (b) visible on-screen text/file/link click -> (c) website URL resolution.

---

## 8. Accessibility Service Explanation

`ScreenInteractionService` acts as Touchless's non-root interface to third-party Android UIs:
- **Multi-Window Inspection:** Reads `rootInActiveWindow` plus all interactive `windows` (`flagRetrieveInteractiveWindows`) so both base app layouts and overlay menus/dialogs (such as Google Slides' *"Present on this device"* prompt) remain discoverable.
- **Two-Pass Text Matching (`clickByText`):** Performs an exact-label pass before a substring pass across visible `text` and `contentDescription` properties, minimizing false hits on long titles or slide headers.
- **Viewport Content Filtering (`clickOrdinalItem`):** Filters clickable containers within vertical content boundaries (`13–16%` to `90%` screen height), excludes `EditText` boxes and common filter chips (`All`, `Images`, `Shorts`, etc.), sorts visually top-to-bottom, and deduplicates overlapping nested bounds before dispatching click #N.
- **Gesture Simulation:** Uses `dispatchGesture()` for clean `220ms` horizontal presentation swipes (`fastSwipeNext` / `fastSwipePrev`) and `180ms` vertical page scrolls (`fastScrollDown` / `fastScrollUp`).

---

## 9. Floating Assistant Explanation

Because classroom instructors frequently switch into Slides, PowerPoint, Chrome, or YouTube, keeping a full-screen voice UI visible would cover educational content, while closing the service entirely would force instructors back to the Touchless home screen. Touchless solves this with a dual-mode lifecycle:
1. After executing any non-exit command (`shouldCloseOverlay = false`), `ConversationalAgentService` immediately hides heavy input/speaking boxes (`hideInputBox()`, `hideSpeakingOverlay()`) and waits `320ms` (same-screen actions) or `550ms` (app launches) before listening for follow-up commands.
2. If the speaker pauses beyond three consecutive timeout windows (`consecutiveTimeouts >= 3`), `parkToFloatingButton()` starts `FloatingPandaButtonService` as a compliant `specialUse` foreground service (`TYPE_APPLICATION_OVERLAY`), placing a compact draggable **`"Hey TL"`** button over the active app and shutting down the microphone until tapped.
3. Explicitly speaking `"stop listen"` or swiping Touchless from Recent Apps removes both services immediately (`START_NOT_STICKY` + `onTaskRemoved`).

---

## 10. Supported Command Categories (Extracted Directly from `FastCommandRouter.kt`)

| Category | Verified Example Voice Commands | Expected Action | Android Component / Mechanism |
| :--- | :--- | :--- | :--- |
| **1. App Launching** | `"open youtube"`, `"open google"`, `"open google slides"`, `"open microsoft ppt"`, `"open chrome"`, `"open whatsapp"`, `"open camera"`, `"open settings"`, `"open <installed app>"` | Launches target app immediately from preloaded cache (`FAST_APPS` / `installedAppCache`) and keeps assistant active. | `PackageManager`, `Intent.ACTION_MAIN`, `MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA`, `Settings.ACTION_SETTINGS` |
| **2. YouTube Operations** | `"search <query>"` *(in YouTube)*, `"search <query> on youtube"`, `"play <song>"` *(in YouTube)*, `"open first/second/third video"`, `"open video 2"`, `"pause"`, `"pause video"`, `"play"`, `"resume"`, `"next song"`, `"previous song"` | Opens YouTube search results inside YouTube, clicks Nth visible video card, or sends idempotent pause/play/track keys. | `Intent.ACTION_VIEW` (`setPackage("com.google.android.youtube")`), `ScreenInteractionService.clickOrdinalItem`, `AudioManager.dispatchMediaKeyEvent` |
| **3. Web Search & Browser Navigation** | `"search <query>"` *(in Google/Chrome)*, `"search <query> on google"`, `"open second website"`, `"open first result"`, `"open wikipedia"`, `"open github.com"` | Opens Google search URI, taps Nth search result link, clicks visible matching link, or launches target website URL. | `Intent.ACTION_VIEW` (`https://...`), `ScreenInteractionService.clickOrdinalItem(..., preferWebLinks = true)`, `clickByText` |
| **4. Presentation Controls** | `"open google slides"`, `"open powerpoint"`, `"open this slide file"`, `"open <file name>"`, `"next page"`, `"next slide"`, `"prev pg"`, `"previous page"`, `"previous slide"`, `"present"`, `"start slideshow"` | Opens slide apps/files, swipes next/previous slides (`220ms`), or taps Present and auto-confirms `"Present on this device"` / `"From Beginning"`. | `ScreenInteractionService.fastSwipeNext`, `fastSwipePrev`, `clickByText`, `presentSlideshow` |
| **5. Android Navigation** | `"home"`, `"go home"`, `"back"`, `"go back"`, `"recent apps"`, `"notifications"`, `"quick settings"`, `"screenshot"`, `"scroll down"`, `"scroll up"` | Executes OS global actions or performs `180ms` vertical viewport swipe gestures. | `AccessibilityService.performGlobalAction` (`GLOBAL_ACTION_*`), `fastScrollDown`, `fastScrollUp` |
| **6. Device & Call Controls** | `"call <contact name>"`, `"dial <number>"`, `"flashlight on"`, `"flashlight off"`, `"volume up"`, `"volume down"`, `"mute"`, `"unmute"` | Matches device contacts dynamically (`ACTION_CALL` / `ACTION_DIAL`), toggles camera torch, or adjusts `STREAM_MUSIC` volume. | `ContactsContract.CommonDataKinds.Phone`, `Intent.ACTION_CALL` / `ACTION_DIAL`, `CameraManager.setTorchMode`, `AudioManager` |
| **7. Text Input & UI Interaction** | `"click <label>"`, `"tap <label>"`, `"press <label>"`, `"type <text>"`, `"write <text>"`, `"search <query>"` *(in non-browser apps)* | Clicks visible UI element matching label or writes text into focused editable Accessibility node (`ACTION_SET_TEXT`) + IME Enter (`performEnter`). | `ScreenInteractionService.clickByText`, `typeTextInFocusedField`, `inAppSearchViaUi` |
| **8. Assistant Controls** | `"hello"`, `"what time is it"`, `"what's the date"`, `"what can you do"`, `"stop listen"`, `"stop listening"`, `"stop"`, `"exit"`, `"bye"` | Speaks local greeting/date/time response and continues, or terminates overlays, STT/TTS, notification, and services cleanly. | `ConversationalAgentService`, `TTSManager`, `forceFullStop()`, `onTaskRemoved()` |

---

## 11. Android Permissions and Privacy Considerations

- **Permissions Required:** `RECORD_AUDIO`, `SYSTEM_ALERT_WINDOW`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `QUERY_ALL_PACKAGES`, `READ_CONTACTS`, `CALL_PHONE`, `INTERNET`, `ACCESS_NETWORK_STATE`, plus user-enabled **`AccessibilityService`** (`ScreenInteractionService`).
- **Privacy Design:**
  - Active command routing in `FastCommandRouter` executes locally on-device without transmitting screen trees or phone contacts to external cloud LLM APIs (`ConversationalAgentService.processUserInput` uses local fallback rather than Gemini calls).
  - Visual overlays indicate active mic capture (`AudioWaveView` and `"Touchless (TL) — Listening for your commands..."` ongoing notification).
  - No continuous silent mic capture runs when parked: `FloatingPandaButtonService` waits idle for an explicit tap, and `"stop listen"` or Recent Apps removal (`onTaskRemoved`) stops microphone capture immediately.
  - Note: Android's default `SpeechRecognizer` backend (typically Google Speech Services on standard Android devices) governs whether speech-to-text audio is processed on-device or via platform speech servers depending on installed offline language packs and OEM OS settings.

---

## 12. Limitations *(Based on Source Inspection)*

1. **Dependence on OS `SpeechRecognizer` Implementation:** Recognition accuracy, background noise resilience, offline availability, and system start/stop chime behavior depend on the device's system speech provider and installed offline voice models.
2. **Third-Party UI Accessibility Variance:** `clickByText`, `clickOrdinalItem`, `inAppSearchViaUi`, and `presentSlideshow` depend on target applications exposing semantic labels (`text`/`contentDescription`) and clickable bounds in Android's accessibility hierarchy; heavily customized WebViews, games, or non-standard UI toolkits may expose incomplete trees.
3. **Rule-Based Command Grammar:** While common homophones and natural synonyms are normalized, completely unmapped free-form reasoning queries trigger the offline `"Didn't understand that. Try again."` response (legacy `GeminiApi` and `AgentService` modules exist in source code but are bypassed in `ConversationalAgentService`).
4. **Heuristic Ordinal Filtering:** Screen item selection relies on viewport height ratios and deduplication bands rather than app-specific layout IDs, meaning unusual tablet/split-screen layouts require physical validation.
5. **Empirical Metrics Not Yet Measured:** Real-world recognition latency, command accuracy rate across noisy classrooms, battery impact, and cross-OEM device compatibility **require controlled physical device testing** and are intentionally not claimed here.

---

## 13. Future Scope

- Integrate a bundled offline neural speech-to-text and wake-word engine (e.g., Sherpa-ONNX / Whisper / Vosk) inside the APK for fully predictable offline recognition and hands-free `"Hey TL"` wake without relying on third-party STT chimes.
- Add optional on-device small language model routing (or an explicit user toggle for verified cloud reasoning) for complex multi-step workflows beyond fixed command patterns.
- Combine Accessibility node inspection with lightweight on-device OCR (`ML Kit` text recognition) when target applications render custom graphics without accessibility labels.
- Add formal empirical evaluation benchmarks across smartphones and Android smart classroom displays (latency breakdown, WER under classroom ambient noise, battery profiling).

---

## 14. Technical Terminology and Definitions

- **`AccessibilityService`:** Privileged Android framework service permitting authorized assistive apps to inspect active window node hierarchies, perform global navigation actions, and dispatch touch gestures (`GestureDescription`) across applications.
- **`FastCommandRouter`:** In-memory Kotlin command matching engine in Touchless that performs text normalization, context detection, and OS/Accessibility action dispatch locally.
- **Foreground Service (`microphone` / `specialUse`):** Android service category requiring an active user-visible notification (`startForeground`) to authorize microphone access or persistent system overlays while other applications occupy the screen.
- **`SYSTEM_ALERT_WINDOW` (`TYPE_APPLICATION_OVERLAY`):** Android windowing permission enabling views such as the `"Hey TL"` button and waveform visualization to render above other foreground applications.
- **`ContactsContract`:** Android content provider interface exposing user-authorized phone contact display names and numbers for dynamic call resolution.
- **Ordinal Node Selection (`clickOrdinalItem`):** Spatial heuristic filtering and sorting visible accessibility content cards top-to-bottom to tap an item by rank (`first`, `second`, `third`, `last`).
- **Context-Aware Intent Routing:** Resolving identical commands (such as `"search ..."`) to different targets based on the active foreground application package name.
