#!/usr/bin/env python3
"""In a fresh debug demo, open Activity → All on one Android emulator, then run this script."""
import re
import subprocess
import xml.etree.ElementTree as ET


def adb(*args):
    return subprocess.check_output(["adb", "-e", *args], timeout=15)


def screen(*expected):
    # Read Compose labels from the active window, without writing a dump to the device.
    data = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    xml = data.partition(b"</hierarchy>")[0] + b"</hierarchy>"
    labels = {}
    for node in ET.fromstring(xml).iter("node"):
        if node.get("package") == "com.zeitlinfamily.openclawlauncher.debug":
            label = node.get("text") or node.get("content-desc")
            if label:
                labels[label] = node.get("bounds")
    for label in expected:
        if label not in labels:
            raise SystemExit(f"Expected {label!r} on screen")
    return labels


def tap(labels, label, hold=False):
    left, top, right, bottom = map(int, re.findall(r"\d+", labels[label]))
    point = [str((left + right) // 2), str((top + bottom) // 2)]
    if hold:
        adb("shell", "input", "swipe", *point, *point, "900")
    else:
        adb("shell", "input", "tap", *point)


def main():
    report = "Daily lab health report"
    chat = "Dinners & groceries"
    tap(screen("Demo activity", report, chat, "Archived"), report)
    thread = screen(
        report, "Activity (1)", "Run history · Read only",
        "Sample report · All services responded. No live checks were run.",
    )
    if {"Send", "Voice input", "Stop", "Add reaction"} & thread.keys():
        raise SystemExit("Run history showed an interactive chat action")

    tap(thread, "Activity (1)")
    tap(screen("Demo activity", report), report, hold=True)
    tap(screen("1 selected", chat), chat)
    tap(screen("2 selected", "Clear selection"), "Clear selection")
    tap(screen("Archived", chat), chat)
    screen(chat, "Send", "Voice input")
    print("Passed run history, multi-select, and chat navigation")


if __name__ == "__main__":
    main()
