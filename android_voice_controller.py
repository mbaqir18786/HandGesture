import os
import sys
import time
import threading
from typing import Optional

# Ensure project root is in sys.path
sys.path.insert(0, os.path.abspath(os.path.dirname(__file__)))

from core.android_bridge import AndroidBridge
from core.android_ai_brain import AndroidAIBrain

try:
    import speech_recognition as sr
    HAS_SR = True
except ImportError:
    HAS_SR = False

try:
    import pyttsx3
    HAS_TTS = True
except ImportError:
    HAS_TTS = False


class AndroidVoiceControllerApp:
    """
    Hands-Free Autonomous AI Voice Controller for Android Devices.
    Listens to human speech -> Analyzes screen UI state -> Dispatches actions to Android.
    """

    def __init__(self):
        self.bridge = AndroidBridge()
        self.brain = AndroidAIBrain(self.bridge)
        self.is_running = False
        self.recognizer: Optional[sr.Recognizer] = None
        self.microphone: Optional[sr.Microphone] = None
        self.tts_engine = None

        if HAS_TTS:
            try:
                self.tts_engine = pyttsx3.init()
                self.tts_engine.setProperty("rate", 175)
            except Exception:
                self.tts_engine = None

        if HAS_SR:
            self.recognizer = sr.Recognizer()
            self.recognizer.energy_threshold = 400
            self.recognizer.dynamic_energy_threshold = True
            self.recognizer.pause_threshold = 0.6
            self.microphone = sr.Microphone()

    def speak(self, text: str):
        """Speaks audible confirmation back to the user."""
        print(f"\n[AI Voice Assistant]: {text}\n")
        if self.tts_engine:
            try:
                self.tts_engine.say(text)
                self.tts_engine.runAndWait()
            except Exception:
                pass

    def start(self):
        print("=" * 65)
        print("       🤖 AUTONOMOUS AI VOICE CONTROLLER FOR ANDROID")
        print("=" * 65)
        print(" [Status]: Checking Android Device Connection...")

        connected = self.bridge.check_connection()
        if connected:
            print(f" [Device]: Connected -> ID: {self.bridge.device_id}")
            print(f" [Resolution]: {self.bridge.screen_width} x {self.bridge.screen_height}")
            self.speak("Android device connected. Voice control is active.")
        else:
            print(" [Warning]: No Android device detected over USB/Wi-Fi.")
            print("  -> Option A: Connect your phone via USB with 'USB Debugging' ON.")
            print("  -> Option B: For Wi-Fi, run: adb connect <phone_ip>:5555")
            print(" [Test Mode]: You can still speak commands to see AI planning live!\n")

        print("-" * 65)
        print(" 🎤 Natural Spoken Commands You Can Try:")
        print("   • 'Open Play Store'")
        print("   • 'Search Free Fire'")
        print("   • 'Install'")
        print("   • 'Close Play Store'")
        print("   • 'Go home' / 'Back'")
        print("   • 'Scroll down' / 'Scroll up'")
        print("   • 'Exit' / 'Quit' to stop controller")
        print("-" * 65)

        if not HAS_SR or not self.microphone:
            print("[Error]: speech_recognition or microphone not available.")
            return

        self.is_running = True
        self._listen_loop()

    def _listen_loop(self):
        print("\n[Microphone]: Calibrating ambient noise floor (0.8s)...")
        with self.microphone as source:
            try:
                self.recognizer.adjust_for_ambient_noise(source, duration=0.8)
            except Exception:
                pass

        print(" [Microphone]: Ready! Listening for your voice commands...\n")

        while self.is_running:
            try:
                with self.microphone as source:
                    # Snappy listening
                    audio = self.recognizer.listen(source, timeout=5.0, phrase_time_limit=4.0)

                try:
                    text = self.recognizer.recognize_google(audio).strip()
                    if not text:
                        continue

                    print(f"\n🎙️ [Heard User]: \"{text}\"")

                    # Handle Exit
                    if text.lower() in ["exit", "quit", "stop controller", "terminate"]:
                        self.speak("Shutting down voice controller. Goodbye!")
                        self.is_running = False
                        break

                    # Dispatch to Autonomous AI Brain
                    print(" 🧠 [AI Brain]: Thinking & inspecting Android screen...")
                    result = self.brain.execute_command(text)

                    # Report results
                    if result["success"]:
                        print(f"  [Action Executed]: {result['message']}")
                        for step in result.get("steps", []):
                            print(f"     -> {step}")
                        self.speak(result["message"])
                    else:
                        print(f"  ⚠️ [Action Failed]: {result['message']}")
                        self.speak(result["message"])

                except sr.UnknownValueError:
                    # Ignore silent/unrecognized background noise
                    pass
                except sr.RequestError as e:
                    print(f" [Network Warning]: Speech API unavailable: {e}")

            except sr.WaitTimeoutError:
                # Normal idle timeout
                pass
            except KeyboardInterrupt:
                print("\n[Status]: Stopped by user.")
                self.is_running = False
                break
            except Exception as e:
                print(f"[Error in loop]: {e}")
                time.sleep(1)


if __name__ == "__main__":
    app = AndroidVoiceControllerApp()
    app.start()
