#!/usr/bin/env python3
"""One-command verification gate. Run through scripts/verify.sh; prints one verdict.

usage: scripts/verify.sh [--tier quick|change|release] [--all] [--platform android,ios] [--skip-device]
                         [--skip-build] [--reuse-device] [--rerun] [--base REF]
       scripts/verify.sh --status       is the current tree verified? no builds, < 2 s. exit 0 yes, 3 no
       scripts/verify.sh --perf-record [--platform ..] [--metrics a,b]    re-record L4 baselines (explicit only)
exit:  0 PASS, 1 FAIL, 2 UNCOVERED (3: --status unverified).  VERIFY_DRY_RUN=1 prints the plan, runs nothing.

Layers (every check in the report names one; build/install steps are "setup"):
  L1 in-process   Gradle unit / desktop tests, Roborazzi compare.
  L2 device       Maestro journeys from e2e/journeys.json on the gate's own emulator / simulator.
  L3 released     journeys with "baseline": the released build first, then the current one over it.
  L4 performance  gross-regression tripwire against recorded baselines (e2e/perf/verify_perf.py).
Tiers:
  quick    L1 for the diff only. Whatever else the diff needs is listed UNCOVERED, so never a PASS then.
  change   (default) L1 + the diff's L2/L3 journeys + the L4 metrics whose PERF_RULES match the diff.
  release  (= --all) every check on every platform, including journeys marked "tier": "release".
--rerun forces the selected Gradle test tasks to execute (default: up-to-date / from-cache is accepted
and reported as such per task, with the test counts from build/test-results).

Devices: its own only by default (Maestro clearState wipes app data): AVD EWM_API35 on port 5584
(read-only; booted and killed by verify unless already up) and the simulator EWM-Verify (created,
booted and shut down unless already booted). --reuse-device runs on the first already-booted
emulator / simulator instead, whoever owns it.
Changed files = commits since merge-base(REF, HEAD) + index + working tree + untracked. Default REF:
origin/master if that ref exists locally, else master (never fetched; no network).
Env: VERIFY_GRADLEW (wrapper path), VERIFY_BOOT_TIMEOUT (s, default 300), VERIFY_GRADLE_LOCK (file:
serialise Gradle / xcodebuild with lockf/flock), VERIFY_EMULATOR_ARGS (extra emulator flags, CI),
VERIFY_PERF_SAMPLES / VERIFY_PERF_BASELINE / VERIFY_PERF_HOST (see e2e/perf/verify_perf.py).

  PASS       everything the diff needs ran and passed (flaky = passed on the one retry; listed).
  FAIL       an executed check failed (journeys after one retry, perf after one re-measure).
  UNCOVERED  nothing failed, but something the diff needs was not asserted. Every such item is listed.

Records: build/verify/runs/<UTC time>-<sha>[-dirty]/{report.json, summary.md, logs/} (newest 20 kept)
and build/verify/latest.{json,md}. --status: VERIFIED when the diff needs no checks, or a PASS run
(full build, same base, tree unchanged while it ran) has this tree's stamp or differs from it only in
docs/assets paths. See e2e/verify_record.py.

Journey manifest e2e/journeys.json: a JSON list of
  {"id": "pick-edit-export",                    unique name, used in log/report names
   "flow": "e2e/flows/pick-edit-export.yaml",   Maestro flow, repo-relative; gets -e APP_ID=<id>
   "platforms": ["android", "ios"],             where the flow runs
   "exportCheck": true,                         also run e2e/check_export.py after the flow
   "exportCheckArgs": ["--format", "png"],      optional extra check_export.py arguments
   "setup": "e2e/prepare_media.py",             optional; `python3 -I <setup> <platform> <device>` before
                                                every attempt (non-zero = attempt failed)
   "covers": ["pick-to-editor", ...],           docs/testmap/map.yaml edge ids the flow asserts
   "tags": ["upgrade"],                         optional; TAG_RULES select tagged journeys from the diff
   "tier": "release",                           optional; only run in --tier release (default: change)
   "baseline": "3.2.1",                         optional, makes it L3: uninstall, install the cached
   "baselineFlow": "e2e/flows/x-before.yaml",   build/verify/baseline/<tag>/*.apk | *.app, setup, run
                                                baselineFlow, install the current build over it (data
                                                kept), run flow. Missing artifact = UNCOVERED (never
                                                downloaded). The flow must not clearState.
   "kind": "xcuitest", "target": "iosAppUITests/PickerFlowUITests/testX"
                                                optional, instead of flow: an XCUITest run with
                                                xcodebuild test -only-testing:<target> on the gate's
                                                simulator (ios only; no maestro needed)
   "kind": "instrumented", "target": "me.rosuh.easywatermark.ui.XTest[#method]"
                                                optional, instead of flow: an Android instrumented
                                                test (app/src/androidTest) on the gate's emulator:
                                                :app:assembleDebugAndroidTest, install, pm clear, then
                                                am instrument -e class <target> (android only; no maestro)
   "perf": {"metric": "export_ms",              optional; L4 export_ms samples come from this journey:
            "from": {"command": "tapOnElement", "contains": "sharedComposeExportPrimary"},
            "to": {"command": "assertConditionCommand", "contains": "sharedComposeExportCounts"}}}
                                                start of `from` to end of `to` in Maestro's commands.json
A journey is selected (tier permitting) when release, when a changed path selects all journeys (e2e/,
build files), when its covers intersect the affected edges or its tags meet the diff's TAG_RULES, or
when it is the instrumented entry whose test source changed; it runs on its platforms that the diff
touches. Other app/src/androidTest changes are UNCOVERED: verify runs only registered classes.

Edges: an edge is affected when a changed path's owners (RULES) meet its map.yaml owners. For
each such owner it is covered by a passing journey that lists it in covers, or by one of its L0/L1
refs (Class.method): Class.kt containing `method` in the test dirs of a passed Gradle task that
compiles that owner's code (OWNER_TASKS). Anything else is UNCOVERED.
"""
import argparse, fnmatch, glob, json, os, re, shutil, signal, sys, time
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
_HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(_HERE), str(_HERE / "perf")]  # python3 -I does not add the script dir
from verify_lib import (APP_IDS, ROOT, android_device, install_cmd, ios_device, locked, sh,  # noqa: E402
                        task_outcomes, test_counts, uninstall_cmd)
import verify_perf as perf  # noqa: E402
import verify_record as rec  # noqa: E402

MAP, JOURNEYS = ROOT / "docs/testmap/map.yaml", ROOT / "e2e/journeys.json"
BOTH, SHARED_NON_UI = ["android", "ios"], ["shared/session", "shared/domain", "shared/font"]
NONE = {}
# Changed path -> what it needs. First matching glob wins (fnmatch: * also crosses /).
# gradle: desktop = :shared:desktopTest + Roborazzi, app = :app:testDebugUnitTest, ios = :shared:iosSimulatorArm64Test.
RULES = [(g, NONE) for g in (
    "*.md", "docs/*", "fastlane/*", "static/*", "captures/*", "skills/*", ".agents/*", ".claude/*", ".argent/*",
    "goldie/*", "goldie-play/*", ".github/*", "scripts/*", ".idea/*", ".impeccable/*", "sample-images/*", "tools/*",
    "LICENSE", "skills-lock.json", ".gitignore")] + [
    ("e2e/*", {"platforms": BOTH, "journeys": "all"}),
    ("shared/src/commonMain/*/ui/*", {"gradle": ["desktop", "app", "ios"], "platforms": BOTH, "owners": ["shared/ui"]}),
    ("shared/src/commonMain/*", {"gradle": ["desktop", "app", "ios"], "platforms": BOTH, "owners": SHARED_NON_UI}),
    ("shared/src/androidMain/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    ("shared/src/desktopMain/*", {"gradle": ["desktop"], "owners": ["desktopApp"]}),
    ("shared/src/iosMain/*", {"gradle": ["ios"], "platforms": ["ios"], "owners": ["iosApp"]}),
    ("shared/src/iosTest/*", {"gradle": ["ios"]}),
    ("shared/src/*Test/*", {"gradle": ["desktop", "app"]}),
    ("app/src/androidTest/*", {"uncovered": "instrumented tests are run only as \"kind\": \"instrumented\" entries of "
                                            "e2e/journeys.json; this class is not one"}),
    ("app/src/test*", {"gradle": ["app"]}),
    ("app/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    ("cmonet/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app"]}),
    ("desktopApp/*", {"gradle": ["desktop"], "owners": ["desktopApp"]}),
    ("iosApp/*", {"gradle": ["ios"], "platforms": ["ios"], "owners": ["iosApp"]}),
    ("*", {"gradle": ["desktop", "app", "ios"], "platforms": BOTH, "journeys": "all"}),  # build files etc.
]
# Changed path -> journey tags it selects (L3 upgrade journeys). Every matching glob applies.
TAG_RULES = [(g, ["upgrade"]) for g in (
    "shared/src/*/data/*", "shared/schemas/*", "app/schemas/*", "*Migration*", "*DataStore*", "*/db/*",
    "shared/src/commonMain/*/ProductVersion.kt")]
GRADLE = {"desktop": [":shared:desktopTest", ":shared:verifyRoborazziDesktop"], "app": [":app:testDebugUnitTest"],
          "ios": [":shared:iosSimulatorArm64Test"]}  # ios: K/N tests on the host, no booted simulator; macOS only
GRADLE_PLATFORM = {":shared:iosSimulatorArm64Test": "ios"}  # L1 tasks that need that platform's toolchain
TEST_TASK = {":shared:verifyRoborazziDesktop": ":shared:desktopTest"}  # whose test results a check reports
# In-process tests only cover changed code they compile: platform-shell owners need their own task.
# Anything not listed (shared/*) may be covered by either task.
IN_PROCESS = [":shared:desktopTest", ":app:testDebugUnitTest", ":shared:iosSimulatorArm64Test"]
OWNER_TASKS = {"app": [":app:testDebugUnitTest"], "app/session": [":app:testDebugUnitTest"], "iosApp": [],
               "desktopApp": [":shared:desktopTest"]}
TEST_DIRS = {":shared:desktopTest": ["shared/src/commonTest", "shared/src/desktopTest", "shared/src/skikoTest",
                                     "shared/src/uiTest"], ":app:testDebugUnitTest": ["app/src/test", "app/src/testDebug"],
             ":shared:iosSimulatorArm64Test": ["shared/src/iosTest", "shared/src/commonTest", "shared/src/uiTest"]}
INSTRUMENTED_APK = "app/build/outputs/apk/androidTest/debug/*.apk"
INSTRUMENTATION = f"{APP_IDS['android']}.test/androidx.test.runner.AndroidJUnitRunner"  # app/build.gradle.kts
APPS = {"android": "app/build/outputs/apk/debug/*.apk",
        "ios": "build/verify/ios-derived/Build/Products/Debug-iphonesimulator/*.app"}
BASELINE_APPS = {"android": "*.apk", "ios": "*.app"}
DRY, GRADLEW = os.environ.get("VERIFY_DRY_RUN") == "1", os.environ.get("VERIFY_GRADLEW", str(ROOT / "gradlew"))
LOGS = rec.OUT / "logs"  # set per run in main()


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
    """(merge-base sha, changed paths) or None when the merge-base cannot be resolved."""
    rc, mb = sh(["git", "merge-base", base, "HEAD"])
    if rc != 0:
        return None
    _, diff = sh(["git", "-c", "core.quotepath=off", "diff", "--name-only", "--no-renames", mb.strip()])
    _, new = sh(["git", "-c", "core.quotepath=off", "ls-files", "--others", "--exclude-standard"])
    return mb.strip(), sorted({p for p in (diff + new).splitlines() if p.strip()})


def instrumented_source(j):
    """The androidTest source of an instrumented entry's target class."""
    cls = j.get("target", "").partition("#")[0]
    return f"app/src/androidTest/java/{cls.replace('.', '/')}.kt" if cls else None


def classify(paths, journeys=()):
    need = {"gradle": set(), "platforms": set(), "owners": set(), "all_j": False, "skipped": {}, "entries": set(),
            "tags": {t for p in paths for g, ts in TAG_RULES if fnmatch.fnmatch(p, g) for t in ts},
            "perf": perf.selected(paths, fnmatch.fnmatch)}
    for p in paths:
        g, eff = next((g, e) for g, e in RULES if fnmatch.fnmatch(p, g))
        own = [j["id"] for j in journeys if j.get("kind") == "instrumented" and instrumented_source(j) == p]
        if own:  # a registered instrumented class: run that entry
            need["platforms"].add("android"); need["entries"].update(own)
            continue
        need["gradle"].update(eff.get("gradle", [])); need["platforms"].update(eff.get("platforms", []))
        need["owners"].update(eff.get("owners", [])); need["all_j"] |= eff.get("journeys") == "all"
        if "uncovered" in eff:
            need["skipped"][g] = need["skipped"].get(g, 0) + 1
    return need


def needs_nothing(paths):
    n = classify(paths)
    return not (n["gradle"] or n["platforms"] or n["skipped"] or n["tags"] or n["perf"])


def select(args, edges, journeys):
    plan = {"tier": args.tier, "gradle": [], "edges": {}, "runs": [], "perf": [], "deferred": [], "uncovered": [],
            "notes": []}
    if args.tier == "release":
        need = {"gradle": set(GRADLE), "platforms": set(BOTH), "all_j": True, "tags": set(),
                "perf": sorted(perf.METRICS)}
        plan["edges"] = {e["id"]: e["owners"] for e in edges}
    else:
        got = changed_paths(args.base)
        if got is None:
            return None
        plan["merge_base"], plan["paths"] = got
        need = classify(plan["paths"], journeys)
        plan["uncovered"] = [f"{g} ({n} changed): {dict(RULES)[g]['uncovered']}" for g, n in need["skipped"].items()]
        hit = {e["id"]: sorted(need["owners"] & set(e["owners"])) for e in edges}
        plan["edges"] = {k: v for k, v in hit.items() if v}
        if not plan["paths"]:
            plan["notes"].append("no changes vs base: nothing to verify")
        elif needs_nothing(plan["paths"]):
            plan["notes"].append("docs/assets-only diff: no checks needed")
    plan["gradle"] = [t for k in GRADLE if k in need["gradle"] for t in GRADLE[k]]
    for j in journeys:
        if not (need["all_j"] or set(j["covers"]) & set(plan["edges"]) or set(j.get("tags", [])) & need["tags"]
                or j["id"] in need.get("entries", ())):
            continue
        runs = [(j, p) for p in BOTH if p in j["platforms"] and p in need["platforms"]]
        if runs and j.get("tier", "change") == "release" and args.tier != "release":
            plan["notes"].append(f"journey {j['id']} runs only in --tier release"); continue
        plan["runs"] += runs
    plan["perf"] = list(need["perf"])
    if args.tier == "quick":
        plan["deferred"] = [f"journey {j['id']}@{p}" for j, p in plan["runs"]] + [f"perf {m}" for m in plan["perf"]]
        plan["runs"], plan["perf"] = [], []
    return plan


class Run:
    def __init__(self):
        self.checks, self.uncovered, self.coverage, self.test_apk = [], [], {}, None

    def check(self, name, cmd, log_name, layer, timeout=None, env=None):
        log, t = LOGS / log_name, time.time()
        log.write_text("")
        c = {"name": name, "layer": layer, "status": "fail" if sh(cmd, log, timeout, env)[0] else "pass",
             "duration_s": round(time.time() - t, 1), "log": str(log.relative_to(ROOT))}
        self.checks.append(c)
        return c

    def skip(self, name, reason, layer, status="not-run"):
        self.checks.append({"name": name, "layer": layer, "status": status, "reason": reason})
        self.uncovered.append(f"{name}: {reason}")

    def perf(self, c, t0, log=None):
        c = dict(c, name=f"perf {c['metric']}", layer="L4", duration_s=round(time.time() - t0, 1))
        if log and log.exists():
            c["log"] = str(log.relative_to(ROOT))
        self.checks.append(c)
        if c["status"] in ("not-run", "no-baseline"):
            self.uncovered.append(f"{c['name']}: {c['reason']}")


def gradle_cmd(tasks, rerun, *extra):
    return locked([GRADLEW, "--console=plain", "--max-workers=8"] + [
        a for t in tasks for a in ([t, "--rerun"] if rerun else [t])] + list(extra))


def gradle(run, task, rerun):
    test_task = TEST_TASK.get(task, task)
    c = run.check(f"gradle {task}", gradle_cmd(list(dict.fromkeys([task, test_task] if rerun else [task])), rerun),
                  f"gradle{task.replace(':', '-')}.log", "L1")
    text = (ROOT / c["log"]).read_text(errors="ignore")
    if c["status"] == "fail" and re.search(r"Task '\S+' not found|Cannot locate tasks", text):
        run.checks.pop(); run.skip(f"gradle {task}", "task not found in project (missing)", "L1", "missing")
        return
    outs = task_outcomes(text)
    c["tasks"] = {t: outs[t] for t in dict.fromkeys([task, test_task]) if t in outs}
    c["execution"] = outs.get(test_task) or outs.get(task) or "unknown"
    c["tests"] = test_counts(test_task)


def perf_jvm(run, pdata, record):
    t0, log, n = time.time(), LOGS / "perf-jvm_pipeline_ms.log", perf.sample_count(pdata)

    def collect():
        start = time.time()
        if sh(gradle_cmd([":shared:desktopTest"], False, "--tests", perf.PROBE_TEST, "--rerun"), log,
              env=dict(os.environ, EWM_PERF_SAMPLES=str(n)))[0]:
            return None, f"probe test failed (see {log.relative_to(ROOT)})"
        return perf.probe_values(start - 1)
    run.perf(perf.evaluate("jvm_pipeline_ms", perf.jvm_profile(), collect, pdata, record), t0, log)


def build(run, plat, dev, skip_build):
    """Build the debug app (unless --skip-build) and return the newest artifact path, or None."""
    if plat == "android":
        cmd = gradle_cmd([":app:assembleDebug"], False)
    else:
        cmd = locked(["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp", "-configuration",
                      "Debug", "-sdk", "iphonesimulator", "-destination", f"platform=iOS Simulator,id={dev}",
                      "-derivedDataPath", "build/verify/ios-derived", "CODE_SIGNING_ALLOWED=NO",
                      "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "build"])  # the Kotlin/Native phase runs Gradle
    if not skip_build and run.check(f"build {plat}", cmd, f"build-{plat}.log", "setup")["status"] == "fail":
        return None
    found = sorted((p for p in glob.glob(str(ROOT / APPS[plat])) if "UITests" not in p), key=os.path.getmtime)
    if not found:
        run.skip(f"build {plat}", f"no built app at {APPS[plat]}" + (" (--skip-build)" if skip_build else ""), "setup")
        return None
    return found[-1]


def maestro(flow, plat, dev, out, log):
    return sh(["maestro", "--device", dev, "test", "-e", f"APP_ID={APP_IDS[plat]}", "--test-output-dir", str(out),
               str(ROOT / flow)], log, 900)[0]


def setup(j, plat, dev, log):
    return sh([sys.executable, "-I", str(ROOT / j["setup"]), plat, dev], log, 120)[0] if j.get("setup") else 0


def baseline_app(tag, plat):
    found = sorted(glob.glob(str(ROOT / "build/verify/baseline" / tag / BASELINE_APPS[plat])))
    return found[-1] if found else None


def check_name(j, plat):
    return f"{j.get('kind') if j.get('kind') in ('xcuitest', 'instrumented') else 'journey'} {j['id']}@{plat}"


def xcuitest(run, j, plat, dev):
    """kind xcuitest: `xcodebuild test -only-testing:<target>` on the gate's simulator; one retry like journeys."""
    name, t0 = check_name(j, plat), time.time()
    if plat != "ios" or not j.get("target"):
        return run.skip(name, "xcuitest entries need \"target\" and run on ios only", "L2")
    for attempt in (1, 2):
        log = LOGS / f"xcuitest-{j['id']}-{attempt}.log"; log.write_text("")
        rc = sh(locked(["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp", "-destination",
                        f"platform=iOS Simulator,id={dev}", "-derivedDataPath", "build/verify/ios-derived",
                        f"-only-testing:{j['target']}", "CODE_SIGNING_ALLOWED=NO",
                        "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "test"]), log, 3600)[0]
        if rc == 0 or attempt == 2:
            break
    run.checks.append({"name": name, "layer": "L2", "status": "fail" if rc else ("flaky" if attempt == 2 else "pass"),
                       "attempts": attempt, "journey": j["id"], "kind": "xcuitest", "target": j["target"],
                       "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))})


def instrumented(run, j, plat, dev):
    """kind instrumented: build + install the androidTest APK (once per run), then per attempt clear the
    app's data (like a flow's clearState) and `am instrument -w -e class <target>`; one retry like journeys.
    am instrument exits 0 on test failures, so the verdict is its summary: "OK (n tests)" with n >= 1."""
    name, t0 = check_name(j, plat), time.time()
    if plat != "android" or not j.get("target"):
        return run.skip(name, "instrumented entries need \"target\" and run on android only", "L2")
    log = LOGS / f"instrumented-{j['id']}-build.log"
    if not run.test_apk:
        log.write_text("")
        found = [] if sh(gradle_cmd([":app:assembleDebugAndroidTest"], False), log)[0] else \
            sorted(glob.glob(str(ROOT / INSTRUMENTED_APK)), key=os.path.getmtime)
        if not found or sh(["adb", "-s", dev, "install", "-r", "-t", found[-1]], log, 300)[0]:
            return run.checks.append({"name": name, "layer": "L2", "status": "fail", "attempts": 0, "journey": j["id"],
                                      "kind": "instrumented", "target": j["target"], "tags": j.get("tags", []),
                                      "reason": "androidTest APK build or install failed",
                                      "duration_s": round(time.time() - t0, 1), "log": str(log.relative_to(ROOT))})
        run.test_apk = found[-1]
    cls, _, method = j["target"].partition("#")
    for attempt in (1, 2):
        log = LOGS / f"instrumented-{j['id']}-{attempt}.log"; log.write_text("")
        sh(["adb", "-s", dev, "shell", "pm", "clear", APP_IDS["android"]], log, 60)
        sh(["adb", "-s", dev, "shell", "am", "instrument", "-w", "-e", "class", cls + (f"#{method}" if method else ""),
            INSTRUMENTATION], log, 900)
        text = log.read_text(errors="ignore")
        ok = re.search(r"^OK \([1-9]\d* tests?\)", text, re.M) and "FAILURES!!!" not in text
        if ok or attempt == 2:
            break
    run.checks.append({"name": name, "layer": "L2", "status": "fail" if not ok else ("flaky" if attempt == 2 else "pass"),
                       "attempts": attempt, "journey": j["id"], "kind": "instrumented", "target": j["target"],
                       "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))})


def journey(run, j, plat, dev, app):
    if j.get("kind") == "xcuitest":
        return xcuitest(run, j, plat, dev)
    if j.get("kind") == "instrumented":
        return instrumented(run, j, plat, dev)
    name, layer, t0 = check_name(j, plat), "L3" if j.get("baseline") else "L2", time.time()
    old = j.get("baseline") and baseline_app(j["baseline"], plat)
    if layer == "L3" and not j.get("baselineFlow"):
        return run.skip(name, "has \"baseline\" but no \"baselineFlow\" in e2e/journeys.json", layer)
    if layer == "L3" and not old:
        return run.skip(name, f"released build missing: no {BASELINE_APPS[plat]} in build/verify/baseline/"
                        f"{j['baseline']}/ (the gate never downloads; build the tag's debug app and copy it there)", layer)
    for attempt in (1, 2):
        log = LOGS / f"journey-{j['id']}-{plat}-{attempt}.log"; log.write_text("")
        out = LOGS / f"maestro-{j['id']}-{plat}-{attempt}"
        rc = 0
        if old:  # L3: released build with fresh data, its flow, then the current build over it (data kept)
            sh(uninstall_cmd(plat, dev), log, 120)
            rc = sh(install_cmd(plat, dev, old, replace=False), log, 300)[0]
        rc = rc or setup(j, plat, dev, log)
        if old:
            rc = rc or maestro(j["baselineFlow"], plat, dev, str(out) + "-baseline", log)
            rc = rc or sh(install_cmd(plat, dev, app), log, 300)[0]
        start = str(int(time.time()))
        rc = rc or maestro(j["flow"], plat, dev, out, log)
        if rc == 0 and j.get("exportCheck"):
            rc = sh([sys.executable, "-I", str(ROOT / "e2e/check_export.py"), plat, dev, start]
                    + [str(a) for a in j.get("exportCheckArgs", [])], log, 120)[0]
        if rc == 0 or attempt == 2:
            break
    if old and rc:
        sh(install_cmd(plat, dev, app), log, 300)  # leave the current build for the checks that follow
    status = "fail" if rc else ("flaky" if attempt == 2 else "pass")
    run.checks.append({"name": name, "layer": layer, "status": status, "attempts": attempt, "journey": j["id"],
                       "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))} | ({"baseline": j["baseline"]} if old else {}))


def export_samples(pj, plat, dev, n, log):
    spec, vals = pj["perf"], []
    for i in range(n):
        for attempt in (1, 2):
            out = LOGS / f"maestro-perf-{pj['id']}-{plat}-{i + 1}-{attempt}"
            if setup(pj, plat, dev, log) == 0 and maestro(pj["flow"], plat, dev, out, log) == 0:
                ms = perf.maestro_span(out, spec.get("from", ""), spec.get("to", ""))
                if ms is None:
                    return None, f"from/to steps of {pj['id']} not found in Maestro's commands.json ({out.name})"
                vals.append(ms); break
        else:
            return None, f"perf journey {pj['id']} failed twice on sample {i + 1} (see {log.relative_to(ROOT)})"
    return vals, None


def perf_device(run, m, plat, dev, journeys, pdata, record):
    t0, log, n = time.time(), LOGS / f"perf-{m}.log", perf.sample_count(pdata)
    profile = perf.android_profile(dev, log) if plat == "android" else perf.ios_profile(dev)
    jm = perf.METRICS[m].get("journey_metric")
    if m == "android_cold_start_ms":
        collect = lambda: perf.android_cold_start(dev, n, log)  # noqa: E731
    elif m == "ios_cold_launch_ms":
        collect = lambda: perf.ios_cold_launch(dev, n, log)  # noqa: E731
    else:
        pj = next((j for j in journeys if (j.get("perf") or {}).get("metric") == jm and plat in j["platforms"]), None)
        if not pj:
            return run.perf({"metric": m, "status": "not-run", "reason":
                             f"no journey in e2e/journeys.json declares \"perf\": {{\"metric\": \"{jm}\"}} on {plat}"}, t0)
        collect = lambda: export_samples(pj, plat, dev, n, log)  # noqa: E731
    run.perf(perf.evaluate(m, profile, collect, pdata, record), t0, log)


def platform(run, args, plan, plat, cleanups, journeys, pdata, record):
    todo = [j for j, p in plan["runs"] if p == plat]
    metrics = [m for m in plan["perf"] if perf.METRICS[m]["platform"] == plat]
    on_dev = [m for m in metrics if perf.METRICS[m]["needs"] == "device"]
    on_build = [m for m in metrics if perf.METRICS[m]["needs"] == "build"]
    if not (todo or metrics):
        return
    if plat not in args.platforms:
        reason, on_build = f"excluded by --platform {args.platform}", []
    else:
        reason = "--skip-device" if args.skip_device else None
    no_maestro = None if shutil.which("maestro") else "maestro not installed"
    j_why = {j["id"]: None if j.get("kind") in ("xcuitest", "instrumented") else no_maestro for j in todo}
    m_why = {m: no_maestro if perf.METRICS[m].get("journey_metric") else None for m in on_dev}
    dev = app = None
    if not reason and not any(v is None for v in list(j_why.values()) + list(m_why.values())):
        reason = no_maestro  # nothing left to run on a device
    if (todo or on_dev) and not reason:
        dev, reason = (android_device if plat == "android" else ios_device)(
            cleanups, LOGS / f"device-{plat}.log", args.reuse_device)
    if dev or on_build:
        app = build(run, plat, dev, args.skip_build)
        if dev and not app:
            reason = "app build failed or missing"
        elif dev and run.check(f"install {plat}", install_cmd(plat, dev, app), f"install-{plat}.log", "setup",
                               300)["status"] == "fail":
            reason = "app install failed"
    for j in todo:
        if reason or j_why[j["id"]]:
            run.skip(check_name(j, plat), reason or j_why[j["id"]], "L3" if j.get("baseline") else "L2")
        else:
            journey(run, j, plat, dev, app)
    for m in on_dev:
        if reason or m_why[m]:
            run.perf({"metric": m, "status": "not-run", "reason": reason or m_why[m]}, time.time())
        else:
            perf_device(run, m, plat, dev, journeys, pdata, record)
    for m in [m for m in metrics if perf.METRICS[m]["needs"] == "build"]:
        t0 = time.time()
        if not app:
            run.perf({"metric": m, "status": "not-run", "reason": reason or "no built app"}, t0)
        else:
            run.perf(perf.evaluate(m, "build", lambda: perf.apk_values(app, m), pdata, record), t0)


def main():
    ap = argparse.ArgumentParser(prog="scripts/verify.sh", description="see e2e/verify.py")
    ap.add_argument("--tier", choices=("quick", "change", "release"), default=None)
    ap.add_argument("--all", action="store_true", help="= --tier release")
    ap.add_argument("--skip-device", action="store_true"); ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--base", default=None); ap.add_argument("--platform", default="android,ios")
    ap.add_argument("--reuse-device", action="store_true"); ap.add_argument("--rerun", action="store_true")
    ap.add_argument("--status", action="store_true"); ap.add_argument("--perf-record", action="store_true")
    ap.add_argument("--metrics", default=None, help="--perf-record only: comma-separated metric ids")
    args = ap.parse_args()
    if args.all and args.tier not in (None, "release"):
        ap.error("--all is --tier release")
    args.tier = "release" if args.all else args.tier or "change"
    args.base = args.base or ("origin/master" if sh(["git", "rev-parse", "-q", "--verify", "origin/master"])[0] == 0
                              else "master")
    args.platforms = [p for p in args.platform.split(",") if p]
    if set(args.platforms) - set(BOTH):
        ap.error("--platform takes android and/or ios")
    if args.metrics and not args.perf_record:
        ap.error("--metrics only applies to --perf-record")
    if args.status:
        return status(args)
    for k in ("MAESTRO_CLI_NO_ANALYTICS", "MAESTRO_DISABLE_UPDATE_CHECK", "MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED"):
        os.environ[k] = "1"
    edges, journeys = load_edges(), json.loads(JOURNEYS.read_text())
    if args.perf_record:
        wanted = args.metrics.split(",") if args.metrics else sorted(perf.METRICS)
        if set(wanted) - set(perf.METRICS):
            ap.error(f"--metrics takes {', '.join(sorted(perf.METRICS))}")
        plan = {"tier": "perf-record", "gradle": [], "edges": {}, "runs": [], "deferred": [], "uncovered": [],
                "notes": [], "perf": [m for m in wanted if perf.METRICS[m]["platform"] in args.platforms + ["jvm"]]}
    else:
        plan = select(args, edges, journeys)
    if plan is None:
        print(f"cannot resolve merge-base with '{args.base}'; pass --base <ref> or --all\nVERDICT: UNCOVERED")
        return 2
    ids = {e["id"] for e in edges}
    plan["notes"] += [f"journeys.json: {j['id']} covers unknown edge {c}"
                      for j in journeys for c in j["covers"] if c not in ids]
    if DRY:
        print(json.dumps({k: plan[k] for k in ("tier", "gradle", "edges", "perf", "deferred", "uncovered", "notes")},
                         indent=1))
        print("journeys:", [f"{j['id']}@{p}" for j, p in plan["runs"]], "\nDRY RUN: nothing executed, no verdict")
        return 0
    global LOGS
    started, tree = time.time(), rec.git_tree()
    run_dir = rec.new_run_dir(rec.head_short(), rec.is_dirty())
    LOGS = run_dir / "logs"
    run, cleanups, pdata = Run(), [], perf.load()
    run.uncovered += plan["uncovered"] + [f"{d}: not run in --tier quick (L1 only)" for d in plan["deferred"]]
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    try:
        for task in plan["gradle"]:
            need = GRADLE_PLATFORM.get(task)
            if need and need not in args.platforms:
                run.skip(f"gradle {task}", f"excluded by --platform {args.platform}", "L1")
            elif need == "ios" and sys.platform != "darwin":
                run.skip(f"gradle {task}", "needs a macOS host (Kotlin/Native iOS)", "L1")
            else:
                gradle(run, task, args.rerun)
        if "jvm_pipeline_ms" in plan["perf"]:
            perf_jvm(run, pdata, args.perf_record)
        for plat in BOTH:
            platform(run, args, plan, plat, cleanups, journeys, pdata, args.perf_record)
    finally:
        for fn in reversed(cleanups):
            fn()
    passed = {c["name"][7:] for c in run.checks if c["status"] == "pass" and c["name"].startswith("gradle ")}
    good_j = {c["journey"] for c in run.checks if c.get("journey") and c["status"] in ("pass", "flaky")}
    cover = {c: f"{j.get('kind', 'journey')} {j['id']}" for j in journeys if j["id"] in good_j for c in j["covers"]}
    for e in (e for e in edges if e["id"] in plan["edges"]):
        hows = {o: cover.get(e["id"]) or covered_in_process(e, [t for t in OWNER_TASKS.get(o, IN_PROCESS) if t in passed]) for o in plan["edges"][e["id"]]}
        run.coverage[e["id"]] = hows
        if not all(hows.values()):
            missing = ", ".join(o for o, h in hows.items() if not h)
            run.uncovered.append(f"edge {e['id']}: changed {missing} code has no passing journey or in-process test")
    verdict = ("FAIL" if any(c["status"] == "fail" for c in run.checks) else "UNCOVERED" if run.uncovered else "PASS")
    if args.perf_record:
        done = [c for c in run.checks if c["status"] == "recorded"]
        for c in done:
            perf.record(pdata, c, rec.head_short())
        if done:
            perf.save(pdata)
    return report(args, plan, run, verdict, run_dir, tree, started)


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


def status(args):
    got = changed_paths(args.base)
    if got is None:
        print(f"UNVERIFIED: cannot resolve merge-base with '{args.base}'\nrun: scripts/verify.sh --base <ref>")
        return 3
    mb, paths = got
    if needs_nothing(paths):
        print("VERIFIED: " + ("no changes vs " if not paths else "docs/assets-only diff vs ") + args.base +
              ": nothing to verify")
        return 0
    code, lines = rec.status(rec.git_tree(), mb, needs_nothing)
    print("\n".join(lines))
    return code


def fmt_tests(t):
    return f"{t['tests']} ({t['failures']} failed, {t['skipped']} skipped)" if t else ""


def report(args, plan, run, verdict, run_dir, tree, started):
    sha, dirty, tree_end = rec.head_short(), rec.is_dirty(), rec.git_tree()
    flaky = [c["name"] for c in run.checks if c["status"] == "flaky"]
    layers = {}
    for c in run.checks:
        n = layers.setdefault(c["layer"], {})
        n[c["status"]] = n.get(c["status"], 0) + 1
    for d in plan["deferred"]:
        n = layers.setdefault("L4" if d.startswith("perf ") else "L2/L3", {})
        n["deferred"] = n.get("deferred", 0) + 1
    sel = {"mode": "perf-record" if args.perf_record else "verify", "tier": plan["tier"],
           "base": "--all" if args.tier == "release" else args.base, "merge_base": plan.get("merge_base"),
           "platforms": args.platforms, "skip_device": args.skip_device, "skip_build": args.skip_build,
           "reuse_device": args.reuse_device, "rerun": args.rerun, "metrics": args.metrics}
    data = {"run": run_dir.name, "sha": sha, "dirty": dirty, "tree": tree, "tree_end": tree_end,
            "base": sel["base"], "verdict": verdict, "selection": sel,
            "started": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(started)),
            "duration_s": round(time.time() - started, 1),
            "changed_files": len(plan["paths"]) if "paths" in plan else "all",
            "selected": {"gradle": plan["gradle"], "edges": plan["edges"], "perf": plan["perf"],
                         "journeys": [f"{j['id']}@{p}" for j, p in plan["runs"]], "deferred": plan["deferred"]},
            "layers": layers, "checks": run.checks, "edge_coverage": run.coverage, "flaky": flaky,
            "uncovered": run.uncovered, "notes": plan["notes"]}
    rel = run_dir.relative_to(ROOT)
    md = [f"# verify {run_dir.name}: {verdict}", "",
          f"tier: {plan['tier']} · base: {data['base']} · changed files: {data['changed_files']} · "
          f"affected edges: {len(plan['edges'])} · tree: {(tree or '?')[:12]}"
          + ("" if tree == tree_end else " (changed during the run)"),
          "layers: " + (" · ".join(f"{k} " + ", ".join(f"{v} {s}" for s, v in sorted(n.items()))
                                   for k, n in sorted(layers.items())) or "nothing ran"), ""]
    md += [f"- note: {n}" for n in plan["notes"]]
    md += ["", "| layer | check | status | executed | tests | time | log / reason |", "|---|---|---|---|---|---|---|"]
    md += [f"| {c['layer']} | {c['name']} | {c['status']} | {c.get('execution', '')} | {fmt_tests(c.get('tests'))} | "
           f"{c.get('duration_s', '')} | {c.get('reason') or c.get('log', '')} |" for c in run.checks]
    pc = [c for c in run.checks if c["layer"] == "L4" and "median" in c]
    if pc:
        md += ["", "| metric | profile | median | spread | baseline | threshold | status |", "|---|---|---|---|---|---|---|"]
        md += [f"| {c['metric']} | {c['profile']} | {c['median']} | {c['spread']} | {c.get('baseline', '')} | "
               f"{c.get('threshold', '')} | {c['status']} |" for c in pc]
    md += ["", f"flaky ({len(flaky)}):"] + [f"- {f}" for f in flaky]
    md += ["", f"uncovered ({len(run.uncovered)}):"] + [f"- {u}" for u in run.uncovered]
    md += ["", f"report: {rel}/report.json"]
    rec.write(run_dir, data, "\n".join(md) + "\n")
    if args.perf_record:
        done = [c["metric"] for c in run.checks if c["status"] == "recorded"]
        print("\n".join(md) + f"\nPERF-RECORD: {len(done)} recorded ({', '.join(done) or 'none'}), "
              f"{len(run.uncovered)} not measured -> {perf.baseline_path()}")
        return 0 if done and not run.uncovered and verdict != "FAIL" else 2
    print("\n".join(md) + f"\nVERDICT: {verdict}")
    return {"PASS": 0, "FAIL": 1, "UNCOVERED": 2}[verdict]


if __name__ == "__main__":
    sys.exit(main())
