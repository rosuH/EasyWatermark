#!/usr/bin/env python3
"""One-command verification gate. Run through scripts/verify.sh; prints one verdict.

usage: scripts/verify.sh [--all] [--platform android,ios] [--skip-device] [--skip-build] [--reuse-device] [--base REF]
Devices: its own only by default (Maestro clearState wipes app data): AVD EWM_API35 on port 5584
(read-only; booted and killed by verify unless already up) and the simulator EWM-Verify (created,
booted and shut down unless already booted). --reuse-device runs on the first already-booted
emulator / simulator instead, whoever owns it.
Changed files = commits since merge-base(REF, HEAD) + index + working tree + untracked. Default REF:
origin/master if that ref exists locally, else master (never fetched; no network).
exit:  0 PASS, 1 FAIL, 2 UNCOVERED.  VERIFY_DRY_RUN=1 prints the plan and runs nothing.
Env overrides: VERIFY_GRADLEW (gradle wrapper path), VERIFY_BOOT_TIMEOUT (seconds, default 300).

  PASS       everything the diff needs ran and passed (flaky = passed on the one retry; listed).
  FAIL       an executed check failed (journeys after one retry).
  UNCOVERED  nothing failed, but something the diff needs was not asserted. Every such item
             is listed: affected testmap edge with no passing journey and no in-process test,
             platform that could not run, Roborazzi task missing, test source set verify skips.

Journey manifest e2e/journeys.json: a JSON list of
  {"id": "pick-edit-export",                    unique name, used in log/report names
   "flow": "e2e/flows/pick-edit-export.yaml",   Maestro flow, repo-relative; gets -e APP_ID=<id>
   "platforms": ["android", "ios"],             where the flow runs
   "exportCheck": true,                         also run e2e/check_export.py after the flow
   "setup": "e2e/prepare_media.py",             optional; run as `python3 -I <setup> <platform> <device>`
                                                before every attempt (non-zero = attempt failed)
   "covers": ["pick-to-editor", ...]}           docs/testmap/map.yaml edge ids the flow asserts
A journey is selected when --all, when a changed path selects all journeys (e2e/, build files),
or when its covers intersect the affected edges; it runs on its platforms that the diff touches.

Edges: an edge is affected when a changed path's owners (RULES) meet its map.yaml owners. For
each such owner it is covered by a passing journey that lists it in covers, or by one of its L0/L1
refs (Class.method): Class.kt containing `method` in the test dirs of a passed Gradle task that
compiles that owner's code (OWNER_TASKS). Anything else is UNCOVERED.
"""
import argparse, fnmatch, glob, json, os, re, shutil, signal, subprocess, sys, time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT, LOGS = ROOT / "build/verify", ROOT / "build/verify/logs"
MAP, JOURNEYS = ROOT / "docs/testmap/map.yaml", ROOT / "e2e/journeys.json"
APP_IDS = {"android": "me.rosuh.easywatermark.debug", "ios": "me.rosuh.easywatermark.ios"}
AVD, AVD_PORT, SIM_NAME = "EWM_API35", "5584", "EWM-Verify"
ANIM_KEYS = ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
BOTH, SHARED_NON_UI = ["android", "ios"], ["shared/session", "shared/domain", "shared/font"]
NONE = {}
# Changed path -> what it needs. First matching glob wins (fnmatch: * also crosses /).
# gradle: desktop = :shared:desktopTest + Roborazzi, app = :app:testDebugUnitTest.
RULES = [(g, NONE) for g in (
    "*.md", "docs/*", "eval/*", "fastlane/*", "static/*", "captures/*", "skills/*", ".agents/*",
    ".claude/*", ".argent/*", "goldie/*", "goldie-play/*", ".github/*", "scripts/*", "tests/*",
    ".idea/*", ".impeccable/*", "sample-images/*", "tools/*", "LICENSE", "skills-lock.json", "package.json",
    "package-lock.json", ".gitignore")] + [
    ("e2e/*", {"platforms": BOTH, "journeys": "all"}),
    ("shared/src/commonMain/*/ui/*", {"gradle": ["desktop", "app"], "platforms": BOTH, "owners": ["shared/ui"]}),
    ("shared/src/commonMain/*", {"gradle": ["desktop", "app"], "platforms": BOTH, "owners": SHARED_NON_UI}),
    ("shared/src/androidMain/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    ("shared/src/desktopMain/*", {"gradle": ["desktop"], "owners": ["desktopApp"]}),
    ("shared/src/iosMain/*", {"platforms": ["ios"], "owners": ["iosApp"]}),
    ("shared/src/iosTest/*", {"uncovered": "iosTest is not run by verify (:shared:iosSimulatorArm64Test)"}),
    ("shared/src/*Test/*", {"gradle": ["desktop", "app"]}),
    ("app/src/androidTest/*", {"uncovered": "instrumented tests are not run by verify (:app:connectedDebugAndroidTest)"}),
    ("app/src/test*", {"gradle": ["app"]}),
    ("app/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    ("cmonet/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app"]}),
    ("desktopApp/*", {"gradle": ["desktop"], "owners": ["desktopApp"]}),
    ("iosApp/*", {"platforms": ["ios"], "owners": ["iosApp"]}),
    ("*", {"gradle": ["desktop", "app"], "platforms": BOTH, "journeys": "all"}),  # build files etc.
]
GRADLE = {"desktop": [":shared:desktopTest", ":shared:verifyRoborazziDesktop"], "app": [":app:testDebugUnitTest"]}
# In-process tests only cover changed code they compile: platform-shell owners need their own task.
# Anything not listed (shared/*) may be covered by either task.
OWNER_TASKS = {"app": [":app:testDebugUnitTest"], "app/session": [":app:testDebugUnitTest"], "iosApp": [],
               "desktopApp": [":shared:desktopTest"]}
TEST_DIRS = {":shared:desktopTest": ["shared/src/commonTest", "shared/src/desktopTest", "shared/src/skikoTest",
                                     "shared/src/uiTest"], ":app:testDebugUnitTest": ["app/src/test", "app/src/testDebug"]}
DRY, GRADLEW = os.environ.get("VERIFY_DRY_RUN") == "1", os.environ.get("VERIFY_GRADLEW", str(ROOT / "gradlew"))


def sh(cmd, log=None, timeout=None):
    """Run cmd in ROOT. With log: append output there, else capture stdout. Returns (rc, stdout)."""
    with open(log or os.devnull, "a") as f:
        f.write(f"$ {' '.join(map(str, cmd))}\n"); f.flush()
        try:
            r = subprocess.run(cmd, cwd=ROOT, stdout=f if log else subprocess.PIPE, stderr=f if log else
                               subprocess.DEVNULL, text=True, timeout=timeout)
            return r.returncode, r.stdout or ""
        except (OSError, subprocess.TimeoutExpired) as e:
            f.write(f"verify: {e}\n"); return 127, ""


def load_edges():
    edges, cur, key, on = [], None, None, False
    for line in MAP.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if not s or s.startswith("#"):
            continue
        if not line.startswith(" "):
            on = line.startswith("edges:"); continue
        if not on:
            continue
        if line.startswith("  - id:"):
            cur = {"id": s.split(":", 1)[1].strip(), "owners": [], "cases": []}; edges.append(cur); key = None
        elif re.match(r"^    \w", line):
            key = s.split(":")[0]
        elif cur and key == "owners" and s.startswith("- "):
            cur["owners"].append(s[2:].strip())
        elif cur and key == "cases":
            if s.startswith("- "):
                cur["cases"].append({}); s = s[2:]
            k, _, v = s.partition(":")
            if cur["cases"] and k in ("layer", "ref"):
                cur["cases"][-1][k] = v.strip().strip('"')
    return edges


def changed_paths(base):
    rc, mb = sh(["git", "merge-base", base, "HEAD"])
    if rc != 0:
        return None
    _, diff = sh(["git", "-c", "core.quotepath=off", "diff", "--name-only", "--no-renames", mb.strip()])
    _, new = sh(["git", "-c", "core.quotepath=off", "ls-files", "--others", "--exclude-standard"])
    return sorted({p for p in (diff + new).splitlines() if p.strip()})


def select(args, edges, journeys):
    plan = {"gradle": [], "edges": [], "runs": [], "uncovered": [], "notes": []}
    if args.all:
        need = {"gradle": {"desktop", "app"}, "platforms": set(BOTH), "all_j": True}
        plan["edges"] = {e["id"]: e["owners"] for e in edges}
    else:
        paths = changed_paths(args.base)
        if paths is None:
            return None
        plan["paths"] = paths
        need = {"gradle": set(), "platforms": set(), "owners": set(), "all_j": False}
        skipped = {}
        for p in paths:
            g, eff = next((g, e) for g, e in RULES if fnmatch.fnmatch(p, g))
            need["gradle"].update(eff.get("gradle", [])); need["platforms"].update(eff.get("platforms", []))
            need["owners"].update(eff.get("owners", [])); need["all_j"] |= eff.get("journeys") == "all"
            if "uncovered" in eff:
                skipped[g] = skipped.get(g, 0) + 1
        plan["uncovered"] = [f"{g} ({n} changed): {dict(RULES)[g]['uncovered']}" for g, n in skipped.items()]
        hit = {e["id"]: sorted(need["owners"] & set(e["owners"])) for e in edges}
        plan["edges"] = {k: v for k, v in hit.items() if v}
        if not paths:
            plan["notes"].append("no changes vs base: nothing to verify")
        elif not (need["gradle"] or need["platforms"] or plan["uncovered"]):
            plan["notes"].append("docs/assets-only diff: no checks needed")
    plan["gradle"] = [t for k in ("desktop", "app") if k in need["gradle"] for t in GRADLE[k]]
    for j in journeys:
        if need["all_j"] or set(j["covers"]) & set(plan["edges"]):
            plan["runs"] += [(j, p) for p in BOTH if p in j["platforms"] and p in need["platforms"]]
    return plan


def sdk_tool(name, sub):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    lp = ROOT / "local.properties"
    if not sdk and lp.is_file():
        sdk = next((l.split("=", 1)[1].strip() for l in lp.read_text().splitlines() if l.startswith("sdk.dir=")), None)
    cand = Path(sdk or Path.home() / "Library/Android/sdk") / sub / name
    return shutil.which(name) or (str(cand) if cand.is_file() else None)


def android_device(cleanups, log, reuse=False):
    adb, emu = sdk_tool("adb", "platform-tools"), sdk_tool("emulator", "emulator")
    if not adb:
        return None, "adb not found"
    os.environ["PATH"] = os.path.dirname(adb) + os.pathsep + os.environ["PATH"]  # check_export.py calls adb

    def emulators():
        return [l.split()[0] for l in sh([adb, "devices"])[1].splitlines()[1:]
                if l.startswith("emulator-") and l.split()[1:2] == ["device"]]
    found = emulators()
    own = f"emulator-{AVD_PORT}"
    found = [own] if own in found else found if reuse else []
    if found:
        serial = found[0]
        prev = {k: sh([adb, "-s", serial, "shell", "settings", "get", "global", k])[1].strip() for k in ANIM_KEYS}
        cleanups.append(lambda: [sh([adb, "-s", serial, "shell", "settings"] + (
            ["delete", "global", k] if v in ("", "null") else ["put", "global", k, v])) for k, v in prev.items()])
    else:
        if not emu:
            return None, f"no booted emulator and no emulator binary to boot {AVD}"
        serial = f"emulator-{AVD_PORT}"
        proc = subprocess.Popen([emu, "-avd", AVD, "-port", AVD_PORT, "-read-only", "-no-snapshot-save",
                                 "-no-window", "-no-audio", "-no-boot-anim"], cwd=ROOT, stdout=open(log, "a"),
                                stderr=subprocess.STDOUT, start_new_session=True)

        def kill():
            sh([adb, "-s", serial, "emu", "kill"], timeout=30)
            try:
                proc.wait(60)
            except subprocess.TimeoutExpired:
                proc.kill()
        cleanups.append(kill)
        deadline = time.time() + int(os.environ.get("VERIFY_BOOT_TIMEOUT", "300"))
        while sh([adb, "-s", serial, "shell", "getprop", "sys.boot_completed"], timeout=15)[1].strip() != "1":
            if proc.poll() is not None or time.time() > deadline:
                return None, f"emulator {AVD} did not boot (see {log})"
            time.sleep(3)
    for k in ANIM_KEYS:
        sh([adb, "-s", serial, "shell", "settings", "put", "global", k, "0"])
    return serial, None


def ios_device(cleanups, log, reuse=False):
    if not shutil.which("xcrun"):
        return None, "xcrun not found"
    rc, out = sh(["xcrun", "simctl", "list", "devices", "-j"])
    if rc != 0:
        return None, "simctl unavailable"
    devs = [(rt, d) for rt, ds in json.loads(out)["devices"].items() if "iOS" in rt for d in ds]
    booted = [d["udid"] for _, d in devs if d["state"] == "Booted"]
    own_up = [d["udid"] for _, d in devs if d["state"] == "Booted" and d["name"] == SIM_NAME]
    if own_up or (reuse and booted):
        return (own_up or booted)[0], None
    mine = [d["udid"] for _, d in devs if d["name"] == SIM_NAME and d.get("isAvailable", True)]
    if mine:
        udid = mine[0]
    else:
        # Newest runtime that runs an iPhone (device-specific runtimes list no device types).
        rts = [r for r in json.loads(sh(["xcrun", "simctl", "list", "runtimes", "-j"])[1] or "{}").get("runtimes", [])
               if r.get("isAvailable") and "iOS" in r.get("identifier", "")
               and any(t.get("productFamily") == "iPhone" for t in r.get("supportedDeviceTypes", []))]
        rts.sort(key=lambda r: [int(x) for x in re.findall(r"\d+", r.get("version", "0"))])
        types = [t for t in (rts[-1].get("supportedDeviceTypes", []) if rts else [])
                 if t.get("productFamily") == "iPhone"]
        if not types:
            return None, "no iOS runtime with an iPhone device type installed"
        rc, out = sh(["xcrun", "simctl", "create", SIM_NAME, types[-1]["identifier"], rts[-1]["identifier"]])
        if rc != 0:
            return None, f"could not create simulator {SIM_NAME}"
        udid = out.strip()
    cleanups.append(lambda: sh(["xcrun", "simctl", "shutdown", udid]))
    if sh(["xcrun", "simctl", "boot", udid], log)[0] or sh(["xcrun", "simctl", "bootstatus", udid, "-b"], log, 600)[0]:
        return None, f"simulator {SIM_NAME} did not boot (see {log})"
    return udid, None


class Run:
    def __init__(self):
        self.checks, self.uncovered, self.coverage = [], [], {}

    def check(self, name, cmd, log_name):
        log, t = LOGS / log_name, time.time()
        log.write_text("")
        c = {"name": name, "status": "fail" if sh(cmd, log)[0] else "pass",
             "duration_s": round(time.time() - t, 1), "log": str(log.relative_to(ROOT))}
        self.checks.append(c)
        return c

    def skip(self, name, reason, status="not-run"):
        self.checks.append({"name": name, "status": status, "reason": reason})
        self.uncovered.append(f"{name}: {reason}")


def gradle(run, task):
    c = run.check(f"gradle {task}", [GRADLEW, "--max-workers=8", task], f"gradle{task.replace(':', '-')}.log")
    if c["status"] == "fail" and re.search(r"Task '\S+' not found|Cannot locate tasks", (ROOT / c["log"]).read_text()):
        run.checks.pop(); run.skip(f"gradle {task}", "task not found in project (missing)", "missing")


def install(run, plat, dev, skip_build):
    if plat == "android":
        build = [GRADLEW, "--max-workers=8", ":app:assembleDebug"]
        pattern = "app/build/outputs/apk/debug/*.apk"
    else:
        build = ["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp", "-configuration", "Debug",
                 "-sdk", "iphonesimulator", "-destination", f"platform=iOS Simulator,id={dev}",
                 "-derivedDataPath", "build/verify/ios-derived", "CODE_SIGNING_ALLOWED=NO",
                 "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "build"]  # the Kotlin/Native phase runs Gradle
        pattern = "build/verify/ios-derived/Build/Products/Debug-iphonesimulator/*.app"
    if not skip_build and run.check(f"build {plat}", build, f"build-{plat}.log")["status"] == "fail":
        return False
    found = sorted((p for p in glob.glob(str(ROOT / pattern)) if "UITests" not in p), key=os.path.getmtime)
    if not found:
        run.skip(f"install {plat}", f"no built app at {pattern}" + (" (--skip-build)" if skip_build else ""))
        return False
    cmd = (["adb", "-s", dev, "install", "-r"] if plat == "android" else ["xcrun", "simctl", "install", dev]) + [found[-1]]
    return run.check(f"install {plat}", cmd, f"install-{plat}.log")["status"] == "pass"


def journey(run, j, plat, dev):
    tag, t0 = f"{j['id']}@{plat}", time.time()
    for attempt in (1, 2):
        log = LOGS / f"journey-{j['id']}-{plat}-{attempt}.log"; log.write_text("")
        rc = sh([sys.executable, "-I", str(ROOT / j["setup"]), plat, dev], log, 120)[0] if j.get("setup") else 0
        start = str(int(time.time()))
        rc = rc or sh(["maestro", "--device", dev, "test", "-e", f"APP_ID={APP_IDS[plat]}", "--test-output-dir",
                 str(LOGS / f"maestro-{j['id']}-{plat}-{attempt}"), str(ROOT / j["flow"])], log, 900)[0]
        if rc == 0 and j.get("exportCheck"):
            rc = sh([sys.executable, "-I", str(ROOT / "e2e/check_export.py"), plat, dev, start], log, 120)[0]
        if rc == 0 or attempt == 2:
            break
    status = "fail" if rc else ("flaky" if attempt == 2 else "pass")
    run.checks.append({"name": f"journey {tag}", "status": status, "attempts": attempt, "journey": j["id"],
                       "duration_s": round(time.time() - t0, 1), "log": str(log.relative_to(ROOT))})


def covered_in_process(edge, passed_tasks):
    for case in edge["cases"]:
        cls, _, method = case.get("ref", "").partition(".")
        if case.get("layer") not in ("L0", "L1") or not method:
            continue
        for task in passed_tasks:
            for d in TEST_DIRS.get(task, []):
                if any(method in f.read_text(errors="ignore") for f in (ROOT / d).rglob(f"{cls}.kt")):
                    return f"in-process {task} {case['ref']}"
    return None


def main():
    ap = argparse.ArgumentParser(prog="scripts/verify.sh")
    ap.add_argument("--all", action="store_true"); ap.add_argument("--skip-device", action="store_true")
    ap.add_argument("--skip-build", action="store_true"); ap.add_argument("--base", default=None)
    ap.add_argument("--platform", default="android,ios"); ap.add_argument("--reuse-device", action="store_true")
    args = ap.parse_args()
    args.base = args.base or ("origin/master" if sh(["git", "rev-parse", "-q", "--verify", "origin/master"])[0] == 0
                              else "master")
    platforms = [p for p in args.platform.split(",") if p]
    if set(platforms) - set(BOTH):
        ap.error("--platform takes android and/or ios")
    for k in ("MAESTRO_CLI_NO_ANALYTICS", "MAESTRO_DISABLE_UPDATE_CHECK", "MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED"):
        os.environ[k] = "1"
    edges, journeys = load_edges(), json.loads(JOURNEYS.read_text())
    plan = select(args, edges, journeys)
    if plan is None:
        print(f"cannot resolve merge-base with '{args.base}'; pass --base <ref> or --all\nVERDICT: UNCOVERED")
        return 2
    ids = {e["id"] for e in edges}
    plan["notes"] += [f"journeys.json: {j['id']} covers unknown edge {c}"
                      for j in journeys for c in j["covers"] if c not in ids]
    if DRY:
        print(json.dumps({k: plan[k] for k in ("gradle", "edges", "uncovered", "notes")}, indent=1))
        print("journeys:", [f"{j['id']}@{p}" for j, p in plan["runs"]], "\nDRY RUN: nothing executed, no verdict")
        return 0
    LOGS.mkdir(parents=True, exist_ok=True)
    run, cleanups = Run(), []
    run.uncovered += plan["uncovered"]
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    try:
        for task in plan["gradle"]:
            gradle(run, task)
        for plat in BOTH:
            todo = [j for j, p in plan["runs"] if p == plat]
            reason = ("--skip-device" if args.skip_device else f"excluded by --platform {args.platform}"
                      if plat not in platforms else None if shutil.which("maestro") else "maestro not installed")
            dev = None
            if todo and not reason:
                dev, reason = (android_device if plat == "android" else ios_device)(
                    cleanups, LOGS / f"device-{plat}.log", args.reuse_device)
            if todo and not reason and not install(run, plat, dev, args.skip_build):
                reason = "app build/install failed or missing"
            for j in todo:
                if reason:
                    run.skip(f"journey {j['id']}@{plat}", reason)
                else:
                    journey(run, j, plat, dev)
    finally:
        for fn in reversed(cleanups):
            fn()
    passed = {c["name"][7:] for c in run.checks if c["status"] == "pass" and c["name"].startswith("gradle ")}
    good_j = {c["journey"] for c in run.checks if c.get("journey") and c["status"] in ("pass", "flaky")}
    cover = {c: f"journey {j['id']}" for j in journeys if j["id"] in good_j for c in j["covers"]}
    for e in (e for e in edges if e["id"] in plan["edges"]):
        hows = {o: cover.get(e["id"]) or covered_in_process(e, [t for t in OWNER_TASKS.get(
            o, [":shared:desktopTest", ":app:testDebugUnitTest"]) if t in passed]) for o in plan["edges"][e["id"]]}
        run.coverage[e["id"]] = hows
        if not all(hows.values()):
            missing = ", ".join(o for o, h in hows.items() if not h)
            run.uncovered.append(f"edge {e['id']}: changed {missing} code has no passing journey or in-process test")
    verdict = ("FAIL" if any(c["status"] == "fail" for c in run.checks) else "UNCOVERED" if run.uncovered else "PASS")
    return report(args, plan, run, verdict)


def report(args, plan, run, verdict):
    sha = sh(["git", "rev-parse", "--short", "HEAD"])[1].strip() or "nohead"
    dirty = bool(sh(["git", "status", "--porcelain"])[1].strip())
    name = sha + ("-dirty" if dirty else "")
    flaky = [c["name"] for c in run.checks if c["status"] == "flaky"]
    data = {"sha": sha, "dirty": dirty, "base": "--all" if args.all else args.base, "verdict": verdict,
            "changed_files": len(plan["paths"]) if "paths" in plan else "all",
            "selected": {"gradle": plan["gradle"], "edges": plan["edges"],
                         "journeys": [f"{j['id']}@{p}" for j, p in plan["runs"]]},
            "checks": run.checks, "edge_coverage": run.coverage, "flaky": flaky, "uncovered": run.uncovered,
            "notes": plan["notes"]}
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / f"{name}.json").write_text(json.dumps(data, indent=2) + "\n")
    md = [f"# verify {name}: {verdict}", "", f"base: {data['base']} · changed files: {data['changed_files']} · "
          f"affected edges: {len(plan['edges'])}", ""] + [f"- note: {n}" for n in plan["notes"]]
    md += ["", "| check | status | time | log |", "|---|---|---|---|"]
    md += [f"| {c['name']} | {c['status']} | {c.get('duration_s', '')} | {c.get('log', c.get('reason', ''))} |" for c in run.checks]
    md += ["", f"flaky ({len(flaky)}):"] + [f"- {f}" for f in flaky]
    md += ["", f"uncovered ({len(run.uncovered)}):"] + [f"- {u}" for u in run.uncovered]
    md += ["", f"report: build/verify/{name}.json"]
    (OUT / f"{name}.md").write_text("\n".join(md) + "\n")
    print("\n".join(md) + f"\nVERDICT: {verdict}")
    return {"PASS": 0, "FAIL": 1, "UNCOVERED": 2}[verdict]


if __name__ == "__main__":
    sys.exit(main())
