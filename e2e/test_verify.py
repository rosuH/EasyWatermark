#!/usr/bin/env python3
"""Orchestration tests for scripts/verify.sh with stub gradlew/adb/emulator/maestro/xcrun/xcodebuild.

Runs in a throwaway git repo (copy of the files verify needs); no real device, build or network.
usage: python3 -I e2e/test_verify.py [-v]
"""
import json, os, shutil, subprocess, sys, tempfile, unittest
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

COPY = ["e2e", "scripts/verify.sh", "docs/testmap/map.yaml", "shared/src/commonTest", "shared/src/desktopTest",
        "shared/src/skikoTest", "shared/src/uiTest", "app/src/test", "app/src/testDebug"]
STUBS = {
    # gradlew: STUB_GRADLE_MISSING / STUB_GRADLE_FAIL hold space-separated task names.
    "gradlew": r'''echo "gradlew $*" >> "$STUB_LOG"; t="${@: -1}"
for m in $STUB_GRADLE_MISSING; do [ "$m" = "$t" ] && { echo "Task '${t##*:}' not found in project ':shared'."; exit 1; }; done
for m in $STUB_GRADLE_FAIL; do [ "$m" = "$t" ] && { echo "BUILD FAILED"; exit 1; }; done
[ "$t" = ":app:assembleDebug" ] && mkdir -p app/build/outputs/apk/debug && touch app/build/outputs/apk/debug/app-debug.apk
exit 0''',
    # adb: a booted foreign emulator-5554 unless STUB_NO_EMULATOR; verify's own emulator-5584 once the stub
    # emulator runs (or from the start with STUB_OWN_UP). prepare_media.py's query sees the scanned fixture.
    "adb": r'''echo "adb $*" >> "$STUB_LOG"
case "$*" in
  devices) echo "List of devices attached"
    [ -z "${STUB_NO_EMULATOR:-}" ] && printf 'emulator-5554\tdevice\n'
    [ -f "$STUB_DIR/emu-up" ] || [ -n "${STUB_OWN_UP:-}" ] && printf 'emulator-5584\tdevice\n'; exit 0 ;;
  *datetaken*) echo "Row: 0 _data=/storage/emulated/0/Pictures/ewm-e2e-fixture.jpg, datetaken=4070908800000" ;;
  *"emu kill"*) touch "$STUB_DIR/emu-killed" ;;
  *getprop*) echo 1 ;;
  *"settings get"*) echo 1.0 ;;
  *"content query"*) echo "Row: 0 _display_name=out.jpg, relative_path=Pictures/EasyWaterMark/, date_added=$(date +%s)" ;;
  *"exec-out cat"*) cat "$STUB_DIR/export.jpg" ;;
esac; exit 0''',
    "emulator": r'''echo "emulator $*" >> "$STUB_LOG"; touch "$STUB_DIR/emu-up"
while [ ! -f "$STUB_DIR/emu-killed" ]; do sleep 0.2; done''',
    # maestro: fails the first $STUB_MAESTRO_FAILS calls; on iOS success drops an export into the sim DCIM.
    "maestro": r'''echo "maestro $*" >> "$STUB_LOG"; n=$(cat "$STUB_DIR/maestro-n" 2>/dev/null || echo 0)
echo $((n+1)) > "$STUB_DIR/maestro-n"; [ "$n" -lt "${STUB_MAESTRO_FAILS:-0}" ] && { echo "Assertion is false"; exit 1; }
d="$HOME/Library/Developer/CoreSimulator/Devices/$2/data/Media/DCIM/100APPLE"
case "$2" in emulator-*) ;; *) mkdir -p "$d" && cp "$STUB_DIR/export.jpg" "$d/IMG_$n.jpg" ;; esac; exit 0''',
    # xcrun simctl: a booted foreign iPhone (SIM-1) unless STUB_NO_SIM, plus a booted EWM-Verify (OWN-SIM)
    # with STUB_OWN_UP; else verify creates/boots/shuts down EWM-Verify. The newest runtime is
    # device-specific (no device types), so creation must fall back to iOS 27.0.
    "xcrun": r'''echo "xcrun $*" >> "$STUB_LOG"
case "$*" in
  "simctl list devices -j") d=""
    [ -z "${STUB_NO_SIM:-}" ] && d='{"udid":"SIM-1","name":"iPhone 17","state":"Booted"}'
    [ -n "${STUB_OWN_UP:-}" ] && d="$d${d:+,}"'{"udid":"OWN-SIM","name":"EWM-Verify","state":"Booted"}'
    echo '{"devices":{"com.apple.CoreSimulator.SimRuntime.iOS-27-0":['"$d"']}}' ;;
  "simctl list runtimes -j") echo '{"runtimes":[{"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-26-0","version":"26.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"old","productFamily":"iPhone"}]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-2-iPhone19-4","version":"27.2","isAvailable":true,"supportedDeviceTypes":[]},
    {"identifier":"com.apple.CoreSimulator.SimRuntime.iOS-27-0","version":"27.0","isAvailable":true,"supportedDeviceTypes":[{"identifier":"ipad","productFamily":"iPad"},{"identifier":"iphone-17-pro","productFamily":"iPhone"}]}]}' ;;
  "simctl create"*) echo NEW-SIM ;;
esac; exit 0''',
    "xcodebuild": r'''echo "xcodebuild $*" >> "$STUB_LOG"
mkdir -p build/verify/ios-derived/Build/Products/Debug-iphonesimulator/iosApp.app; exit 0''',
}


class VerifyTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(dir=os.environ.get("VERIFY_TEST_TMP")))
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
            shutil.copytree(src, dst) if src.is_dir() else shutil.copy2(src, dst)
        (self.repo / ".gitignore").write_text("build/\n__pycache__/\n")
        (self.repo / "build.gradle.kts").write_text("// root\n")
        stand_in_export(self.stub / "export.jpg")
        self.env = dict(os.environ, PATH=f"{self.stub / 'bin'}:{os.environ['PATH']}", HOME=str(self.tmp / "home"),
                        ANDROID_HOME=str(self.tmp / "sdk"), STUB_LOG=str(self.stub / "calls.log"),
                        STUB_DIR=str(self.stub), VERIFY_GRADLEW=str(self.stub / "bin/gradlew"), VERIFY_BOOT_TIMEOUT="30",
                        GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@t", GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@t")
        for cmd in (["init", "-q", "-b", "master"], ["add", "-A"], ["commit", "-qm", "base"], ["checkout", "-qb", "work"]):
            self.git(*cmd)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.repo, env=getattr(self, "env", None), check=True)

    def change(self, rel, commit=False):
        p = self.repo / rel; p.parent.mkdir(parents=True, exist_ok=True); p.write_text("// changed\n")
        if commit:
            self.git("add", "-A"); self.git("commit", "-qm", "c")

    def verify(self, *args, **env):
        r = subprocess.run([str(self.repo / "scripts/verify.sh"), *args], cwd=self.repo, capture_output=True,
                           text=True, env=dict(self.env, **env), timeout=300)
        if os.environ.get("VERIFY_TEST_SHOW"):
            print(f"\n--- verify {' '.join(args)} {env} -> exit {r.returncode}\n{r.stdout}{r.stderr}")
        self.out = r.stdout
        reports = sorted((self.repo / "build/verify").glob("*.json"))
        self.report = json.loads(reports[-1].read_text()) if reports else None
        return r.returncode

    def calls(self):
        p = self.stub / "calls.log"
        return p.read_text() if p.exists() else ""

    def test_docs_only_passes_without_running_anything(self):
        self.change("docs/notes.md", commit=True); self.change("fastlane/x.txt")
        self.assertEqual(self.verify(), 0)
        self.assertIn("docs/assets-only diff", self.out); self.assertTrue(self.out.endswith("VERDICT: PASS\n"))
        self.assertEqual(self.calls(), "")
        self.assertTrue(self.report["dirty"]); self.assertEqual(self.report["checks"], [])

    def test_build_change_all_stubs_pass_on_reused_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--reuse-device"), 0)
        self.assertEqual([c["status"] for c in self.report["checks"]], ["pass"] * 13)
        calls = self.calls()
        self.assertIn("settings put global window_animation_scale 1.0", calls)  # restored on reused emulator
        self.assertIn("maestro --device emulator-5554 ", calls); self.assertIn("maestro --device SIM-1 ", calls)
        self.assertIn("e2e/prepare_media.py android emulator-5554", (self.repo / self.report["checks"][6]["log"]).read_text())
        self.assertNotIn("emu kill", calls); self.assertNotIn("simctl shutdown", calls)

    def test_default_never_runs_on_foreign_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(), 0)
        calls = self.calls()
        for want in ("-avd EWM_API35 -port 5584 -read-only", "-s emulator-5584 emu kill", "simctl create EWM-Verify",
                     "simctl shutdown NEW-SIM", "maestro --device emulator-5584 ", "maestro --device NEW-SIM "):
            self.assertIn(want, calls)
        for never in ("--device emulator-5554", "-s emulator-5554", "--device SIM-1", "SIM-1"):
            self.assertNotIn(never, calls)

    def test_reuses_own_devices_already_up_without_stopping_them(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_OWN_UP="1"), 0)
        calls = self.calls()
        self.assertIn("maestro --device emulator-5584 ", calls); self.assertIn("maestro --device OWN-SIM ", calls)
        for never in ("emulator -avd", "emu kill", "simctl create", "simctl boot", "simctl shutdown", "SIM-1 "):
            self.assertNotIn(never, calls)

    def test_journey_failing_twice_fails(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--platform", "android", STUB_MAESTRO_FAILS="2"), 1)
        j = next(c for c in self.report["checks"] if c["name"] == "journey cold-launch@android")
        self.assertEqual((j["status"], j["attempts"]), ("fail", 2)); self.assertIn("VERDICT: FAIL", self.out)

    def test_fail_then_pass_is_flaky_pass(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_MAESTRO_FAILS="1"), 0)
        self.assertEqual(self.report["flaky"], ["journey cold-launch@android"])

    def test_skip_device_on_product_diff_is_uncovered(self):
        self.change("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        self.assertEqual(self.verify("--skip-device"), 2)
        self.assertIn("journey pick-edit-export@android: --skip-device", self.report["uncovered"])
        self.assertNotIn("maestro", self.calls())

    def test_missing_roborazzi_is_uncovered(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_GRADLE_MISSING=":shared:verifyRoborazziDesktop"), 2)
        self.assertIn("gradle :shared:verifyRoborazziDesktop: task not found in project (missing)", self.report["uncovered"])

    def test_gradle_failure_fails(self):
        self.change("shared/src/desktopTest/kotlin/X.kt")
        self.assertEqual(self.verify(STUB_GRADLE_FAIL=":shared:desktopTest"), 1)

    def test_shared_ui_change_is_covered_in_process(self):
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt")
        self.assertEqual(self.verify(), 0)
        self.assertEqual(self.report["edge_coverage"]["pick-to-editor"], {"shared/ui": "journey pick-edit-export"})
        self.assertTrue(self.report["edge_coverage"]["launch-to-about"]["shared/ui"].startswith("in-process"))

    def test_ios_shell_change_lists_edges_only_ios_journeys_could_cover(self):
        self.change("iosApp/iosApp/ContentView.swift")
        self.assertEqual(self.verify(), 2)
        edges = [u for u in self.report["uncovered"] if u.startswith("edge ")]
        self.assertIn("edge ios-library-read-upsell: changed iosApp code has no passing journey or in-process test", edges)
        self.assertFalse(any(u.startswith("edge pick-to-editor:") for u in edges))
        self.assertEqual(self.report["selected"]["journeys"], ["pick-to-editor@ios", "pick-edit-export@ios"])

    def test_boots_and_shuts_down_only_its_own_devices(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify(STUB_NO_EMULATOR="1", STUB_NO_SIM="1"), 0)
        calls = self.calls()
        for want in ("-avd EWM_API35 -port 5584 -read-only -no-snapshot-save -no-window", "-s emulator-5584 emu kill",
                     "simctl create EWM-Verify iphone-17-pro com.apple.CoreSimulator.SimRuntime.iOS-27-0",
                     "simctl shutdown NEW-SIM", "maestro --device NEW-SIM test -e APP_ID=me.rosuh.easywatermark.ios"):
            self.assertIn(want, calls)
        self.assertNotIn("window_animation_scale 1.0", calls)  # no restore on a device we booted

    def test_skip_build_without_artifacts_is_uncovered(self):
        self.change("build.gradle.kts")
        self.assertEqual(self.verify("--skip-build", "--platform", "android"), 2)
        self.assertTrue(any(u.startswith("install android: no built app") for u in self.report["uncovered"]))


if __name__ == "__main__":
    unittest.main()
