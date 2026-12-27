#!/usr/bin/env python3
"""Put the e2e fixtures into the device's photo library before a picker journey.

usage: prepare_media.py android|ios <serial|udid|vphone:machine>       fixture A only
       (e2e/setup/*.py import this module: prepare(..., with_b=True), media_id(), adb(), sim_data())

Fixtures (e2e/fixtures/make_fixture.py): A ewm-e2e-fixture.jpg (capture date 2099-01-01, the export
oracle's reference) and B ewm-e2e-fixture-b.jpg (2098-06-15, a second distinct photo; only for the
journeys that need two, via e2e/setup/media_ab.py). Flows select them by that date in the picker
label ("2099" / "2098"), never by grid position.

android: adb push A to /sdcard/Pictures/ (in-app gallery bucket "Pictures") and B to
         /sdcard/Pictures/EWM-E2E-B/ (bucket "EWM-E2E-B"), same paths every run so one row each,
         touch them (newest date_modified: first in the in-app gallery), media-scan them, then wait until MediaStore reports each fixture's EXIF capture time
         (datetaken). That row is what the photo picker labels "Photo taken on Jan 1, 2099".
         Maestro's addMedia inserts the row without a scan (datetaken NULL, label = upload time),
         which is why the flows do not use it on Android.
ios:     xcrun simctl addmedia A (and B) unless the simulator's Photos library already holds a
         non-trashed asset with that capture date (read-only look at Photos.sqlite), so the library
         keeps one copy each instead of growing per run (PHPicker lists newest capture first, and a
         pile of 2099 copies would push 2098 off the first screen). Photos imports the EXIF; the
         PHPicker cell is labelled with it.
vphone:  both fixtures are in the machine's snapshot already (e2e/vphone.py prepare; flows find them by picture).
Both:    the device language must be English (flows match the app's and the system UI's English
         strings); the gate's own devices are en-US / en-*. A readable non-English locale fails here
         with the reason; an unreadable one is not blocked.
Prints one line; exit 1 with the reason on failure.
"""
import os, plistlib, re, sqlite3, subprocess, sys, time

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
HERE = os.path.dirname(os.path.abspath(__file__))
FIXTURES = os.path.join(HERE, "fixtures")
# (local file, device path, MediaStore datetaken ms from the EXIF DateTimeOriginal + offset)
ANDROID_MEDIA = [
    ("ewm-e2e-fixture.jpg", "/sdcard/Pictures/ewm-e2e-fixture.jpg", "4070908800000"),          # 2099-01-01T00:00Z
    ("ewm-e2e-fixture-b.jpg", "/sdcard/Pictures/EWM-E2E-B/ewm-e2e-fixture-b.jpg", "4053672000000"),  # 2098-06-15T12:00Z
]
APP_IDS = {"android": "me.rosuh.easywatermark.debug", "ios": "me.rosuh.easywatermark.ios"}
MEDIA_URI = "content://media/external/images/media"
TIMEOUT_S = 30
ADDMEDIA_TIMEOUT_S = 480  # Photos needs 4 to 5 minutes right after a new simulator's first boot on a slow Mac


def run(cmd, timeout=60):
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)


def adb(serial, *args, timeout=60):
    return run(["adb", "-s", serial, *args], timeout=timeout)


def media_rows(serial):
    """MediaStore image rows as dicts (_id, _data, datetaken)."""
    out = adb(serial, "shell", f"content query --uri {MEDIA_URI} --projection _id:_data:datetaken").stdout
    rows = []
    for line in out.splitlines():
        if "_id=" in line:
            rows.append(dict(kv.split("=", 1) for kv in line.split(" ", 2)[-1].split(", ") if "=" in kv))
    return rows


def media_id(serial, remote):
    """MediaStore _id of the row for device path `remote` (/sdcard/... form), or None."""
    tail = remote.replace("/sdcard/", "/")
    return next((r["_id"] for r in media_rows(serial) if r.get("_data", "").endswith(tail)), None)


def android_locale(serial):
    for prop in ("persist.sys.locale", "ro.product.locale"):
        v = adb(serial, "shell", "getprop", prop).stdout.strip()
        if v:
            return v
    return ""


def sim_data(udid):
    return os.path.expanduser(f"~/Library/Developer/CoreSimulator/Devices/{udid}/data")


def ios_language(udid):
    try:
        with open(os.path.join(sim_data(udid), "Library/Preferences/.GlobalPreferences.plist"), "rb") as f:
            return (plistlib.load(f).get("AppleLanguages") or ["en"])[0]
    except OSError:
        return "en"  # fresh simulator: no preferences yet, system default is English


def not_english(lang):
    return bool(re.fullmatch(r"[a-z]{2,3}([-_][A-Za-z0-9]+)*", lang or "")) and not lang.startswith("en")


def android(serial, with_b=False):
    media = ANDROID_MEDIA if with_b else ANDROID_MEDIA[:1]
    loc = android_locale(serial)
    if not_english(loc):
        return f"device locale is {loc}; the flows need English (en-*)"
    for local, remote, _ in media:
        adb(serial, "shell", "mkdir", "-p", os.path.dirname(remote))
        if adb(serial, "push", os.path.join(FIXTURES, local), remote).returncode:
            return f"adb push {local} failed"
        # adb push keeps the host mtime; the in-app gallery sorts by date_modified, so bring the
        # fixture to the top again (exports from earlier runs are newer than the host file).
        adb(serial, "shell", "touch", remote)
        adb(serial, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d", "file://" + remote)
    deadline = time.time() + TIMEOUT_S
    while time.time() < deadline:
        rows = media_rows(serial)
        missing = [remote for _, remote, taken in media
                   if not any(r.get("_data", "").endswith(remote.replace("/sdcard/", "/"))
                              and r.get("datetaken") == taken for r in rows)]
        if not missing:
            return None
        time.sleep(0.5)
    return f"MediaStore did not list {missing} with their EXIF datetaken within {TIMEOUT_S}s"


def ios_has_asset(udid, taken_ms):
    """True when Photos holds a non-trashed asset created at taken_ms (Core Data time: 2001 epoch)."""
    db = os.path.join(sim_data(udid), "Media/PhotoData/Photos.sqlite")
    if not os.path.isfile(db):
        return False
    try:
        con = sqlite3.connect(f"file:{db}?mode=ro", uri=True, timeout=5)
        try:
            n = con.execute("SELECT count(*) FROM ZASSET WHERE ZTRASHEDSTATE = 0 AND abs(ZDATECREATED - ?) < 1",
                            (int(taken_ms) / 1000 - 978307200,)).fetchone()[0]
        finally:
            con.close()
        return n > 0
    except sqlite3.Error:
        return False  # schema changed or locked: add another copy (harmless)


def ios(udid, with_b=False):
    lang = ios_language(udid)
    if not_english(lang):
        return f"simulator language is {lang}; the flows need English (en-*)"
    files = [os.path.join(FIXTURES, f) for f, _, taken in (ANDROID_MEDIA if with_b else ANDROID_MEDIA[:1])
             if not ios_has_asset(udid, taken)]
    if not files:
        return None
    try:
        r = run(["xcrun", "simctl", "addmedia", udid, *files], timeout=ADDMEDIA_TIMEOUT_S)
    except subprocess.TimeoutExpired:
        return f"simctl addmedia did not finish within {ADDMEDIA_TIMEOUT_S}s (Photos may still import the files)"
    return None if r.returncode == 0 else f"simctl addmedia failed: {r.stderr.strip()}"


def prepare(platform, device, with_b=False):
    if device.startswith("vphone:"):
        sys.path.insert(0, HERE)  # python3 -I does not add the script dir
        import vphone
        return vphone.prepare(device)
    return (android if platform == "android" else ios)(device, with_b)


def main():
    platform, device = sys.argv[1], sys.argv[2]
    err = prepare(platform, device)
    print(f"PREPARE MEDIA {'FAIL: ' + err if err else 'OK'} ({platform} {device})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
