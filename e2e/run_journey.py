#!/usr/bin/env python3
"""Run one journey N times in a row, no retries: the stability check before registering it.

usage: run_journey.py <journey-id> <android|ios> <serial|udid|vphone> [--times N]

Reads e2e/journeys.json. Per attempt, the same sequence
as scripts/verify.sh's journey():
  baseline     (L3) uninstall, install build/verify/baseline/<tag>/*.apk|*.app
  setup        `python3 -I <setup> <platform> <device>`
  baselineFlow (L3) then install the current build over it, data kept
  flow         `maestro --device <device> test -e APP_ID=<id> <flow>`
  exportCheck  `check_export.py <platform> <device> <start> <exportCheckArgs...>`; start is taken
               just before `flow`
It does not build the app; the current build is the newest artifact verify would install
(app/build/outputs/apk/debug, build/verify/ios-derived), and must already be on the device for L2.
vphone (ios only; ADR-0053): starts the gate's own machine from its snapshot, installs the newest device build
(build/verify/vphone/*.ipa, made by verify.sh or by `vphone.py build`), runs the journey there, stops the machine.
Use it to prove a new journey stable (3 passes in a row; 5 before "device": "vphone") without running the whole gate.
On one of the gate's own devices it first takes that device's lock, like a gate run (Devices in verify.py).
Logs: build/verify/logs/local-<id>-<platform>-<n>.log. Prints one line per attempt; exit 1 if any failed.
"""
import glob, json, os, signal, subprocess, sys, time
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
sys.path.insert(0, str(Path(__file__).resolve().parent))  # python3 -I does not add the script dir
import vphone  # noqa: E402
from verify_lib import AVD_PORT, lock_device, own_sims, sim_devices, unwind  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
LOGS = ROOT / "build/verify/logs"
APP_IDS = {"android": "me.rosuh.easywatermark.debug", "ios": "me.rosuh.easywatermark.ios"}
ARTIFACTS = {"android": "app/build/outputs/apk/debug/*.apk",
             "ios": "build/verify/ios-derived/Build/Products/Debug-iphonesimulator/*.app"}


def artifact(plat):
    found = sorted((p for p in glob.glob(str(ROOT / ARTIFACTS[plat])) if "UITests" not in p), key=os.path.getmtime)
    return found[-1] if found else ""


def journeys():
    return {j["id"]: j for j in json.loads((ROOT / "e2e/journeys.json").read_text())}


def sh(cmd, log, timeout, env=None):
    with open(log, "a") as f:
        f.write(f"$ {' '.join(map(str, cmd))}\n"); f.flush()
        try:
            return subprocess.run(cmd, cwd=ROOT, stdout=f, stderr=subprocess.STDOUT, text=True, timeout=timeout,
                                  env=env).returncode
        except subprocess.TimeoutExpired:
            f.write(f"TIMEOUT after {timeout}s\n"); return 124


def install(plat, dev, app, replace=True):
    if plat == "android":
        return ["adb", "-s", dev, "install"] + (["-r"] if replace else []) + [app]
    return ["xcrun", "simctl", "install", dev, app]


def attempt(j, plat, dev, log, n):
    env = dict(os.environ, MAESTRO_CLI_NO_ANALYTICS="1", MAESTRO_DISABLE_UPDATE_CHECK="1",
               MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED="1")

    def maestro(flow, tag):
        return sh([*vphone.runner(dev), "-e", f"APP_ID={APP_IDS[plat]}", "--test-output-dir",
                   str(LOGS / f"maestro-local-{j['id']}-{plat}-{n}{tag}"), str(ROOT / flow)], log, 900, env)
    old = None
    if j.get("baseline"):
        found = sorted(glob.glob(str(ROOT / "build/verify/baseline" / j["baseline"] / ("*.apk" if plat == "android"
                                                                                        else "*.app"))))
        if not found:
            return f"no baseline artifact for {j['baseline']}"
        old = found[-1]
        sh(["adb", "-s", dev, "uninstall", APP_IDS[plat]] if plat == "android" else
           ["xcrun", "simctl", "uninstall", dev, APP_IDS[plat]], log, 120, env)
        if sh(install(plat, dev, old, replace=False), log, 300, env):
            return "install baseline"
    if j.get("setup") and sh([sys.executable, "-I", str(ROOT / j["setup"]), plat, dev], log, 600, env):
        return "setup"
    if old:
        if maestro(j["baselineFlow"], "-baseline"):
            return f"baselineFlow {Path(j['baselineFlow']).name}"
        if sh(install(plat, dev, artifact(plat)), log, 300, env):
            return "install current over baseline"
    start = str(int(time.time()))
    if maestro(j["flow"], ""):
        if old:
            sh(install(plat, dev, artifact(plat)), log, 300, env)
        return f"flow {Path(j['flow']).name}"
    if j.get("exportCheck") and sh([sys.executable, "-I", str(ROOT / "e2e/check_export.py"), plat, dev, start,
                                    *j.get("exportCheckArgs", [])], log, 120, env):
        return "exportCheck"
    return None


def main():
    args = sys.argv[1:]
    times = 1
    if "--times" in args:
        i = args.index("--times"); times = int(args[i + 1]); del args[i:i + 2]
    jid, plat, dev = args
    j = journeys()[jid]
    if plat not in j["platforms"]:
        sys.exit(f"{jid} does not run on {plat}")
    if j.get("kind"):
        sys.exit(f"{jid} is a {j['kind']} entry, not a Maestro journey: run its test directly (see e2e/README.md)")
    LOGS.mkdir(parents=True, exist_ok=True)
    cleanups, bad, phone = [], 0, None
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    try:
        if dev == "vphone":
            if plat != "ios" or j.get("baseline"):
                sys.exit(f"{jid}@{plat} does not run on vphone")
            phone = vphone.Vphone(LOGS / "device-vphone.log")
        if phone or (dev == f"emulator-{AVD_PORT}" if plat == "android" else dev in own_sims(sim_devices())):
            why = lock_device(phone.lock if phone else plat, cleanups, [])
            if why:
                sys.exit(f"{jid}@{plat}: not run: {why}")
        if phone:
            cleanups.append(phone.stop)
            why = phone.start() or phone.install(vphone.IPA)
            if why:
                sys.exit(f"{jid}@{plat}: not run: {why}")
            dev = phone.device
        bad = attempts(j, plat, dev, times)
    finally:
        for s in (signal.SIGINT, signal.SIGTERM):  # a second one must not cut the cleanup short
            signal.signal(s, signal.SIG_IGN)
        unwind(cleanups)
    return 1 if bad else 0


def attempts(j, plat, dev, times):
    bad, jid = 0, j["id"]
    for n in range(1, times + 1):
        log = LOGS / f"local-{jid}-{plat}-{n}.log"; log.write_text("")
        t = time.time()
        why = attempt(j, plat, dev, log, n)
        bad += bool(why)
        print(f"{jid}@{plat} run {n}/{times}: {'FAIL at ' + why if why else 'pass'} "
              f"{time.time() - t:.1f}s  {log.relative_to(ROOT)}", flush=True)
    return bad


if __name__ == "__main__":
    sys.exit(main())
