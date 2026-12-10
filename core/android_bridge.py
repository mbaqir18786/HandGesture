import os
import sys
import time
import subprocess
import xml.etree.ElementTree as ET
import re
from typing import Optional, List, Dict, Tuple, Any

class AndroidBridge:
    """
    High-performance ADB bridge for autonomous Android device control.
    Supports UI inspection (XML hierarchy), smart element targeting,
    text input, key events, and app lifecycle management.
    """

    KNOWN_APPS = {
        "play store": "com.android.vending",
        "playstore": "com.android.vending",
        "google play": "com.android.vending",
        "chrome": "com.android.chrome",
        "browser": "com.android.chrome",
        "youtube": "com.google.android.youtube",
        "settings": "com.android.settings",
        "whatsapp": "com.whatsapp",
        "camera": "com.android.camera2",
        "calculator": "com.google.android.calculator",
        "clock": "com.google.android.deskclock",
        "gallery": "com.google.android.apps.photos",
        "photos": "com.google.android.apps.photos",
        "files": "com.google.android.apps.nbu.files",
        "free fire": "com.dts.freefiremax",
        "free fire max": "com.dts.freefiremax",
        "spotify": "com.spotify.music",
        "instagram": "com.instagram.android",
        "maps": "com.google.android.apps.maps",
        "gmail": "com.google.android.gm",
    }

    def __init__(self, adb_path: Optional[str] = None):
        self.adb_path = adb_path or self._find_adb()
        self.device_id: Optional[str] = None
        self.screen_width: int = 1080
        self.screen_height: int = 2400

    def _find_adb(self) -> str:
        """Locates the ADB executable on the system."""
        # 1. Check if adb is in PATH
        try:
            res = subprocess.run(["adb", "version"], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            if res.returncode == 0:
                return "adb"
        except Exception:
            pass

        # 2. Check Android SDK default locations
        candidates = [
            r"C:\Users\Baqir\AppData\Local\Android\Sdk\platform-tools\adb.exe",
            os.path.expandvars(r"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"),
            os.path.expandvars(r"%PROGRAMFILES%\Android\platform-tools\adb.exe"),
        ]
        for path in candidates:
            if os.path.exists(path):
                return path

        return "adb"

    def run_cmd(self, args: List[str], timeout: int = 10) -> Tuple[int, str, str]:
        """Runs an ADB command and returns (returncode, stdout, stderr)."""
        cmd = [self.adb_path]
        if self.device_id:
            cmd.extend(["-s", self.device_id])
        cmd.extend(args)

        try:
            res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, timeout=timeout)
            return res.returncode, res.stdout.strip(), res.stderr.strip()
        except subprocess.TimeoutExpired:
            return -1, "", "Command timed out"
        except Exception as e:
            return -1, "", str(e)

    def check_connection(self) -> bool:
        """Checks if at least one Android device is connected."""
        code, out, _ = self.run_cmd(["devices"])
        if code != 0:
            return False

        lines = [line.strip() for line in out.splitlines() if line.strip() and not line.startswith("*")]
        # Skip header 'List of devices attached'
        devices = []
        for line in lines[1:]:
            parts = line.split()
            if len(parts) >= 2 and parts[1] == "device":
                devices.append(parts[0])

        if devices:
            self.device_id = devices[0]
            self._update_screen_size()
            return True
        return False

    def connect_wifi(self, ip_port: str) -> bool:
        """Connects to Android device over Wi-Fi (e.g. 192.168.1.5:5555)."""
        code, out, _ = self.run_cmd(["connect", ip_port])
        if "connected to" in out.lower():
            time.sleep(1)
            return self.check_connection()
        return False

    def _update_screen_size(self) -> None:
        """Retrieves physical screen resolution."""
        code, out, _ = self.run_cmd(["shell", "wm", "size"])
        if code == 0:
            match = re.search(r"(\d+)x(\d+)", out)
            if match:
                self.screen_width = int(match.group(1))
                self.screen_height = int(match.group(2))

    def tap(self, x: int, y: int) -> bool:
        """Simulates a touch tap at screen coordinate (x, y)."""
        code, _, _ = self.run_cmd(["shell", "input", "tap", str(x), str(y)])
        return code == 0

    def type_text(self, text: str) -> bool:
        """Types text into the active input field."""
        # Spaces in ADB input must be encoded as '%s'
        formatted = text.replace(" ", "%s")
        # Escape shell sensitive characters
        formatted = formatted.replace("&", r"\&").replace("'", r"\'").replace('"', r'\"')
        code, _, _ = self.run_cmd(["shell", "input", "text", formatted])
        return code == 0

    def press_key(self, keycode: int) -> bool:
        """
        Sends an Android KeyEvent:
        3 = HOME, 4 = BACK, 66 = ENTER, 67 = DEL, 82 = MENU, 84 = SEARCH
        """
        code, _, _ = self.run_cmd(["shell", "input", "keyevent", str(keycode)])
        return code == 0

    def press_home(self) -> bool:
        return self.press_key(3)

    def press_back(self) -> bool:
        return self.press_key(4)

    def press_enter(self) -> bool:
        return self.press_key(66)

    def scroll_down(self) -> bool:
        """Swipes up to scroll down."""
        cx = self.screen_width // 2
        y1 = int(self.screen_height * 0.75)
        y2 = int(self.screen_height * 0.25)
        code, _, _ = self.run_cmd(["shell", "input", "swipe", str(cx), str(y1), str(cx), str(y2), "300"])
        return code == 0

    def scroll_up(self) -> bool:
        """Swipes down to scroll up."""
        cx = self.screen_width // 2
        y1 = int(self.screen_height * 0.25)
        y2 = int(self.screen_height * 0.75)
        code, _, _ = self.run_cmd(["shell", "input", "swipe", str(cx), str(y1), str(cx), str(y2), "300"])
        return code == 0

    def open_app(self, app_name_or_package: str) -> Tuple[bool, str]:
        """Launches an app by friendly name or package identifier."""
        clean_name = app_name_or_package.lower().strip()
        package = self.KNOWN_APPS.get(clean_name, clean_name)

        # Launch using Android monkey runner which launches default exported activity
        code, out, err = self.run_cmd(["shell", "monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1"])
        if code == 0:
            return True, f"Launched {package}"
        
        # Fallback to am start
        code2, out2, _ = self.run_cmd(["shell", "am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", package])
        if code2 == 0:
            return True, f"Started {package}"
        return False, f"Could not launch {package}: {err}"

    def close_app(self, app_name_or_package: str) -> Tuple[bool, str]:
        """Force stops an app by name or package."""
        clean_name = app_name_or_package.lower().strip()
        package = self.KNOWN_APPS.get(clean_name, clean_name)
        code, _, _ = self.run_cmd(["shell", "am", "force-stop", package])
        return (code == 0), f"Closed {package}"

    def dump_ui_elements(self) -> List[Dict[str, Any]]:
        """
        Dumps and parses the current screen UI hierarchy XML.
        Returns a list of visible elements with their text, content-desc,
        resource-id, bounds, and clickable status.
        """
        # Execute UI automator dump
        self.run_cmd(["shell", "uiautomator", "dump", "/sdcard/window_dump.xml"])
        code, xml_content, _ = self.run_cmd(["shell", "cat", "/sdcard/window_dump.xml"])
        
        if code != 0 or not xml_content.strip() or not xml_content.strip().startswith("<"):
            return []

        elements = []
        try:
            root = ET.fromstring(xml_content.strip())
            for node in root.iter("node"):
                text = node.attrib.get("text", "").strip()
                desc = node.attrib.get("content-desc", "").strip()
                res_id = node.attrib.get("resource-id", "").strip()
                bounds_str = node.attrib.get("bounds", "")
                clickable = node.attrib.get("clickable", "false") == "true"

                # Parse bounds format: "[x1,y1][x2,y2]"
                match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds_str)
                if match:
                    x1, y1, x2, y2 = map(int, match.groups())
                    cx = (x1 + x2) // 2
                    cy = (y1 + y2) // 2
                    
                    # Only keep elements with some semantic identifier
                    if text or desc or res_id or clickable:
                        elements.append({
                            "text": text,
                            "desc": desc,
                            "id": res_id,
                            "clickable": clickable,
                            "bounds": (x1, y1, x2, y2),
                            "center": (cx, cy),
                            "label": text or desc or res_id.split("/")[-1]
                        })
        except Exception as e:
            print(f"[AndroidBridge] XML parsing warning: {e}")

        return elements

    def find_element(self, query: str, elements: Optional[List[Dict[str, Any]]] = None) -> Optional[Dict[str, Any]]:
        """
        Searches UI elements for a text match (e.g. 'Install', 'Search', 'Free Fire').
        Prioritizes exact matches, then case-insensitive substring matches.
        """
        if elements is None:
            elements = self.dump_ui_elements()

        q = query.lower().strip()

        # 1. Exact match on text or desc
        for el in elements:
            if el["text"].lower() == q or el["desc"].lower() == q:
                return el

        # 2. Substring match
        for el in elements:
            if q in el["text"].lower() or q in el["desc"].lower() or q in el["id"].lower():
                return el

        return None
