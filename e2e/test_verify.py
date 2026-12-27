#!/usr/bin/env python3
"""Orchestration tests for scripts/verify.sh with stub gradlew/adb/emulator/android/maestro/xcrun/xcodebuild/lockf/
sw_vers.

Runs in a throwaway git repo (copy of the files verify needs, plus a fixed test journey manifest and
perf baseline); no real device, build or network. macOS (the export stand-in is encoded with sips).
usage: python3 -I e2e/test_verify.py [-v]
"""
import fnmatch, json, os, re, shutil, signal, socket, subprocess, sys, tempfile, time, unittest, zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
sys.dont_write_bytecode = True  # no __pycache__ in e2e/
sys.path.insert(0, str(REPO / "e2e/fixtures"))
import make_fixture  # noqa: E402


def stand_in_export(path):
    """The fixture with dark stripes in every block (about 5% of pixels), no EXIF: passes check_export.py."""
    def pixel(x, y):
        c = make_fixture.block_of(x, y)
        return tuple(v // 3 for v in c) if y % 40 < 3 and x % 40 < 30 else c
    bmp = Path(path).with_suffix(".bmp")
    bmp.write_bytes(make_fixture.bmp_bytes(pixel))
    subprocess.run(["sips", "-s", "format", "jpeg", str(bmp), "--out", str(path)], check=True, capture_output=True)


def plain_export(path):
    """The fixture re-encoded without any watermark or EXIF: check_export.py must reject it."""
    bmp = Path(path).with_suffix(".bmp")
    bmp.write_bytes(make_fixture.bmp_bytes(make_fixture.block_of))
    subprocess.run(["sips", "-s", "format", "jpeg", str(bmp), "--out", str(path)], check=True, capture_output=True)


def map_refs(text):
    """(Class, method) of every L0/L1 ref in a map.yaml text."""
    return sorted(set(re.findall(r"- layer: L[01]\n\s+ref: (\w+)\.(\w+)", text)))


NO_DESKTOP_REF = "export-system-share"  # every real desktopApp edge has a desktop ref; setUp takes this one's away


def without_desktop_ref(text, edge):
    """A map.yaml text in which `edge` has lost its one `platform: desktop` case."""
    head, start, rest = text.partition(f"  - id: {edge}\n")
    body, end, tail = rest.partition("\n  - id: ")
    body, n = re.subn(r"      - layer: L[01]\n        ref: .+\n        platform: desktop\n", "", body)
    assert start and n == 1, f"{edge}: {n} desktop refs removed from map.yaml, expected 1"
    return head + start + body + end + tail


def results_xml(refs, flavour="jvm", state=None):
    """A JUnit XML <testsuite>: every (Class, method) passed unless state[(Class, method)] says "skipped" /
    "failed" / "missing", plus one skipped S.skippedOne. ios: Kotlin/Native naming (target prefix and suffix)."""
    state, rows, n = state or {}, [], {"tests": 0, "skipped": 0, "failures": 0}
    for cls, m in list(refs) + [("S", "skippedOne")]:
        st = state.get((cls, m), "skipped" if cls == "S" else "passed")
        if st == "missing":
            continue
        cn = ("iosSimulatorArm64Test." if flavour == "ios" else "") + f"me.rosuh.easywatermark.{cls}"
        name = m + ("[iosSimulatorArm64]" if flavour == "ios" else "")
        body = {"skipped": "<skipped/>", "failed": "<failure message='x'/>"}.get(st, "")
        rows.append(f'<testcase classname="{cn}" name="{name}" time="0.0">{body}</testcase>')
        n["tests"] += 1; n["skipped"] += st == "skipped"; n["failures"] += st == "failed"
    return (f'<testsuite name="S" tests="{n["tests"]}" failures="{n["failures"]}" errors="0" skipped="{n["skipped"]}">'
            + "".join(rows) + "</testsuite>\n"), n


def stub_apk(path, method_ids=1000):
    dex = bytearray(b"dex\n035\0" + bytes(0x70 - 8))
    dex[0x58:0x5C] = method_ids.to_bytes(4, "little")
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("classes.dex", bytes(dex)); z.writestr("AndroidManifest.xml", b"x" * 100)


COPY = ["e2e", "scripts/verify.sh", "scripts/verify-stop-hook.sh", "scripts/hooks", "shared/src/commonTest", "shared/src/desktopTest",
        "shared/src/skikoTest", "shared/src/uiTest", "app/src/test", "app/src/testDebug"]
# The gate's contract is tested against this manifest, not the device worker's live e2e/journeys.json.
JOURNEYS = [
    {"id": "cold-launch", "flow": "e2e/flows/cold-launch.yaml", "platforms": ["android", "ios"],
     "exportCheck": False, "covers": []},
    {"id": "pick-to-editor", "flow": "e2e/flows/pick-to-editor.yaml", "platforms": ["android", "ios"],
     "exportCheck": False, "setup": "e2e/prepare_media.py", "covers": ["pick-to-editor"]},
    {"id": "pick-edit-export", "flow": "e2e/flows/pick-edit-export.yaml", "platforms": ["android", "ios"],
     "exportCheck": True, "setup": "e2e/prepare_media.py",
     "covers": ["pick-to-editor", "editor-style-then-export", "editor-to-save-export-sheet", "export-save-success"],
     "perf": {"metric": "export_ms", "from": {"command": "tapOnElement", "contains": "sharedComposeExportPrimary"},
              "to": {"command": "assertConditionCommand", "contains": "sharedComposeExportCounts"}}},
]
GOLDEN_MACOS = int(re.search(r'^GOLDEN_MACOS = "(\d+)"', (REPO / "e2e/verify.py").read_text(), re.M).group(1))
L1_ONLY = "shared/src/desktopTest/kotlin/X.kt"  # a product change that needs in-process checks only
DESKTOP = {"id": "desktop-export", "kind": "desktop-headless", "platforms": ["desktop"], "exportCheck": True,
           "exportCheckArgs": ["--count", "1"], "covers": ["export-save-success"]}
RENDER = {"id": "render", "kind": "instrumented", "device": "droidsim", "platforms": ["android"], "covers": [],
          "target": ["me.rosuh.easywatermark.render.CellTest", "me.rosuh.easywatermark.render.ExportTest"],
          "paths": ["shared/src/commonMain/*/render/*", "app/src/main/*/render/*"]}
GESTURES = {"id": "gestures", "kind": "instrumented", "device": "droidsim", "platforms": ["android"],
            "target": "me.rosuh.easywatermark.ui.PreviewGestureDeviceTest", "covers": ["editor-preview-gestures"],
            "paths": ["app/src/androidTest/java/me/rosuh/easywatermark/ui/DeviceUi.kt"]}
GESTURE_TEST = "app/src/androidTest/java/me/rosuh/easywatermark/ui/PreviewGestureDeviceTest.kt"  # needs that entry only
UPGRADE = {"id": "upgrade-keeps-settings", "flow": "e2e/flows/cold-launch.yaml", "platforms": ["android"],
           "exportCheck": False, "covers": [], "tags": ["upgrade"], "baseline": "3.2.1",
           "baselineFlow": "e2e/flows/pick-to-editor.yaml"}
STUBS = {
    # gradlew: STUB_GRADLE_MISSING / _FAIL / _CACHED / _SKIPPED hold space-separated task names (--rerun
    # beats _CACHED). Executed test tasks replace their result dir with $STUB_DIR/results-<jvm|ios|desktopApp>.xml
    # (as Gradle removes previous outputs); the perf probe filter writes a probe-only XML (as the real `--tests`
    # run does) and build/verify/perf/pipeline.json (STUB_PIPELINE_MS). :desktopApp:run copies
    # $STUB_DIR/$STUB_DESKTOP_EXPORT (default export.jpg) to the last path in --args.
    "gradlew": r'''echo "gradlew $*" >> "$STUB_LOG"; tasks=""; probe=""; rerun=""; out=""
for a in "$@"; do case "$a" in :*) tasks="$tasks $a" ;; *PipelinePerfProbeTest) probe=1 ;; --rerun) rerun=1 ;; --args=*) out="${a##* }"; out="${out//\'/}" ;; esac; done
for t in $tasks; do for m in $STUB_GRADLE_MISSING; do [ "$m" = "$t" ] && { echo "Task '${t##*:}' not found in project ':shared'."; exit 1; }; done; done
for t in $tasks; do
  sfx=""; [ -z "$rerun" ] && for m in ${STUB_GRADLE_CACHED:-}; do [ "$m" = "$t" ] && sfx=" FROM-CACHE"; done
  for m in ${STUB_GRADLE_SKIPPED:-}; do [ "$m" = "$t" ] && sfx=" SKIPPED"; done
  [ "$t" = ":shared:verifyRoborazziDesktop" ] && echo "> Task :shared:desktopTest$sfx"
  echo "> Task $t$sfx"; r=""; x=jvm
  case "$t" in :shared:desktopTest|:shared:verifyRoborazziDesktop) r=shared/build/test-results/desktopTest ;; :app:testDebugUnitTest) r=app/build/test-results/testDebugUnitTest ;; :shared:iosSimulatorArm64Test) r=shared/build/test-results/iosSimulatorArm64Test; x=ios ;; :desktopApp:test) r=desktopApp/build/test-results/test; x=desktopApp ;; esac
  if [ -n "$r" ] && [ -z "$sfx" ]; then rm -rf "$r"; mkdir -p "$r"
    if [ -n "$probe" ]; then echo '<testsuite name="P" tests="1" failures="0" errors="0" skipped="0"><testcase classname="me.rosuh.easywatermark.perf.PipelinePerfProbeTest" name="probe"/></testsuite>' > "$r/TEST-P.xml"
    else cp "$STUB_DIR/results-$x.xml" "$r/TEST-S.xml"; fi; fi
  for m in $STUB_GRADLE_FAIL; do [ "$m" = "$t" ] && { echo "BUILD FAILED"; exit 1; }; done
  [ "$t" = ":desktopApp:run" ] && cp "$STUB_DIR/${STUB_DESKTOP_EXPORT:-export.jpg}" "$out"
  [ "$t" = ":app:assembleDebug" ] && mkdir -p app/build/outputs/apk/debug && cp "$STUB_DIR/app.apk" app/build/outputs/apk/debug/app-debug.apk
  [ "$t" = ":app:assembleDebugAndroidTest" ] && mkdir -p app/build/outputs/apk/androidTest/debug && cp "$STUB_DIR/app.apk" app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
done
if [ -n "$probe" ]; then mkdir -p build/verify/perf; s=""; for i in $(seq "${EWM_PERF_SAMPLES:-7}"); do s="$s${s:+,}${STUB_PIPELINE_MS:-100}"; done
  echo "{\"samplesMs\":[$s]}" > build/verify/perf/pipeline.json; fi
exit 0''',
    # adb: a booted foreign emulator-5554 unless STUB_NO_EMULATOR; verify's own emulator-5584 once the stub
    # emulator runs (or from the start with STUB_OWN_UP). prepare_media.py's query sees the scanned fixtures.
    # am start -W: TotalTime STUB_COLD_MS, but STUB_COLD_SLOW for the first STUB_COLD_SLOW_N calls.
    # am instrument: exits 0 like the real one; reports FAILURES!!! for the first $STUB_INSTRUMENT_FAILS calls.
    # The droidsim serial answers while the android stub's adbd is up; there the count is $STUB_DROIDSIM_TEST_FAILS,
    # $STUB_SILENT_CLASS runs no test, and STUB_DROIDSIM_HANG makes the test run forever.
    "adb": r'''echo "adb $*" >> "$STUB_LOG"
case "$*" in
  *"getprop ro.droidsim.instance"*) cat "$STUB_DIR/droidsim-up" 2>/dev/null; exit 0 ;;
  "-s 127.0.0.1:"*"am instrument"*) n=$(cat "$STUB_DIR/ds-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/ds-n"
    [ -n "${STUB_DROIDSIM_HANG:-}" ] && exec sleep 300
    [ "$n" -lt "${STUB_DROIDSIM_TEST_FAILS:-0}" ] && { printf 'FAILURES!!!\nTests run: 1,  Failures: 1\n'; exit 0; }
    a="$*"; a="${a#*-e class }"; for c in $(echo "${a%% *}" | tr , ' '); do [ "$c" = "${STUB_SILENT_CLASS:-}" ] && echo "$c:" || echo "$c:."; done
    printf '\nOK (2 tests)\n'; exit 0 ;;
  devices) echo "List of devices attached"
    [ -z "${STUB_NO_EMULATOR:-}" ] && printf 'emulator-5554\tdevice\n'
    [ -f "$STUB_DIR/emu-up" ] || [ -n "${STUB_OWN_UP:-}" ] && printf 'emulator-5584\tdevice\n'; exit 0 ;;
  *datetaken*) echo "Row: 0 _id=11, _data=/storage/emulated/0/Pictures/ewm-e2e-fixture.jpg, datetaken=4070908800000"
    echo "Row: 1 _id=12, _data=/storage/emulated/0/Pictures/EWM-E2E-B/ewm-e2e-fixture-b.jpg, datetaken=4053672000000" ;;
  *"am start -W"*) n=$(cat "$STUB_DIR/am-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/am-n"
    ms=${STUB_COLD_MS:-500}; [ "$n" -lt "${STUB_COLD_SLOW_N:-0}" ] && ms=$STUB_COLD_SLOW
    printf 'Status: ok\nTotalTime: %s\n' "$ms" ;;
  *"am instrument"*) n=$(cat "$STUB_DIR/instr-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/instr-n"
    if [ "$n" -lt "${STUB_INSTRUMENT_FAILS:-0}" ]; then printf 'There was 1 failure:\nFAILURES!!!\nTests run: 1,  Failures: 1\n'
    else a="$*"; a="${a#*-e class }"; for c in $(echo "${a%% *}" | tr , ' '); do echo "$c:."; done
      printf 'Time: 7.1\n\nOK (1 test)\n'; fi ;;
  *"emu kill"*) touch "$STUB_DIR/emu-killed" ;;
  *getprop*) echo 1 ;;
  *"settings get"*) echo 1.0 ;;
  *"content query"*) echo "Row: 0 _display_name=out.jpg, relative_path=Pictures/EasyWaterMark/, date_added=$(date +%s)" ;;
  *"exec-out cat"*) cat "$STUB_DIR/export.jpg" ;;
esac; exit 0''',
    # android: `--version`, and `apksim -- version | adbd ...`. adbd fails the first $STUB_DROIDSIM_START_FAILS
    # starts; else it creates the instance, starts an "app" in a process group of its own, and ends it on SIGTERM.
    "android": r'''echo "android $*" >> "$STUB_LOG"
case "$*" in
  --version) echo 1.2.3; exit 0 ;;
  *"apksim -- version") echo "droidsim 0.1.0-x (commit x; framework y, Android 17 API 37; packaged, /p)"; exit 0 ;;
  *"apksim -- adbd"*) [ "$ANDROID_CLI_APKSIM" = 1 ] || exit 9 ;;
  *) exit 9 ;;
esac
n=$(cat "$STUB_DIR/start-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/start-n"
[ "$n" -lt "${STUB_DROIDSIM_START_FAILS:-0}" ] && exit 1
name="${@: -1}"; mkdir -p "$HOME/.apksim/run/$name" "$HOME/.apksim/logs"
echo log > "$HOME/.apksim/logs/adbd-instr-$name-2026-$n.log"
set -m; sleep 300 & app=$!; echo "$app" >> "$STUB_DIR/apps"; echo "$name" > "$STUB_DIR/droidsim-up"
trap 'rm -f "$STUB_DIR/droidsim-up"; kill $app; exit 0' TERM
wait $app''',
    "emulator": r'''echo "emulator $*" >> "$STUB_LOG"; touch "$STUB_DIR/emu-up"
while [ ! -f "$STUB_DIR/emu-killed" ]; do sleep 0.2; done''',
    # maestro: fails the first $STUB_MAESTRO_FAILS calls; on iOS success drops an export into the sim DCIM;
    # writes commands.json where tap-export -> success counts spans STUB_EXPORT_MS.
    "maestro": r'''echo "maestro $*" >> "$STUB_LOG"; n=$(cat "$STUB_DIR/maestro-n" 2>/dev/null || echo 0)
echo $((n+1)) > "$STUB_DIR/maestro-n"; [ "$n" -lt "${STUB_MAESTRO_FAILS:-0}" ] && { echo "Assertion is false"; exit 1; }
out=""; prev=""; for a in "$@"; do [ "$prev" = "--test-output-dir" ] && out="$a"; prev="$a"; done
mkdir -p "$out/2026-12-12_000000/flow"; e=${STUB_EXPORT_MS:-3000}
cat > "$out/2026-12-12_000000/flow/commands.json" <<J
[{"command":{"assertConditionCommand":{"condition":{"visible":{"idRegex":"sharedComposeExportPrimary"}}}},"metadata":{"status":"COMPLETED","timestamp":500,"duration":10}},
 {"command":{"tapOnElement":{"selector":{"idRegex":"sharedComposeExportPrimary"}}},"metadata":{"status":"COMPLETED","timestamp":1000,"duration":200}},
 {"command":{"runFlowCommand":{"commands":[]}},"metadata":{"status":"SKIPPED","timestamp":1200,"duration":5}},
 {"command":{"assertConditionCommand":{"condition":{"visible":{"idRegex":"sharedComposeExportCounts"}}}},"metadata":{"status":"COMPLETED","timestamp":$((1000+e-50)),"duration":50}}]
J
d="$HOME/Library/Developer/CoreSimulator/Devices/$2/data/Media/DCIM/100APPLE"
case "$2" in emulator-*) ;; *) mkdir -p "$d" && cp "$STUB_DIR/export.jpg" "$d/IMG_$n.jpg" ;; esac; exit 0''',
    # xcrun simctl: a booted foreign iPhone (SIM-1) unless STUB_NO_SIM, plus a booted EWM-Verify (OWN-SIM)
    # with STUB_OWN_UP; else verify creates/boots/shuts down EWM-Verify. The newest runtime is
    # device-specific (no device types), so creation must fall back to iOS 27.0.
    "xcrun": r'''echo "xcrun $*" >> "$STUB_LOG"
case "$*" in
  "simctl list devices -j") d=""
    [ -z "${STUB_NO_SIM:-}" ] && d='{"udid":"SIM-1","name":"iPhone 17","state":"Booted","deviceTypeIdentifier":"x.iPhone-17"}'
    [ -n "${STUB_OWN_UP:-}" ] && d="$d${d:+,}"'{"udid":"OWN-SIM","name":"EWM-Verify","state":"Booted","deviceTypeIdentifier":"x.iPhone-17"}'
    echo '{"devices":{"com.apple.CoreSimulator.SimRuntime.iOS-27-0":['"$d"']}}' ;;
  "simctl list runtimes -j") echo '{"runtimes":[{"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-26-0","version":"26.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"old","productFamily":"iPhone"}]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-2-iPhone19-4","version":"27.2","isAvailable":true,"supportedDeviceTypes":[]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-0","version":"27.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"ipad","productFamily":"iPad"},{"identifier":"iphone-17-pro","productFamily":"iPhone"}]}]}' ;;
  "simctl create"*) echo NEW-SIM ;;
  "simctl launch --console-pty"*) echo "EWM_STARTUP mark=first_screen t_ms=5"; echo "EWM_STARTUP mark=fully_drawn t_ms=9" ;;
esac; exit 0''',
    # xcodebuild: `... test` (XCUITest) fails the first $STUB_XCUITEST_FAILS calls.
    "xcodebuild": r'''echo "xcodebuild $*" >> "$STUB_LOG"
if [ "${@: -1}" = "test" ]; then n=$(cat "$STUB_DIR/xcui-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/xcui-n"
  [ "$n" -lt "${STUB_XCUITEST_FAILS:-0}" ] && { echo "** TEST FAILED **"; exit 65; }; echo "** TEST SUCCEEDED **"; exit 0; fi
mkdir -p build/verify/ios-derived/Build/Products/Debug-iphonesimulator/iosApp.app; exit 0''',
    # sw_vers: $STUB_MACOS; with STUB_SW_VERS_FAIL it still prints that, then fails.
    "sw_vers": r'''echo "$STUB_MACOS"; exit ${STUB_SW_VERS_FAIL:-0}''',
    "lockf": r'''echo "lockf $1 $2" >> "$STUB_LOG"; shift; exec "$@"''',
}
HOST = "testhost"
PROFILES = {"jvm_pipeline_ms": [f"jvm @ {HOST}"], "android_apk_bytes": ["build"], "android_dex_method_refs": ["build"],
            "android_cold_start_ms": [f"android 1 api1 1 @ {HOST}"], "android_export_ms": [f"android 1 api1 1 @ {HOST}"],
            "ios_cold_launch_ms": [f"ios iPhone-17 iOS-27-0 @ {HOST}", f"ios NEW-SIM @ {HOST}"],
            "ios_export_ms": [f"ios iPhone-17 iOS-27-0 @ {HOST}", f"ios NEW-SIM @ {HOST}"]}


class VerifyTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(dir=os.environ.get("VERIFY_TEST_TMP"))).resolve()
        self.repo, self.stub = self.tmp / "repo", self.tmp / "stub"
        (self.stub / "bin").mkdir(parents=True); (self.tmp / "home").mkdir(); (self.tmp / "sdk").mkdir()
        for name, body in STUBS.items():
            p = self.stub / "bin" / name
            p.write_text("#!/usr/bin/env bash\n" + body + "\n"); p.chmod(0o755)
        for rel in COPY:
            src, dst = REPO / rel, self.repo / rel
            if not src.exists():
                continue
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copytree(src, dst, ignore=shutil.ignore_patterns("__pycache__")) if src.is_dir() else shutil.copy2(src, dst)
        self.journeys(JOURNEYS)
        # The committed testmap, not edits in progress: edge expectations below are written against it.
        (self.repo / "docs/testmap").mkdir(parents=True)
        committed = subprocess.run(["git", "show", "HEAD:./map.yaml"], cwd=(REPO / "docs/testmap").resolve(),
                                   capture_output=True, check=True).stdout.decode()
        (self.repo / "docs/testmap/map.yaml").write_text(without_desktop_ref(committed, NO_DESKTOP_REF))
        (self.repo / ".gitignore").write_text("build/\n__pycache__/\n")
        (self.repo / "build.gradle.kts").write_text("// root\n")
        stand_in_export(self.stub / "export.jpg"); plain_export(self.stub / "plain.jpg"); stub_apk(self.stub / "app.apk")
        self.refs = map_refs((self.repo / "docs/testmap/map.yaml").read_text())
        self.write_results()
        self.baseline = self.tmp / "baseline.json"
        self.write_baseline()
        self.env = dict(os.environ, PATH=f"{self.stub / 'bin'}:{os.environ['PATH']}", HOME=str(self.tmp / "home"),
                        ANDROID_HOME=str(self.tmp / "sdk"), STUB_LOG=str(self.stub / "calls.log"),
                        STUB_DIR=str(self.stub), VERIFY_GRADLEW=str(self.stub / "bin/gradlew"), VERIFY_BOOT_TIMEOUT="30",
                        VERIFY_PERF_BASELINE=str(self.baseline), VERIFY_PERF_HOST=HOST, VERIFY_PERF_SAMPLES="3",
                        VERIFY_PERF_SETTLE_S="0", STUB_MACOS=f"{GOLDEN_MACOS}.0",
                        GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@t", GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@t")
        with socket.socket() as free:  # not the real gate's port, which may be busy
            free.bind(("127.0.0.1", 0)); self.port = free.getsockname()[1]
        self.env["VERIFY_DROIDSIM_PORT"] = str(self.port)
        for k in ("VERIFY_GRADLE_LOCK", "VERIFY_DRY_RUN", "ANDROID_USER_HOME"):
            self.env.pop(k, None)
        for cmd in (["init", "-q", "-b", "master"], ["add", "-A"], ["commit", "-qm", "base"], ["checkout", "-qb", "work"]):
            self.git(*cmd)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def journeys(self, js):
        (self.repo / "e2e/journeys.json").write_text(json.dumps(js, indent=1))

    def write_baseline(self, skip=()):
        size = os.path.getsize(self.stub / "app.apk") if (self.stub / "app.apk").exists() else 0
        med = {"jvm_pipeline_ms": 100, "android_apk_bytes": size or 1000, "android_dex_method_refs": 1000,
               "android_cold_start_ms": 500, "android_export_ms": 3000, "ios_cold_launch_ms": 1000, "ios_export_ms": 3000}
        data = {"tolerance": {"minRelative": 0.25, "spreadFactor": 3.0}, "samples": 7, "metrics": {
            m: {p: {"median": med[m], "spread": 0.02, "samples": 6} for p in ps} for m, ps in PROFILES.items() if m not in skip}}
        self.baseline.write_text(json.dumps(data))

    def write_results(self, state=None):
        """What the stub test tasks report: every map.yaml ref passed (shared/app/ios) unless `state` says
        otherwise; :desktopApp:test reports only its own test."""
        self.counts = {}
        for flavour in ("jvm", "ios"):
            xml, self.counts[flavour] = results_xml(self.refs, flavour, state)
            (self.stub / f"results-{flavour}.xml").write_text(xml)
        (self.stub / "results-desktopApp.xml").write_text(
            results_xml([("DesktopWindowMinimumSizeTest", "minimumSize")])[0])

    def edge_gap(self, edge):
        """The report's UNCOVERED line for an edge, or None."""
        return next((u for u in self.report["uncovered"] if u.startswith(f"edge {edge}:")), None)

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.repo, env=getattr(self, "env", None), check=True)

    def change(self, rel, commit=False, text="// changed\n"):
        p = self.repo / rel; p.parent.mkdir(parents=True, exist_ok=True); p.write_text(text)
        if commit:
            self.git("add", "-A"); self.git("commit", "-qm", "c")

    def verify(self, *args, **env):
        r = subprocess.run([str(self.repo / "scripts/verify.sh"), *args], cwd=self.repo, capture_output=True,
                           text=True, env=dict(self.env, **env), timeout=300)
        if os.environ.get("VERIFY_TEST_SHOW"):
            print(f"\n--- verify {' '.join(args)} {env} -> exit {r.returncode}\n{r.stdout}{r.stderr}")
        self.out = r.stdout + r.stderr
        latest = self.repo / "build/verify/latest.json"
        self.report = json.loads(latest.read_text()) if latest.exists() else None
        return r.returncode

    def calls(self):
        p = self.stub / "calls.log"
        return p.read_text() if p.exists() else ""

    def check(self, name):
        return next(c for c in self.report["checks"] if c["name"] == name)

    # --- selection, devices, verdicts ------------------------------------------------------------------
    def test_docs_only_passes_without_running_anything(self):
        self.change("docs/notes.md", commit=True); self.change("fastlane/x.txt")
        self.assertEqual(self.verify(), 0)
        self.assertIn("docs/assets-only diff", self.out); self.assertTrue(self.out.endswith("VERDICT: PASS\n"))
        self.assertEqual(self.calls(), "")
        self.assertTrue(self.report["dirty"]); self.assertEqual(self.report["checks"], [])

    def test_build_change_all_stubs_pass_on_reused_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--reuse-device"), 0, self.out)
        self.assertEqual({c["status"] for c in self.report["checks"]}, {"pass"})
        self.assertEqual(sorted(c["name"] for c in self.report["checks"] if c["layer"] == "L4"),
                         sorted(f"perf {m}" for m in PROFILES))
        calls = self.calls()
        self.assertIn("settings put global window_animation_scale 1.0", calls)  # restored on reused emulator
        self.assertIn("maestro --device emulator-5554 ", calls); self.assertIn("maestro --device SIM-1 ", calls)
        self.assertIn("e2e/prepare_media.py android emulator-5554",
                      (self.repo / self.check("journey pick-to-editor@android")["log"]).read_text())
        self.assertNotIn("emu kill", calls); self.assertNotIn("simctl shutdown", calls)

    def test_default_never_runs_on_foreign_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(), 0, self.out)
        calls = self.calls()
        for want in ("-avd EWM_API35 -port 5584 -read-only", "-s emulator-5584 emu kill", "simctl create EWM-Verify",
                     "simctl shutdown NEW-SIM", "maestro --device emulator-5584 ", "maestro --device NEW-SIM "):
            self.assertIn(want, calls)
        for never in ("--device emulator-5554", "-s emulator-5554", "--device SIM-1", "SIM-1"):
            self.assertNotIn(never, calls)

    def test_reuses_own_devices_already_up_without_stopping_them(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_OWN_UP="1"), 0, self.out)
        calls = self.calls()
        self.assertIn("maestro --device emulator-5584 ", calls); self.assertIn("maestro --device OWN-SIM ", calls)
        for never in ("emulator -avd", "emu kill", "simctl create", "simctl boot", "simctl shutdown", "SIM-1 "):
            self.assertNotIn(never, calls)

    def test_journey_failing_twice_fails(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--platform", "android", STUB_MAESTRO_FAILS="2"), 1)
        j = self.check("journey cold-launch@android")
        self.assertEqual((j["status"], j["attempts"], j["layer"]), ("fail", 2, "L2")); self.assertIn("VERDICT: FAIL", self.out)

    def test_export_check_args_are_passed_through(self):
        self.journeys([dict(JOURNEYS[2], id="export-png", platforms=["android"], exportCheckArgs=["--format", "jpeg", "--count", "1"])])
        self.change("e2e/flows/x.yaml")
        self.assertEqual(self.verify("--platform", "android"), 0, self.out)
        log = (self.repo / self.check("journey export-png@android")["log"]).read_text()
        self.assertRegex(log, r"e2e/check_export.py android emulator-5584 \d+ --format jpeg --count 1\n")

    def test_fail_then_pass_is_flaky_pass(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_MAESTRO_FAILS="1"), 0, self.out)
        self.assertEqual(self.report["flaky"], ["journey cold-launch@android"])

    def test_skip_device_on_product_diff_is_uncovered(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        self.assertEqual(self.verify("--skip-device"), 2)
        self.assertIn("journey pick-edit-export@android: --skip-device", self.report["uncovered"])
        self.assertIn("perf android_cold_start_ms: --skip-device", self.report["uncovered"])
        self.assertEqual(self.check("perf android_apk_bytes")["status"], "pass")  # build-only metric still runs
        self.assertNotIn("maestro", self.calls())

    def test_missing_roborazzi_is_uncovered(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_GRADLE_MISSING=":shared:verifyRoborazziDesktop"), 2)
        self.assertIn("gradle :shared:verifyRoborazziDesktop: task not found in project (missing)", self.report["uncovered"])

    def test_goldens_of_another_macos_major_version_are_uncovered(self):
        self.change(L1_ONLY)
        self.assertEqual(self.verify(STUB_MACOS=f"{GOLDEN_MACOS - 1}.4"), 2, self.out)
        c = self.check("gradle :shared:verifyRoborazziDesktop")
        self.assertEqual((c["status"], c["layer"]), ("not-run", "L1"))
        self.assertIn(f"macOS {GOLDEN_MACOS},", c["reason"]); self.assertIn(f"macOS {GOLDEN_MACOS - 1}.4 ", c["reason"])
        self.assertEqual(self.report["uncovered"], [f"gradle :shared:verifyRoborazziDesktop: {c['reason']}"])
        self.assertIn("VERDICT: UNCOVERED", self.out)
        self.assertEqual(self.check("gradle :shared:desktopTest")["status"], "pass")
        self.assertNotIn(":shared:verifyRoborazziDesktop", self.calls())

    def test_goldens_are_compared_on_another_minor_version_or_an_unknown_one(self):
        self.change(L1_ONLY)
        for env in ({"STUB_MACOS": f"{GOLDEN_MACOS}.9"}, {"STUB_MACOS": ""},
                    {"STUB_MACOS": f"{GOLDEN_MACOS - 1}.4", "STUB_SW_VERS_FAIL": "1"}):
            (self.stub / "calls.log").unlink(missing_ok=True)
            self.assertEqual(self.verify(**env), 0, self.out)
            self.assertEqual(self.check("gradle :shared:verifyRoborazziDesktop")["status"], "pass", env)
            self.assertIn(":shared:verifyRoborazziDesktop", self.calls())

    def test_gradle_failure_fails(self):
        self.change("shared/src/desktopTest/kotlin/X.kt")
        self.assertEqual(self.verify(STUB_GRADLE_FAIL=":shared:desktopTest"), 1)

    def test_shared_ui_change_is_covered_in_process(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.report["edge_coverage"]["pick-to-editor"], {"shared/ui": "journey pick-edit-export"})
        self.assertTrue(self.report["edge_coverage"]["launch-to-about"]["shared/ui"].startswith("in-process"))

    def test_ios_shell_change_lists_edges_only_ios_journeys_could_cover(self):
        self.change("iosApp/iosApp/ContentView.swift")
        self.assertEqual(self.verify(), 2)
        edges = [u for u in self.report["uncovered"] if u.startswith("edge ")]
        self.assertTrue(self.edge_gap("ios-library-read-upsell").startswith(
            "edge ios-library-read-upsell: changed iosApp code has no passing journey or in-process test (iosApp: no "
            "passing ios journey lists it; no in-process task runs this platform shell's code)"), self.edge_gap("ios-library-read-upsell"))
        self.assertFalse(any(u.startswith("edge pick-to-editor:") for u in edges))
        self.assertEqual(self.report["selected"]["journeys"], ["pick-to-editor@ios", "pick-edit-export@ios"])
        self.assertEqual(self.report["selected"]["perf"], ["ios_cold_launch_ms"])

    def test_boots_and_shuts_down_only_its_own_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_NO_EMULATOR="1", STUB_NO_SIM="1"), 0, self.out)
        calls = self.calls()
        for want in ("-avd EWM_API35 -port 5584 -read-only -no-snapshot-save -no-window", "-s emulator-5584 emu kill",
                     "simctl create EWM-Verify iphone-17-pro com.apple.CoreSimulator.SimRuntime.iOS-27-0",
                     "simctl shutdown NEW-SIM", "maestro --device NEW-SIM test -e APP_ID=me.rosuh.easywatermark.ios"):
            self.assertIn(want, calls)
        self.assertNotIn("window_animation_scale 1.0", calls)  # no restore on a device we booted

    def test_skip_build_without_artifacts_is_uncovered(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--skip-build", "--platform", "android"), 2)
        self.assertTrue(any(u.startswith("build android: no built app") for u in self.report["uncovered"]))

    def test_ios_in_process_tests_are_l1_and_cover_shared_but_not_ios_shell(self):
        self.change("shared/src/iosMain/kotlin/me/rosuh/easywatermark/X.kt")
        self.verify("--skip-device")
        self.assertEqual(self.report["selected"]["gradle"], [":shared:iosSimulatorArm64Test"])
        c = self.check("gradle :shared:iosSimulatorArm64Test")
        self.assertEqual((c["layer"], c["status"], c["tests"]["tests"]), ("L1", "pass", self.counts["ios"]["tests"]))
        self.assertFalse(any(v.startswith("in-process") for e in self.report["edge_coverage"].values()
                             for o, v in e.items() if o == "iosApp" and v))
        self.change("shared/src/iosTest/kotlin/me/rosuh/easywatermark/XTest.kt")
        self.verify("--skip-device")
        self.assertFalse(any("iosTest is not run" in u for u in self.report["uncovered"]))
        self.change("build.gradle.kts"); (self.stub / "calls.log").unlink()
        self.verify("--platform", "android", "--skip-device")
        self.assertIn("gradle :shared:iosSimulatorArm64Test: excluded by --platform android", self.report["uncovered"])
        self.assertNotIn(":shared:iosSimulatorArm64Test", self.calls())

    def test_xcuitest_entry_runs_only_testing_and_covers_ios_shell(self):
        self.journeys(JOURNEYS + [{"id": "upsell-ui", "kind": "xcuitest", "platforms": ["ios"],
                                   "target": "iosAppUITests/PickerFlowUITests/testPhotosPickerOpens",
                                   "covers": ["ios-library-read-upsell"]}])
        self.change("iosApp/iosApp/ContentView.swift")
        self.verify(STUB_XCUITEST_FAILS="1")
        c = self.check("xcuitest upsell-ui@ios")
        self.assertEqual((c["layer"], c["status"], c["attempts"]), ("L2", "flaky", 2))
        self.assertIn("-destination platform=iOS Simulator,id=NEW-SIM -derivedDataPath build/verify/ios-derived "
                      "-only-testing:iosAppUITests/PickerFlowUITests/testPhotosPickerOpens CODE_SIGNING_ALLOWED=NO",
                      self.calls())
        self.assertEqual(self.report["edge_coverage"]["ios-library-read-upsell"]["iosApp"], "xcuitest upsell-ui")
        self.assertFalse(any(u.startswith("edge ios-library-read-upsell") for u in self.report["uncovered"]))
        self.verify(STUB_XCUITEST_FAILS="5")
        self.assertEqual(self.check("xcuitest upsell-ui@ios")["status"], "fail")
        self.assertIsNotNone(self.edge_gap("ios-library-read-upsell"))

    def test_instrumented_entry_runs_on_own_emulator_and_covers_app_shell(self):
        entry = {"id": "gestures-android", "kind": "instrumented", "platforms": ["android"],
                 "target": "me.rosuh.easywatermark.ui.PreviewGestureDeviceTest", "covers": ["editor-preview-gestures"]}
        self.journeys(JOURNEYS + [entry])
        self.change("app/src/main/java/me/rosuh/easywatermark/ui/AndroidEditorScreen.kt")
        self.verify(STUB_INSTRUMENT_FAILS="1")
        c = self.check("instrumented gestures-android@android")
        self.assertEqual((c["layer"], c["status"], c["attempts"]), ("L2", "flaky", 2))
        calls = self.calls()
        self.assertIn(":app:assembleDebugAndroidTest", calls)
        self.assertIn("adb -s emulator-5584 install -r -t ", calls)
        self.assertIn("adb -s emulator-5584 shell pm clear me.rosuh.easywatermark.debug", calls)
        self.assertIn("adb -s emulator-5584 shell am instrument -w -e class me.rosuh.easywatermark.ui.PreviewGestureDeviceTest "
                      "me.rosuh.easywatermark.debug.test/androidx.test.runner.AndroidJUnitRunner", calls)
        self.assertNotIn("emulator-5554", calls)
        self.assertEqual(self.report["edge_coverage"]["editor-preview-gestures"]["app"], "instrumented gestures-android")
        self.verify(STUB_INSTRUMENT_FAILS="5")
        self.assertEqual(self.check("instrumented gestures-android@android")["status"], "fail")
        self.assertIn("VERDICT: FAIL", self.out)

    def test_android_test_change_runs_its_instrumented_entry_only(self):
        entry = {"id": "gestures-android", "kind": "instrumented", "platforms": ["android"],
                 "target": "me.rosuh.easywatermark.ui.PreviewGestureDeviceTest", "covers": ["editor-preview-gestures"]}
        self.journeys(JOURNEYS + [entry])
        self.git("add", "-A"); self.git("commit", "-qm", "manifest"); self.git("branch", "-f", "master")  # in the base
        self.change("app/src/androidTest/java/me/rosuh/easywatermark/ui/PreviewGestureDeviceTest.kt")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.report["selected"]["journeys"], ["gestures-android@android"])
        self.assertEqual(self.check("instrumented gestures-android@android")["status"], "pass")
        self.change("app/src/androidTest/java/me/rosuh/easywatermark/render/OtherGoldenTest.kt")
        self.assertEqual(self.verify(), 2)
        self.assertTrue(any(u.startswith("app/src/androidTest/* (1 changed)") for u in self.report["uncovered"]),
                        self.report["uncovered"])

    # --- droidsim (ADR-0049) ---------------------------------------------------------------------------
    def droidsim(self, *entries, pack="1.2.3"):
        """These entries on top of JOURNEYS, in the base commit; droidsim's pack for CLI version `pack` (None: absent)."""
        self.journeys(JOURNEYS + list(entries))
        self.git("add", "-A"); self.git("commit", "-qm", "manifest"); self.git("branch", "-f", "master")
        if pack:
            exe = self.tmp / f"home/.android/cli/packs/{pack}/apksim/bin/apksim"
            exe.parent.mkdir(parents=True); exe.write_text("")

    def selected(self, *paths):
        """The journeys a diff of just these paths selects."""
        self.git("checkout", "-q", "-B", "work", "master"); self.git("clean", "-fdq")
        for p in paths:
            self.change(p)
        self.assertEqual(self.verify(VERIFY_DRY_RUN="1"), 0, self.out)
        return [j for j in self.out.split("journeys: ", 1)[1].splitlines()[0].strip("[] ").replace("'", "").split(", ") if j]

    def assert_droidsim_gone(self, starts):
        apps = (self.stub / "apps").read_text().split()
        self.assertEqual(len(apps), starts)
        for pid in map(int, apps):
            with self.assertRaises(ProcessLookupError):
                os.kill(pid, 0)
        self.assertFalse((self.tmp / "home/.apksim/run/ewm-verify").exists())
        self.assertIn(f"adb disconnect 127.0.0.1:{self.port}", self.calls())

    def test_droidsim_selection_follows_the_diff(self):
        self.droidsim(RENDER, GESTURES)
        java = "java/me/rosuh/easywatermark"
        for p in (f"shared/src/commonMain/kotlin/me/rosuh/easywatermark/render/Pipe.kt", f"app/src/main/{java}/render/R.kt",
                  f"app/src/androidTest/{java}/render/CellTest.kt", f"app/src/androidTest/{java}/render/ExportTest.kt"):
            self.assertIn("render@android (droidsim)", self.selected(p), p)
        self.assertEqual(self.selected(f"app/src/androidTest/{java}/render/ExportTest.kt"), ["render@android (droidsim)"])
        self.assertEqual(self.selected(f"app/src/androidTest/{java}/ui/DeviceUi.kt"), ["gestures@android (droidsim)"])
        got = self.selected("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        self.assertIn("gestures@android (droidsim)", got); self.assertNotIn("render@android (droidsim)", got)
        self.assertIn("pick-edit-export@android", got)  # a path that selects an entry still follows RULES
        self.assertEqual(self.selected("iosApp/iosApp/ContentView.swift", "docs/x.md"), ["pick-to-editor@ios", "pick-edit-export@ios"])
        self.assertEqual(self.selected(f"app/src/androidTest/{java}/render/OtherTest.kt"), [])
        self.assertIn("this class is not one", self.out)

    def test_quick_tier_runs_droidsim_entries_and_can_pass(self):
        self.droidsim(RENDER, GESTURES)
        self.change(GESTURE_TEST); self.change("app/src/androidTest/java/me/rosuh/easywatermark/render/CellTest.kt")
        self.assertEqual(self.verify("--tier", "quick"), 0, self.out)
        for name in ("render", "gestures"):
            c = self.check(f"instrumented {name}@droidsim")
            self.assertEqual((c["layer"], c["status"], c["device"], c["attempts"]), ("L2", "pass", "droidsim", 1))
        self.assertEqual(self.report["droidsim"], {"version": "droidsim 0.1.0-x", "cli": "1.2.3", "unavailable": None})
        self.assertIn("- droidsim: droidsim 0.1.0-x (Android CLI 1.2.3)", self.out)
        calls, dev = self.calls(), f"127.0.0.1:{self.port}"
        self.assertIn(f"apksim -- adbd --port {self.port} --headless --instance ewm-verify", calls)
        self.assertIn(f"adb -s {dev} shell am instrument -w -e class {','.join(RENDER['target'])} ", calls)
        for never in ("emulator -avd", "maestro", "pm clear", "-s emulator-", "xcrun"):
            self.assertNotIn(never, calls)
        self.assert_droidsim_gone(starts=2)  # a new instance per entry: empty app data
        self.assertEqual(len(list((self.repo / self.check("instrumented render@droidsim")["log"]).parent.glob("droidsim-adbd-*"))), 2)
        self.assertEqual(self.verify("--status"), 0, self.out)

    def test_quick_tier_still_owes_the_other_device_checks(self):
        self.droidsim(GESTURES)
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        self.assertEqual(self.verify("--tier", "quick"), 2, self.out)
        self.assertEqual(self.check("instrumented gestures@droidsim")["status"], "pass")
        self.assertIn("journey pick-edit-export@android: not run in --tier quick (L1 and droidsim only)", self.report["uncovered"])
        self.assertEqual(self.report["edge_coverage"]["editor-preview-gestures"]["shared/ui"], "instrumented gestures")

    def test_change_tier_runs_droidsim_before_the_emulator_boots(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        self.assertEqual(self.verify(), 0, self.out)
        self.assertNotIn("emulator -avd", self.calls())  # nothing else needs one
        self.change("app/src/main/java/me/rosuh/easywatermark/ui/AndroidEditorScreen.kt"); (self.stub / "calls.log").unlink()
        self.verify()
        calls = self.calls()
        self.assertLess(calls.index(f"adb -s 127.0.0.1:{self.port} shell am instrument"), calls.index("emulator -avd"))
        self.assertLess(calls.index("adb disconnect"), calls.index("emulator -avd"))  # and is stopped by then
        self.assertNotIn("adb -s emulator-5584 shell am instrument", calls)
        self.assertEqual(calls.count(":app:assembleDebug\n"), 1)
        self.assertEqual(self.report["edge_coverage"]["editor-preview-gestures"]["app"], "instrumented gestures")

    def test_release_tier_runs_droidsim_entries_on_both_devices(self):
        self.droidsim(GESTURES)
        self.verify("--tier", "release", "--platform", "android")
        self.assertEqual([(c["device"], c["status"]) for c in self.report["checks"] if c.get("kind") == "instrumented"],
                         [("droidsim", "pass"), ("emulator-5584", "pass")])
        self.assertEqual(self.verify("--tier", "release", "--platform", "android", STUB_INSTRUMENT_FAILS="9"), 1)
        self.assertEqual(self.check("instrumented gestures@droidsim")["status"], "pass")
        self.assertEqual(self.check("instrumented gestures@android")["status"], "fail")
        self.assertNotIn("fallback", self.check("instrumented gestures@android"))

    def test_droidsim_not_installed_falls_back_and_never_calls_the_cli(self):
        self.droidsim(GESTURES, pack=None)
        self.change(GESTURE_TEST)
        self.assertEqual(self.verify(), 0, self.out)
        c = self.check("instrumented gestures@android")
        self.assertEqual((c["status"], c["device"]), ("pass", "emulator-5584"))
        self.assertIn("droidsim is not installed", c["fallback"]); self.assertIn("instead of droidsim: droidsim is not", self.out)
        self.assertEqual(self.verify("--tier", "quick"), 2, self.out)
        self.assertTrue(any(u.startswith("instrumented gestures@android: droidsim is not installed") and
                            u.endswith("no emulator in --tier quick") for u in self.report["uncovered"]), self.report["uncovered"])
        self.assertNotIn("android -", self.calls())  # even `android --version` can download the CLI

    def test_droidsim_pack_of_another_cli_version_is_not_used(self):
        self.droidsim(GESTURES, pack="1.2.2")  # `android apksim` of CLI 1.2.3 would download its own
        self.change(GESTURE_TEST)
        self.assertEqual(self.verify(), 0, self.out)
        self.assertIn("no droidsim pack for Android CLI 1.2.3", self.check("instrumented gestures@android")["fallback"])
        self.assertNotIn("apksim", self.calls())

    def test_droidsim_start_is_retried_once_then_falls_back(self):
        self.droidsim(RENDER, GESTURES)
        self.change(GESTURE_TEST); self.change("app/src/androidTest/java/me/rosuh/easywatermark/render/CellTest.kt")
        self.assertEqual(self.verify("--tier", "quick", STUB_DROIDSIM_START_FAILS="1"), 0, self.out)
        self.assertEqual(self.check("instrumented render@droidsim")["status"], "pass")  # not a test retry: no flaky
        (self.stub / "start-n").unlink(); (self.stub / "calls.log").unlink()
        self.assertEqual(self.verify(STUB_DROIDSIM_START_FAILS="9"), 0, self.out)
        self.assertEqual(self.calls().count("apksim -- adbd"), 2)  # once for the run, not per entry
        for name in ("render", "gestures"):
            self.assertIn("droidsim did not start, twice", self.check(f"instrumented {name}@android")["fallback"])

    def test_droidsim_port_in_use_falls_back_and_leaves_the_owner_alone(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        theirs = self.tmp / "home/.apksim/run/ewm-verify"; theirs.mkdir(parents=True)
        with socket.socket() as s:
            s.bind(("127.0.0.1", self.port)); s.listen(5)
            self.assertEqual(self.verify(), 0, self.out)
        self.assertIn(f"droidsim port {self.port} is in use", self.check("instrumented gestures@android")["fallback"])
        self.assertNotIn("adbd", self.calls()); self.assertTrue(theirs.exists())

    def test_droidsim_test_failure_is_final(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        self.assertEqual(self.verify(STUB_DROIDSIM_TEST_FAILS="1"), 0, self.out)
        self.assertEqual(self.report["flaky"], ["instrumented gestures@droidsim"])
        (self.stub / "ds-n").unlink()
        self.assertEqual(self.verify(STUB_DROIDSIM_TEST_FAILS="9"), 1, self.out)
        c = self.check("instrumented gestures@droidsim")
        self.assertEqual((c["status"], c["attempts"]), ("fail", 2))
        self.assertNotIn("emulator -avd", self.calls()); self.assertNotIn("instrumented gestures@android", self.out)
        # The retry cannot start: still the test's failure, not a reason to try the emulator.
        (self.stub / "ds-n").unlink(); (self.stub / "start-n").write_text("0")
        stop = self.stub / "bin/android"
        stop.write_text(stop.read_text().replace('[ "$n" -lt "${STUB_DROIDSIM_START_FAILS:-0}" ]', '[ "$n" -ge 1 ]'))
        self.assertEqual(self.verify(STUB_DROIDSIM_TEST_FAILS="9"), 1, self.out)
        c = self.check("instrumented gestures@droidsim")
        self.assertEqual((c["status"], c["attempts"]), ("fail", 1)); self.assertIn("no retry: droidsim did not start", c["reason"])
        self.assertNotIn("emulator -avd", self.calls())

    def test_every_class_of_an_entry_must_run_a_test(self):
        self.droidsim(RENDER)
        self.change("app/src/androidTest/java/me/rosuh/easywatermark/render/CellTest.kt")
        self.assertEqual(self.verify("--tier", "quick", STUB_SILENT_CLASS=RENDER["target"][1]), 1, self.out)
        self.assertEqual(self.check("instrumented render@droidsim")["status"], "fail")

    def test_skip_device_skips_droidsim(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        for tier in ("quick", "change"):
            self.assertEqual(self.verify("--skip-device", "--tier", tier), 2, self.out)
            self.assertIn("instrumented gestures@android: --skip-device", self.report["uncovered"])
        self.assertNotIn("android -", self.calls())

    def test_sigterm_stops_droidsim_and_removes_only_its_instance(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        other = self.tmp / "home/.apksim/run/someone-else"; other.mkdir(parents=True)
        p = subprocess.Popen([str(self.repo / "scripts/verify.sh"), "--tier", "quick"], cwd=self.repo, stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL, env=dict(self.env, STUB_DROIDSIM_HANG="1"))
        deadline = time.time() + 60
        while "am instrument" not in self.calls() and time.time() < deadline:
            time.sleep(0.1)
        self.assertTrue((self.tmp / "home/.apksim/run/ewm-verify").exists())
        p.send_signal(signal.SIGTERM)
        self.assertEqual(p.wait(30), 143)
        self.assert_droidsim_gone(starts=1)
        self.assertTrue(other.exists())

    # --- run records ----------------------------------------------------------------------------------
    def test_runs_get_their_own_directory_latest_copy_and_pruning(self):
        runs = self.repo / "build/verify/runs"
        for i in range(25):
            (runs / f"20000101T0000{i:02d}Z-old").mkdir(parents=True)
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--skip-device"), 0, self.out); first = self.report["run"]
        self.assertEqual(self.verify("--skip-device"), 0, self.out); second = self.report["run"]
        self.assertNotEqual(first, second)
        dirs = sorted(p.name for p in runs.iterdir())
        self.assertEqual(len(dirs), 20); self.assertEqual(dirs[-2:], sorted([first, second]))
        for d in (first, second):
            self.assertTrue((runs / d / "report.json").is_file()); self.assertTrue((runs / d / "summary.md").is_file())
        self.assertTrue((runs / second / "logs/gradle-shared-desktopTest.log").is_file())
        self.assertRegex(second, r"^\d{8}T\d{6}Z-[0-9a-f]+-dirty(\.\d+)?$")
        self.assertEqual((self.repo / "build/verify/latest.md").read_text(), (runs / second / "summary.md").read_text())
        self.assertEqual(json.loads((runs / second / "report.json").read_text())["tree"], self.report["tree_end"])

    def test_status_follows_tree_content(self):
        t = time.time(); self.assertEqual(self.verify("--status"), 0)  # no changes: nothing to verify
        self.assertLess(time.time() - t, 2.0); self.assertIn("VERIFIED: no changes", self.out)
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--status"), 3); self.assertIn("UNVERIFIED", self.out)
        self.assertTrue(self.out.rstrip().endswith("run: scripts/verify.sh"))
        self.assertEqual(self.verify("--skip-device"), 0, self.out)
        t = time.time(); self.assertEqual(self.verify("--status"), 0, self.out); self.assertLess(time.time() - t, 2.0)
        self.change("docs/later.md")  # docs after the run: still verified
        self.assertEqual(self.verify("--status"), 0, self.out); self.assertIn("only docs/assets changed", self.out)
        self.git("add", "-A"); self.git("commit", "-qm", "verified work")  # committing keeps the content stamp
        self.assertEqual(self.verify("--status"), 0, self.out)
        self.change(L1_ONLY, text="// changed again\n")
        self.assertEqual(self.verify("--status"), 3); self.assertIn("product files changed since the last PASS run", self.out)
        before = self.calls().count("gradlew")
        self.verify("--status"); self.assertEqual(self.calls().count("gradlew"), before)  # no builds

    def test_status_ignores_weakened_or_failed_runs(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--skip-build", "--platform", "android"), 2)
        self.assertEqual(self.verify("--status"), 3); self.assertIn("verdict UNCOVERED", self.out)
        self.assertEqual(self.verify(STUB_GRADLE_FAIL=":app:testDebugUnitTest"), 1)
        self.assertEqual(self.verify("--status"), 3); self.assertIn("verdict FAIL", self.out)
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.verify("--status"), 0, self.out)

    def test_status_docs_only_diff_is_verified_without_runs(self):
        self.change("docs/x.md")
        self.assertEqual(self.verify("--status"), 0); self.assertIn("docs/assets-only", self.out)
        self.assertFalse((self.repo / "build/verify").exists())

    def run_script(self, rel, stdin="", **env):
        r = subprocess.run([str(self.repo / rel)], cwd=self.repo, input=stdin, capture_output=True, text=True,
                           env=dict(self.env, **env), timeout=300)
        self.out = r.stdout + r.stderr
        return r.returncode

    def test_stop_hook_blocks_only_unverified_product_changes(self):
        self.change("docs/x.md")
        self.assertEqual((self.run_script("scripts/verify-stop-hook.sh"), self.out), (0, ""))
        self.change(L1_ONLY)
        t = time.time(); self.assertEqual(self.run_script("scripts/verify-stop-hook.sh"), 2)
        self.assertLess(time.time() - t, 2.0)
        self.assertEqual(self.out, "product files changed since the last verified run: run scripts/verify.sh\n")
        self.assertEqual(self.run_script("scripts/verify-stop-hook.sh", '{"stop_hook_active": true}'), 0)
        self.assertEqual(self.calls(), "")  # never builds
        self.assertEqual(self.verify("--skip-device"), 0, self.out)
        self.assertEqual((self.run_script("scripts/verify-stop-hook.sh"), self.out), (0, ""))

    def test_pre_push_hook_runs_quick_tier_when_unverified(self):
        self.change(L1_ONLY)
        self.assertEqual(self.run_script("scripts/hooks/pre-push"), 0, self.out)
        self.assertEqual(self.report_tier(), "quick")
        n = self.calls().count("gradlew")
        self.assertEqual(self.run_script("scripts/hooks/pre-push"), 0, self.out)  # now verified: no build
        self.assertEqual(self.calls().count("gradlew"), n)
        self.change("build.gradle.kts")
        self.assertEqual(self.run_script("scripts/hooks/pre-push"), 0, self.out)
        self.assertIn("device/perf checks are owed", self.out)
        self.assertEqual(self.run_script("scripts/hooks/pre-push", STUB_GRADLE_FAIL=":app:testDebugUnitTest"), 1)
        self.assertIn("push blocked", self.out)

    def report_tier(self):
        return json.loads((self.repo / "build/verify/latest.json").read_text())["selection"]["tier"]

    # --- executed vs cached ---------------------------------------------------------------------------
    def test_gradle_execution_and_test_counts_are_reported(self):
        self.change(L1_ONLY)
        n = self.counts["jvm"]
        # Cached with its result XML on disk (restored outputs): accepted as is, no re-execution.
        (self.repo / "shared/build/test-results/desktopTest").mkdir(parents=True)
        shutil.copy(self.stub / "results-jvm.xml", self.repo / "shared/build/test-results/desktopTest/TEST-S.xml")
        self.assertEqual(self.verify("--skip-device", STUB_GRADLE_CACHED=":shared:desktopTest"), 0, self.out)
        c = self.check("gradle :shared:desktopTest")
        self.assertEqual((c["execution"], c["evidence"]), ("from-cache", f"{len(self.refs) + 1} test results"))
        self.assertEqual(c["tests"], {"tests": n["tests"], "failures": 0, "skipped": 1, "suites": 1})
        self.assertNotIn(":shared:desktopTest --rerun", self.calls())
        r = self.check("gradle :shared:verifyRoborazziDesktop")
        self.assertEqual(r["execution"], "executed")
        self.assertEqual(r["tasks"], {":shared:verifyRoborazziDesktop": "executed", ":shared:desktopTest": "executed"})
        self.assertIn("from-cache", self.out); self.assertIn(f"{n['tests']} (0 failed, 1 skipped)", self.out)
        self.assertIn("gradlew --console=plain --max-workers=8 :shared:desktopTest\n", self.calls())
        self.assertEqual(self.verify("--skip-device", "--rerun"), 0, self.out)
        calls = self.calls()
        self.assertIn(":shared:desktopTest --rerun\n", calls)
        self.assertIn(":shared:verifyRoborazziDesktop --rerun :shared:desktopTest --rerun\n", calls)
        self.assertTrue(self.report["selection"]["rerun"])

    # --- in-process evidence: JUnit XML of this run ---------------------------------------------------------
    def test_in_process_credit_needs_a_passed_testcase_in_this_runs_xml(self):
        ref = ("L1ProductUiTest", "textEditSheetUpdatesWatermark")  # editor-to-text-edit-sheet's only L0/L1 ref
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        for state, said in (("skipped", "skipped"), ("failed", "failed"), ("missing", "no result")):
            self.write_results({ref: state})
            self.assertEqual(self.verify("--tier", "quick"), 2, self.out)
            gap = self.edge_gap("editor-to-text-edit-sheet")
            self.assertIsNotNone(gap, state)
            self.assertIn("shared/ui: no passing journey lists it; no L0/L1 ref passed in :shared:desktopTest, "
                          ":app:testDebugUnitTest, :shared:iosSimulatorArm64Test, :desktopApp:test: "
                          f"L1ProductUiTest.textEditSheetUpdatesWatermark ({said})", gap)
            self.assertIsNone(self.report["edge_coverage"]["editor-to-text-edit-sheet"]["shared/ui"])
        self.write_results()
        self.assertEqual(self.verify("--tier", "quick"), 2, self.out)  # quick still owes device checks
        self.assertIsNone(self.edge_gap("editor-to-text-edit-sheet"))
        self.assertEqual(self.report["edge_coverage"]["editor-to-text-edit-sheet"]["shared/ui"],
                         "in-process :shared:desktopTest L1ProductUiTest.textEditSheetUpdatesWatermark")

    def test_kotlin_native_results_credit_shared_owners(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        ref = ("L1ProductUiTest", "textEditSheetUpdatesWatermark")
        jvm, _ = results_xml(self.refs, "jvm", {ref: "missing"})
        (self.stub / "results-jvm.xml").write_text(jvm)  # only the K/N task has it
        self.verify("--tier", "quick")
        self.assertEqual(self.report["edge_coverage"]["editor-to-text-edit-sheet"]["shared/ui"],
                         "in-process :shared:iosSimulatorArm64Test L1ProductUiTest.textEditSheetUpdatesWatermark")

    def test_skipped_task_with_stale_xml_gives_no_evidence(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        for d in ("shared/build/test-results/desktopTest", "app/build/test-results/testDebugUnitTest",
                  "shared/build/test-results/iosSimulatorArm64Test", "desktopApp/build/test-results/test"):
            (self.repo / d).mkdir(parents=True)
            shutil.copy(self.stub / "results-jvm.xml", self.repo / d / "TEST-S.xml")  # left by an earlier tree
        tasks = ":shared:desktopTest :app:testDebugUnitTest :shared:iosSimulatorArm64Test :desktopApp:test"
        self.assertEqual(self.verify("--tier", "quick", STUB_GRADLE_SKIPPED=tasks), 2, self.out)
        self.assertEqual(self.check("gradle :shared:desktopTest")["evidence"], "no JUnit XML from this run (skipped)")
        self.assertIn("shared/ui: no passing journey lists it; no JUnit results from :shared:desktopTest, "
                      ":app:testDebugUnitTest, :shared:iosSimulatorArm64Test, :desktopApp:test in this run",
                      self.edge_gap("editor-to-text-edit-sheet"))
        self.assertFalse([e for e, o in self.report["edge_coverage"].items() if any(o.values())])

    def test_cached_test_task_without_xml_is_executed(self):
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--skip-device", STUB_GRADLE_CACHED=":app:testDebugUnitTest"), 0, self.out)
        c = self.check("gradle :app:testDebugUnitTest")
        self.assertEqual((c["execution"], c["evidence"]), ("executed", f"{len(self.refs) + 1} test results"))
        self.assertIn("gradlew --console=plain --max-workers=8 :app:testDebugUnitTest --rerun\n", self.calls())
        self.assertIn("was from-cache but left no JUnit XML; executing it with --rerun",
                      (self.repo / c["log"]).read_text())

    def test_evidence_is_read_before_the_perf_probe_rewrites_the_xml(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/render/Pipe.kt")  # selects jvm_pipeline_ms
        self.verify("--skip-device")
        self.assertIn("PipelinePerfProbeTest --rerun", self.calls())
        left = (self.repo / "shared/build/test-results/desktopTest/TEST-P.xml").read_text()
        self.assertIn("PipelinePerfProbeTest", left)  # what is on disk at the end is the probe only
        self.assertTrue(self.report["edge_coverage"]["editor-filmstrip-switch"]["shared/session"]
                        .startswith("in-process :shared:desktopTest "), self.report["edge_coverage"]["editor-filmstrip-switch"])

    # --- desktop shell ---------------------------------------------------------------------------------
    def test_desktop_shell_change_is_covered_only_by_desktop_shell_checks(self):
        self.journeys(JOURNEYS + [DESKTOP])
        self.git("add", "-A"); self.git("commit", "-qm", "manifest"); self.git("branch", "-f", "master")  # in the base
        self.change("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        self.assertEqual(self.verify(), 2, self.out)
        self.assertEqual(self.report["selected"]["gradle"], [":desktopApp:test"])
        self.assertEqual(self.report["selected"]["journeys"], ["desktop-export@desktop"])
        calls = self.calls()
        self.assertNotIn(":shared:desktopTest", calls); self.assertNotIn("maestro", calls)
        self.assertRegex(calls, r":desktopApp:run --args=--headless '\S+/e2e/fixtures/ewm-e2e-fixture.jpg' '\S+/export.jpg'")
        c = self.check("desktop-headless desktop-export@desktop")
        self.assertEqual((c["layer"], c["status"]), ("L2", "pass"))
        log = (self.repo / c["log"]).read_text()
        self.assertRegex(log, r"e2e/check_export.py desktop \S+desktop-desktop-export \d+ --count 1\n")
        self.assertIn("EXPORT CHECK PASS", log)
        self.assertEqual(self.report["edge_coverage"]["export-save-success"], {"desktopApp": "desktop-headless desktop-export"})
        self.assertIn("desktopApp: no passing desktop journey lists it; no L0/L1 ref passed in :desktopApp:test: "
                      "DesktopWindowShellTest.launchPick_importsChosenImagesIntoSessionAndEditor (no result), "
                      "DesktopImportExportSemanticsTest.commitImport_updatesSessionSelection_withoutCallingExportPort "
                      "(no result)", self.edge_gap("pick-to-editor"))
        self.assertIn("desktopApp: no passing desktop journey lists it; no L0/L1 ref passed in :desktopApp:test: "
                      "DesktopWindowShellTest.iconPicker_importsStickerIntoConfigAndPreview (no result)",
                      self.edge_gap("editor-to-icon-picker"))
        self.assertIn("map.yaml lists no L0/L1 ref for platform desktop", self.edge_gap(NO_DESKTOP_REF))
        # The shell writes an unwatermarked copy: the check fails, and it covers nothing.
        self.assertEqual(self.verify(STUB_DESKTOP_EXPORT="plain.jpg"), 1, self.out)
        c = self.check("desktop-headless desktop-export@desktop")
        self.assertEqual(c["status"], "fail")
        self.assertIn("-> no watermark", (self.repo / c["log"]).read_text())
        self.assertIsNotNone(self.edge_gap("export-save-success"))
        # Excluded platform: listed, not run.
        self.assertEqual(self.verify("--platform", "android,ios"), 2)
        self.assertIn("desktop-headless desktop-export@desktop: excluded by --platform android,ios", self.report["uncovered"])

    def test_shared_desktop_main_counts_only_desktop_tagged_shared_tests_for_the_shell(self):
        self.change("shared/src/desktopMain/kotlin/me/rosuh/easywatermark/session/DesktopExportPipelinePort.kt")
        self.verify("--skip-device")
        self.assertEqual(self.report["selected"]["gradle"],
                         [":shared:desktopTest", ":shared:verifyRoborazziDesktop", ":desktopApp:test"])
        # Not L1ProductUiTest.exportViaFakePortShowsSuccess (a fake port), though it is the edge's first ref.
        self.assertEqual(self.report["edge_coverage"]["export-save-success"]["desktopApp"],
                         "in-process :shared:desktopTest DesktopExportPipelinePortTest."
                         "exportOne_happyPath_uniqueDestination_preservesOffset_andMatchesPreviewPixels")
        self.assertIn("map.yaml lists no L0/L1 ref for platform desktop", self.edge_gap(NO_DESKTOP_REF))

    def test_release_tier_device_journeys_do_not_cover_platform_shells_elsewhere(self):
        self.change("docs/x.md")
        self.assertEqual(self.verify("--tier", "release"), 2, self.out)
        cov = self.report["edge_coverage"]["export-save-success"]
        self.assertEqual((cov["shared/ui"], cov["app/session"], cov["iosApp"]), ("journey pick-edit-export",) * 3)
        self.assertIsNone(cov["desktopApp"])
        self.assertIn("desktopApp: no passing desktop journey lists it", self.edge_gap("export-save-success"))
        self.journeys(JOURNEYS + [DESKTOP])
        self.assertEqual(self.verify("--tier", "release"), 2, self.out)
        self.assertEqual(self.report["edge_coverage"]["export-save-success"]["desktopApp"], "desktop-headless desktop-export")
        self.assertIsNone(self.edge_gap("export-save-success"))

    def test_gradle_lock_wraps_gradle_and_xcodebuild(self):
        self.change("build.gradle.kts")
        lock = str(self.tmp / "gradle.lock")
        self.assertEqual(self.verify(VERIFY_GRADLE_LOCK=lock), 0, self.out)
        calls = self.calls()
        self.assertGreaterEqual(calls.count(f"lockf {lock} "), 7)  # 4 L1 tasks, probe, assembleDebug, xcodebuild
        self.assertIn(f"lockf {lock} xcodebuild", calls)
        self.assertNotIn(f"lockf {lock} maestro", calls)

    # --- tiers and layers -----------------------------------------------------------------------------
    def test_quick_tier_runs_l1_only_and_never_passes_device_needs(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--tier", "quick"), 2)
        calls = self.calls()
        for never in ("maestro", "emulator ", "xcrun", "assembleDebug", "PipelinePerfProbeTest"):
            self.assertNotIn(never, calls)
        self.assertIn("journey pick-edit-export@ios: not run in --tier quick (L1 and droidsim only)", self.report["uncovered"])
        self.assertIn("perf jvm_pipeline_ms: not run in --tier quick (L1 and droidsim only)", self.report["uncovered"])
        self.assertEqual(self.report["selection"]["tier"], "quick")
        self.assertEqual({c["layer"] for c in self.report["checks"]}, {"L1"})

    def test_quick_tier_passes_when_the_diff_needs_only_l1(self):
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--tier", "quick"), 0, self.out)
        self.assertEqual(self.verify("--status"), 0, self.out)

    def test_release_tier_runs_everything_even_on_docs_only(self):
        self.change("docs/x.md")
        self.assertEqual(self.verify("--tier", "release"), 2, self.out)  # map.yaml edges with no asserting case
        self.assertFalse([u for u in self.report["uncovered"] if not u.startswith("edge ")])
        self.assertEqual({c["status"] for c in self.report["checks"]}, {"pass"})
        self.assertEqual(self.report["base"], "--all")
        self.assertEqual(len(self.report["selected"]["journeys"]), 6)
        self.assertEqual(self.report["selected"]["perf"], sorted(PROFILES))

    def test_release_only_journey_waits_for_release_tier(self):
        self.journeys(JOURNEYS + [dict(JOURNEYS[0], id="slow-soak", tier="release")])
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--platform", "android", "--skip-device"), 2)
        self.assertIn("journey slow-soak runs only in --tier release", self.report["notes"])
        self.assertNotIn("slow-soak@android", self.report["selected"]["journeys"])
        self.assertEqual(self.verify("--all", "--platform", "android", "--skip-device"), 2)
        self.assertIn("slow-soak@android", self.report["selected"]["journeys"])

    def test_l3_baseline_journey_missing_artifact_is_uncovered(self):
        self.journeys(JOURNEYS + [UPGRADE])
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/data/Prefs.kt")  # data -> upgrade tag
        self.verify("--platform", "android")
        self.assertIn("upgrade-keeps-settings@android", self.report["selected"]["journeys"])
        c = self.check("journey upgrade-keeps-settings@android")
        self.assertEqual((c["layer"], c["status"]), ("L3", "not-run"))
        self.assertIn("released build missing: no *.apk in build/verify/baseline/3.2.1/", c["reason"])

    def test_l3_baseline_journey_installs_old_build_then_current_over_it(self):
        self.journeys([UPGRADE])
        old = self.repo / "build/verify/baseline/3.2.1"; old.mkdir(parents=True)
        shutil.copy(self.stub / "app.apk", old / "easywatermark-3.2.1-debug.apk")
        self.change("e2e/flows/new.yaml")
        self.assertEqual(self.verify("--platform", "android", "--reuse-device"), 0, self.out)
        c = self.check("journey upgrade-keeps-settings@android")
        self.assertEqual((c["layer"], c["status"], c["baseline"]), ("L3", "pass", "3.2.1"))
        log = (self.repo / c["log"]).read_text()
        order = [log.index(s) for s in ("adb -s emulator-5554 uninstall me.rosuh.easywatermark.debug",
                                        "install " + str(old / "easywatermark-3.2.1-debug.apk"),
                                        "e2e/flows/pick-to-editor.yaml",
                                        "install -r " + str(self.repo / "app/build/outputs/apk/debug/app-debug.apk"),
                                        "e2e/flows/cold-launch.yaml")]
        self.assertEqual(order, sorted(order))
        self.assertNotIn("install -r " + str(old), log)

    # --- L4 performance -------------------------------------------------------------------------------
    def test_perf_without_baseline_is_uncovered_but_measured(self):
        self.write_baseline(skip=("jvm_pipeline_ms",))
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/render/Pipe.kt")
        self.assertEqual(self.verify("--skip-device"), 2)
        c = self.check("perf jvm_pipeline_ms")
        self.assertEqual((c["status"], c["median"], c["samples"]), ("no-baseline", 100, 2))  # first sample is warm-up
        self.assertTrue(any(u.startswith("perf jvm_pipeline_ms: no baseline for profile 'jvm @ testhost'")
                            for u in self.report["uncovered"]))
        self.assertIn("--tests me.rosuh.easywatermark.perf.PipelinePerfProbeTest --rerun", self.calls())

    def test_perf_regression_fails_after_one_remeasure(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/MyApp.kt")
        self.assertEqual(self.verify("--platform", "android", STUB_COLD_MS="900"), 1)
        c = self.check("perf android_cold_start_ms")
        self.assertEqual((c["status"], c["median"], c["remeasured"]["median"]), ("fail", 900, 900))
        self.assertEqual(c["threshold"], 625.0)  # 500 * (1 + max(0.25, 3 * 0.02))
        self.assertEqual(self.calls().count("am start -W"), 6)

    def test_perf_breach_that_recovers_is_flaky(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/MyApp.kt")
        self.assertNotEqual(self.verify("--platform", "android", STUB_COLD_SLOW="900", STUB_COLD_SLOW_N="3"), 1, self.out)
        self.assertEqual(self.check("perf android_cold_start_ms")["status"], "flaky")
        self.assertFalse([u for u in self.report["uncovered"] if not u.startswith("edge ")])  # only map.yaml gaps
        self.assertIn("perf android_cold_start_ms", self.report["flaky"])

    def test_export_metric_reads_maestro_command_timestamps(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/render/R.kt")
        self.assertEqual(self.verify("--platform", "android", STUB_EXPORT_MS="2800"), 2)  # ios_export_ms excluded
        self.assertIn("perf ios_export_ms: excluded by --platform android", self.report["uncovered"])
        c = self.check("perf android_export_ms")
        self.assertEqual((c["status"], c["median"], c["values"]), ("pass", 2800, [2800, 2800, 2800]))
        self.journeys(JOURNEYS[:2])
        self.assertEqual(self.verify("--platform", "android"), 2)
        self.assertIn("no journey in e2e/journeys.json declares", self.check("perf android_export_ms")["reason"])

    def test_size_regression_fails_without_remeasure(self):
        stub_apk(self.stub / "app.apk", method_ids=2000)
        self.change("app/src/main/java/me/rosuh/easywatermark/MyApp.kt")
        self.assertEqual(self.verify("--skip-device"), 1)
        c = self.check("perf android_dex_method_refs")
        self.assertEqual((c["status"], c["median"]), ("fail", 2000)); self.assertNotIn("remeasured", c)

    def test_perf_record_writes_baselines_for_this_profile_only_when_asked(self):
        self.baseline.write_text("{}")
        self.change("app/src/main/java/me/rosuh/easywatermark/MyApp.kt")
        self.assertEqual(self.verify("--platform", "android"), 2)
        self.assertEqual(json.loads(self.baseline.read_text()), {})  # never recorded automatically
        (self.stub / "calls.log").unlink()
        self.assertEqual(self.verify("--perf-record", "--platform", "android", "--metrics",
                                     "android_cold_start_ms,jvm_pipeline_ms", STUB_COLD_MS="480"), 0, self.out)
        self.assertIn("PERF-RECORD: 2 recorded", self.out)
        data = json.loads(self.baseline.read_text())["metrics"]
        entry = data["android_cold_start_ms"]["android 1 api1 1 @ testhost"]
        self.assertEqual((entry["median"], entry["spread"], entry["samples"]), (480, 0.0, 2))
        self.assertEqual(set(data), {"android_cold_start_ms", "jvm_pipeline_ms"})
        self.assertNotIn("maestro", self.calls())
        self.assertEqual(self.report["selection"]["mode"], "perf-record")
        self.assertEqual(self.verify("--status"), 3)  # a perf-record run never verifies a tree


class LiveManifestTest(unittest.TestCase):
    """The real e2e/journeys.json: every path it names exists and every covers id is a map.yaml edge."""

    def test_live_manifest_resolves(self):
        js = json.loads((REPO / "e2e/journeys.json").read_text())
        edges = set(re_edge_ids((REPO / "docs/testmap/map.yaml").read_text()))
        ids = [j["id"] for j in js]
        files = subprocess.run(["git", "ls-files", "--cached", "--others", "--exclude-standard"], cwd=REPO,
                               capture_output=True, text=True, check=True).stdout.splitlines()
        self.assertEqual(len(ids), len(set(ids)), "duplicate journey ids")
        for j in js:
            for key in ("flow", "baselineFlow", "setup"):
                if j.get(key):
                    self.assertTrue((REPO / j[key]).is_file(), f"{j['id']}: {key} {j[key]} missing")
            self.assertTrue(set(j["platforms"]) <= {"android", "ios", "desktop"}, j["id"])
            self.assertEqual(j.get("kind") == "desktop-headless", "desktop" in j["platforms"], j["id"])
            self.assertTrue(j.get("flow") or j.get("kind") in ("xcuitest", "instrumented", "desktop-headless"), j["id"])
            self.assertFalse(set(j["covers"]) - edges, f"{j['id']}: unknown edges {set(j['covers']) - edges}")
            if "device" in j or "paths" in j:
                self.assertEqual((j.get("kind"), j.get("device", "droidsim")), ("instrumented", "droidsim"), j["id"])
            if j.get("kind") == "instrumented":
                for t in [j["target"]] if isinstance(j["target"], str) else j["target"]:
                    src = REPO / "app/src/androidTest/java" / (t.partition("#")[0].replace(".", "/") + ".kt")
                    self.assertTrue(src.is_file(), f"{j['id']}: no test source {src}")
            for g in j.get("paths", []):
                self.assertTrue(any(fnmatch.fnmatch(f, g) for f in files), f"{j['id']}: paths {g} matches no file")
            if j.get("baseline"):
                self.assertNotIn("clearState: true", (REPO / j["flow"]).read_text(),
                                 f"{j['id']}: an L3 flow must keep the released build's data")


def re_edge_ids(text):
    return re.findall(r"^  - id: (\S+)", text.split("\nedges:", 1)[1], re.M)


class ResultsParseTest(unittest.TestCase):
    """verify_lib.test_results on JUnit XML as Gradle (JVM) and Kotlin/Native test tasks write it."""

    def setUp(self):
        sys.path[:0] = [str(REPO / "e2e")]
        import verify_lib
        self.lib, self.tmp = verify_lib, Path(tempfile.mkdtemp()).resolve()
        self.old, verify_lib.ROOT = verify_lib.ROOT, self.tmp

    def tearDown(self):
        self.lib.ROOT = self.old; shutil.rmtree(self.tmp, ignore_errors=True)

    def write(self, task_dir, body):
        d = self.tmp / task_dir; d.mkdir(parents=True, exist_ok=True)
        (d / "TEST-x.xml").write_text(f'<testsuite name="x" tests="9">{body}</testsuite>')

    def test_states_names_and_variants(self):
        self.write("shared/build/test-results/iosSimulatorArm64Test",
                   '<testcase classname="iosSimulatorArm64Test.me.rosuh.A" name="ok[iosSimulatorArm64]"/>'
                   '<testcase classname="iosSimulatorArm64Test.me.rosuh.A" name="off[iosSimulatorArm64]"><skipped/></testcase>')
        self.write("shared/build/test-results/desktopTest",
                   '<testcase classname="me.rosuh.B" name="ok()"/>'
                   '<testcase classname="me.rosuh.B" name="bad"><failure message="x"/></testcase>'
                   '<testcase classname="me.rosuh.B" name="err"><error message="x"/></testcase>'
                   '<testcase classname="me.rosuh.Outer$C" name="p[0]"/><testcase classname="me.rosuh.Outer$C" name="p[1]"><skipped/></testcase>')
        ios = self.lib.test_results(":shared:iosSimulatorArm64Test")
        self.assertEqual(ios, {("A", "ok"): "passed", ("A", "off"): "skipped"})
        jvm = self.lib.test_results(":shared:desktopTest")
        self.assertEqual((jvm[("B", "ok")], jvm[("B", "bad")], jvm[("B", "err")]), ("passed", "failed", "failed"))
        self.assertEqual(jvm[("C", "p")], "skipped")  # one skipped variant: not a pass
        self.assertIsNone(self.lib.test_results(":app:testDebugUnitTest"))
        self.assertIsNone(self.lib.test_results(":shared:desktopTest", since=time.time() + 60))  # older than the run


class PerfMathTest(unittest.TestCase):
    def setUp(self):
        sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/perf")]
        import verify_perf
        self.p = verify_perf

    def test_summary_drops_warmup_and_uses_relative_mad(self):
        s = self.p.summarize([900, 100, 110, 90, 100, 120, 100], warmup=1)
        self.assertEqual((s["median"], s["samples"]), (100, 6)); self.assertEqual(s["spread"], 0.05)

    def test_threshold_floor_and_spread_term(self):
        tol = {"minRelative": 0.25, "spreadFactor": 3.0}
        self.assertEqual(self.p.threshold({"median": 100, "spread": 0.05}, tol), 125)
        self.assertAlmostEqual(self.p.threshold({"median": 100, "spread": 0.2}, tol), 160)


if __name__ == "__main__":
    unittest.main()
