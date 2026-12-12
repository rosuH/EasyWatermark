#!/usr/bin/env python3
"""Put the e2e fixture into the device's photo library before a picker journey.

usage: prepare_media.py android|ios <serial|udid>

android: adb push to /sdcard/Pictures/ewm-e2e-fixture.jpg (same path every run, so one row),
         media-scan it, then wait until MediaStore reports the fixture's EXIF capture time
         (datetaken 2099-01-01). That row is what the photo picker labels "Photo taken on Jan 1,
         2099"; the flow selects by that label. Maestro's addMedia inserts the row without a scan
         (datetaken NULL, label = upload time), which is why the flows do not use it on Android.
ios:     xcrun simctl addmedia (Photos imports EXIF; the PHPicker cell is labelled with 2099).
Prints one line; exit 1 with the reason on failure.
"""
import os, subprocess, sys, time

FIXTURE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixtures", "ewm-e2e-fixture.jpg")
REMOTE = "/sdcard/Pictures/ewm-e2e-fixture.jpg"
DATETAKEN_MS = "4070908800000"  # 2099-01-01T00:00:00Z, from the fixture's DateTimeOriginal + offset
TIMEOUT_S = 30


def run(cmd):
    return subprocess.run(cmd, capture_output=True, text=True, timeout=60)


def android(serial):
    adb = ["adb", "-s", serial]
    if run(adb + ["push", FIXTURE, REMOTE]).returncode:
        return "adb push failed"
    run(adb + ["shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
               "-d", "file://" + REMOTE])
    deadline = time.time() + TIMEOUT_S
    while time.time() < deadline:
        out = run(adb + ["shell", "content query --uri content://media/external/images/media "
                                  "--projection _data:datetaken"]).stdout
        if any(REMOTE.split("/")[-1] in l and f"datetaken={DATETAKEN_MS}" in l for l in out.splitlines()):
            return None
        time.sleep(0.5)
    return f"MediaStore did not list {REMOTE} with datetaken={DATETAKEN_MS} within {TIMEOUT_S}s"


def ios(udid):
    r = run(["xcrun", "simctl", "addmedia", udid, FIXTURE])
    return None if r.returncode == 0 else f"simctl addmedia failed: {r.stderr.strip()}"


def main():
    platform, device = sys.argv[1], sys.argv[2]
    err = (android if platform == "android" else ios)(device)
    print(f"PREPARE MEDIA {'FAIL: ' + err if err else 'OK'} ({platform} {device})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
