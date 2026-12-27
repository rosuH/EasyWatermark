#!/usr/bin/env python3
"""One-command verification gate. Run through scripts/verify.sh; prints one verdict.

usage: scripts/verify.sh [--tier quick|change|merge|release] [--all] [--platform android,ios,desktop]
                         [--skip-device] [--skip-build] [--reuse-device] [--rerun] [--serial] [--base REF]
       scripts/verify.sh --status       is the current tree verified? no builds, < 2 s. exit 0 yes, 3 no
                                        with --tier merge: and are its device timings measured too?
       scripts/verify.sh --perf-record [--platform ..] [--metrics a,b]    re-record L4 baselines (explicit only)
exit:  0 PASS, 1 FAIL, 2 UNCOVERED (3: --status unverified).  VERIFY_DRY_RUN=1 prints the plan, runs nothing.

Layers (every check in the report names one; build/install steps are "setup"):
  L1 in-process   Gradle unit / desktop tests, Roborazzi compare; for a change in e2e/ the gate's own unit tests
                  (e2e/run_tests.py).
  L2 device       Maestro journeys and platform tests from e2e/journeys.json on the gate's own devices; on
                  desktop, the :desktopApp shell's --headless run plus the export check (host, no device).
  L3 released     journeys with "baseline": the released build first, then the current one over it.
  L4 performance  gross-regression tripwire against recorded baselines (e2e/perf/verify_perf.py).
Tiers:
  quick    L1 + the diff's droidsim entries, no emulator or simulator. Whatever else the diff needs is listed
           UNCOVERED, so never a PASS then.
  change   (default) L1 + the diff's L2/L3 journeys (droidsim and vphone entries first, before the emulator and the
           simulator boot) + the L4 metrics whose PERF_RULES match the diff and that need no device. The device timings
           (cold start, export) are deferred: the report names them, and they do not change the verdict.
  merge    change + those timings; run it once, before the merge. On a tree that a PASS run covers (see Records) it
           runs only the timings that are still owed, or ends at once with PASS when there are none; --rerun runs all.
           A changed e2e/ file that a "perf" entry uses owes the metrics of that entry.
  release  (= --all) every check on every platform, including journeys marked "tier": "release"; droidsim entries run on
           droidsim and on the emulator, vphone entries on vphone and on the simulator. With desktop in --platform
           also the gate's own unit tests.
--rerun forces the selected Gradle test tasks to execute (default: up-to-date / from-cache is accepted
and reported as such per task, with the test counts from build/test-results; a cached test task that left
no JUnit XML is executed again, since its XML is the coverage evidence).

Order: Gradle tests and the JVM metric; then every build (Android app and test APK; the iOS app for vphone, signed, and
for the simulator; UI tests), the size metrics and the desktop check; then two lanes at the same time, Android
(droidsim, then the emulator) and iOS (vphone, then the simulator); then the timings on a device, one platform at a
time. Nothing is built once a lane runs. A lane with nothing to run does not start. --serial runs the iOS lane after the
Android lane (debugging, weak machines).
A signal, or an exception in a lane, ends both lanes: child processes are killed, devices stopped, locks freed.

Devices: its own only by default (Maestro clearState wipes app data): AVD EWM_API35 on port 5584
(read-only; booted and killed by verify unless already up) and the simulator EWM-Verify (created,
booted and shut down unless already booted). --reuse-device runs on the first already-booted
emulator / simulator instead, whoever owns it.
Runs on one machine share these devices, so they queue: one lock each for android, ios, droidsim and vphone-<machine>
(flock on <VERIFY_LOCK_DIR>/<name>.lock; the kernel drops it when its run dies). A run builds first (the first iOS run on
a machine takes the lock before that too, just to create the simulator). Each lane holds a lock only while it uses the
device, cleanup included, never two, and prints who has the one it waits for. After
VERIFY_DEVICE_WAIT that device's checks are UNCOVERED (droidsim, vphone: as when it is not installed). --reuse-device takes
the same locks, but they do not keep the owner of a reused device away. --status, dry runs, --skip-device and
platforms with nothing to run on a device take none.
droidsim (ADR-0049; `android apksim`, Android 17, runs only our own app): its own port 5611 and instance
ewm-verify, a new instance per attempt, stopped and removed at the end. Entries opt in with "device":
"droidsim". When it is not installed (never downloaded) or does not start (one retry), they run on the
emulator and the report gives the reason; in quick they are UNCOVERED. A test that fails there (after the
one retry, on droidsim) is a FAIL and is not run on the emulator to get a pass. --skip-device skips it too.
vphone (ADR-0053; a virtual iPhone with real iOS, runs the device build): its own machine ewm-verify, reverted to
its snapshot (both fixtures in Photos, app never opened) and stopped at the end; cloned from a machine template on
disk when it is missing. iOS journeys opt in with "device": "vphone"; e2e/vphone.py runs their flow files there.
When vphone or the template is not on disk (never downloaded), another run holds the machine for longer than
VERIFY_DEVICE_WAIT, or it was started by hand or does not start (one retry), they run on the simulator and the report
gives the reason. The simulator's app is built before the lanes for that case too. A journey that fails there (after the
one retry, on the machine as in its snapshot) is a FAIL and is not run on the simulator to get a pass. quick does not
use it.
Changed files = commits since merge-base(REF, HEAD) + index + working tree + untracked. Default REF:
origin/master if that ref exists locally, else master (never fetched; no network).
Env: VERIFY_GRADLEW (wrapper path), VERIFY_BOOT_TIMEOUT (s, default 300), VERIFY_GRADLE_LOCK (file:
serialise Gradle / xcodebuild with lockf/flock), VERIFY_EMULATOR_ARGS (extra emulator flags, CI),
VERIFY_DROIDSIM_PORT (default 5611), VERIFY_DROIDSIM_TIMEOUT (s per start, default 30),
VERIFY_VPHONE_MACHINE (default ewm-verify), VERIFY_VPHONE_TIMEOUT (s per start, default 60),
VERIFY_DEVICE_WAIT (longest wait per device lock, s, default 3600; 0 = do not wait), VERIFY_LOCK_DIR (default
~/.cache/easywatermark-verify),
VERIFY_PERF_SAMPLES / VERIFY_PERF_BASELINE / VERIFY_PERF_HOST (see e2e/perf/verify_perf.py).

  PASS       everything the diff needs ran and passed (flaky = passed on the one retry; listed).
  FAIL       an executed check failed (journeys after one retry, perf after one re-measure).
  UNCOVERED  nothing failed, but something the diff needs was not asserted. Every such item is listed.

Records: build/verify/runs/<UTC time>-<sha>[-dirty]/{report.json, summary.md, logs/} (newest 20 kept)
and build/verify/latest.{json,md}. --status: VERIFIED when the diff needs no checks, or a PASS run
(full build, same base, tree unchanged while it ran) has this tree's stamp or differs from it only in
docs/assets paths; with --tier merge, such runs must also have measured the diff's device timings. See
e2e/verify_record.py.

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
                                                xcodebuild, -only-testing:<target>, on the gate's
                                                simulator (ios only; no maestro needed)
   "kind": "desktop-headless"                  optional, platforms ["desktop"]: `:desktopApp:run --args='--headless
                                                <e2e/fixtures/ewm-e2e-fixture.jpg> <out>/export.jpg'` (Main.kt), then
                                                check_export.py desktop <out> (with exportCheck); runs on the host,
                                                also under --skip-device; one attempt
   "kind": "instrumented", "target": "me.rosuh.easywatermark.ui.XTest[#method]"
                                                optional, instead of flow: an Android instrumented
                                                test (app/src/androidTest) on the gate's emulator:
                                                :app:assembleDebugAndroidTest, install, pm clear, then
                                                am instrument -e class <target> (android only; no maestro).
                                                A list of targets runs in one go; each class must run a test
   "device": "droidsim",                        optional, instrumented only: run on droidsim (see Devices)
   "device": "vphone",                          optional, Maestro flows without "baseline": the iOS run is on vphone
                                                (see Devices), entered after five passes in a row there (ADR-0053-D9)
   "paths": ["app/src/main/*/render/*"],        optional, instrumented only: changed paths (globs as in RULES)
                                                that also select the entry: the code it checks, test helpers
   "perf": {"metric": "export_ms",              optional; L4 export_ms samples come from this journey:
            "from": {"command": "tapOnElement", "contains": "sharedComposeExportPrimary"},
            "to": {"command": "assertConditionCommand", "contains": "sharedComposeExportCounts"}}}
                                                start of `from` to end of `to` in Maestro's commands.json
A journey is selected (tier permitting) when release, when a changed path selects all journeys (build files),
when its covers intersect the affected edges or its tags meet the diff's TAG_RULES, or when it is an
instrumented entry and one of its test sources or "paths" changed; it runs on its platforms that the diff
touches. Other app/src/androidTest changes are UNCOVERED: verify runs only registered classes.
Narrower (0048-D10; the report has one note for each):
  shared UI page  (PAGES) the page's edges, those of the pages that import it, and journey pick-edit-export.
  e2e/ file       the journeys that use it, on all their platforms; journeys.json: the entries that differ from the
                  merge base; the runner (RUNNER): one journey for each way to run one, for vphone.py only on vphone;
                  NO_JOURNEY: none. A file with no known user: every journey. Markdown: nothing.
  translation     values-<language>/strings.xml: the Gradle tasks only.

Edges: an edge is affected when a changed path's owners (RULES) meet its map.yaml owners. For
each such owner it is covered by a passing journey that lists it in covers (platform-shell owners app,
app/session, iosApp, desktopApp: only a journey on their own platform, OWNER_PLATFORM), or by one of its
L0/L1 refs (Class.method) that has a passed, non-skipped <testcase> in this run's JUnit XML
(build/test-results/<task>/) of a Gradle test task that compiles that owner's code (OWNER_TASKS, narrowed
per path by RULES "credit"). The XML is read right after the task ran and counts only when the task
executed, was up-to-date or came from the build cache (SKIPPED / NO-SOURCE / failed: no evidence).
Anything else is UNCOVERED, with the refs and what their results said.
"""
import argparse, ast, copy, fnmatch, functools, glob, json, os, re, shutil, signal, sys, threading, time, traceback
from functools import partial
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
_HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(_HERE), str(_HERE / "perf")]  # python3 -I does not add the script dir
from verify_lib import (APP_IDS, ROOT, Droidsim, Stopped, android_device, install_cmd, ios_device,  # noqa: E402
                        lock_device, locked, sh, sim_to_build_for, stop_children, task_outcomes, test_counts, test_results,
                        uninstall_cmd, unwind, use_adb)
import verify_perf as perf  # noqa: E402
import verify_record as rec  # noqa: E402
import vphone  # noqa: E402

MAP, JOURNEYS = ROOT / "docs/testmap/map.yaml", ROOT / "e2e/journeys.json"
BOTH, SHARED_NON_UI = ["android", "ios"], ["shared/session", "shared/domain", "shared/font"]  # BOTH: device platforms
PLATFORMS = BOTH + ["desktop"]  # desktop: host-side checks of the :desktopApp shell, no device
NONE = {}
# Changed path -> what it needs. First matching glob wins (fnmatch: * also crosses /).
# gradle: desktop = :shared:desktopTest + Roborazzi, app = :app:testDebugUnitTest, ios = :shared:iosSimulatorArm64Test,
# desktopApp = :desktopApp:test (compiles the desktop shell). "credit": owner -> the in-process tasks that may
# cover that owner's edges for this path (default OWNER_TASKS); several paths: only tasks every one allows.
RULES = [(g, NONE) for g in (
    "*.md", "docs/*", "fastlane/*", "static/*", "captures/*", "skills/*", ".agents/*", ".claude/*", ".argent/*",
    "goldie/*", "goldie-play/*", ".github/*", "scripts/*", ".idea/*", ".impeccable/*", "sample-images/*", "tools/*",
    "LICENSE", "skills-lock.json", ".gitignore")] + [
    ("e2e/*", {"gate": True}),  # the gate's own unit tests, and the journeys journey_users() names
    ("shared/src/commonMain/*/ui/*", {"gradle": ["desktop", "app", "ios", "desktopApp"], "platforms": PLATFORMS,
                                      "owners": ["shared/ui"]}),
    ("shared/src/commonMain/*", {"gradle": ["desktop", "app", "ios", "desktopApp"], "platforms": PLATFORMS,
                                 "owners": SHARED_NON_UI}),
    ("shared/src/androidMain/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    # :shared:desktopTest compiles desktopMain, so its tests may cover desktopApp-owned edges for this path only.
    ("shared/src/desktopMain/*", {"gradle": ["desktop", "desktopApp"], "platforms": ["desktop"], "owners": ["desktopApp"],
                                  "credit": {"desktopApp": [":shared:desktopTest", ":desktopApp:test"]}}),
    ("shared/src/iosMain/*", {"gradle": ["ios"], "platforms": ["ios"], "owners": ["iosApp"]}),
    ("shared/src/iosTest/*", {"gradle": ["ios"]}),
    ("shared/src/*Test/*", {"gradle": ["desktop", "app"]}),
    ("app/src/androidTest/*", {"uncovered": "instrumented tests are run only as \"kind\": \"instrumented\" entries of "
                                            "e2e/journeys.json; this class is not one"}),
    ("app/src/test*", {"gradle": ["app"]}),
    ("app/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app", "app/session"]}),
    ("cmonet/*", {"gradle": ["app"], "platforms": ["android"], "owners": ["app"]}),
    ("desktopApp/*", {"gradle": ["desktopApp"], "platforms": ["desktop"], "owners": ["desktopApp"]}),
    ("iosApp/*", {"gradle": ["ios"], "platforms": ["ios"], "owners": ["iosApp"]}),
    ("*", {"gradle": ["desktop", "app", "ios", "desktopApp"], "platforms": PLATFORMS, "journeys": "all"}),  # build files
]
# Shared UI pages (0048-D10): page -> (its files under UI, the map.yaml edges that show it). A change inside a page
# affects these edges, those of the pages that import it (page_users), and runs CORE; not every shared/ui edge. Only
# for code that nothing but its hosts uses: a file in no page (theme, icons, kit, hosts) affects every shared/ui edge.
UI, CORE = "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/", "pick-edit-export"
PAGES = {
    "about": (["about/*"], ["launch-to-about", "editor-to-about", "about-in-app-gallery", "about-to-open-source",
                            "about-wallpaper", "about-bounds"]),
    "gallery": (["Gallery*.kt"], ["launch-to-gallery"]),
    "recovery": (["RecoveryScreen.kt"], ["android-crash-recovery"]),
    "export": (["export/*"], ["editor-to-save-export-sheet", "export-save-success", "export-system-share",
                              "export-failure-recovery", "export-format-jpeg-png", "export-cancel",
                              "editor-style-then-export"]),
    # No edge of its own. The first one's in-process test drags the Size and Opacity sliders and then exports; the iOS
    # journey of the second one moves the Size slider too.
    "adjust": (["editor/tools/adjust/*"], ["editor-style-then-export", "editor-preview-gestures"]),
    "color": (["editor/tools/color/*"], ["editor-to-custom-color-sheet", "editor-style-then-export"]),
    "content": (["editor/tools/content/*"], ["editor-to-template-sheet", "editor-to-text-edit-sheet",
                                             "editor-style-then-export"]),
    "font": (["editor/tools/font/*", "Font*.kt"], ["editor-typeface-style", "editor-font-system-select-export"]),
    "sticker": (["editor/tools/sticker/*"], ["editor-to-icon-picker"]),
    "tile": (["editor/tools/tile/*"], ["editor-tile-mode-clamp", "editor-clamp-drag"]),
}
# Translated strings need only their rule's Gradle tasks: the flows run in English. A language, with a region or a script
# at most; values-night, values-v31, values-sw600dp and values-car (a UI mode) are not languages.
TRANSLATION = re.compile(r"(shared/src/commonMain/composeResources|app/src/main/res)/values-(?!car/)"
                         r"([a-z]{2,3}(-r[A-Z]{2})?|b(\+\w+)+)/strings\.xml")
# e2e/ files that say how a journey runs, not what one does; and those that no journey runs through.
VPHONE = "e2e/vphone.py"
RUNNER = ("e2e/verify.py", "e2e/verify_lib.py", "e2e/run_journey.py", VPHONE)
NO_JOURNEY = ("e2e/verify_record.py", "e2e/run_tests.py", "e2e/test_*.py", "e2e/perf/*")
# Changed path -> journey tags it selects (L3 upgrade journeys). Every matching glob applies.
TAG_RULES = [(g, ["upgrade"]) for g in (
    "shared/src/*/data/*", "shared/schemas/*", "app/schemas/*", "*Migration*", "*DataStore*", "*/db/*",
    "shared/src/commonMain/*/ProductVersion.kt")]
GRADLE = {"desktop": [":shared:desktopTest", ":shared:verifyRoborazziDesktop"], "app": [":app:testDebugUnitTest"],
          "ios": [":shared:iosSimulatorArm64Test"],  # ios: K/N tests on the host, no booted simulator; macOS only
          "desktopApp": [":desktopApp:test"]}
GRADLE_PLATFORM = {":shared:iosSimulatorArm64Test": "ios"}  # L1 tasks that need that platform's toolchain
# macOS major version shared/src/desktopTest/roborazzi was recorded on; change it when re-recording the goldens.
GOLDEN_MACOS = "27"
TEST_TASK = {":shared:verifyRoborazziDesktop": ":shared:desktopTest"}  # whose test results a check reports
# In-process tests only cover changed code they compile: platform-shell owners need their own task.
# Anything not listed (shared/*) may be covered by any of them. A ref counts only with a passed, non-skipped
# <testcase> in that task's JUnit XML from this run (executed, or up-to-date / from-cache with its outputs).
IN_PROCESS = [":shared:desktopTest", ":app:testDebugUnitTest", ":shared:iosSimulatorArm64Test", ":desktopApp:test"]
OWNER_TASKS = {"app": [":app:testDebugUnitTest"], "app/session": [":app:testDebugUnitTest"], "iosApp": [],
               "desktopApp": [":desktopApp:test"]}
# Platform-shell owners are covered only by a journey on their own platform; shared owners by any.
OWNER_PLATFORM = {"app": "android", "app/session": "android", "iosApp": "ios", "desktopApp": "desktop"}
EVIDENCE = ("executed", "up-to-date", "from-cache")  # task outcomes whose result XML belongs to this tree
KINDS = ("xcuitest", "instrumented", "desktop-headless")  # manifest entries that are not Maestro flows
DESKTOP_FIXTURE = ROOT / "e2e/fixtures/ewm-e2e-fixture.jpg"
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
            if cur["cases"] and k in ("layer", "ref", "platform"):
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


def targets(j):
    """The entry's targets as a list ("target" is one, or a list of them)."""
    t = j.get("target") or []
    return [t] if isinstance(t, str) else t


def instrumented_match(j, path):
    """Does this changed path select the instrumented entry: one of its test sources, or its "paths"?"""
    return j.get("kind") == "instrumented" and (
        any(path == f"app/src/androidTest/java/{t.partition('#')[0].replace('.', '/')}.kt" for t in targets(j))
        or any(fnmatch.fnmatch(path, g) for g in j.get("paths", [])))


def on_droidsim(j, plat="android"):
    return plat == "android" and j.get("kind") == "instrumented" and j.get("device") == "droidsim"


def on_vphone(j, plat):
    return plat == "ios" and j.get("device") == "vphone" and not j.get("kind") and not j.get("baseline")


def page_of(path):
    return next((n for n, (globs, _) in PAGES.items() if any(fnmatch.fnmatch(path, UI + g) for g in globs)), None)


def page_users(page):
    """The page, then every page with a file that imports it, directly or through another page. From the import lines."""
    imports, out = {}, [page]
    for f in sorted((ROOT / UI).rglob("*.kt")):
        user = page_of(f.relative_to(ROOT).as_posix())
        if user:
            imports.setdefault(user, set()).update(re.findall(r"^import ([\w.]+)", f.read_text(errors="ignore"), re.M))
    for p in out:
        names = tuple((UI.partition("/kotlin/")[2] + g.partition("*")[0].removesuffix(".kt")).replace("/", ".")
                      for g in PAGES[p][0])
        out += [q for q, used in imports.items() if q not in out and any(
            i.startswith(names) or i.endswith(".") and any(n.startswith(i) for n in names) for i in used)]  # "a.b." is a.b.*
    return out


@functools.lru_cache(None)
def e2e_refs(rel):
    """The e2e/ files this one names: a flow's relative paths (runFlow, its file: form, runScript), a script's imports
    and the file names among its strings."""
    path, files = ROOT / rel, sorted(p.relative_to(ROOT).as_posix() for p in (ROOT / "e2e").rglob("*") if p.is_file())
    if not path.is_file() or path.suffix not in (".yaml", ".yml", ".py"):
        return []
    text = path.read_text(errors="ignore")
    if path.suffix != ".py":
        words = re.findall(r"[\w./-]+\.\w+", re.sub(r"^\s*#.*", "", text, flags=re.M))
        named = {os.path.normpath(f"{os.path.dirname(rel)}/{w}") for w in words}
        return [f for f in files if f in named]
    try:
        nodes = list(ast.walk(ast.parse(text)))
    except SyntaxError:
        return []
    named = {f"{a.name}.py" for n in nodes if isinstance(n, ast.Import) for a in n.names} \
        | {f"{n.module}.py" for n in nodes if isinstance(n, ast.ImportFrom)} \
        | {n.value.rpartition("/")[2] for n in nodes if isinstance(n, ast.Constant) and isinstance(n.value, str)}
    return [f for f in files if os.path.basename(f) in named]


def journey_files(j):
    """Every e2e/ file the entry uses, without the runner's own, which scripts import."""
    out = [j[k] for k in ("flow", "baselineFlow", "setup") if j.get(k)] \
        + ["e2e/check_export.py"] * bool(j.get("exportCheck")) \
        + [DESKTOP_FIXTURE.relative_to(ROOT).as_posix()] * (j.get("kind") == "desktop-headless")
    for f in out:
        out += [r for r in e2e_refs(f) if r not in out and r not in RUNNER]
    return out


def runner_sample(journeys, wanted=lambda j, p: True):
    """(journey, platform) pairs, one for each way the runner can run a wanted pair: as few entries as possible, then the
    ones with the fewest flow steps or test classes, then manifest order."""
    ways, out = {}, set()
    for j in (j for j in journeys if j.get("tier") != "release"):
        for p in filter(partial(wanted, j), j["platforms"]):
            way = (p, j.get("kind"), on_droidsim(j, p), on_vphone(j, p),
                   *(bool(j.get(k)) for k in ("baseline", "exportCheck", "setup")))
            ways.setdefault(way, []).append(j)

    def cost(j):
        steps = sum(len(re.findall(r"^\s*- ", (ROOT / f).read_text(errors="ignore"), re.M))
                    for f in journey_files(j) if f.endswith(".yaml") and (ROOT / f).is_file())
        return -sum(j in js for js in ways.values()), steps + len(targets(j)), journeys.index(j)
    while ways:
        j = min((j for js in ways.values() for j in js), key=cost)
        out |= {(j["id"], way[0]) for way, js in ways.items() if j in js}
        ways = {way: js for way, js in ways.items() if j not in js}
    return out


def journey_users(path, journeys, base):
    """(the (journey id, platform) pairs a changed e2e/ file selects; why, for the report)."""
    def pairs(js):
        return {(j["id"], p) for j in js for p in j["platforms"]}
    if any(fnmatch.fnmatch(path, g) for g in NO_JOURNEY):
        return set(), "no journey"
    if path in RUNNER:
        on = " on vphone" if path == VPHONE else ""
        out = runner_sample(journeys, on_vphone) if on else runner_sample(journeys)
        return out, f"one journey for each way to run one{on}: " + (", ".join(sorted(f"{j}@{p}" for j, p in out)) or "none")
    if path == JOURNEYS.relative_to(ROOT).as_posix():
        try:
            old = {j["id"]: j for j in json.loads(sh(["git", "show", f"{base}:{path}"])[1])}
        except (ValueError, TypeError, KeyError):
            return pairs(journeys), "every journey (no readable version in the merge base)"
        js, why = [j for j in journeys if old.get(j["id"]) != j], "entries added or changed"
    else:
        js, why = [j for j in journeys if path in journey_files(j)], "journeys that use it"
        if not js:
            return pairs(journeys), "every journey (no known user)"
    return pairs(js), f"{why}: {', '.join(j['id'] for j in js) or 'none'}"


def fed_metrics(pairs, journeys):
    """The metrics whose samples come from these (journey id, platform) pairs: the entry has "perf"."""
    fed = {((j.get("perf") or {}).get("metric"), p) for j in journeys for p in j["platforms"] if (j["id"], p) in pairs}
    return {m for m, d in perf.METRICS.items() if "journey_metric" in d and (d["journey_metric"], d["platform"]) in fed}


def classify(paths, journeys=(), base=None):
    """What the changed paths need. The journeys, and the metrics they feed, only with the manifest and the merge base."""
    need = {"gradle": set(), "platforms": set(), "owners": set(), "all_j": False, "skipped": {}, "entries": set(),
            "tags": set(), "perf": set(), "credit": {}, "gate": False, "pairs": set(), "notes": [],
            "pages": set(), "translated": 0}
    for p in paths:
        g, eff = next((g, e) for g, e in RULES if fnmatch.fnmatch(p, g))
        if TRANSLATION.fullmatch(p):
            need["gradle"].update(eff["gradle"]); need["translated"] += 1
            continue
        if eff is not NONE:
            need["perf"].update(perf.selected([p], fnmatch.fnmatch))
        need["tags"].update(t for g, ts in TAG_RULES if fnmatch.fnmatch(p, g) for t in ts)
        own = [j["id"] for j in journeys if instrumented_match(j, p)]
        if own:
            need["platforms"].add("android"); need["entries"].update(own)
            if p.startswith("app/src/androidTest/"):  # only its entries need it; product paths also follow RULES
                continue
        need["gradle"].update(eff.get("gradle", [])); need["platforms"].update(eff.get("platforms", []))
        need["all_j"] |= eff.get("journeys") == "all"
        if "gate" in eff:
            need["gate"] = True
            users, why = journey_users(p, journeys, base) if journeys else (set(), "no journey")
            need["pairs"] |= users; need["notes"].append(f"{p}: {why}")
            need["perf"] |= fed_metrics(users, journeys) if p != VPHONE else set()  # no timing runs on vphone
        if page_of(p):
            need["pages"].add(page_of(p))
        else:
            need["owners"].update(eff.get("owners", []))
        for o in eff.get("owners", []):
            ok = set(eff.get("credit", {}).get(o) or OWNER_TASKS.get(o, IN_PROCESS))
            need["credit"][o] = need["credit"].get(o, ok) & ok
        if "uncovered" in eff:
            need["skipped"][g] = need["skipped"].get(g, 0) + 1
    return need


def needs_nothing(paths):
    n = classify(paths)
    return not (n["gradle"] or n["platforms"] or n["skipped"] or n["tags"] or n["perf"] or n["gate"])


def select(args, edges, journeys):
    plan = {"tier": args.tier, "gradle": [], "edges": {}, "runs": [], "perf": [], "deferred": [], "uncovered": [],
            "notes": [], "credit": {}, "gate_tests": False}
    page_edges, pairs = set(), set()  # what a change in a page affects; (journey id, platform) selected as such
    if args.tier == "release":
        need = {"gradle": set(GRADLE), "platforms": set(PLATFORMS), "all_j": True, "tags": set(),
                "perf": sorted(perf.METRICS)}
        plan["gate_tests"] = "desktop" in args.platforms  # host checks: not in the nightly jobs, one device platform each
        plan["edges"] = {e["id"]: e["owners"] for e in edges}
    else:
        got = changed_paths(args.base)
        if got is None:
            return None
        plan["merge_base"], plan["paths"] = got
        need = classify(plan["paths"], journeys, plan["merge_base"])
        pairs = need["pairs"]
        plan["uncovered"] = [f"{g} ({n} changed): {dict(RULES)[g]['uncovered']}" for g, n in need["skipped"].items()]
        plan["gate_tests"] = need["gate"]
        for page in sorted(need["pages"]):
            users = page_users(page)
            ids = [e["id"] for e in edges if any(e["id"] in PAGES[u][1] for u in users)]
            page_edges.update(ids); pairs.update((CORE, p) for p in PLATFORMS)
            plan["notes"].append(f"shared UI page {page}" + (f" (imported by {', '.join(users[1:])})" if users[1:] else "")
                                 + f": edges {', '.join(ids)}, and journey {CORE}")
        plan["notes"] += need["notes"]
        if need["translated"]:
            plan["notes"].append(f"translated strings, {need['translated']} changed: in-process checks only")
        hit = {e["id"]: sorted((need["owners"] | ({"shared/ui"} if e["id"] in page_edges else set())) & set(e["owners"]))
               for e in edges}
        plan["edges"] = {k: v for k, v in hit.items() if v}
        plan["credit"] = {o: [t for t in IN_PROCESS if t in ts] for o, ts in need["credit"].items()}
        if not plan["paths"]:
            plan["notes"].append("no changes vs base: nothing to verify")
        elif needs_nothing(plan["paths"]):
            plan["notes"].append("docs/assets-only diff: no checks needed")
    plan["gradle"] = [t for k in GRADLE if k in need["gradle"] for t in GRADLE[k]]
    for j in journeys:
        wide = (need["all_j"] or set(j["covers"]) & set(plan["edges"]) or set(j.get("tags", [])) & need["tags"]
                or j["id"] in need.get("entries", ()))
        runs = [(j, p) for p in PLATFORMS if p in j["platforms"]
                and (wide and p in need["platforms"] or (j["id"], p) in pairs)]
        if runs and j.get("tier", "change") == "release" and args.tier != "release":
            plan["notes"].append(f"journey {j['id']} runs only in --tier release"); continue
        plan["runs"] += runs
    plan["perf"] = sorted(need["perf"])
    if args.tier == "change":
        plan["deferred"] = [f"perf {m}" for m in device_timings(plan["perf"])]
        plan["perf"] = [m for m in plan["perf"] if f"perf {m}" not in plan["deferred"]]
    elif args.tier == "quick":
        plan["deferred"] = [f"journey {j['id']}@{p}" for j, p in plan["runs"] if not on_droidsim(j, p)] \
            + [f"perf {m}" for m in plan["perf"]]
        plan["runs"], plan["perf"] = [(j, p) for j, p in plan["runs"] if on_droidsim(j, p)], []
    return plan


def device_timings(metrics):
    return [m for m in metrics if perf.METRICS[m]["needs"] == "device"]


def reuse(plan, tree):
    """--tier merge on a tree (its stamp) that earlier runs cover: only the device timings they owe stay in the plan."""
    runs = list(rec.covering_runs(tree, plan["merge_base"], needs_nothing))
    if runs:
        owed = rec.owed_timings(device_timings(plan["perf"]), runs)
        plan.update(gate_tests=False, gradle=[], edges={}, runs=[], uncovered=[], perf=owed, reused=runs[0][0], notes=[
            f"{runs[0][2]}; " + (f"only its owed device timings run: {', '.join(owed)}" if owed else
                                 "no device timing is owed")])


class Run:
    def __init__(self):
        self.checks, self.uncovered, self.coverage = [], [], {}
        self.apps, self.test_apk, self.ui_tests = {}, None, False  # prepare() builds them; the lanes only read them
        self.gaps = {}  # platform -> why its emulator / simulator cannot be used, or None
        self.test_apk_on = set()  # devices that have the test APK
        self.done = set()  # (journey id, platform) that droidsim or vphone settled: no emulator / simulator for them
        self.fallback = self.no_vphone = None  # why droidsim / vphone was not used
        self.waits = []  # device locks this run had to wait for
        self.results = {}  # in-process test task -> test_results() read right after it ran (later runs overwrite XML)

    def part(self):
        """This run for one lane: with lists of its own, which join() adds in a fixed order whichever lane was faster."""
        p = copy.copy(self)
        p.checks, p.uncovered, p.waits = [], [], []
        return p

    def join(self, part):
        self.checks += part.checks; self.uncovered += part.uncovered; self.waits += part.waits
        self.fallback, self.no_vphone = self.fallback or part.fallback, self.no_vphone or part.no_vphone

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


def golden_host_gap():
    """Why this host cannot compare the Roborazzi goldens, or None (also when its macOS version is unknown)."""
    if sys.platform != "darwin":
        return "goldens are recorded on macOS (host fonts)"
    rc, out = sh(["sw_vers", "-productVersion"], timeout=30)  # platform.mac_ver() says 10.16 on some Pythons
    major = out.strip().partition(".")[0]
    if rc == 0 and major.isdigit() and major != GOLDEN_MACOS:
        return f"goldens are recorded on macOS {GOLDEN_MACOS}, this host is macOS {out.strip()} (text edges differ)"
    return None


def gate_tests(run):
    """The gate's own unit tests (e2e/run_tests.py), one check whatever their number."""
    if sys.platform != "darwin":
        return run.skip("gate unit tests", "need a macOS host (sips)", "L1")
    c = run.check("gate unit tests", [sys.executable, "-I", str(_HERE / "run_tests.py")], "gate-tests.log", "L1", 1800)
    text = (ROOT / c["log"]).read_text(errors="ignore")
    n = re.search(r"^GATE TESTS: (\d+) run, (\d+) failed, (\d+) skipped", text, re.M)
    if n:
        c["tests"] = dict(zip(("tests", "failures", "skipped"), map(int, n.groups())))


def gradle(run, task, rerun):
    test_task, t0 = TEST_TASK.get(task, task), time.time() - 1
    c = run.check(f"gradle {task}", gradle_cmd(list(dict.fromkeys([task, test_task] if rerun else [task])), rerun),
                  f"gradle{task.replace(':', '-')}.log", "L1")
    log = ROOT / c["log"]
    text = log.read_text(errors="ignore")
    if c["status"] == "fail" and re.search(r"Task '\S+' not found|Cannot locate tasks", text):
        run.checks.pop(); run.skip(f"gradle {task}", "task not found in project (missing)", "L1", "missing")
        return
    outs = task_outcomes(text)
    if task in IN_PROCESS and c["status"] == "pass" and outs.get(task) in ("up-to-date", "from-cache") \
            and test_results(task) is None:
        # A cached outcome is evidence only through the result XML it restores; without it, execute the task.
        with open(log, "a") as f:
            f.write(f"verify: {task} was {outs[task]} but left no JUnit XML; executing it with --rerun\n")
        t0 = time.time() - 1
        if sh(gradle_cmd([task], True), log)[0]:
            c["status"] = "fail"
        outs = task_outcomes(log.read_text(errors="ignore"))  # the last line per task wins: the re-execution
    c["tasks"] = {t: outs[t] for t in dict.fromkeys([task, test_task]) if t in outs}
    c["execution"] = outs.get(test_task) or outs.get(task) or "unknown"
    c["tests"] = test_counts(test_task)
    if task in IN_PROCESS:
        ex = outs.get(task)
        got = test_results(task, t0 if ex == "executed" else None) if c["status"] == "pass" and ex in EVIDENCE else None
        run.results[task] = got
        c["evidence"] = f"{len(got)} test results" if got is not None else (
            f"no JUnit XML from this run ({ex or 'outcome unknown'})" if c["status"] == "pass" else "task failed")


def perf_jvm(run, pdata, record):
    t0, log, n = time.time(), LOGS / "perf-jvm_pipeline_ms.log", perf.sample_count(pdata)

    def collect():
        start = time.time()
        if sh(gradle_cmd([":shared:desktopTest"], False, "--tests", perf.PROBE_TEST, "--rerun"), log,
              env=dict(os.environ, EWM_PERF_SAMPLES=str(n)))[0]:
            return None, f"probe test failed (see {log.relative_to(ROOT)})"
        return perf.probe_values(start - 1)
    run.perf(perf.evaluate("jvm_pipeline_ms", perf.jvm_profile(), collect, pdata, record), t0, log)


def xcodebuild(dev, *args):
    return ["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp", "-configuration", "Debug", "-sdk",
            "iphonesimulator", "-destination", f"platform=iOS Simulator,id={dev}", "-derivedDataPath",
            "build/verify/ios-derived", *args, "CODE_SIGNING_ALLOWED=NO"]


def build_app(run, plat, dev, skip_build):
    """Build the debug app (unless --skip-build) and return the newest artifact path, or None."""
    if plat == "android":
        cmd = gradle_cmd([":app:assembleDebug"], False)
    elif plat == "vphone":
        cmd = vphone.build_cmd()
    else:
        cmd = locked(xcodebuild(dev, "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "build"))  # Kotlin/Native runs Gradle
    if not skip_build and run.check(f"build {plat}", cmd, f"build-{plat}.log", "setup")["status"] == "fail":
        return None
    if plat == "vphone":
        if skip_build and not vphone.built_apps():
            return run.skip("build vphone", f"no built app in {vphone.DERIVED} (--skip-build)", "setup")
        log = LOGS / "build-vphone.log"
        ipa = vphone.package(log)
        if not ipa:  # the build's own check passed, or there is none with --skip-build
            run.checks = [c for c in run.checks if c["name"] != "build vphone"] + [
                {"name": "build vphone", "layer": "setup", "status": "fail", "log": str(log.relative_to(ROOT)),
                 "reason": "the device app is missing or could not be signed and packaged"}]
        return ipa
    found = sorted((p for p in glob.glob(str(ROOT / APPS[plat])) if "UITests" not in p), key=os.path.getmtime)
    if not found:
        run.skip(f"build {plat}", f"no built app at {APPS[plat]}" + (" (--skip-build)" if skip_build else ""), "setup")
        return None
    return found[-1]


def maestro(flow, plat, dev, out, log):
    return sh([*vphone.runner(dev), "-e", f"APP_ID={APP_IDS[plat]}", "--test-output-dir", str(out),
               str(ROOT / flow)], log, 900)[0]


def setup(j, plat, dev, log):
    return sh([sys.executable, "-I", str(ROOT / j["setup"]), plat, dev], log, 600)[0] if j.get("setup") else 0


def baseline_app(tag, plat):
    found = sorted(glob.glob(str(ROOT / "build/verify/baseline" / tag / BASELINE_APPS[plat])))
    return found[-1] if found else None


def check_name(j, plat):
    return f"{j.get('kind') if j.get('kind') in KINDS else 'journey'} {j['id']}@{plat}"


def xcuitest(run, j, plat, dev):
    """kind xcuitest: the UI tests prepare() built, `-only-testing:<target>` on the gate's simulator; one retry like
    journeys. `test-without-building`, because plain `test` would build next to the other lane."""
    name, t0 = check_name(j, plat), time.time()
    if plat != "ios" or not j.get("target"):
        return run.skip(name, "xcuitest entries need \"target\" and run on ios only", "L2")
    if not run.ui_tests:
        return run.skip(name, "UI test build failed", "L2")
    for attempt in (1, 2):
        log = LOGS / f"xcuitest-{j['id']}-{attempt}.log"; log.write_text("")
        rc = sh(xcodebuild(dev, f"-only-testing:{j['target']}", "test-without-building"), log, 3600)[0]
        if rc == 0 or attempt == 2:
            break
    run.checks.append({"name": name, "layer": "L2", "status": "fail" if rc else ("flaky" if attempt == 2 else "pass"),
                       "attempts": attempt, "journey": j["id"], "kind": "xcuitest", "target": j["target"], "device": dev,
                       "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))})


def build_test_apk(run):
    """Build the androidTest APK into run.test_apk ("" when that failed)."""
    built = sh(gradle_cmd([":app:assembleDebugAndroidTest"], False), LOGS / "instrumented-build.log")[0] == 0
    run.test_apk = max(glob.glob(str(ROOT / INSTRUMENTED_APK)) if built else [], key=os.path.getmtime, default="")


def am_instrument(j, dev, log, timeout):
    """`am instrument -w -e class <targets>`. It exits 0 on test failures, so the verdict is its output: the summary
    "OK (n tests)" with n >= 1, and with several targets a "<class>:." line for each (a class whose tests were all
    filtered out must not hide behind the others)."""
    sh(["adb", "-s", dev, "shell", "am", "instrument", "-w", "-e", "class", ",".join(targets(j)), INSTRUMENTATION],
       log, timeout)
    text, classes = log.read_text(errors="ignore"), {t.partition("#")[0] for t in targets(j)}
    return bool(re.search(r"^OK \([1-9]\d* tests?\)", text, re.M)) and "FAILURES!!!" not in text and (
        len(classes) == 1 or all(re.search(rf"^{re.escape(c)}:\.", text, re.M) for c in classes))


def instrumented_result(run, j, name, dev, ok, attempt, t0, log, **extra):
    run.checks.append({"name": name, "layer": "L2", "status": "fail" if not ok else ("flaky" if attempt == 2 else "pass"),
                       "attempts": attempt, "journey": j["id"], "kind": "instrumented", "target": j["target"],
                       "device": dev, "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))} | extra)


def instrumented(run, j, plat, dev):
    """kind instrumented on the emulator: install the androidTest APK (once per run), then per attempt clear the app's
    data (like a flow's clearState) and run the targets; one retry like journeys."""
    name, t0 = check_name(j, plat), time.time()
    if plat != "android" or not j.get("target"):
        return run.skip(name, "instrumented entries need \"target\" and run on android only", "L2")
    why = {"fallback": fallback(run, j, plat)} if fallback(run, j, plat) else {}
    log = LOGS / "instrumented-build.log"
    apk = run.test_apk
    if not apk or dev not in run.test_apk_on and sh(["adb", "-s", dev, "install", "-r", "-t", apk], log, 300)[0]:
        return instrumented_result(run, j, name, dev, False, 0, t0, log,
                                   reason="androidTest APK build or install failed", **why)
    run.test_apk_on.add(dev)
    for attempt in (1, 2):
        log = LOGS / f"instrumented-{j['id']}-{attempt}.log"; log.write_text("")
        sh(["adb", "-s", dev, "shell", "pm", "clear", APP_IDS["android"]], log, 60)
        ok = am_instrument(j, dev, log, 900)
        if ok or attempt == 2:
            break
    instrumented_result(run, j, name, dev, ok, attempt, t0, log, **why)


def fallback(run, j, plat):
    """Why this droidsim / vphone entry did not run there, or None (also when it did: --tier release runs it twice)."""
    if on_vphone(j, plat):
        return run.no_vphone
    ran = any(c["name"] == check_name(j, "droidsim") for c in run.checks)
    return run.fallback if on_droidsim(j, plat) and not ran else None


def droidsim_entry(run, j, sim, app):
    """One instrumented entry on droidsim, a new instance per attempt (its `pm clear` hangs). Returns why droidsim
    could not be used, before any test ran; else records the result, which is final."""
    name, t0, extra, ok = check_name(j, "droidsim"), time.time(), {}, False
    apk = run.test_apk
    if not apk:
        return instrumented_result(run, j, name, "droidsim", False, 0, t0, LOGS / "instrumented-build.log",
                                   reason="androidTest APK build failed")
    for attempt in (1, 2):
        why = sim.start()
        if why and attempt == 1:
            return why
        if why:
            attempt, extra = 1, {"reason": f"failed, and no retry: {why}"}
            break
        log = LOGS / f"droidsim-{j['id']}-{attempt}.log"; log.write_text("")
        ok = not any(sh(["adb", "-s", sim.serial, "install", "-r", "-t", a], log, 120)[0] for a in (app, apk)) \
            and am_instrument(j, sim.serial, log, 300)
        if ok:
            break
    instrumented_result(run, j, name, "droidsim", ok, attempt, t0, log, **extra)


def droidsim_entries(args, plan):
    return [j for j, p in plan["runs"] if on_droidsim(j, p) and "android" in args.platforms and not args.skip_device]


def droidsim(run, args, plan, sim, cleanups):
    """The Android lane's first step: the plan's droidsim entries, before the emulator boots. What is not in run.done
    afterwards is device()'s: on the emulator, or listed UNCOVERED."""
    todo, app = droidsim_entries(args, plan), run.apps.get("android")
    if not todo or not app or run.fallback:
        return
    if run.test_apk:  # else droidsim_entry() reports the failed build
        run.fallback = lock_device("droidsim", cleanups, run.waits)
        cleanups.append(sim.stop)
    for j in todo:
        run.fallback = run.fallback or droidsim_entry(run, j, sim, app)
        if run.fallback:
            break
        if args.tier != "release":  # release runs them on the emulator too
            run.done.add((j["id"], "android"))


def vphone_entries(args, plan):
    return [j for j, p in plan["runs"] if on_vphone(j, p) and "ios" in args.platforms and not args.skip_device]


def settle_on_vphone(run, args, todo):
    """What vphone says about these entries is final. Not in --tier release, which runs them on the simulator too."""
    if args.tier != "release":
        run.done.update((j["id"], "ios") for j in todo)


def on_phone(run, args, plan, phone, cleanups):
    """The iOS lane's first step: the plan's vphone entries, before the simulator boots. When vphone cannot be used, they
    are device()'s: on the simulator. An app that was not built or does not install is no reason for that: it is at
    fault, and prepare() has settled the entries of the first case."""
    todo, app, bad = vphone_entries(args, plan), run.apps.get("vphone"), None
    if not todo or run.no_vphone:
        return
    if app:
        run.no_vphone = lock_device(phone.lock, cleanups, run.waits)
        if not run.no_vphone:
            cleanups.append(phone.stop)  # before the lock is free again, and so before the simulator's is taken
            run.no_vphone = phone.start()
        if run.no_vphone:
            return
        settle_on_vphone(run, args, todo)
        t0, bad = time.time(), phone.install(app)
        run.checks.append({"name": "install vphone", "layer": "setup", "status": "fail" if bad else "pass",
                           "duration_s": round(time.time() - t0, 1), "device": phone.device} | ({"reason": bad} if bad else {}))
    for j in todo:
        if app and not bad:
            journey(run, j, "ios", phone.device, app)
        else:
            run.skip(check_name(j, "vphone"), f"device app {'install' if app else 'build'} failed or missing", "L2")


def desktop_headless(run, j):
    """kind desktop-headless: the real :desktopApp entry point, `:desktopApp:run --args='--headless <fixture> <out>'`
    (Main.kt runHeadless: its witnesses, then DesktopWatermarkFlow.runSaveFlow writes <out>), then check_export.py
    on <out>'s folder. One attempt: no device, nothing to be flaky about."""
    name, t0 = check_name(j, "desktop"), time.time()
    out = LOGS / f"desktop-{j['id']}"
    shutil.rmtree(out, ignore_errors=True); out.mkdir(parents=True)
    log = LOGS / f"desktop-{j['id']}.log"; log.write_text("")
    start = int(time.time())
    rc = sh(gradle_cmd([":desktopApp:run"], False, f"--args=--headless '{DESKTOP_FIXTURE}' '{out / 'export.jpg'}'"),
            log, 1800)[0]
    if rc == 0 and j.get("exportCheck"):
        rc = sh([sys.executable, "-I", str(ROOT / "e2e/check_export.py"), "desktop", str(out), str(start)]
                + [str(a) for a in j.get("exportCheckArgs", [])], log, 120)[0]
    run.checks.append({"name": name, "layer": "L2", "status": "fail" if rc else "pass", "attempts": 1,
                       "journey": j["id"], "kind": "desktop-headless", "tags": j.get("tags", []),
                       "duration_s": round(time.time() - t0, 1), "log": str(log.relative_to(ROOT))})


def desktop(run, args, plan):
    """The plan's desktop entries: host processes, so --skip-device does not skip them."""
    for j in [j for j, p in plan["runs"] if p == "desktop"]:
        if "desktop" not in args.platforms:
            run.skip(check_name(j, "desktop"), f"excluded by --platform {args.platform}", "L2")
        elif j.get("kind") != "desktop-headless":
            run.skip(check_name(j, "desktop"), "desktop entries need \"kind\": \"desktop-headless\"", "L2")
        else:
            desktop_headless(run, j)


def journey(run, j, plat, dev, app):
    if j.get("kind") == "xcuitest":
        return xcuitest(run, j, plat, dev)
    if j.get("kind") == "instrumented":
        return instrumented(run, j, plat, dev)
    on = "vphone" if vphone.is_vphone(dev) else plat
    name, layer, t0 = check_name(j, on), "L3" if j.get("baseline") else "L2", time.time()
    why = on == plat and fallback(run, j, plat)
    old = j.get("baseline") and baseline_app(j["baseline"], plat)
    if layer == "L3" and not j.get("baselineFlow"):
        return run.skip(name, "has \"baseline\" but no \"baselineFlow\" in e2e/journeys.json", layer)
    if layer == "L3" and not old:
        return run.skip(name, f"released build missing: no {BASELINE_APPS[plat]} in build/verify/baseline/"
                        f"{j['baseline']}/ (the gate never downloads; build the tag's debug app and copy it there)", layer)
    for attempt in (1, 2):
        log = LOGS / f"journey-{j['id']}-{on}-{attempt}.log"; log.write_text("")
        out = LOGS / f"maestro-{j['id']}-{on}-{attempt}"
        rc = 0
        if on == "vphone" and attempt == 2:  # the machine itself may be what failed: start it again
            rc = bool(vphone.reset(dev, log))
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
                       "device": dev, "tags": j.get("tags", []), "duration_s": round(time.time() - t0, 1),
                       "log": str(log.relative_to(ROOT))} | ({"baseline": j["baseline"]} if old else {})
                      | ({"fallback": why} if why else {}))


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


def no_maestro(item):
    """Why this manifest entry or metric cannot run for want of Maestro, or None."""
    flow = perf.METRICS[item].get("journey_metric") if isinstance(item, str) else \
        item.get("kind") not in ("xcuitest", "instrumented")
    return "maestro not installed" if flow and not shutil.which("maestro") else None


def entries(run, plan, plat):
    """The plan's entries for this platform's emulator / simulator, without those that droidsim or vphone settled."""
    return [j for j, p in plan["runs"] if p == plat and (j["id"], p) not in run.done]


def metrics(plan, plat, needs):
    return [m for m in plan["perf"] if perf.METRICS[m]["platform"] == plat and perf.METRICS[m]["needs"] == needs]


def prepare(run, args, plan, plat, sim, phone, cleanups):
    """Build all that this platform's lane, timings and size metrics need, because nothing is built once a lane runs. That
    includes the simulator's app for vphone entries: only the lane finds out whether vphone starts.
    run.gaps[plat] tells the later steps why the emulator / simulator is of no use."""
    if plat == "ios" and vphone_entries(args, plan):
        run.no_vphone = phone.check()
        if not run.no_vphone:
            run.apps["vphone"] = build_app(run, "vphone", None, args.skip_build)
            if not run.apps["vphone"]:
                settle_on_vphone(run, args, vphone_entries(args, plan))
    gap = f"excluded by --platform {args.platform}" if plat not in args.platforms else "--skip-device" if args.skip_device \
        else "no emulator in --tier quick" if args.tier == "quick" else None
    jobs = [] if gap else [j for j in entries(run, plan, plat) if not no_maestro(j)]
    timed = [] if gap else [m for m in metrics(plan, plat, "device") if not no_maestro(m)]
    sizes, dev = metrics(plan, plat, "build") if plat in args.platforms else [], None
    if plat == "android" and droidsim_entries(args, plan):
        run.fallback = sim.check()
        jobs = jobs or ([] if run.fallback else droidsim_entries(args, plan))
    if plat == "android":
        use_adb()  # it may change PATH: not while the other lane starts processes
    elif jobs or timed:
        dev, gap = sim_to_build_for(cleanups, run.waits, args.reuse_device)
    if sizes or (jobs or timed) and (dev or plat == "android"):
        run.apps[plat] = build_app(run, plat, dev, args.skip_build)
        kinds = {j.get("kind") for j in jobs} if run.apps[plat] else ()
        if not run.apps[plat] and not args.skip_device:
            gap = "app build failed or missing"
        if plat == "android" and "instrumented" in kinds:
            build_test_apk(run)
        if plat == "ios" and "xcuitest" in kinds:
            run.ui_tests = run.check("build ios UI tests", locked(xcodebuild(
                dev, "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "build-for-testing")), "build-ios-ui-tests.log",
                "setup")["status"] == "pass"
    run.gaps[plat] = gap


def size_metrics(run, args, plan, plat, pdata, record):
    for m in metrics(plan, plat, "build"):
        t0, app = time.time(), run.apps.get(plat)
        if app:
            run.perf(perf.evaluate(m, "build", lambda: perf.apk_values(app, m), pdata, record), t0)
        else:
            run.perf({"metric": m, "status": "not-run", "reason": "app build failed or missing" if plat in args.platforms
                      else run.gaps[plat]}, t0)


def bring_up(run, args, plat, cleanups, what=""):
    """Lock the emulator / simulator, start it, install the app. None when that failed: then run.gaps[plat] says why, and
    this run does not try that device again."""
    dev, why = None, lock_device(plat, cleanups, run.waits)
    if not why:
        dev, why = (android_device if plat == "android" else ios_device)(cleanups, LOGS / f"device-{plat}.log",
                                                                         args.reuse_device)
    if dev and run.check(f"install {plat}{what}", install_cmd(plat, dev, run.apps[plat]),
                         f"install-{plat}{what.replace(' ', '-')}.log", "setup", 300)["status"] == "fail":
        why = "app install failed"
    run.gaps[plat] = why
    return None if why else dev


def device(run, args, plan, plat, cleanups):
    """A lane's step on the emulator / simulator: the entries that are left for it."""
    todo = entries(run, plan, plat)
    dev = bring_up(run, args, plat, cleanups) if not run.gaps[plat] and not all(map(no_maestro, todo)) else None
    for j in todo:
        why = run.gaps[plat] or no_maestro(j)
        if why:
            why = f"{fallback(run, j, plat)}; {why}" if fallback(run, j, plat) else why
            run.skip(check_name(j, plat), why, "L3" if j.get("baseline") else "L2")
        else:
            journey(run, j, plat, dev, run.apps[plat])


def timings(run, args, plan, plat, cleanups, journeys, pdata, record):
    """The metrics measured on a device, after the lanes: they need the machine for themselves."""
    todo = metrics(plan, plat, "device")
    dev = bring_up(run, args, plat, cleanups, " for timings") if not run.gaps[plat] and not all(map(no_maestro, todo)) \
        else None
    for m in todo:
        why = run.gaps[plat] or no_maestro(m)
        if why:
            run.perf({"metric": m, "status": "not-run", "reason": why}, time.time())
        else:
            perf_device(run, m, plat, dev, journeys, pdata, record)


def lanes(run, args, plan, sim, phone):
    """[(its part of the run, its steps, does it use a device)] per platform, in report order. A lane's steps run in this
    order, one device each: step(cleanups) locks and starts its device. A step that settles an entry puts it in run.done,
    and the steps after it leave it out."""
    a, i = run.part(), run.part()
    first = {"android": droidsim_entries(args, plan) and run.apps.get("android") and not run.fallback,
             "ios": run.apps.get("vphone") and not run.no_vphone}
    return [(part, steps, bool(first[plat] or not run.gaps[plat]
                               and not all(map(no_maestro, entries(run, plan, plat)))))
            for plat, part, steps in (
                ("android", a, [partial(droidsim, a, args, plan, sim), partial(device, a, args, plan, "android")]),
                ("ios", i, [partial(on_phone, i, args, plan, phone), partial(device, i, args, plan, "ios")]))]


def run_lanes(lanes, serial=False):
    """Run lanes (lists of steps) in a thread each, at the same time or (serial) one after the other. The cleanups of a
    step run before the next step, so a lane holds one lock at most. When a signal raises here or a step raises, all
    lanes end: their child processes are killed, their cleanups run, and then the exception goes on."""
    errors, cleanups = [], [[] for _ in lanes]

    def work(steps, cleanups):
        try:
            for step in steps:
                try:
                    step(cleanups)
                finally:
                    unwind(cleanups)
        except Stopped:
            pass
        except BaseException as e:
            errors.append(e)
    threads = [threading.Thread(target=work, args=a) for a in zip(lanes, cleanups)]
    try:
        for group in [[t] for t in threads] if serial else [threads]:
            for t in group:
                t.start()
            while any(t.is_alive() for t in group) and not errors:
                time.sleep(0.1)  # not join(): a signal must raise here at once
            if errors:
                raise errors[0]
    except BaseException as raised:
        ignore_signals()
        stop_children()
        for t in threads:
            if t.ident:
                t.join()
        for e in errors:
            if e is not raised:
                traceback.print_exception(type(e), e, e.__traceback__)
        for c in cleanups:
            unwind(c)  # what a cleanup that raised has left
        raise


def ignore_signals():
    for s in (signal.SIGINT, signal.SIGTERM):
        signal.signal(s, signal.SIG_IGN)


def on_signal(number, _):
    """The first signal ends the run. The next ones must not cut the cleanup short, neither here nor in the processes that
    the cleanup starts, which inherit this."""
    ignore_signals()
    if number == signal.SIGINT:
        raise KeyboardInterrupt
    sys.exit(143)


def main():
    ap = argparse.ArgumentParser(prog="scripts/verify.sh", description="see e2e/verify.py")
    ap.add_argument("--tier", choices=("quick", "change", "merge", "release"), default=None)
    ap.add_argument("--all", action="store_true", help="= --tier release")
    ap.add_argument("--skip-device", action="store_true"); ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--base", default=None); ap.add_argument("--platform", default="android,ios,desktop")
    ap.add_argument("--reuse-device", action="store_true"); ap.add_argument("--rerun", action="store_true")
    ap.add_argument("--serial", action="store_true", help="the Android and iOS lanes one after the other")
    ap.add_argument("--status", action="store_true"); ap.add_argument("--perf-record", action="store_true")
    ap.add_argument("--metrics", default=None, help="--perf-record only: comma-separated metric ids")
    args = ap.parse_args()
    if args.all and args.tier not in (None, "release"):
        ap.error("--all is --tier release")
    args.tier = "release" if args.all else args.tier or "change"
    args.base = args.base or ("origin/master" if sh(["git", "rev-parse", "-q", "--verify", "origin/master"])[0] == 0
                              else "master")
    args.platforms = [p for p in args.platform.split(",") if p]
    if set(args.platforms) - set(PLATFORMS):
        ap.error("--platform takes android, ios and/or desktop")
    if args.metrics and not args.perf_record:
        ap.error("--metrics only applies to --perf-record")
    if args.status:
        return status(args)
    for k in ("MAESTRO_CLI_NO_ANALYTICS", "MAESTRO_DISABLE_UPDATE_CHECK", "MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED"):
        os.environ[k] = "1"
    tree = rec.git_tree()  # before anything is read from it: the run vouches for this stamp only
    edges, journeys = load_edges(), json.loads(JOURNEYS.read_text())
    if args.perf_record:
        wanted = args.metrics.split(",") if args.metrics else sorted(perf.METRICS)
        if set(wanted) - set(perf.METRICS):
            ap.error(f"--metrics takes {', '.join(sorted(perf.METRICS))}")
        plan = {"tier": "perf-record", "gradle": [], "edges": {}, "runs": [], "deferred": [], "uncovered": [],
                "notes": [], "gate_tests": False,
                "perf": [m for m in wanted if perf.METRICS[m]["platform"] in args.platforms + ["jvm"]]}
    else:
        plan = select(args, edges, journeys)
    if plan is None:
        print(f"cannot resolve merge-base with '{args.base}'; pass --base <ref> or --all\nVERDICT: UNCOVERED")
        return 2
    ids = {e["id"] for e in edges}
    plan["notes"] += [f"journeys.json: {j['id']} covers unknown edge {c}"
                      for j in journeys for c in j["covers"] if c not in ids]
    if args.tier == "merge" and not args.rerun:
        reuse(plan, tree)
    if DRY:
        print(json.dumps({k: plan[k] for k in ("tier", "gate_tests", "gradle", "edges", "perf", "deferred", "uncovered",
                                               "notes")}, indent=1))
        print("journeys:", [f"{j['id']}@{p}" + (" (droidsim)" if on_droidsim(j, p) else " (vphone)" if on_vphone(j, p) else "")
                            for j, p in plan["runs"]],
              "\nDRY RUN: nothing executed, no verdict")
        return 0
    if plan.get("reused") and not plan["perf"]:
        if rec.git_tree() != tree:
            print("the tree changed while the checks were selected; run it again\nVERDICT: UNCOVERED")
            return 2
        print("\n".join(plan["notes"]) + "\nVERDICT: PASS")
        return 0
    global LOGS
    started = time.time()
    run_dir = rec.new_run_dir(rec.head_short(), rec.is_dirty())
    LOGS = run_dir / "logs"
    run, cleanups, pdata = Run(), [], perf.load()
    sim, phone = Droidsim(LOGS / "device-droidsim.log"), vphone.Vphone(LOGS / "device-vphone.log")
    run.uncovered += plan["uncovered"]
    if args.tier == "quick":
        run.uncovered += [f"{d}: not run in --tier quick (L1 and droidsim only)" for d in plan["deferred"]]
    for s in (signal.SIGINT, signal.SIGTERM):
        signal.signal(s, on_signal)
    try:
        if plan["gate_tests"]:
            gate_tests(run)
        for task in plan["gradle"]:
            need = GRADLE_PLATFORM.get(task)
            if need and need not in args.platforms:
                run.skip(f"gradle {task}", f"excluded by --platform {args.platform}", "L1")
            elif need == "ios" and sys.platform != "darwin":
                run.skip(f"gradle {task}", "needs a macOS host (Kotlin/Native iOS)", "L1")
            elif task == ":shared:verifyRoborazziDesktop" and (gap := golden_host_gap()):
                run.skip(f"gradle {task}", gap, "L1")
            else:
                gradle(run, task, args.rerun)
        if "jvm_pipeline_ms" in plan["perf"]:
            perf_jvm(run, pdata, args.perf_record)
        for plat in BOTH:
            prepare(run, args, plan, plat, sim, phone, cleanups)
        for plat in BOTH:
            size_metrics(run, args, plan, plat, pdata, args.perf_record)
        desktop(run, args, plan)
        # No build from here on.
        todo = lanes(run, args, plan, sim, phone)
        run_lanes([steps for _, steps, busy in todo if busy], args.serial)
        for part, steps, busy in todo:
            for step in steps if not busy else []:
                step([])  # uses no device: it only lists what did not run
            run.join(part)
        for plat in BOTH:
            timings(run, args, plan, plat, cleanups, journeys, pdata, args.perf_record)
            unwind(cleanups)
    finally:
        ignore_signals()
        unwind(cleanups)
    by_id = {j["id"]: j for j in journeys}
    cover = {}  # edge -> platform -> the passing journey / entry that asserts it there
    for c in run.checks:
        j = by_id.get(c.get("journey"))
        if j and c["status"] in ("pass", "flaky"):
            for e in j["covers"]:
                plat = c["name"].rpartition("@")[2]
                plat = {"droidsim": "android", "vphone": "ios"}.get(plat, plat)
                cover.setdefault(e, {})[plat] = f"{j.get('kind', 'journey')} {j['id']}"
    credit = plan.get("credit", {})
    for e in (e for e in edges if e["id"] in plan["edges"]):
        hows, why = {}, {}
        for o in plan["edges"][e["id"]]:
            plat, on = OWNER_PLATFORM.get(o), cover.get(e["id"], {})
            hows[o] = on.get(plat) if plat else next(iter(on.values()), None)
            if not hows[o]:
                hows[o], why[o] = in_process_credit(e, credit.get(o, OWNER_TASKS.get(o, IN_PROCESS)), run.results, plat)
                why[o] = ("no passing " + (f"{plat} " if plat else "") + "journey lists it; " + why[o]) if why[o] else None
        run.coverage[e["id"]] = hows
        if not all(hows.values()):
            missing = ", ".join(o for o, h in hows.items() if not h)
            run.uncovered.append(f"edge {e['id']}: changed {missing} code has no passing journey or in-process test ("
                                 + "; ".join(f"{o}: {w}" for o, w in why.items() if w) + ")")
    verdict = ("FAIL" if any(c["status"] == "fail" for c in run.checks) else "UNCOVERED" if run.uncovered else "PASS")
    if args.perf_record:
        done = [c for c in run.checks if c["status"] == "recorded"]
        for c in done:
            perf.record(pdata, c, rec.head_short())
        if done:
            perf.save(pdata)
    return report(args, plan, run, verdict, run_dir, tree, started, sim, phone)


def in_process_credit(edge, tasks, results, plat=None):
    """(credit, None) for the first L0/L1 ref (Class.method) with a passed, non-skipped <testcase> in the JUnit XML
    of one of `tasks` from this run, else (None, why naming the refs and what their results said). For a
    platform-shell owner (plat) only cases marked `platform: <plat>` in map.yaml count: a shared test with a fake
    port does not exercise that platform's implementation."""
    have = [t for t in tasks if results.get(t) is not None]
    if not tasks:
        return None, "no in-process task runs this platform shell's code"
    if not have:
        return None, f"no JUnit results from {', '.join(tasks)} in this run"
    seen = []
    for case in edge["cases"]:
        cls, _, method = case.get("ref", "").partition(".")
        if case.get("layer") not in ("L0", "L1") or not method or (plat and case.get("platform") != plat):
            continue
        states = {t: results[t].get((cls, method)) for t in have}
        hit = next((t for t, s in states.items() if s == "passed"), None)
        if hit:
            return f"in-process {hit} {case['ref']}", None
        found = sorted({s for s in states.values() if s})
        seen.append((not found, f"{case['ref']} ({'/'.join(found) if found else 'no result'})"))
    if not seen:
        return None, "map.yaml lists no L0/L1 ref" + (f" for platform {plat}" if plat else "")
    seen = [t for _, t in sorted(seen, key=lambda x: x[0])]  # skipped / failed refs first
    more = f", +{len(seen) - 6} more" if len(seen) > 6 else ""
    return None, f"no L0/L1 ref passed in {', '.join(have)}: {', '.join(seen[:6])}{more}"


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
    timings = device_timings(sorted(classify(paths, json.loads(JOURNEYS.read_text()), mb)["perf"])) \
        if args.tier == "merge" else ()  # as in select()
    code, lines = rec.status(rec.git_tree(), mb, needs_nothing, timings)
    print("\n".join(lines))
    return code


def fmt_tests(t):
    return f"{t['tests']} ({t['failures']} failed, {t['skipped']} skipped)" if t else ""


def report(args, plan, run, verdict, run_dir, tree, started, sim, phone):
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
           "reuse_device": args.reuse_device, "rerun": args.rerun, "serial": args.serial,
           "metrics": args.metrics}
    data = {"run": run_dir.name, "sha": sha, "dirty": dirty, "tree": tree, "tree_end": tree_end,
            "base": sel["base"], "verdict": verdict, "selection": sel,
            "started": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(started)),
            "duration_s": round(time.time() - started, 1),
            "changed_files": len(plan["paths"]) if "paths" in plan else "all", "reused": plan.get("reused"),
            "selected": {"gate_tests": plan["gate_tests"], "gradle": plan["gradle"], "edges": plan["edges"],
                         "perf": plan["perf"], "journeys": [f"{j['id']}@{p}" for j, p in plan["runs"]], "deferred": plan["deferred"]},
            "layers": layers, "checks": run.checks, "edge_coverage": run.coverage, "flaky": flaky,
            "uncovered": run.uncovered, "notes": plan["notes"], "device_waits": run.waits}
    data["droidsim"] = {"version": sim.version, "cli": sim.cli, "unavailable": run.fallback} \
        if sim.cli or run.fallback else None
    data["vphone"] = {"version": phone.version, "ios": phone.ios, "unavailable": run.no_vphone} \
        if phone.version or run.no_vphone else None
    rel = run_dir.relative_to(ROOT)
    md = [f"# verify {run_dir.name}: {verdict}", "",
          f"tier: {plan['tier']} · base: {data['base']} · changed files: {data['changed_files']} · "
          f"affected edges: {len(plan['edges'])} · tree: {(tree or '?')[:12]}"
          + ("" if tree == tree_end else " (changed during the run)"),
          "layers: " + (" · ".join(f"{k} " + ", ".join(f"{v} {s}" for s, v in sorted(n.items()))
                                   for k, n in sorted(layers.items())) or "nothing ran"), ""]
    md += [f"- droidsim: {sim.version} (Android CLI {sim.cli})"] if sim.cli else []
    md += [f"- droidsim unavailable: {run.fallback}"] if run.fallback else []
    md += [f"- vphone: {phone.version}, iOS {phone.ios}"] if phone.ios else []
    md += [f"- vphone unavailable: {run.no_vphone}"] if run.no_vphone else []
    md += [f"- waited {w['waited_s']} s for the {w['lock']} device lock, {w['holder']}" for w in run.waits]
    md += [f"- note: {n}" for n in plan["notes"]]
    if args.tier == "change" and plan["deferred"]:
        md += [f"- device timings owed before the merge: {', '.join(d.removeprefix('perf ') for d in plan['deferred'])}; "
               "run scripts/verify.sh --tier merge"]
    md += ["", "| layer | check | device | status | executed | tests | time | log / reason |", "|---|---|---|---|---|---|---|---|"]
    md += [f"| {c['layer']} | {c['name']} | {c.get('device', '')} | {c['status']} | {c.get('execution', '')} | "
           f"{fmt_tests(c.get('tests'))} | {c.get('duration_s', '')} | "
           + (f"instead of {'vphone' if c['name'].endswith('@ios') else 'droidsim'}: {c['fallback']}; "
              if c.get("fallback") else "")
           + f"{c.get('reason') or c.get('log', '')} |" for c in run.checks]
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
