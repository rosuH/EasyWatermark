#!/usr/bin/env python3
"""Setup for share-in: another app shares fixture A into EasyWatermark (Android ACTION_SEND).

usage: share_in.py android <serial>
Puts fixture A in MediaStore (prepare_media.py), wipes the app's data and runtime permissions
(`pm clear`, so it holds no media permission: only the share's URI grant lets it read the photo),
then sends what a gallery app's Share sends: ACTION_SEND, type image/jpeg, EXTRA_STREAM = the
MediaStore URI, FLAG_GRANT_READ_URI_PERMISSION. `am start` does not copy EXTRA_STREAM into ClipData
the way Intent.createChooser does, so the URI also goes in data, which is what the grant covers.
The flow (e2e/flows/share-in.yaml) then attaches to the running app without launching it.
"""
import os, sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from prepare_media import ANDROID_MEDIA, APP_IDS, MEDIA_URI, adb, media_id, prepare  # noqa: E402


def main():
    platform, serial = sys.argv[1], sys.argv[2]
    if platform != "android":
        print(f"SHARE-IN FAIL: Android only (iOS has no share extension / open-in)"); return 1
    err = prepare(platform, serial)
    mid = None if err else media_id(serial, ANDROID_MEDIA[0][1])
    if not err and not mid:
        err = "fixture A has no MediaStore row"
    if not err:
        app = APP_IDS["android"]
        adb(serial, "shell", "am", "force-stop", app)
        if adb(serial, "shell", "pm", "clear", app).returncode:
            err = "pm clear failed"
    if not err:
        uri = f"{MEDIA_URI}/{mid}"
        r = adb(serial, "shell", "am", "start", "-W", "-a", "android.intent.action.SEND", "-t", "image/jpeg",
                "-d", uri, "--eu", "android.intent.extra.STREAM", uri, "--grant-read-uri-permission",
                "-n", f"{app}/me.rosuh.easywatermark.ui.MainActivity")
        if r.returncode or "Error" in r.stdout + r.stderr:
            err = f"am start SEND failed: {(r.stdout + r.stderr).strip()[-200:]}"
    print(f"SHARE-IN {'FAIL: ' + err if err else 'OK: sent ' + uri} ({platform} {serial})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
