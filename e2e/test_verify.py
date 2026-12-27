#!/usr/bin/env python3
"""Orchestration tests for scripts/verify.sh with stub gradlew/adb/emulator/android/maestro/xcrun/xcodebuild/lockf/
sw_vers.

Runs in a throwaway git repo (copy of the files verify needs, plus a fixed test journey manifest and
perf baseline); no real device, build or network. macOS (the export stand-in is encoded with sips).
usage: python3 -I e2e/test_verify.py [-v]
"""
import contextlib, fcntl, fnmatch, itertools, json, os, re, shutil, signal, socket, subprocess, sys, tempfile, threading, time, unittest
import zipfile
from pathlib import Path
from unittest import mock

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


def alone(test):
    """This test limits its own wall time: e2e/run_tests.py runs it with no other test beside it."""
    test.alone = True
    return test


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
UI = "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/"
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
# The device locks' holder in most lock tests: this process, as if it were a gate run of another worktree.
HOLDER = {"pid": os.getpid(), "worktree": "/other/worktree", "since": "2026-12-26 16:32:10"}
HELD = f"held by pid {os.getpid()} (/other/worktree) since 2026-12-26 16:32:10"
STUBS = {
    # devices.log: "<device> boot|journey|kill <worktree>" for the emulator and the simulator, to show an overlap.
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
# The stub emulator is a process of its own: no answer for it before it has started.
started() { for i in $(seq 100); do [ -f "$STUB_DIR/emu-up" ] || [ -n "${STUB_OWN_UP:-}" ] && return; sleep 0.1; done; }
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
  *"emu kill"*) started; sleep "${STUB_KILL_S:-0}"; echo "$2 kill $PWD" >> "$STUB_DIR/devices.log"; rm -f "$STUB_DIR/emu-up" ;;
  "-s emulator-5584 "*getprop*) started; echo 1 ;;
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
    "emulator": r'''echo "emulator $*" >> "$STUB_LOG"; echo "emulator-5584 boot $PWD" >> "$STUB_DIR/devices.log"
touch "$STUB_DIR/emu-up"; while [ -f "$STUB_DIR/emu-up" ]; do sleep 0.2; done''',
    # maestro: fails the first $STUB_MAESTRO_FAILS calls per device; on iOS success drops an export into the sim DCIM;
    # writes commands.json where tap-export -> success counts spans STUB_EXPORT_MS. It takes STUB_MAESTRO_S seconds,
    # and as long as $STUB_DIR/hold-<device> exists. Its pid and that of a child go to $STUB_DIR/pids.
    "maestro": r'''echo "maestro $*" >> "$STUB_LOG"; echo "$2 journey $PWD" >> "$STUB_DIR/devices.log"
sleep "${STUB_MAESTRO_S:-0}" & echo "$$ $!" >> "$STUB_DIR/pids"; wait; while [ -f "$STUB_DIR/hold-$2" ]; do sleep 0.1; done
echo "$2 journey $PWD" >> "$STUB_DIR/devices.log"; n=$(cat "$STUB_DIR/maestro-n-$2" 2>/dev/null || echo 0)
echo $((n+1)) > "$STUB_DIR/maestro-n-$2"; [ "$n" -lt "${STUB_MAESTRO_FAILS:-0}" ] && { echo "Assertion is false"; exit 1; }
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
    # with STUB_OWN_UP (shut down with STUB_OWN_OFF); else verify creates/boots/shuts down EWM-Verify. The newest runtime is
    # device-specific (no device types), so creation must fall back to iOS 27.0.
    "xcrun": r'''echo "xcrun $*" >> "$STUB_LOG"
case "$*" in
  "simctl list devices -j") d=""
    [ -z "${STUB_NO_SIM:-}" ] && d='{"udid":"SIM-1","name":"iPhone 17","state":"Booted","deviceTypeIdentifier":"x.iPhone-17"}'
    [ -n "${STUB_OWN_UP:-}" ] && d="$d${d:+,}"'{"udid":"OWN-SIM","name":"EWM-Verify","state":"Booted","deviceTypeIdentifier":"x.iPhone-17"}'
    [ -n "${STUB_OWN_OFF:-}" ] && d="$d${d:+,}"'{"udid":"OWN-SIM","name":"EWM-Verify","state":"Shutdown","deviceTypeIdentifier":"x.iPhone-17"}'
    echo '{"devices":{"com.apple.CoreSimulator.SimRuntime.iOS-27-0":['"$d"']}}' ;;
  "simctl list runtimes -j") echo '{"runtimes":[{"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-26-0","version":"26.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"old","productFamily":"iPhone"}]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-2-iPhone19-4","version":"27.2","isAvailable":true,"supportedDeviceTypes":[]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-0","version":"27.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"ipad","productFamily":"iPad"},{"identifier":"iphone-17-pro","productFamily":"iPhone"}]}]}' ;;
  "simctl create"*) echo NEW-SIM ;;
  "simctl boot "*) echo "$3 boot $PWD" >> "$STUB_DIR/devices.log" ;;
  "simctl shutdown "*) echo "$3 kill $PWD" >> "$STUB_DIR/devices.log" ;;
  "simctl launch --console-pty"*) echo "EWM_STARTUP mark=first_screen t_ms=5"; echo "EWM_STARTUP mark=fully_drawn t_ms=9" ;;
esac; exit 0''',
    # xcodebuild: `test-without-building` (XCUITest) fails the first $STUB_XCUITEST_FAILS calls; `build-for-testing` fails
    # with STUB_UI_BUILD_FAIL.
    "xcodebuild": r'''echo "xcodebuild $*" >> "$STUB_LOG"
case " $* " in *" build-for-testing "*) exit ${STUB_UI_BUILD_FAIL:-0} ;; esac
if [[ " $* " = *" test-without-building "* ]]; then n=$(cat "$STUB_DIR/xcui-n" 2>/dev/null || echo 0); echo $((n+1)) > "$STUB_DIR/xcui-n"
  [ "$n" -lt "${STUB_XCUITEST_FAILS:-0}" ] && { echo "** TEST FAILED **"; exit 65; }; echo "** TEST SUCCEEDED **"; exit 0; fi
mkdir -p build/verify/ios-derived/Build/Products/Debug-iphonesimulator/iosApp.app; exit 0''',
    # sw_vers: $STUB_MACOS; with STUB_SW_VERS_FAIL it still prints that, then fails.
    "sw_vers": r'''echo "$STUB_MACOS"; exit ${STUB_SW_VERS_FAIL:-0}''',
    "lockf": r'''echo "lockf $1 $2" >> "$STUB_LOG"; shift; exec "$@"''',
}
# Stands in for the gate's own unit tests in the throwaway repo; STUB_GATE_FAIL makes one of the three fail.
STUB_TESTS = """import os, unittest
class T(unittest.TestCase):
    def test_a(self): self.assertFalse(os.environ.get("STUB_GATE_FAIL"), "stub gate test")
    def test_b(self): pass
    @unittest.skip("x")
    def test_c(self): pass
"""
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
        for f in (self.repo / "e2e").glob("test_*.py"):  # a run on an e2e/ change would run these tests again
            f.unlink()
        (self.repo / "e2e/test_stub.py").write_text(STUB_TESTS)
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
        self.locks = self.tmp / "locks"  # not the real gate's: these tests must not wait for it, nor block it
        self.env["VERIFY_LOCK_DIR"] = str(self.locks)
        for k in ("VERIFY_GRADLE_LOCK", "VERIFY_DRY_RUN", "VERIFY_DEVICE_WAIT", "ANDROID_USER_HOME"):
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
        self.assertEqual(self.verify("--reuse-device", "--tier", "merge"), 0, self.out)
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
        self.assertEqual(self.report["flaky"], ["journey cold-launch@android", "journey cold-launch@ios"])

    def test_skip_device_on_product_diff_is_uncovered(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        self.assertEqual(self.verify("--skip-device", "--tier", "merge"), 2)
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
        self.assertEqual((self.report["selected"]["perf"], self.report["selected"]["deferred"]), ([], ["perf ios_cold_launch_ms"]))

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
                      "-only-testing:iosAppUITests/PickerFlowUITests/testPhotosPickerOpens test-without-building "
                      "CODE_SIGNING_ALLOWED=NO", self.calls())
        self.assertEqual(self.report["edge_coverage"]["ios-library-read-upsell"]["iosApp"], "xcuitest upsell-ui")
        self.assertFalse(any(u.startswith("edge ios-library-read-upsell") for u in self.report["uncovered"]))
        self.verify(STUB_XCUITEST_FAILS="5")
        self.assertEqual(self.check("xcuitest upsell-ui@ios")["status"], "fail")
        self.assertIsNotNone(self.edge_gap("ios-library-read-upsell"))
        self.assertEqual(self.verify("--platform", "ios", STUB_UI_BUILD_FAIL="65"), 1, self.out)
        self.assertEqual(self.check("build ios UI tests")["status"], "fail")
        self.assertIn("xcuitest upsell-ui@ios: UI test build failed", self.report["uncovered"])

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

    # --- what a change selects (0048-D10); the rules themselves: SelectTest --------------------------------
    def test_page_change_covers_its_edges_only(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/editor/tools/color/ColorToolPanel.kt")
        self.assertEqual(self.verify(), 0, self.out)
        cov = self.report["edge_coverage"]
        self.assertEqual(set(cov), {"editor-to-custom-color-sheet", "editor-style-then-export"})
        self.assertEqual(cov["editor-style-then-export"], {"shared/ui": "journey pick-edit-export"})
        self.assertTrue(cov["editor-to-custom-color-sheet"]["shared/ui"].startswith("in-process"))
        self.assertEqual(self.report["selected"]["journeys"], ["pick-edit-export@android", "pick-edit-export@ios"])
        self.assertIn("- note: shared UI page color: edges editor-to-custom-color-sheet, editor-style-then-export, and "
                      "journey pick-edit-export\n", self.out)
        self.write_results({("L1ProductUiTest", "customColorSheetUpdatesWatermark"): "missing"} | {
            r: "missing" for r in self.refs if r[0] == "TextColorOptionTest"})
        self.assertEqual(self.verify(), 2, self.out); self.assertIsNotNone(self.edge_gap("editor-to-custom-color-sheet"))

    def test_manifest_change_selects_the_changed_entries(self):
        def manifest(js):
            self.git("checkout", "-q", "-f", "work"); self.journeys(js)
            self.assertEqual(self.verify(VERIFY_DRY_RUN="1"), 0, self.out)
            return re.findall(r"'([^']+)@android'", self.out.split("journeys: ", 1)[1])
        self.assertEqual(manifest(JOURNEYS[:2] + [dict(JOURNEYS[2], exportCheckArgs=["--count", "1"]),
                                                  dict(JOURNEYS[0], id="new")]), ["pick-edit-export", "new"])
        self.assertIn("e2e/journeys.json: entries added or changed: pick-edit-export, new", self.out)
        self.assertIn('"perf android_export_ms",\n  "perf ios_export_ms"\n', self.out)  # what that entry's "perf" feeds
        self.assertEqual(manifest(JOURNEYS[::-1] + [dict(JOURNEYS[0], id="new")]), ["new"])  # order is no change
        self.assertNotIn("export_ms", self.out)
        self.assertEqual(manifest(JOURNEYS[:1]), [])
        (self.repo / "e2e/journeys.json").write_text("not json"); self.git("commit", "-qam", "broken")
        self.git("branch", "-f", "master")
        self.assertEqual(manifest(JOURNEYS), [j["id"] for j in JOURNEYS])
        self.assertIn("every journey (no readable version in the merge base)", self.out)

    def test_e2e_change_runs_the_gates_own_unit_tests(self):
        self.change("e2e/perf/README.md")
        self.assertEqual((self.verify("--status"), self.verify()), (0, 0), self.out)
        self.assertEqual(self.report["checks"], [])
        self.change("e2e/verify_record.py", text=(self.repo / "e2e/verify_record.py").read_text() + "# changed\n")
        self.change("e2e/test_other.py", text=STUB_TESTS.replace("test_c", "test_d"))  # another branch's test file
        self.assertEqual(self.verify("--status"), 3)
        self.assertEqual(self.verify("--tier", "quick"), 0, self.out)
        self.assertEqual([c["name"] for c in self.report["checks"]], ["gate unit tests"])
        c = self.check("gate unit tests")
        self.assertEqual((c["layer"], c["status"], c["tests"]), ("L1", "pass", {"tests": 6, "failures": 0, "skipped": 2}))
        log = (self.repo / c["log"]).read_text()
        for name in ("test_stub.T.test_a", "test_other.T.test_d"):
            self.assertIn(f"ok   {name} ", log)
        self.assertEqual(self.verify(STUB_GATE_FAIL="1"), 1, self.out)
        c = self.check("gate unit tests"); self.assertEqual(c["tests"]["failures"], 2)
        self.assertIn("AssertionError: '1' is not false : stub gate test", (self.repo / c["log"]).read_text())

    def test_sigterm_ends_the_whole_process_tree_of_a_host_check(self):
        slow = "import os, subprocess, unittest\nclass S(unittest.TestCase):\n    def test_s(self):\n" \
               "        p = subprocess.Popen(['sleep', '60'])\n" \
               "        open(os.environ['STUB_DIR'] + '/pids', 'a').write(f'{os.getpid()} {p.pid} '); p.wait()\n"
        for name, body in (("lockf", 'shift; "$@"; exit $?'),  # like the real one: a process of its own beside gradlew
                           ("gradlew", 'sleep 60 & echo "$$ $! " >> "$STUB_DIR/pids"; wait')):
            (self.stub / "bin" / name).write_text(f"#!/usr/bin/env bash\n{body}\n")
        for what, path, text in (("gate tests", "e2e/test_slow.py", slow), ("gradle", L1_ONLY, "// x\n")):
            with self.subTest(what):
                self.git("clean", "-qfd"); (self.stub / "pids").unlink(missing_ok=True)
                self.change(path, text=text)
                p = self.start("--tier", "quick", VERIFY_GRADLE_LOCK=str(self.tmp / "gradle.lock"))
                pids = lambda: [int(n) for n in (self.stub / "pids").read_text().split()] \
                    if (self.stub / "pids").exists() else []  # noqa: E731
                self.until(lambda: len(pids()) == 2)
                p.send_signal(signal.SIGTERM)
                self.assertEqual(p.wait(30), 143, p.text()); self.assertNotIn("VERDICT", p.text())
                self.until(lambda: not any(map(is_alive, pids())), 5)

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

    # --- device locks: concurrent runs queue ------------------------------------------------------------
    @contextlib.contextmanager
    def held(self, *names):
        """These locks held by this process; on exit they must still be its own, with its record."""
        self.locks.mkdir(exist_ok=True)
        files = [open(self.locks / f"{n}.lock", "w") for n in names]
        for f in files:
            fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB); f.write(json.dumps(HOLDER)); f.flush()
        try:
            yield
            for n in names:
                self.assertFalse(self.is_free(n)); self.assertEqual(json.loads((self.locks / f"{n}.lock").read_text()), HOLDER)
        finally:
            for f in files:
                f.close()

    def is_free(self, name):
        with open(self.locks / f"{name}.lock", "a") as f:
            try:
                fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB); return True
            except BlockingIOError:
                return False

    def start(self, *args, repo=None, **env):
        """verify.sh in the background; p.text() is what it has printed so far."""
        repo = repo or self.repo
        out = self.tmp / f"{repo.name}.out"
        with open(out, "w") as f:
            p = subprocess.Popen([str(repo / "scripts/verify.sh"), *args], cwd=repo, stdout=f, stderr=subprocess.STDOUT,
                                 env=dict(self.env, **env), start_new_session=True)
        p.repo, p.text = repo, out.read_text
        self.addCleanup(lambda: (p.kill(), p.wait()))
        return p

    def until(self, cond, seconds=60):
        deadline = time.time() + seconds
        while not cond():
            self.assertLess(time.time(), deadline, "timed out; calls:\n" + self.calls()); time.sleep(0.05)

    def all_journeys(self, *platforms, journeys=JOURNEYS):
        """A committed diff that needs only the JOURNEYS, on these platforms."""
        self.journeys([dict(j, platforms=list(platforms)) for j in journeys])
        self.change("e2e/flows/x.yaml", commit=True)

    def second_worktree(self):
        self.git("worktree", "add", "-q", "--detach", str(self.tmp / "other"))
        return self.tmp / "other"

    def test_concurrent_runs_use_each_device_one_after_the_other(self):
        self.all_journeys("android", "ios")
        env = {"STUB_MAESTRO_S": "0.7", "STUB_KILL_S": "1.5", "STUB_OWN_OFF": "1"}  # a kill outlasts the 1 s poll
        a, b = self.start(**env), self.start(repo=self.second_worktree(), **env)
        for p in (a, b):
            self.assertEqual(p.wait(120), 0, p.text())
        log = [line.split() for line in (self.stub / "devices.log").read_text().splitlines()]
        for dev in ("emulator-5584", "OWN-SIM"):
            turns = [(tree, [e[1] for e in es]) for tree, es in
                     itertools.groupby([e for e in log if e[0] == dev], key=lambda e: e[2])]
            self.assertEqual(sorted(t for t, _ in turns), sorted([str(a.repo), str(b.repo)]), log)
            self.assertEqual([es for _, es in turns], [["boot"] + ["journey"] * 6 + ["kill"]] * 2, log)
        said = "verify: waiting for the android device lock, held by pid {0.pid} ({0.repo}) since "
        waiter = [me for me, other in ((a, b), (b, a)) if said.format(other) in me.text()]
        self.assertEqual(len(waiter), 1, a.text() + b.text())
        wait = json.loads((waiter[0].repo / "build/verify/latest.json").read_text())["device_waits"][0]
        self.assertEqual(wait["lock"], "android"); self.assertGreaterEqual(wait["waited_s"], 1)
        self.assertIn(f"- waited {wait['waited_s']} s for the android device lock, {wait['holder']}\n", waiter[0].text())
        for n in ("android", "ios"):
            self.assertTrue(self.is_free(n)); self.assertEqual((self.locks / f"{n}.lock").read_text(), "")

    def test_a_killed_run_frees_its_lock_though_its_emulator_lives_on(self):
        self.all_journeys("android")
        hold = self.stub / "hold-emulator-5584"; hold.touch()
        a = self.start()
        self.until(lambda: "maestro --device emulator-5584" in self.calls())
        b = self.start(repo=self.second_worktree())
        self.until(lambda: f"held by pid {a.pid} ({a.repo}) since" in b.text())
        a.kill(); a.wait(); hold.unlink()
        self.assertEqual(b.wait(60), 0, b.text())
        self.assertTrue((self.stub / "emu-up").exists())  # the killed run's: used as "already up", so not stopped
        self.assertEqual(self.calls().count("emulator -avd"), 1)

    def test_lock_not_free_in_time_leaves_every_device_check_uncovered(self):
        instr = {k: v for k, v in GESTURES.items() if k != "device"}
        self.journeys(JOURNEYS + [instr, {"id": "ui", "kind": "xcuitest", "platforms": ["ios"], "target": "T/C/m", "covers": []}])
        self.change("build.gradle.kts")
        with self.held("android", "ios"):
            self.assertEqual(self.verify("--tier", "merge", VERIFY_DEVICE_WAIT="1", STUB_OWN_OFF="1"), 2, self.out)
        want = {f"journey {j['id']}@{p}": p for j in JOURNEYS for p in j["platforms"]} | {
            "instrumented gestures@android": "android", "xcuitest ui@ios": "ios", "perf android_cold_start_ms": "android",
            "perf android_export_ms": "android", "perf ios_cold_launch_ms": "ios", "perf ios_export_ms": "ios"}
        why = {p: f"{p} device lock not free after 1 s, {HELD}" for p in ("android", "ios")}
        self.assertEqual({c["name"]: c["reason"] for c in self.report["checks"] if c["status"] == "not-run"},
                         {name: why[p] for name, p in want.items()})
        for name, p in want.items():
            self.assertIn(f"{name}: {why[p]}", self.report["uncovered"])
        self.assertEqual(self.check("perf android_apk_bytes")["status"], "pass")  # needs the build only
        self.assertIn(f"verify: waiting for the android device lock, {HELD}; waited 0 s of 1 s\n", self.out)
        self.assertEqual([(w["lock"], w["holder"]) for w in self.report["device_waits"]], [("android", HELD), ("ios", HELD)])
        calls = self.calls()  # the builds come before the queue
        for want in (":app:assembleDebug\n", ":app:assembleDebugAndroidTest\n", "-destination platform=iOS Simulator,id=OWN-SIM"):
            self.assertIn(want, calls)
        for never in ("emulator -avd", "maestro", "adb ", "simctl boot", "simctl create", "simctl install"):
            self.assertNotIn(never, calls)
        # No wait at all, and the first run on a machine: the simulator is created, so built for, only under the lock.
        (self.stub / "calls.log").unlink()
        with self.held("ios"):
            self.assertEqual(self.verify("--platform", "ios", VERIFY_DEVICE_WAIT="0"), 2, self.out)
        self.assertIn(f"xcuitest ui@ios: ios device lock not free after 0 s, {HELD}", self.report["uncovered"])
        self.assertNotIn("verify: waiting", self.out); self.assertEqual(self.report["device_waits"], [])
        self.assertNotIn("xcodebuild", self.calls()); self.assertNotIn("simctl create", self.calls())

    def test_unusable_lock_file_leaves_device_checks_uncovered(self):
        self.all_journeys("android")
        (self.tmp / "file").write_text("")
        self.assertEqual(self.verify(VERIFY_LOCK_DIR=str(self.tmp / "file")), 2, self.out)
        self.assertIn("android device lock cannot be used: ", self.check("journey cold-launch@android")["reason"])
        self.assertNotIn("emulator -avd", self.calls())

    def test_runs_that_use_no_device_take_no_lock(self):
        self.droidsim(GESTURES)
        no_maestro = self.tmp / "no-maestro"  # its own python3 and nothing else of PATH, which may have a real maestro
        shutil.copytree(self.stub / "bin", no_maestro, ignore=shutil.ignore_patterns("maestro"))
        (no_maestro / "python3").symlink_to(sys.executable)
        with self.held("android", "ios", "droidsim"):
            for path, args, env, rc in (
                    ("build.gradle.kts", ["--status"], {}, 3), ("build.gradle.kts", [], {"VERIFY_DRY_RUN": "1"}, 0),
                    ("build.gradle.kts", ["--skip-device"], {}, 2), ("build.gradle.kts", ["--platform", "desktop"], {}, 2),
                    ("build.gradle.kts", ["--platform", "android"], {"STUB_GRADLE_FAIL": ":app:assembleDebug"}, 1),
                    ("iosApp/iosApp/X.swift", [], {"PATH": f"{no_maestro}:/usr/bin:/bin"}, 2),
                    (L1_ONLY, [], {}, 0), (L1_ONLY, ["--tier", "quick"], {}, 0),
                    ("iosApp/iosApp/X.swift", ["--tier", "quick"], {}, 2),
                    (GESTURE_TEST, ["--tier", "quick"], {"STUB_GRADLE_FAIL": ":app:assembleDebugAndroidTest"}, 1),
                    (GESTURE_TEST, ["--tier", "quick"], {"ANDROID_USER_HOME": str(self.tmp)}, 2)):  # droidsim not installed
                with self.subTest(path=path, args=args, env=env):
                    self.git("checkout", "-q", "-f", "work"); self.git("clean", "-fdq"); self.change(path)
                    self.assertEqual(self.verify(*args, VERIFY_DEVICE_WAIT="2", **env), rc, self.out)
                    self.assertNotIn("device lock", self.out)
                    if "PATH" in env:
                        self.assertIn("journey pick-to-editor@ios: maestro not installed", self.report["uncovered"])
        self.assertNotIn("emulator -avd", self.calls()); self.assertNotIn("apksim -- adbd", self.calls())

    def test_droidsim_has_a_lock_of_its_own(self):
        self.droidsim(GESTURES)
        self.change(GESTURE_TEST)
        with self.held("android", "ios"):
            self.assertEqual(self.verify("--tier", "quick"), 0, self.out)
        self.assertNotIn("device lock", self.out); self.assertTrue(self.is_free("droidsim"))
        why = f"droidsim device lock not free after 0 s, {HELD}"
        with self.held("droidsim"):
            self.assertEqual(self.verify(VERIFY_DEVICE_WAIT="0"), 0, self.out)
            c = self.check("instrumented gestures@android")
            self.assertEqual((c["status"], c["device"], c["fallback"]), ("pass", "emulator-5584", why))
            self.assertEqual(self.verify("--tier", "quick", VERIFY_DEVICE_WAIT="0"), 2, self.out)
            self.assertIn(f"instrumented gestures@android: {why}; no emulator in --tier quick", self.report["uncovered"])
        self.assertEqual(self.calls().count("apksim -- adbd"), 1)  # the first run's only

    def test_reuse_device_queues_too(self):
        self.all_journeys("android", "ios")
        with self.held("android", "ios"):
            self.assertEqual(self.verify("--reuse-device", VERIFY_DEVICE_WAIT="0"), 2, self.out)
        for p in ("android", "ios"):
            self.assertIn(f"journey cold-launch@{p}: {p} device lock not free after 0 s, {HELD}", self.report["uncovered"])
        self.assertNotIn("maestro", self.calls()); self.assertNotIn("-s emulator-5554", self.calls())

    def test_a_signal_lets_the_cleanup_of_one_lane_finish_while_the_other_waits(self):
        self.all_journeys("android", "ios", journeys=JOURNEYS[:1])
        with self.held("ios"):
            p = self.start(STUB_OWN_OFF="1", STUB_KILL_S="1")
            self.until(lambda: "emu kill" in self.calls())
            self.assertIn(f"waiting for the ios device lock, {HELD}", p.text())
            p.send_signal(signal.SIGTERM)
            self.assertEqual(p.wait(30), 143)
        self.assertIn("emulator-5584 kill", (self.stub / "devices.log").read_text())  # written at the end of the kill
        self.assertTrue(self.is_free("android")); self.assertNotIn("simctl boot", self.calls())

    def test_sigterm_while_waiting_ends_the_run_and_not_the_holder(self):
        self.all_journeys("android")
        with self.held("android"):
            p = self.start()
            self.until(lambda: f"waiting for the android device lock, {HELD}; waited 0 s of 3600 s" in p.text())
            p.send_signal(signal.SIGTERM)
            self.assertEqual(p.wait(30), 143)
        self.assertNotIn("emulator -avd", self.calls())

    # --- lanes: Android and iOS at the same time --------------------------------------------------------
    BUILDS = r"^(?:lockf .*|gradlew .*|xcodebuild (?!.*test-without-building).*)$"
    DEVICE_USE = r"^(?:emulator -avd|adb -s|maestro|xcrun simctl (?:boot|install|launch)|xcodebuild .*test-without-building).*$"

    def hold(self, *devices):
        """Every flow on these devices runs until the returned function lets it end."""
        for d in devices:
            (self.stub / f"hold-{d}").touch()
        return lambda dev: (self.stub / f"hold-{dev}").unlink()

    def in_both_lanes(self):
        return all(f"maestro --device {d}" in self.calls() for d in ("emulator-5584", "NEW-SIM"))

    def assert_all_given_back(self):
        """Both devices stopped, both locks free, and no process of a flow left."""
        log = (self.stub / "devices.log").read_text()
        for dev, lock in (("emulator-5584", "android"), ("NEW-SIM", "ios")):
            self.assertEqual(log.count(f"{dev} boot"), 1); self.assertEqual(log.count(f"{dev} kill"), 1, log)
            self.assertTrue(self.is_free(lock)); self.assertEqual((self.locks / f"{lock}.lock").read_text(), "")
        for pid in map(int, (self.stub / "pids").read_text().split()):
            self.assertRaises(ProcessLookupError, os.kill, pid, 0)

    def test_lanes_overlap_after_every_build_and_before_every_timing(self):
        self.journeys(JOURNEYS + [dict(DESKTOP), {k: v for k, v in GESTURES.items() if k != "device"},
                                  {"id": "ui", "kind": "xcuitest", "platforms": ["ios"], "target": "T/C/m", "covers": []}])
        self.change("build.gradle.kts")
        let_end = self.hold("emulator-5584", "NEW-SIM")
        p = self.start("--tier", "merge")
        self.until(self.in_both_lanes)  # neither flow can end: the lanes overlap
        for lock in ("android", "ios"):
            self.assertEqual(json.loads((self.locks / f"{lock}.lock").read_text())["pid"], p.pid)
            self.assertFalse(self.is_free(lock))
        let_end("NEW-SIM")
        self.until(lambda: "simctl shutdown NEW-SIM" in self.calls() and self.is_free("ios"))
        timing = r"^adb .* am start -W .*$|^xcrun simctl launch --console-pty .*$"
        self.assertIsNone(re.search(timing, self.calls(), re.M))
        self.assertFalse(self.is_free("android"))
        let_end("emulator-5584")
        self.assertEqual(p.wait(60), 0, p.text())
        calls = self.calls()
        builds, uses, timed = ([m.start() for m in re.finditer(r, calls, re.M)] for r in (self.BUILDS, self.DEVICE_USE, timing))
        self.assertLess(max(builds), min(uses))
        for build in (":app:assembleDebug\n", ":app:assembleDebugAndroidTest\n", ":desktopApp:run ", " build CODE", " build-for-testing "):
            self.assertEqual(calls.count(build), 1, build)
        self.assertLess(calls.index("simctl create"), calls.index("xcodebuild"))  # the first run on a machine
        self.assertLess(max(calls.index("emu kill"), calls.index("simctl shutdown")), min(timed))
        log = [line.split()[:2] for line in (self.stub / "devices.log").read_text().splitlines()]
        self.assertEqual([e for e in log if e[1] != "journey"][-4:],  # the timings: one device up at a time
                         [["emulator-5584", "boot"], ["emulator-5584", "kill"], ["NEW-SIM", "boot"], ["NEW-SIM", "kill"]], log)
        # iOS was faster here, and is still listed after Android.
        report = json.loads((self.repo / "build/verify/latest.json").read_text())
        names = [c["name"] for c in report["checks"]]
        ran = [f"journey {j['id']}" for j in JOURNEYS]
        self.assertEqual(names[names.index("install android"):],
                         ["install android"] + [f"{n}@android" for n in ran] + ["instrumented gestures@android"]
                         + ["install ios"] + [f"{n}@ios" for n in ran] + ["xcuitest ui@ios"]
                         + ["install android for timings", "perf android_cold_start_ms", "perf android_export_ms"]
                         + ["install ios for timings", "perf ios_cold_launch_ms", "perf ios_export_ms"])

    def test_serial_runs_the_ios_lane_after_the_android_lane(self):
        self.all_journeys("android", "ios", journeys=JOURNEYS[:1])
        self.assertEqual(self.verify("--serial"), 0, self.out)
        calls = self.calls()
        self.assertLess(calls.index("emu kill"), calls.index("simctl boot"))
        self.assertTrue(self.report["selection"]["serial"])

    def test_a_failing_check_does_not_end_the_other_lane(self):
        self.all_journeys("android", "ios", journeys=JOURNEYS[:1])
        (self.stub / "maestro-n-NEW-SIM").write_text("99")  # only the Android flows are left to fail
        self.assertEqual(self.verify(STUB_MAESTRO_FAILS="99"), 1, self.out)
        status = {c["name"]: c["status"] for c in self.report["checks"] if c.get("journey")}
        self.assertEqual(status, {"journey cold-launch@android": "fail", "journey cold-launch@ios": "pass"})

    def test_an_exception_in_a_lane_ends_the_run_without_a_verdict(self):
        self.all_journeys("android", "ios")
        gate = self.tmp / "gate.py"  # the real gate, with an Android lane that breaks once the iOS lane is in a flow
        gate.write_text(f"""import sys, time
sys.path.insert(0, {str(self.repo / "e2e")!r})
import verify
real, calls = verify.journey, {str(self.stub / "calls.log")!r}
def journey(run, j, plat, *rest):
    while plat == "android":
        if "maestro --device NEW-SIM" in open(calls).read():
            raise ValueError("the lane broke")
        time.sleep(0.05)
    return real(run, j, plat, *rest)
verify.journey = journey
sys.exit(verify.main())
""")
        self.hold("NEW-SIM")
        r = subprocess.run([sys.executable, str(gate)], cwd=self.repo, env=dict(self.env, STUB_MAESTRO_S="300"),
                           capture_output=True, text=True, timeout=60)
        self.assertEqual(r.returncode, 1, r.stderr)
        self.assertIn("ValueError: the lane broke", r.stderr); self.assertNotIn("VERDICT", r.stdout)
        self.assertFalse((self.repo / "build/verify/latest.json").exists())
        self.assert_all_given_back()

    def test_a_signal_ends_both_lanes_and_later_ones_do_not_cut_the_cleanup(self):
        self.all_journeys("android", "ios")
        # `kill <pid>` reaches the gate only, Ctrl-C its children too.
        for sig, send, code in ((signal.SIGTERM, os.kill, 143), (signal.SIGINT, os.killpg, -signal.SIGINT)):
            with self.subTest(sig=sig):
                for f in ("calls.log", "devices.log", "pids"):
                    (self.stub / f).unlink(missing_ok=True)
                p = self.start(STUB_MAESTRO_S="300", STUB_KILL_S="1")
                self.until(self.in_both_lanes)
                send(p.pid, sig)
                self.until(lambda: "emu kill" in self.calls())
                for again in (signal.SIGTERM, signal.SIGINT):
                    os.killpg(p.pid, again)
                self.assertEqual(p.wait(30), code, p.text())
                self.assertNotIn("VERDICT", p.text()); self.assertEqual(self.calls().count("maestro --device"), 2)
                self.assert_all_given_back()

    def test_run_journey_takes_the_lock_of_a_gate_device_only(self):
        def run(plat, dev):
            r = subprocess.run([sys.executable, "-I", str(self.repo / "e2e/run_journey.py"), "cold-launch", plat, dev],
                               cwd=self.tmp, capture_output=True, text=True, timeout=60,
                               env=dict(self.env, VERIFY_DEVICE_WAIT="0", STUB_OWN_UP="1"))
            self.out = r.stdout + r.stderr
            return r.returncode
        with self.held("android", "ios"):
            for plat, dev in (("android", "emulator-5584"), ("ios", "OWN-SIM")):
                self.assertEqual(run(plat, dev), 1, self.out)
                self.assertIn(f"cold-launch@{plat}: not run: {plat} device lock not free after 0 s, {HELD}", self.out)
            self.assertNotIn("maestro", self.calls())
            for plat, dev in (("android", "emulator-5554"), ("ios", "SIM-1")):
                self.assertEqual(run(plat, dev), 0, self.out)
        for plat, dev in (("android", "emulator-5584"), ("ios", "OWN-SIM")):
            self.assertEqual(run(plat, dev), 0, self.out)
            self.assertEqual((self.locks / f"{plat}.lock").read_text(), "")  # taken, and given back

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

    @alone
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

    @alone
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
        for m in ("jvm_pipeline_ms", "android_cold_start_ms"):
            self.assertIn(f"perf {m}: not run in --tier quick (L1 and droidsim only)", self.report["uncovered"])
        self.assertEqual(self.report["selection"]["tier"], "quick")
        self.assertEqual({c["layer"] for c in self.report["checks"]}, {"L1"})

    def test_quick_tier_passes_when_the_diff_needs_only_l1(self):
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--tier", "quick"), 0, self.out)
        self.assertEqual(self.verify("--status"), 0, self.out)

    TIMINGS = ["android_cold_start_ms", "android_export_ms", "ios_cold_launch_ms", "ios_export_ms"]

    def ran(self):
        """What the last run checked, builds and installs aside."""
        return [c["name"] for c in self.report["checks"] if c["layer"] != "setup"]

    def test_change_tier_defers_device_timings_and_merge_tier_runs_only_those(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.report["selected"]["deferred"], [f"perf {m}" for m in self.TIMINGS])
        self.assertEqual([n for n in self.ran() if n.startswith("perf ")],
                         ["perf jvm_pipeline_ms", "perf android_apk_bytes", "perf android_dex_method_refs"])
        self.assertIn(f"- device timings owed before the merge: {', '.join(self.TIMINGS)}; run scripts/verify.sh --tier merge\n", self.out)
        self.assertNotIn("am start -W", self.calls())
        first = self.report["run"]
        self.assertEqual(self.verify("--status"), 0, self.out)
        self.assertEqual(self.verify("--status", "--tier", "merge"), 3)
        self.assertIn(f"but not its device timings: {', '.join(self.TIMINGS)}\nrun: scripts/verify.sh --tier merge\n", self.out)
        (self.stub / "calls.log").unlink(); self.change("docs/x.md")  # still the same tree but for docs
        self.assertEqual(self.verify("--tier", "merge", VERIFY_DRY_RUN="1"), 0)
        self.assertIn("only its owed device timings run: ", self.out); self.assertIn("journeys: [] \n", self.out)
        self.assertEqual(self.verify("--tier", "merge"), 0, self.out)
        self.assertEqual(self.ran(), [f"perf {m}" for m in self.TIMINGS])
        self.assertEqual((self.report["reused"], self.report["edge_coverage"]), (first, {}))
        self.assertIn(f"- note: run {first} passed; since then only docs/assets changed (1 files); only its owed device", self.out)
        self.assertNotIn(":shared:desktopTest", self.calls()); self.assertNotIn("owed before the merge", self.out)
        self.change("docs/y.md"); (self.stub / "calls.log").unlink()
        for args in (["--status"], ["--status", "--tier", "merge"], ["--tier", "merge"]):
            self.assertEqual(self.verify(*args), 0, self.out)
        self.assertIn("no device timing is owed\nVERDICT: PASS\n", self.out)
        self.assertEqual(self.calls(), ""); self.assertEqual(len(list((self.repo / "build/verify/runs").iterdir())), 2)
        self.change("build.gradle.kts", text="// again\n")
        for args in (["--status"], ["--status", "--tier", "merge"]):
            self.assertEqual(self.verify(*args), 3, self.out)

    def test_a_perf_journeys_file_owes_the_timings_it_feeds(self):
        exports = ["android_export_ms", "ios_export_ms"]
        self.change("e2e/flows/pick-edit-export.yaml")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.report["selected"]["deferred"], [f"perf {m}" for m in exports])
        self.assertEqual((self.verify("--status"), self.verify("--status", "--tier", "merge")), (0, 3))
        self.assertIn(f"but not its device timings: {', '.join(exports)}\n", self.out)
        self.assertEqual(self.verify("--tier", "merge"), 0, self.out)
        self.assertEqual(self.ran(), [f"perf {m}" for m in exports])
        self.assertEqual(self.verify("--status", "--tier", "merge"), 0, self.out)

    def test_an_edit_during_the_selection_is_not_vouched_for(self):
        # git with an edit right after select() has read the diff.
        (self.stub / "bin/git").write_text(f"""#!/usr/bin/env bash
{shutil.which("git")} "$@"; rc=$?
case "$*" in *"ls-files --others"*) [ -n "$STUB_EDIT" ] && echo "// edit" >> "$STUB_EDIT" ;; esac; exit $rc
""")
        (self.stub / "bin/git").chmod(0o755)
        self.change(L1_ONLY)
        self.assertEqual(self.verify(STUB_EDIT=L1_ONLY), 0, self.out)
        self.assertNotEqual(self.report["tree"], self.report["tree_end"])
        self.assertEqual(self.verify("--status"), 3, self.out)
        self.assertEqual((self.verify(), self.verify("--status")), (0, 0), self.out)
        self.assertEqual(self.verify("--tier", "merge", STUB_EDIT=L1_ONLY), 2, self.out)
        self.assertIn("the tree changed while the checks were selected; run it again\nVERDICT: UNCOVERED\n", self.out)
        # The timings that are left run for the tree they were selected for, not for the edited one.
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.verify("--tier", "merge", STUB_EDIT="build.gradle.kts"), 0, self.out)
        self.assertEqual(self.ran(), [f"perf {m}" for m in self.TIMINGS])
        self.assertEqual(self.verify("--status", "--tier", "merge"), 3, self.out)

    def test_failed_timings_leave_the_tree_verified_but_owed(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(), 0, self.out)
        self.assertEqual(self.verify("--tier", "merge", STUB_COLD_MS="900"), 1, self.out)
        self.assertEqual(self.check("perf android_cold_start_ms")["status"], "fail")
        self.assertEqual(self.verify("--status"), 0, self.out); self.assertEqual(self.verify("--status", "--tier", "merge"), 3)
        self.assertEqual(self.verify("--tier", "merge", "--skip-device"), 2)  # not measured is no pass either
        self.assertEqual(self.verify("--status", "--tier", "merge"), 3, self.out)
        self.assertEqual(self.verify("--tier", "merge"), 0, self.out)
        self.assertEqual(self.ran(), [f"perf {m}" for m in self.TIMINGS])
        self.assertEqual(self.verify("--status", "--tier", "merge"), 0, self.out)

    def test_merge_tier_runs_everything_on_a_tree_no_run_covers(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--status", "--tier", "merge"), 3); self.assertIn("--tier merge", self.out)
        self.assertEqual(self.verify("--tier", "merge"), 0, self.out)
        self.assertIsNone(self.report["reused"]); self.assertEqual(self.report["selected"]["deferred"], [])
        for name in ["gradle :shared:desktopTest", "journey pick-edit-export@ios"] + [f"perf {m}" for m in PROFILES]:
            self.assertEqual(self.check(name)["status"], "pass")
        for args in (["--status"], ["--status", "--tier", "merge"]):
            self.assertEqual(self.verify(*args), 0, self.out)
        self.assertEqual(self.verify("--skip-build", "--tier", "merge"), 0); self.assertIn("no device timing is owed", self.out)
        self.assertEqual(self.verify(), 0, self.out)  # a newer run without timings owes none: the older one measured them
        self.assertEqual(self.verify("--status", "--tier", "merge"), 0, self.out)
        # Selected against another merge base, the run does not count.
        self.git("stash", "-q"); self.git("commit", "-q", "--allow-empty", "-m", "base 2"); self.git("branch", "-f", "master")
        self.git("stash", "pop", "-q")
        self.assertEqual(self.verify("--tier", "merge", "--skip-device"), 2); self.assertIsNone(self.report["reused"])

    def test_merge_status_of_a_diff_without_device_timings(self):
        self.change("docs/x.md")
        self.assertEqual((self.verify("--status", "--tier", "merge"), self.verify("--tier", "merge")), (0, 0), self.out)
        self.change(L1_ONLY)
        self.assertEqual(self.verify("--status", "--tier", "merge"), 3)
        self.assertEqual(self.verify(), 0, self.out); self.assertNotIn("owed", self.out)
        self.assertEqual(self.verify("--status", "--tier", "merge"), 0, self.out)
        self.assertEqual(self.verify("--tier", "merge", "--rerun"), 0, self.out)  # --rerun runs everything again
        self.assertIn("gradle :shared:desktopTest", self.ran()); self.assertTrue(self.report["selection"]["rerun"])

    def test_release_tier_runs_everything_even_on_docs_only(self):
        self.change("docs/x.md")
        self.assertEqual(self.verify("--tier", "release"), 2, self.out)  # map.yaml edges with no asserting case
        self.assertFalse([u for u in self.report["uncovered"] if not u.startswith("edge ")])
        self.assertEqual({c["status"] for c in self.report["checks"]}, {"pass"})
        self.assertEqual(self.report["base"], "--all")
        self.assertEqual(len(self.report["selected"]["journeys"]), 6)
        self.assertEqual(self.report["selected"]["perf"], sorted(PROFILES))
        self.assertEqual(self.check("gate unit tests")["status"], "pass")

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
        self.assertEqual(self.verify("--platform", "android", "--tier", "merge", STUB_COLD_MS="900"), 1)
        c = self.check("perf android_cold_start_ms")
        self.assertEqual((c["status"], c["median"], c["remeasured"]["median"]), ("fail", 900, 900))
        self.assertEqual(c["threshold"], 625.0)  # 500 * (1 + max(0.25, 3 * 0.02))
        self.assertEqual(self.calls().count("am start -W"), 6)

    def test_perf_breach_that_recovers_is_flaky(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/MyApp.kt")
        self.assertNotEqual(self.verify("--platform", "android", "--tier", "merge", STUB_COLD_SLOW="900",
                                        STUB_COLD_SLOW_N="3"), 1, self.out)
        self.assertEqual(self.check("perf android_cold_start_ms")["status"], "flaky")
        self.assertFalse([u for u in self.report["uncovered"] if not u.startswith("edge ")])  # only map.yaml gaps
        self.assertIn("perf android_cold_start_ms", self.report["flaky"])

    def test_export_metric_reads_maestro_command_timestamps(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/render/R.kt")
        self.assertEqual(self.verify("--platform", "android", "--tier", "merge", STUB_EXPORT_MS="2800"), 2)  # ios_export_ms excluded
        self.assertIn("perf ios_export_ms: excluded by --platform android", self.report["uncovered"])
        c = self.check("perf android_export_ms")
        self.assertEqual((c["status"], c["median"], c["values"]), ("pass", 2800, [2800, 2800, 2800]))
        self.journeys(JOURNEYS[:2])
        self.assertEqual(self.verify("--platform", "android", "--tier", "merge"), 2)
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
        sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/perf")]
        import verify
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
                kind = (None, "vphone") if j.get("device") == "vphone" else ("instrumented", "droidsim")
                self.assertEqual((j.get("kind"), j.get("device", "droidsim")), kind, j["id"])
                self.assertFalse(j.get("device") == "vphone" and ("ios" not in j["platforms"] or j.get("baseline")), j["id"])
            if j.get("kind") == "instrumented":
                for t in [j["target"]] if isinstance(j["target"], str) else j["target"]:
                    src = REPO / "app/src/androidTest/java" / (t.partition("#")[0].replace(".", "/") + ".kt")
                    self.assertTrue(src.is_file(), f"{j['id']}: no test source {src}")
            for g in j.get("paths", []):
                self.assertTrue(any(fnmatch.fnmatch(f, g) for f in files), f"{j['id']}: paths {g} matches no file")
            uses = verify.journey_files(j)
            self.assertFalse([f for f in uses if not (REPO / f).is_file()], j["id"])
            if j.get("baseline"):
                self.assertNotIn("clearState: true", (REPO / j["flow"]).read_text(),
                                 f"{j['id']}: an L3 flow must keep the released build's data")


class LivePagesTest(unittest.TestCase):
    """The PAGES table of e2e/verify.py against the real tree, map.yaml and e2e/journeys.json."""

    def test_pages_resolve(self):
        sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/perf")]
        import verify
        self.assertEqual(verify.UI, UI)
        files = [str(p.relative_to(REPO)) for p in (REPO / UI).rglob("*.kt")]
        shared_ui = {e["id"] for e in verify.load_edges() if "shared/ui" in e["owners"]}
        for page, (globs, edges) in verify.PAGES.items():
            for g in globs:
                self.assertTrue(any(fnmatch.fnmatch(f, UI + g) for f in files), f"{page}: {g} matches no file")
            self.assertTrue(edges); self.assertFalse(set(edges) - shared_ui, page)
        core = next(j for j in json.loads((REPO / "e2e/journeys.json").read_text()) if j["id"] == verify.CORE)
        self.assertEqual((core["platforms"], core.get("tier", "change")), (["android", "ios"], "change"))

    def test_adjust_runs_the_ios_slider_journey(self):
        sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/perf")]
        import verify
        with mock.patch.object(verify, "changed_paths", lambda base: ("base", [UI + "editor/tools/adjust/X.kt"])):
            plan = verify.select(mock.Mock(tier="change"), verify.load_edges(), json.loads(verify.JOURNEYS.read_text()))
        self.assertIn(("preview-gestures-ios", "ios"), [(j["id"], p) for j, p in plan["runs"]])


class SelectTest(unittest.TestCase):
    """select() on made-up diffs and a made-up tree: which edges, journeys and checks a change needs (0048-D10)."""

    def setUp(self):
        sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/perf")]
        import verify
        self.v, self.tmp = verify, Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.edges = verify.load_edges()
        verify.e2e_refs.cache_clear()
        p = mock.patch.multiple(verify, ROOT=self.tmp, JOURNEYS=self.tmp / "e2e/journeys.json",
                                DESKTOP_FIXTURE=self.tmp / "e2e/fixtures/a.jpg")
        p.start(); self.addCleanup(p.stop)

    def files(self, **by_dir):
        for d, files in by_dir.items():
            for name, text in files.items():
                p = self.tmp / d.replace("_", "/") / name; p.parent.mkdir(parents=True, exist_ok=True); p.write_text(text)

    def plan(self, *paths, journeys=(), tier="change", platforms=("android", "ios", "desktop")):
        with mock.patch.object(self.v, "changed_paths", lambda base: ("base", sorted(paths))):
            return self.v.select(mock.Mock(tier=tier, base="master", platforms=platforms), self.edges, list(journeys))

    def runs(self, *paths, journeys):
        return [f"{j['id']}@{p}" for j, p in self.plan(*paths, journeys=journeys)["runs"]]

    def ui_edges(self):
        return {e["id"] for e in self.edges if "shared/ui" in e["owners"]}

    def test_page_selects_its_edges_and_the_core_journey(self):
        js = JOURNEYS + [dict(JOURNEYS[0], id="crash", covers=["android-crash-recovery"]),
                         dict(JOURNEYS[0], id="gallery", covers=["launch-to-gallery"])]
        plan, host = self.plan(UI + "RecoveryScreen.kt", journeys=js), self.plan(UI + "EditorScreen.kt", journeys=js)
        self.assertEqual(plan["edges"], {"android-crash-recovery": ["shared/ui"]})
        self.assertEqual([f"{j['id']}@{p}" for j, p in plan["runs"]],
                         ["pick-edit-export@android", "pick-edit-export@ios", "crash@android", "crash@ios"])
        self.assertEqual((plan["gradle"], plan["perf"]), (host["gradle"], host["perf"])); self.assertEqual(len(plan["gradle"]), 5)
        self.assertEqual(plan["notes"], ["shared UI page recovery: edges android-crash-recovery, and journey pick-edit-export"])
        self.assertEqual(host["notes"], [])

    def test_shared_ui_file_in_no_page_affects_every_shared_ui_edge(self):
        for f in ("theme/Color.kt", "EditorScreen.kt", "editor/EditorPhoneToolSet.kt", "editor/tools/EditorToolPanels.kt",
                  "kit/inputs/EwmSlider.kt", "save/ExportRecoveryUi.kt"):
            self.assertEqual(set(self.plan(UI + f)["edges"]), self.ui_edges(), f)
        both = self.plan(UI + "about/AboutPage.kt", UI + "theme/Color.kt", journeys=JOURNEYS)
        self.assertEqual(set(both["edges"]), self.ui_edges()); self.assertEqual(len(both["runs"]), 4)  # all but cold-launch

    def test_page_also_affects_the_pages_that_import_it(self):
        pkg = "import me.rosuh.easywatermark.ui."
        tools = "shared_src_commonMain_kotlin_me_rosuh_easywatermark_ui_editor_tools_"
        self.files(**{tools + "tile": {"T.kt": f"package x\n\n{pkg}editor.tools.adjust.Slider\n"},
                      tools + "font": {"F.kt": f"{pkg}editor.tools.tile.*\n"},  # through tile
                      tools + "color": {"C.kt": f"// {pkg}editor.tools.adjust.Slider\n{pkg}editor.EditorTool\n"},
                      tools[:-7]: {"Host.kt": f"{pkg}editor.tools.adjust.Slider\n{pkg}about.About\n"}})
        edges = lambda *pages: {e for p in pages for e in self.v.PAGES[p][1]}  # noqa: E731
        plan = self.plan(UI + "editor/tools/adjust/AdjustSliders.kt")
        self.assertEqual(set(plan["edges"]), edges("adjust", "tile", "font"))
        self.assertIn("shared UI page adjust (imported by tile, font): edges ", plan["notes"][0])
        self.assertEqual(set(self.plan(UI + "editor/tools/font/X.kt")["edges"]), edges("font"))
        self.assertEqual(set(self.plan(UI + "about/X.kt")["edges"]), edges("about"))
        self.files(**{tools + "color": {"C.kt": f"{pkg}FontNameQuery\n"}})  # the font page's files outside its folder
        self.assertEqual(set(self.plan(UI + "FontPanelUi.kt")["edges"]), edges("font", "color"))

    def test_e2e_file_selects_the_journeys_that_use_it(self):
        self.files(e2e={"prepare_media.py": 'A = "a.jpg"\n', "check_export.py": '"""See prepare_media.py."""\nfrom make import X\n'},
                   e2e_setup={"two.py": "import sys\nfrom prepare_media import prepare\n"},
                   e2e_fixtures={"a.jpg": "", "make.py": ""},
                   e2e_flows={"short.yaml": "- runFlow: sub/open.yaml\n", "old.yaml": "- tapOn: x\n", "none.yaml": "- back\n",
                              "long.yaml": "# not runFlow: sub/export.yaml\n- runFlow:\n    when: {platform: iOS}\n"
                                           "    file: sub/pick.yaml\n- runScript: scripts/s.js\n"},
                   e2e_flows_sub={"open.yaml": "- runFlow: pick.yaml\n", "pick.yaml": "- back\n", "export.yaml": "- back\n"},
                   e2e_flows_scripts={"s.js": ""})
        js = [{"id": "s", "flow": "e2e/flows/short.yaml", "platforms": ["android", "ios"], "covers": []},
              {"id": "l", "flow": "e2e/flows/long.yaml", "platforms": ["ios"], "covers": [], "setup": "e2e/setup/two.py"},
              {"id": "b", "flow": "e2e/flows/none.yaml", "baselineFlow": "e2e/flows/old.yaml", "baseline": "1",
               "platforms": ["android"], "covers": [], "exportCheck": True},
              {"id": "d", "kind": "desktop-headless", "platforms": ["desktop"], "covers": []}]
        every = ["s@android", "s@ios", "l@ios", "b@android", "d@desktop"]
        for path, want in (("flows/short.yaml", every[:2]), ("flows/sub/open.yaml", every[:2]), ("flows/sub/pick.yaml", every[:3]),
                           ("flows/scripts/s.js", ["l@ios"]), ("flows/old.yaml", ["b@android"]), ("setup/two.py", ["l@ios"]),
                           ("prepare_media.py", ["l@ios"]), ("check_export.py", ["b@android"]), ("fixtures/make.py", ["b@android"]),
                           ("fixtures/a.jpg", ["l@ios", "d@desktop"]),
                           ("flows/sub/export.yaml", every), ("flows/deleted.yaml", every), ("new_tool.py", every)):
            plan = self.plan("e2e/" + path, journeys=js)
            self.assertEqual([f"{j['id']}@{p}" for j, p in plan["runs"]], want, path)
            self.assertTrue(plan["gate_tests"]); self.assertEqual((plan["gradle"], plan["edges"], plan["perf"]), ([], {}, []))
            self.assertEqual(len(plan["notes"]), 1)
        self.assertIn("every journey (no known user)", self.plan("e2e/new_tool.py", journeys=js)["notes"][0])
        # Together with another platform's change, the entry's own platforms still count and no others are added.
        self.assertEqual(self.runs("e2e/flows/short.yaml", "iosApp/iosApp/X.swift", journeys=js + JOURNEYS[1:2]),
                         ["s@android", "s@ios", "pick-to-editor@ios"])

    def test_e2e_file_owes_the_metrics_of_the_perf_journeys_that_use_it(self):
        self.files(e2e_flows={"perf.yaml": "- runFlow: sub/open.yaml\n", "other.yaml": "- back\n"},
                   e2e_flows_sub={"open.yaml": "- back\n"})
        entry = {"flow": "e2e/flows/perf.yaml", "covers": [], "tier": "release", "perf": {"metric": "export_ms"}}
        js = [dict(entry, id="p", platforms=["android", "ios"]), dict(entry, id="o", platforms=["android"],
              flow="e2e/flows/other.yaml"), dict(entry, id="x", platforms=["ios"], flow="e2e/x.yaml", perf={"metric": "y"})]
        both = ["android_export_ms", "ios_export_ms"]
        for path, want in (("flows/perf.yaml", both), ("flows/sub/open.yaml", both), ("flows/other.yaml", both[:1]),
                           ("x.yaml", []), ("new_tool.py", both), ("verify_record.py", [])):
            self.assertEqual(self.plan("e2e/" + path, journeys=js)["deferred"], [f"perf {m}" for m in want], path)
            merge = self.plan("e2e/" + path, journeys=js, tier="merge")
            self.assertEqual((merge["perf"], merge["deferred"], merge["runs"]), (want, [], []), path)

    def test_release_tier_runs_the_gate_unit_tests_with_the_desktop_platform_only(self):
        for platforms, want in ((["android", "ios", "desktop"], True), (["desktop"], True), (["android"], False), (["ios"], False)):
            self.assertIs(self.plan(tier="release", platforms=platforms)["gate_tests"], want, platforms)
        run = self.v.Run()
        with mock.patch.object(self.v.sys, "platform", "linux"):
            self.v.gate_tests(run)
        self.assertEqual(run.uncovered, ["gate unit tests: need a macOS host (sips)"])

    def test_runner_change_selects_one_journey_for_each_way_to_run_one(self):
        self.files(e2e_flows={"long.yaml": "- back\n- back\n", "short.yaml": "- back\n"})
        flow = {"flow": "e2e/flows/long.yaml", "platforms": ["android", "ios"], "covers": []}
        js = [dict(flow, id="android-only", platforms=["android"]), dict(flow, id="long"),
              dict(flow, id="short", flow="e2e/flows/short.yaml"), dict(flow, id="setup", setup="x"),
              dict(flow, id="export", setup="x", exportCheck=True), dict(flow, id="soak", tier="release", exportCheck=True),
              dict(flow, id="old", baseline="1", setup="x", exportCheck=True, platforms=["android"]), DESKTOP, RENDER, GESTURES,
              dict(GESTURES, id="emulator", device=None)]
        want = ["short@android", "short@ios", "setup@android", "setup@ios", "export@android", "export@ios", "old@android",
                "desktop-export@desktop", "gestures@android", "emulator@android"]
        for f in ("verify.py", "verify_lib.py", "run_journey.py"):
            self.assertEqual(self.runs("e2e/" + f, journeys=js), want)
        self.assertEqual(set(self.runs("e2e/verify.py", journeys=js[::-1])), set(want))
        self.assertEqual(len(self.plan("e2e/verify.py", journeys=js)["notes"]), 1)  # soak was not picked and then left out

    def test_vphone_is_one_more_way_to_run_a_journey(self):
        self.files(e2e={"vphone.py": "import verify_lib\n", "check_export.py": "import vphone\n", "prepare_media.py": "import vphone\n"},
                   e2e_flows={"long.yaml": "- back\n- back\n", "short.yaml": "- back\n"})
        flow = {"flow": "e2e/flows/long.yaml", "platforms": ["android", "ios"], "covers": [], "setup": "e2e/prepare_media.py"}
        js = [dict(flow, id="simulator"), dict(flow, id="long", device="vphone"),
              dict(flow, id="short", device="vphone", flow="e2e/flows/short.yaml"),
              dict(flow, id="export", device="vphone", exportCheck=True, perf={"metric": "export_ms"}),
              dict(flow, id="old", device="vphone", baseline="1"), dict(GESTURES)]
        for f in ("verify.py", "verify_lib.py", "run_journey.py"):
            self.assertEqual(self.runs("e2e/" + f, journeys=js), [
                "simulator@ios", "short@android", "short@ios", "export@android", "export@ios", "old@android", "old@ios",
                "gestures@android"], f)
        plan = self.plan("e2e/vphone.py", journeys=js)
        self.assertEqual([f"{j['id']}@{p}" for j, p in plan["runs"]], ["short@ios", "export@ios"])
        self.assertTrue(all(self.v.on_vphone(j, p) for j, p in plan["runs"]))
        self.assertEqual(plan["notes"], ["e2e/vphone.py: one journey for each way to run one on vphone: export@ios, short@ios"])
        self.assertTrue(plan["gate_tests"]); self.assertEqual((plan["perf"], plan["deferred"]), ([], []))  # timed on the simulator
        self.assertEqual(self.runs("e2e/vphone.py", journeys=js[:1]), [])
        # A script that imports it does not use what it uses.
        self.assertEqual(self.v.journey_files(js[3]), ["e2e/flows/long.yaml", "e2e/prepare_media.py", "e2e/check_export.py"])

    def test_gate_files_no_journey_runs_through_select_none(self):
        for f in ("verify_record.py", "run_tests.py", "test_verify.py", "test_vphone.py", "test_new.py", "perf/verify_perf.py", "perf/baseline.json"):
            plan = self.plan("e2e/" + f, journeys=JOURNEYS)
            self.assertEqual((plan["runs"], plan["edges"], plan["gate_tests"]), ([], {}, True), f)
            self.assertEqual(bool(plan["perf"] or plan["deferred"]), f.startswith("perf/"), f)
        for f in ("README.md", "perf/notes.md"):
            self.assertTrue(self.v.needs_nothing(["e2e/" + f])); self.assertFalse(self.plan("e2e/" + f)["gate_tests"])

    def test_translated_strings_need_in_process_checks_only(self):
        shared, app = "shared/src/commonMain/composeResources/values", "app/src/main/res/values"
        editor = dict(GESTURES, paths=["shared/src/commonMain/*", "app/src/main/*"])
        for lang in ("-de-rDE", "-es", "-zh-rTW", "-fil", "-b+sr+Latn"):
            for d, tasks in ((shared, 5), (app, 1)):
                plan = self.plan(f"{d}{lang}/strings.xml", journeys=JOURNEYS + [editor])
                self.assertEqual((len(plan["gradle"]), plan["edges"], plan["runs"], plan["perf"], plan["deferred"]),
                                 (tasks, {}, [], [], []), d + lang)
                self.assertEqual(plan["notes"], ["translated strings, 1 changed: in-process checks only"])
        for f in ("/strings.xml", "-night/strings.xml", "-v31/strings.xml", "-sw600dp/strings.xml", "-car/strings.xml",
                  "-de-night/strings.xml", "-de/plurals.xml"):
            for d in (shared, app):
                plan = self.plan(d + f, journeys=JOURNEYS + [editor])
                self.assertTrue(plan["edges"] and plan["runs"] and plan["perf"], d + f)


class RunTestsTest(unittest.TestCase):
    """e2e/run_tests.py on made-up test files."""

    def run_tests(self, **files):
        with tempfile.TemporaryDirectory() as d:
            shutil.copy(REPO / "e2e/run_tests.py", d)
            for name, body in files.items():
                Path(d, name + ".py").write_text(body)
            r = subprocess.run([sys.executable, "-I", f"{d}/run_tests.py"], capture_output=True, text=True, timeout=60)
            plain = subprocess.run([sys.executable, "-m", "unittest"], cwd=d, capture_output=True, text=True, timeout=60)
        ran = re.search(r"^Ran (\d+) test", plain.stderr, re.M)
        return r.returncode, r.stdout, ran and int(ran[1])

    def test_every_test_runs_once_as_in_a_plain_run(self):
        slow = "import time, unittest\nclass S(unittest.TestCase):\n" + "".join(
            f"    def test_{i}(self): time.sleep(0.2)\n" for i in range(8)) + "    test_3.alone = True\n"
        rc, out, plain = self.run_tests(test_a=STUB_TESTS, test_b=slow)
        self.assertEqual((rc, plain), (0, 11), out); self.assertIn("GATE TESTS: 11 run, 0 failed, 1 skipped, 11 discovered", out)
        names = re.findall(r"^ok   (\S+)", out, re.M)
        self.assertEqual(len(set(names)), 11); self.assertEqual((len(names), names[-1]), (11, "test_b.S.test_3"))

    def test_a_failure_or_a_file_that_does_not_load_fails(self):
        for bad in (STUB_TESTS.replace("pass", "self.fail('no')", 1), "import nothing_like_this\n"):
            rc, out, _ = self.run_tests(test_a=STUB_TESTS, test_b=bad)
            self.assertEqual(rc, 1, out); self.assertIn(", 1 failed, ", out)
        self.assertEqual(self.run_tests(test_a="import os\nclass T: pass\n")[0], 1)  # nothing discovered
        rc, out, _ = self.run_tests(test_a=STUB_TESTS.replace("pass", "os._exit(0)", 1))  # exit code 0, but not run
        self.assertEqual(rc, 1); self.assertIn("GATE TESTS: 2 run, 0 failed, 1 skipped, 3 discovered", out)


def is_alive(pid):
    try:
        os.kill(pid, 0); return True
    except ProcessLookupError:
        return False


class ShTest(unittest.TestCase):
    """verify_lib.sh ends the descendants of a command that it gives up on."""

    def test_a_timeout_ends_the_process_tree_even_after_stop_children(self):
        sys.path[:0] = [str(REPO / "e2e")]
        import verify_lib
        for stopped in (False, True):
            with self.subTest(stopped=stopped), tempfile.NamedTemporaryFile("r") as f, \
                    mock.patch.object(verify_lib, "_stop", threading.Event()) as stop:
                # The stop comes once the command runs, as in a lane whose command times out at that moment.
                timer = threading.Timer(0.5, stop.set) if stopped else threading.Timer(0, lambda: None)
                timer.start()
                try:
                    self.assertEqual(verify_lib.sh(["bash", "-c", f"sleep 60 & echo $! > {f.name}; wait"], os.devnull, 1.5)[0], 127)
                finally:
                    timer.join()
                pid, deadline = int(f.read()), time.time() + 5
                while is_alive(pid):
                    self.assertLess(time.time(), deadline, "the command's child is still there"); time.sleep(0.05)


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


class DeviceLockTest(unittest.TestCase):
    """verify_lib's lock helpers in this process: what the runs above cannot time."""

    def setUp(self):
        sys.path[:0] = [str(REPO / "e2e")]
        import verify_lib
        self.lib, self.tmp = verify_lib, Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        env = mock.patch.dict(os.environ, VERIFY_LOCK_DIR=str(self.tmp), VERIFY_DEVICE_WAIT="0")
        env.start(); self.addCleanup(env.stop)
        self.path = self.tmp / "android.lock"

    def test_a_lock_on_a_removed_file_does_not_count(self):
        real, seen = fcntl.flock, []

        def flock(f, op):
            if len(seen) < 2:  # `lockf` without -k removed it after our open: once for good, once with a new file there
                self.path.unlink()
                if seen:
                    self.path.touch()
            seen.append(f); real(f, op)
        cleanups = []
        with mock.patch.object(self.lib.fcntl, "flock", flock):
            self.assertIsNone(self.lib.lock_device("android", cleanups, []))
        self.assertEqual(len(seen), 3)
        self.assertEqual(json.loads(self.path.read_text())["pid"], os.getpid())  # locked the file that is there now
        self.assertIn(f"held by pid {os.getpid()} ({self.lib.ROOT})", self.lib.lock_device("android", [], []))
        self.lib.unwind(cleanups)
        self.assertEqual(self.path.read_text(), "")

    def test_holder_record_is_only_information(self):
        gone = subprocess.Popen(["true"]); gone.wait()
        self.path.write_text(json.dumps(HOLDER)); self.assertEqual(self.lib.lock_holder(self.path), HELD)
        for text in ("", json.dumps(HOLDER)[:30], "7", '{"pid": 1}', json.dumps(dict(HOLDER, pid=gone.pid))):
            self.path.write_text(text)
            self.assertEqual(self.lib.lock_holder(self.path), "holder unknown", text)
        cleanups = []
        self.assertIsNone(self.lib.lock_device("android", cleanups, []))  # a killed run's record locks nothing
        self.lib.unwind(cleanups)

    def test_the_simulator_is_created_under_the_lock_and_built_for_without_it(self):
        path, held = self.tmp / "ios.lock", []
        with mock.patch.object(self.lib, "sim_devices", lambda: []), \
                mock.patch.object(self.lib, "own_sim", lambda devs: (held.append(path.read_text()), ("NEW", None))[1]):
            self.assertEqual(self.lib.sim_to_build_for([], []), ("NEW", None))
        self.assertIn(f'"pid": {os.getpid()}', held[0]); self.assertEqual(path.read_text(), "")

    def test_unwind_finishes_what_a_sigterm_interrupted(self):
        ran, cleanups = [], []
        self.assertIsNone(self.lib.lock_device("android", cleanups, []))

        def stop_device():
            ran.append("stop")
            if len(ran) == 1:
                raise SystemExit(143)
        cleanups.append(stop_device)
        with self.assertRaises(SystemExit):
            self.lib.unwind(cleanups)
        self.assertIn("not free", self.lib.lock_device("android", [], []))  # the device was not stopped yet
        self.lib.unwind(cleanups)
        self.assertEqual((ran, cleanups), (["stop", "stop"], []))
        self.assertIsNone(self.lib.lock_device("android", cleanups, []))
        self.lib.unwind(cleanups)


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
