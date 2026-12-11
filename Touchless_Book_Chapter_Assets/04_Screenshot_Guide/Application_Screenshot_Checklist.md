# Touchless – Application Screenshot Capture Checklist

> **Guidance:** Capture real screenshots directly from a running Android device (smartphone or Android-based smart classroom display) running the installed Touchless APK (`com.touchless.voice`). Do **not** alter or crop away status bars/controls needed to verify real operation unless anonymizing private contacts or phone numbers before publication.

---

## Screenshot 1: Main Touchless Application Dashboard
- **File Suggestion:** `Screenshot_01_Main_Dashboard.png`
- **What Should Be Visible:**
  - The Touchless (`TL`) home screen (`MainActivity` / `activity_main_content.xml`).
  - The center activation delta symbol (`deltaSymbol`) / Start trigger, app status text (`"Ready"` / `"Idle"`), permissions status tag, and `"Set as Default Assistant"` button (if visible).
- **Feature Demonstrated:** Entry point and manual voice-assistant activation UI, plus onboarding/permission readiness status.
- **Suggested Figure Caption:** *Main dashboard interface of the Touchless Android application showing assistant readiness state and primary activation control.*
- **Where in Chapter:** Section **3.1 Application Interface & User Entry Points** (or **Implementation Overview**).

---

## Screenshot 2: Voice Assistant Active Listening State
- **File Suggestion:** `Screenshot_02_Active_Listening.png`
- **What Should Be Visible:**
  - Active visual listening feedback while speaking a command: the bottom audio waveform overlay (`STTVisualizer` / `AudioWaveView`), status glow (`smallDeltaGlowView`), and live transcription banner (`transcriptionView`) displaying recognized words or action confirmation.
  - Persistent foreground notification (`Touchless (TL) — Listening for your commands...`) if the notification shade is shown separately or top notification icon.
- **Feature Demonstrated:** Real-time speech capture (`STTManager`) with simultaneous waveform and transcription feedback.
- **Suggested Figure Caption:** *Touchless active listening overlay displaying real-time audio waveform visualization and speech-to-text transcription feedback.*
- **Where in Chapter:** Section **3.3 Speech Recognition Pipeline** / **System Workflow**.

---

## Screenshot 3: Floating "Hey TL" Assistant Button
- **File Suggestion:** `Screenshot_03_Floating_Hey_TL_Button.png`
- **What Should Be Visible:**
  - The compact floating pill button labeled **`"Hey TL"`** (`FloatingPandaButtonService`) rendered above the Android home screen or system UI via `TYPE_APPLICATION_OVERLAY`.
  - Optionally show it repositioned cleanly along the bottom-right or side edge (demonstrating drag support).
- **Feature Demonstrated:** Persistent, unobtrusive screen overlay trigger (`SYSTEM_ALERT_WINDOW`) that stays accessible without keeping the full Touchless window open.
- **Suggested Figure Caption:** *Floating "Hey TL" quick-activation overlay rendered over the Android screen via the system alert window permission.*
- **Where in Chapter:** Section **3.5 Floating Assistant Workflow**.

---

## Screenshot 4: Floating Assistant Active Over Another Application
- **File Suggestion:** `Screenshot_04_Floating_Over_External_App.png`
- **What Should Be Visible:**
  - An external Android application open in the foreground (such as Chrome, Google Slides, or YouTube) with the `"Hey TL"` floating button (or active Touchless listening badge/transcription toast) visible cleanly in the corner without obstructing app controls.
- **Feature Demonstrated:** Cross-application availability and continuous non-blocking operation over third-party apps.
- **Suggested Figure Caption:** *Floating "Hey TL" assistant remaining accessible over a third-party foreground application for hands-free follow-up commands.*
- **Where in Chapter:** Section **3.5 Cross-Application Continuity** / **Smart Classroom Demonstration**.

---

## Screenshot 5: Voice-Controlled YouTube Search & Playback Selection
- **File Suggestion:** `Screenshot_05_YouTube_Voice_Control.png`
- **What Should Be Visible:**
  - YouTube app showing search results triggered by `"search <educational topic>"` while YouTube was active, or a selected video opened via `"open second video"` / paused via `"pause"`.
  - Optional: brief Touchless confirmation banner (`Youtube: <query>` or `Opened #2 video`) if captured right after execution.
- **Feature Demonstrated:** Context-aware intent routing inside YouTube (`resolveActiveContextPackage`) and ordinal video node selection (`clickOrdinalItem`) + media key dispatch.
- **Suggested Figure Caption:** *Voice-driven educational video search and ordinal item selection executed inside the YouTube Android application.*
- **Where in Chapter:** Section **4.2 Multimedia & Classroom Video Control Use Case**.

---

## Screenshot 6: Voice-Controlled Presentation Navigation & Auto-Present
- **File Suggestion:** `Screenshot_06_Presentation_Slides_Control.png`
- **What Should Be Visible:**
  - Google Slides or Microsoft PowerPoint displaying a classroom slide deck in fullscreen presentation mode (triggered after `"open google slides"` / `"open this slide file"` / `"present"`, where `"Present on this device"` was automatically selected).
  - Ideally capture either the file list screen before opening OR the fullscreen slide view right after `"next page"` / `"prev pg"` advance.
- **Feature Demonstrated:** Hands-free presentation workflow (`presentSlideshow()`, `fastSwipeNext()`, `fastSwipePrev()`).
- **Suggested Figure Caption:** *Classroom slide presentation controlled hands-free on an Android display using "present", "next page", and "prev pg" voice commands.*
- **Where in Chapter:** Section **4.1 Classroom Presentation Use Case**.

---

## Screenshot 7: Android System Navigation / Web Search Results
- **File Suggestion:** `Screenshot_07_Browser_Web_Navigation.png` *(or `Screenshot_07_Android_Navigation.png`)*
- **What Should Be Visible:**
  - Either Google/Chrome search results page after `"search <query>"` (before/after `"open second website"`), OR Android Recents / Notifications / Screenshot triggered via voice (`"recent apps"`, `"notifications"`, `"scroll down"`).
- **Feature Demonstrated:** Global Accessibility actions (`GLOBAL_ACTION_*`), viewport scrolling (`fastScrollDown`), and ordinal web-link selection (`clickOrdinalItem(..., preferWebLinks = true)`).
- **Suggested Figure Caption:** *Voice-triggered web search and Accessibility-based screen interaction within Chrome on Android.*
- **Where in Chapter:** Section **3.4 Accessibility Service Integration**.

---

## Screenshot 8: Permissions & Accessibility Configuration Screens
- **File Suggestion:** `Screenshot_08_Permissions_Accessibility_Settings.png`
- **What Should Be Visible:**
  - Touchless `PermissionsActivity` / `OnboardingPermissionsActivity` status screen AND/OR the Android System **Accessibility Settings** toggle showing **Touchless** enabled, alongside runtime grant prompts (Microphone, Contacts, Call Phone, Display over other apps).
- **Feature Demonstrated:** System-level permission model (`PermissionManager`, `ServicePermissionManager`) required for secure voice capture, overlay rendering, contact dialing, and Accessibility control.
- **Suggested Figure Caption:** *Android Accessibility Service activation and runtime permission status required for Touchless voice and screen-control capabilities.*
- **Where in Chapter:** Section **3.6 Permissions, Privacy, and System Security**.

---

## Practical Tips Before Capturing Screenshots
- Close any unrelated personal notifications and blur/mask personal contact names or phone numbers if demonstrating dynamic `"call <name>"`.
- Use **landscape orientation** for Screenshot 6 if capturing a smart classroom display presenting Google Slides/PowerPoint.
- Keep system clock, Wi-Fi/battery indicators tidy, and note the Android OS version + device model used alongside each capture for accurate chapter metadata.
