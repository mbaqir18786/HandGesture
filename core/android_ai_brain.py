import re
import time
from typing import Optional, Dict, Any, Tuple
from core.android_bridge import AndroidBridge

class AndroidAIBrain:
    """
    Autonomous AI Reasoning Engine for Android Device Control.
    Translates natural spoken human requests into multi-step UI inspection,
    targeting, and interaction plans without requiring word-for-word matching.
    """

    def __init__(self, bridge: AndroidBridge):
        self.bridge = bridge
        self.last_target_app = "play store"

    def execute_command(self, voice_text: str) -> Dict[str, Any]:
        """
        Main entry point: receives raw natural language from voice,
        determines user intent, inspects screen state, and executes.
        """
        text = voice_text.lower().strip()
        result = {"success": False, "intent": "UNKNOWN", "message": "", "steps": []}

        # -------------------------------------------------------------
        # 1. INTENT: LAUNCH / OPEN APP
        # Examples: "open play store", "launch youtube", "go to settings"
        # -------------------------------------------------------------
        open_match = re.search(r"\b(?:open|launch|start|go to)\s+([a-z0-9\s]+)", text)
        if open_match and not any(w in text for w in ["search", "install", "download", "find"]):
            app_target = open_match.group(1).strip()
            result["intent"] = "OPEN_APP"
            self.last_target_app = app_target
            
            ok, msg = self.bridge.open_app(app_target)
            result["success"] = ok
            result["message"] = f"Opening {app_target}..."
            result["steps"].append(msg)
            return result

        # -------------------------------------------------------------
        # 2. INTENT: SEARCH & FIND CONTENT
        # Examples: "search free fire", "find pubg", "search for minecraft"
        # -------------------------------------------------------------
        search_match = re.search(r"\b(?:search|look for|find)\s+(?:for\s+)?([a-z0-9\s]+)", text)
        if search_match:
            query = search_match.group(1).strip()
            # Clean up trailing words like "on play store"
            query = re.sub(r"\s+on\s+.*$", "", query).strip()
            result["intent"] = "SEARCH"
            result["message"] = f"Searching for '{query}'..."

            # Step 1: Dump UI to find search bar
            elements = self.bridge.dump_ui_elements()
            search_el = None
            
            # Common search field identifiers across Android apps & Play Store
            search_keywords = ["search", "search apps", "search here", "type here", "search_bar_text_view", "search_box"]
            for el in elements:
                label = (el["text"] + " " + el["desc"] + " " + el["id"]).lower()
                if any(k in label for k in search_keywords):
                    search_el = el
                    break

            # Fallback: Top area edit text if available
            if not search_el:
                for el in elements:
                    if el["center"][1] < int(self.bridge.screen_height * 0.25) and el["clickable"]:
                        search_el = el
                        break

            if search_el:
                cx, cy = search_el["center"]
                self.bridge.tap(cx, cy)
                result["steps"].append(f"Tapped search bar at ({cx}, {cy})")
                time.sleep(0.5)

                # Type search query
                self.bridge.type_text(query)
                result["steps"].append(f"Typed search query: '{query}'")
                time.sleep(0.3)

                # Press Enter / Search key
                self.bridge.press_enter()
                result["steps"].append("Submitted search (Keycode 66 Enter)")
                result["success"] = True
                result["message"] = f"Searched for '{query}' successfully."
            else:
                # If search bar wasn't visible, press hardware search or try typing directly
                self.bridge.press_key(84) # Android Search key
                time.sleep(0.4)
                self.bridge.type_text(query)
                self.bridge.press_enter()
                result["success"] = True
                result["message"] = f"Dispatched search for '{query}'."

            return result

        # -------------------------------------------------------------
        # 3. INTENT: INSTALL / DOWNLOAD APP
        # Examples: "install", "install it", "download", "download this game"
        # -------------------------------------------------------------
        if any(w in text for w in ["install", "download", "get this", "install it", "download it"]):
            result["intent"] = "INSTALL"
            result["message"] = "Scanning screen for Install button..."

            elements = self.bridge.dump_ui_elements()
            install_el = None

            # Prioritize 'Install' or 'Download' text buttons
            for el in elements:
                t = el["text"].lower()
                d = el["desc"].lower()
                if t in ["install", "download", "get", "update"] or d in ["install", "download"]:
                    install_el = el
                    break

            # Secondary check: element with 'install' in resource-id
            if not install_el:
                for el in elements:
                    if "install" in el["id"].lower() or "download" in el["id"].lower():
                        install_el = el
                        break

            if install_el:
                cx, cy = install_el["center"]
                self.bridge.tap(cx, cy)
                result["success"] = True
                result["message"] = f"Tapped 'Install' button at ({cx}, {cy})! Installation starting."
                result["steps"].append(f"Located Install button: bounds={install_el['bounds']}")
            else:
                result["success"] = False
                result["message"] = "Could not find an 'Install' button on current screen. Please ensure search results are loaded."
                result["steps"].append("No element with text/desc 'Install' found in UI dump.")

            return result

        # -------------------------------------------------------------
        # 4. INTENT: CLOSE APP / EXIT
        # Examples: "close play store", "exit app", "close it", "quit"
        # -------------------------------------------------------------
        if any(w in text for w in ["close", "exit", "quit", "stop"]):
            result["intent"] = "CLOSE_APP"
            app_match = re.search(r"\b(?:close|exit|quit|stop)\s+([a-z0-9\s]+)", text)
            target = app_match.group(1).strip() if app_match else self.last_target_app
            
            ok, msg = self.bridge.close_app(target)
            self.bridge.press_home() # Also return to home screen
            result["success"] = True
            result["message"] = f"Closed {target} and returned to home screen."
            result["steps"].append(msg)
            return result

        # -------------------------------------------------------------
        # 5. INTENT: NAVIGATION (HOME / BACK)
        # Examples: "go home", "home", "back", "go back"
        # -------------------------------------------------------------
        if "home" in text:
            self.bridge.press_home()
            result["intent"] = "NAV_HOME"
            result["success"] = True
            result["message"] = "Navigated to Android Home Screen."
            return result

        if "back" in text:
            self.bridge.press_back()
            result["intent"] = "NAV_BACK"
            result["success"] = True
            result["message"] = "Pressed Back."
            return result

        # -------------------------------------------------------------
        # 6. INTENT: SCROLLING
        # Examples: "scroll down", "scroll up"
        # -------------------------------------------------------------
        if "scroll down" in text or "swipe down" in text or "down" in text:
            self.bridge.scroll_down()
            result["intent"] = "SCROLL_DOWN"
            result["success"] = True
            result["message"] = "Scrolled down."
            return result

        if "scroll up" in text or "swipe up" in text or "up" in text:
            self.bridge.scroll_up()
            result["intent"] = "SCROLL_UP"
            result["success"] = True
            result["message"] = "Scrolled up."
            return result

        # -------------------------------------------------------------
        # 7. FALLBACK: GENERAL ELEMENT CLICKING
        # Example: "click [button name]"
        # -------------------------------------------------------------
        click_match = re.search(r"\b(?:click|tap|press)\s+([a-z0-9\s]+)", text)
        if click_match:
            target_label = click_match.group(1).strip()
            result["intent"] = "CLICK_ELEMENT"
            el = self.bridge.find_element(target_label)
            if el:
                cx, cy = el["center"]
                self.bridge.tap(cx, cy)
                result["success"] = True
                result["message"] = f"Clicked '{target_label}' at ({cx}, {cy})."
            else:
                result["success"] = False
                result["message"] = f"Could not find element '{target_label}' on screen."
            return result

        # Unrecognized command
        result["message"] = f"Heard: '{voice_text}'. Say: 'Open Play Store', 'Search Free Fire', 'Install', or 'Close Play Store'."
        return result
