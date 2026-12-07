"""UI exercise for the original R95 binary on an isolated emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

evidence = Path(sys.argv[1])


def adb(*args):
    return subprocess.check_output(["adb", *args])


def wait_for(*labels):
    deadline = time.monotonic() + 35
    seen = []
    while time.monotonic() < deadline:
        adb("shell", "uiautomator", "dump", "/sdcard/bf-window.xml")
        xml = adb("exec-out", "cat", "/sdcard/bf-window.xml")
        root = ET.fromstring(xml)
        seen = []
        for node in root.iter("node"):
            value = node.get("text", "")
            if value:
                seen.append(value)
            if value in labels:
                return node.attrib["bounds"]
    raise AssertionError(f"Expected one of {labels!r} in the Android UI. Saw {seen!r}")


def tap(label):
    left, top, right, bottom = map(int, re.findall(r"\d+", wait_for(label)))
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def screenshot(name):
    data = adb("exec-out", "screencap", "-p")
    assert data.startswith(b"\x89PNG\r\n\x1a\n")
    (evidence / f"{name}.png").write_bytes(data)


for label in ("BF Revived Sync", "Sync All", "My Summoner", "Collection", "History", "Settings"):
    wait_for(label)
screenshot("r95-dashboard")
print("PASS dashboard and all five visible actions")

tap("Settings")
wait_for("Check Sheets")
tap("Diagnostics")
wait_for("Inspect page")
screenshot("r95-diagnostics")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
tap("History")
wait_for("Last upload result")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
print("PASS Settings, Diagnostics and History navigation")

tap("My Summoner")
wait_for("Page failed to load. Retry My Summoner or Browser.", "Web page not available", "Webpage not available", "This site can’t be reached")
screenshot("r95-webview-offline")
print("PASS WebView and offline error")
