#!/usr/bin/env python3
"""Setup for android-crash-recovery: the app crashes twice for real, so its next launch recovers.

usage: crash_twice.py android <serial>
`pm clear`, then twice: launch MainActivity, wait, `am crash <package>` (the platform throws in the
app's main thread, so the app's own uncaught-exception handler counts the crash, as for any crash),
wait until the process is gone. MyApp enters recovery at CRASH_COUNT = 2; the setup reads the
debug build's crash-info SharedPreferences (run-as) and fails unless the count is 2.
The flow (e2e/flows/crash-recovery.yaml) then launches without clearState.
"""
import os, re, sys, time

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from prepare_media import APP_IDS, adb  # noqa: E402

PREFS = "shared_prefs/sp_water_mark_crash_info.xml"


def main():
    platform, serial = sys.argv[1], sys.argv[2]
    if platform != "android":
        print("CRASH SETUP FAIL: Android only (no crash-recovery gate on iOS)"); return 1
    app, err = APP_IDS["android"], None
    adb(serial, "shell", "am", "force-stop", app)
    adb(serial, "shell", "pm", "clear", app)
    for i in (1, 2):
        adb(serial, "shell", "am", "start", "-W", "-n", f"{app}/me.rosuh.easywatermark.ui.MainActivity")
        time.sleep(3)
        adb(serial, "shell", "am", "crash", app)
        deadline = time.time() + 15
        while adb(serial, "shell", "pidof", app).stdout.strip() and time.time() < deadline:
            time.sleep(0.5)
        if adb(serial, "shell", "pidof", app).stdout.strip():
            err = f"process still alive after am crash #{i}"; break
    if not err:
        xml = adb(serial, "shell", "run-as", app, "cat", PREFS).stdout
        m = re.search(r'name="[^"]*_key_crash_count" value="(\d+)"', xml)
        if not m or m.group(1) != "2":
            err = f"crash count is {m.group(1) if m else 'missing'}, expected 2 ({PREFS})"
    print(f"CRASH SETUP {'FAIL: ' + err if err else 'OK: crashed twice, crash count 2'} ({serial})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
