# Touchless – Book Chapter Figure Captions and Placement Descriptions

This guide provides publication-ready captions, concise analytical descriptions, and suggested chapter section placements for all diagrams and illustrations in `Touchless_Book_Chapter_Assets/`.

---

## 1. Technical Diagrams (`02_Technical_Diagrams/`)

### Figure 1: Overall System Architecture
- **Files:** `Figure_01_System_Architecture.png`, `Figure_01_System_Architecture.svg`
- **Caption:** **Figure 1.** Overall system architecture of the Touchless voice-controlled Android assistant illustrating end-to-end flow from teacher voice input through speech recognition, in-memory command routing, Accessibility/OS execution layers, target classroom applications, and the floating `"Hey TL"` overlay trigger.
- **Chapter Description Note:** Use this figure to introduce the complete architecture before detailing individual Android services. Emphasize that local command matching (`FastCommandRouter`) interfaces directly with Android system APIs and `ScreenInteractionService` (`AccessibilityService`) without requiring cloud inference.
- **Suggested Placement:** Section **3.1 Overall System Architecture**.

### Figure 2: Voice Command Processing Workflow
- **Files:** `Figure_02_Command_Workflow.png`, `Figure_02_Command_Workflow.svg`
- **Caption:** **Figure 2.** Voice command processing workflow from spoken input capture and `STTManager` recognition through text normalization, partial/final routing in `FastCommandRouter`, OS/Accessibility execution, unsupported-command fallback, and continuous follow-up listening loops.
- **Chapter Description Note:** Explain the dual entry (`onPartialResult` fast-path for safe exact commands vs. `onResult` final evaluation), timeout recovery of `lastPartialText`, bounded silence retries (`consecutiveTimeouts < 3`), and offline fallback (`"Didn't understand that. Try again."`).
- **Suggested Placement:** Section **3.2 Voice Recognition and Command Processing Pipeline**.

### Figure 3: Application Component Architecture
- **Files:** `Figure_03_Component_Architecture.png`, `Figure_03_Component_Architecture.svg`
- **Caption:** **Figure 3.** Software component architecture of Touchless (`com.touchless.voice`) mapping UI/entry activities, background foreground services (`ConversationalAgentService`, `FloatingPandaButtonService`), speech coordination (`SpeechCoordinator`, `STTManager`, `TTSManager`), command routing (`FastCommandRouter`), `ScreenInteractionService`, and Android OS interfaces.
- **Chapter Description Note:** Highlights exact Kotlin classes verified in source code and clarifies how foreground-service separation prevents blocking third-party app interaction while keeping `STTManager` and `ScreenInteractionService` synchronized.
- **Suggested Placement:** Section **3.3 Component Design and Android Service Integration**.

### Figure 4: UML Sequence Diagram
- **Files:** `Figure_04_Sequence_Diagram.png`, `Figure_04_Sequence_Diagram.svg`
- **Caption:** **Figure 4.** UML sequence diagram depicting runtime interactions across the User, Touchless application (`ConversationalAgentService`), Android Speech Recognition (`SpeechRecognizer`), `FastCommandRouter`, `ScreenInteractionService`, and target Android applications (e.g., YouTube or Google Slides).
- **Chapter Description Note:** Traces both an intent-based app/search command (launching or searching inside a target app) and an Accessibility-based follow-up operation (e.g., `"open second video"` or `"present"` auto-confirming `"Present on this device"`), ending with continuous follow-up re-listening.
- **Suggested Placement:** Section **3.4 Runtime Interaction Sequence**.

### Figure 5: Classroom Use-Case Diagram
- **Files:** `Figure_05_Use_Case_Diagram.png`, `Figure_05_Use_Case_Diagram.svg`
- **Caption:** **Figure 5.** UML use-case diagram illustrating voice-controlled interactions available to a teacher operating an Android-based classroom smart display (launching apps, searching YouTube/web, navigating presentations, controlling playback, system navigation, dynamic calling, device toggles, and assistant lifecycle control).
- **Chapter Description Note:** Demonstrates how a single voice interface spans multiple classroom applications on Android without requiring external remote hardware. Note that dynamic phone calling applies primarily when deployed on mobile/telephony-capable Android hardware.
- **Suggested Placement:** Section **2.3 Classroom and Mobile Use Cases** (or **Section 4 Case Scenarios**).

### Figure 6: Floating Assistant Workflow
- **Files:** `Figure_06_Floating_Assistant_Workflow.png`, `Figure_06_Floating_Assistant_Workflow.svg`
- **Caption:** **Figure 6.** Lifecycle and activation workflow of the draggable floating `"Hey TL"` assistant (`FloatingPandaButtonService`), demonstrating hands-free command execution, automatic overlay parking on silence (`SYSTEM_ALERT_WINDOW`), cross-application reactivation (`ACTION_TRIGGER_LISTEN`), and complete teardown via `"stop listen"` or Recent Apps removal.
- **Chapter Description Note:** Focus on why hiding heavy input overlays after app launches while retaining a `specialUse` foreground `"Hey TL"` overlay enables non-blocking classroom presentation control and explicit privacy teardown (`START_NOT_STICKY` + `onTaskRemoved`).
- **Suggested Placement:** Section **3.5 Persistent Floating Assistant Lifecycle**.

### Figure 7: Voice Command Classification Architecture *(Supporting Diagram for Part 3)*
- **Files:** `Figure_07_Command_Classification.png`, `Figure_07_Command_Classification.svg`
- **Caption:** **Figure 7.** Taxonomy of supported Touchless voice commands extracted from `FastCommandRouter`, organized across eight functional categories and their underlying Android execution mechanisms (Intent resolution, Accessibility nodes/gestures, MediaSession keys, and hardware/telephony APIs).
- **Chapter Description Note:** Pairs directly with the command classification table in `Touchless_Technical_Documentation.md` (Section 10).
- **Suggested Placement:** Section **3.6 Taxonomy of Supported Voice Commands**.

---

## 2. Conceptual Illustrations (`03_Conceptual_Illustrations/`)

### Conceptual Asset A: Classroom Usage Illustration
- **File:** `Classroom_Usage_Illustration.png`
- **Caption:** **Figure 8.** Conceptual illustration depicting an instructor standing at a distance from an Android-based interactive classroom display, navigating presentation slides hands-free via spoken Touchless commands. *(Conceptual diagram; not an empirical deployment photograph.)*
- **Suggested Placement:** Section **1.1 Introduction / Motivation** (or **Classroom Scenario Overview**).

### Conceptual Asset B: System Interaction Illustration
- **File:** `System_Interaction_Illustration.png`
- **Caption:** **Figure 9.** Minimal conceptual diagram summarizing the closed-loop human-computer interaction pipeline linking instructor speech, on-device Android speech capture, local command routing, Accessibility/OS execution, and visual target-app response.
- **Suggested Placement:** Section **2.1 Conceptual Model of Touchless Interaction**.

### Conceptual Asset C: Chapter Title Illustration
- **File:** `Chapter_Title_Illustration.png`
- **Caption:** **Opening Artwork.** Thematic chapter opener illustrating *"Voice-Controlled Interaction with Android-Based Smart Classroom Displays"* in a clean academic vector style.
- **Suggested Placement:** Chapter Opening / Title Banner Page.

---

## 3. Application Screenshots (`04_Screenshot_Guide/`)

Real device captures corresponding to `Application_Screenshot_Checklist.md` (`Screenshot_01` through `Screenshot_08`) remain **pending physical device capture** by the author and should be inserted after capture using the captions provided in `04_Screenshot_Guide/Application_Screenshot_Checklist.md`.
