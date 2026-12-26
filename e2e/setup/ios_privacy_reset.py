#!/usr/bin/env python3
"""Setup for the iOS first-run journeys: fixture A in Photos, and the app's privacy answers reset.

usage: ios_privacy_reset.py ios <udid|vphone:machine>
Terminates the app and restarts the simulator's SpringBoard (a system privacy alert left by an
aborted attempt outlives the app process and would cover the next launch), then
`xcrun simctl privacy <udid> reset all <bundle>` so Photos read
(PHAccessLevelReadWrite) and add-only access are "not determined" again: the next pick and export
raise the real system prompts. The flow launches with `permissions: {all: unset}` so Maestro does
not grant them back.
vphone: the machine goes back to its snapshot, which is older than the app's first launch (e2e/vphone.py reset).
"""
import os, sys, time

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from prepare_media import APP_IDS, prepare, run  # noqa: E402


def simulator(udid):
    err = prepare("ios", udid)
    if err:
        return err
    run(["xcrun", "simctl", "terminate", udid, APP_IDS["ios"]])
    run(["xcrun", "simctl", "spawn", udid, "launchctl", "kickstart", "-k", "user/foreground/com.apple.SpringBoard"])
    deadline = time.time() + 30
    while time.time() < deadline:
        lines = run(["xcrun", "simctl", "spawn", udid, "launchctl", "list"]).stdout.splitlines()
        if any(l.split()[0].isdigit() for l in lines if l.endswith("com.apple.SpringBoard")):
            break
        time.sleep(1)
    time.sleep(4)  # home screen settles before Maestro attaches
    r = run(["xcrun", "simctl", "privacy", udid, "reset", "all", APP_IDS["ios"]])
    return r.returncode and f"simctl privacy reset failed: {r.stderr.strip()}"


def main():
    platform, udid = sys.argv[1], sys.argv[2]
    if platform != "ios":
        print("PRIVACY RESET FAIL: iOS only"); return 1
    if udid.startswith("vphone:"):
        import vphone
        err = vphone.reset(udid)
    else:
        err = simulator(udid)
    print(f"PRIVACY RESET {'FAIL: ' + err if err else 'OK'} ({platform} {udid})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
