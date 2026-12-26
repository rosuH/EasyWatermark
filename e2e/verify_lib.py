"""Helpers for e2e/verify.py: process runner, build lock, Gradle output parsing, device bring-up."""
import json, os, re, shutil, subprocess, time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP_IDS = {"android": "me.rosuh.easywatermark.debug", "ios": "me.rosuh.easywatermark.ios"}
AVD, AVD_PORT, SIM_NAME = "EWM_API35", "5584", "EWM-Verify"
ANIM_KEYS = ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")


def sh(cmd, log=None, timeout=None, env=None):
    """Run cmd in ROOT. With log: append output there, else capture stdout. Returns (rc, stdout)."""
    with open(log or os.devnull, "a") as f:
        f.write(f"$ {' '.join(map(str, cmd))}\n"); f.flush()
        try:
            r = subprocess.run(cmd, cwd=ROOT, stdout=f if log else subprocess.PIPE, stderr=f if log else
                               subprocess.DEVNULL, text=True, timeout=timeout, env=env)
            return r.returncode, r.stdout or ""
        except (OSError, subprocess.TimeoutExpired) as e:
            f.write(f"verify: {e}\n"); return 127, ""


def locked(cmd):
    """Serialise Gradle / xcodebuild with other users of VERIFY_GRADLE_LOCK=<file> (lockf on macOS, flock on Linux)."""
    path = os.environ.get("VERIFY_GRADLE_LOCK")
    tool = path and (shutil.which("lockf") or shutil.which("flock"))
    return [tool, path] + list(cmd) if tool else list(cmd)


# --console=plain prints "> Task :p:t [OUTCOME]" for every task; no suffix means it executed.
TASK_LINE = re.compile(r"^> Task (:\S+)(?: (UP-TO-DATE|FROM-CACHE|NO-SOURCE|SKIPPED|FAILED))?\s*$", re.M)
OUTCOMES = {"": "executed", "UP-TO-DATE": "up-to-date", "FROM-CACHE": "from-cache", "NO-SOURCE": "no-source",
            "SKIPPED": "skipped", "FAILED": "failed"}


def task_outcomes(text):
    return {t: OUTCOMES[o] for t, o in TASK_LINE.findall(text)}


def result_files(task, since=None):
    """<project>/build/test-results/<task>/**/TEST-*.xml (JUnit XML; Kotlin/Native test tasks write the same
    format), only files written at/after `since` when given."""
    proj, _, name = task.rpartition(":")
    d = ROOT / proj.strip(":").replace(":", "/") / "build/test-results" / name
    files = sorted(d.rglob("TEST-*.xml")) if d.is_dir() else []
    return [f for f in files if since is None or f.stat().st_mtime >= since]


def test_results(task, since=None):
    """{(simple class name, method): "passed" | "skipped" | "failed"} from the task's JUnit XML, or None when
    there is no result file. classname "pkg.Cls" (K/N: "<target>Test.pkg.Cls"; nested "Outer$Inner" also as
    "Inner"); name "method", "method()" or "method[variant]" (K/N appends "[iosSimulatorArm64]"). A method
    with several variants is "failed" if any failed, else "skipped" if any was skipped."""
    files = result_files(task, since)
    if not files:
        return None
    rank, out = {"passed": 0, "skipped": 1, "failed": 2}, {}
    for f in files:
        try:
            root = ET.parse(f).getroot()
        except (ET.ParseError, OSError):
            continue
        for tc in root.iter("testcase"):
            cls = (tc.get("classname") or "").rpartition(".")[2]
            method = re.sub(r"(\(\))?(\[[^\]]*\])?$", "", tc.get("name") or "")
            state = "failed" if tc.find("failure") is not None or tc.find("error") is not None else \
                "skipped" if tc.find("skipped") is not None else "passed"
            for c in {cls, cls.rpartition("$")[2]}:
                key = (c, method)
                if rank[state] >= rank[out.get(key, "passed")]:
                    out[key] = state
    return out


def test_counts(task):
    """Sum <testsuite> tests/failures(+errors)/skipped over <project>/build/test-results/<task>/**/TEST-*.xml."""
    files = result_files(task)
    if not files:
        return None
    n = {"tests": 0, "failures": 0, "skipped": 0, "suites": len(files)}
    for f in files:
        try:
            r = ET.parse(f).getroot()
        except (ET.ParseError, OSError):
            continue
        n["tests"] += int(r.get("tests") or 0); n["skipped"] += int(r.get("skipped") or 0)
        n["failures"] += int(r.get("failures") or 0) + int(r.get("errors") or 0)
    return n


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
        extra = os.environ.get("VERIFY_EMULATOR_ARGS", "").split()  # CI: -gpu swiftshader_indirect etc.
        proc = subprocess.Popen([emu, "-avd", AVD, "-port", AVD_PORT, "-read-only", "-no-snapshot-save",
                                 "-no-window", "-no-audio", "-no-boot-anim"] + extra, cwd=ROOT,
                                stdout=open(log, "a"), stderr=subprocess.STDOUT, start_new_session=True)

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


def sim_devices():
    rc, out = sh(["xcrun", "simctl", "list", "devices", "-j"])
    return None if rc != 0 else [(rt, d) for rt, ds in json.loads(out)["devices"].items() if "iOS" in rt for d in ds]


def ios_device(cleanups, log, reuse=False):
    if not shutil.which("xcrun"):
        return None, "xcrun not found"
    devs = sim_devices()
    if devs is None:
        return None, "simctl unavailable"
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


def install_cmd(plat, dev, app, replace=True):
    if plat == "android":
        return ["adb", "-s", dev, "install"] + (["-r"] if replace else []) + [str(app)]
    return ["xcrun", "simctl", "install", dev, str(app)]


def uninstall_cmd(plat, dev):
    if plat == "android":
        return ["adb", "-s", dev, "uninstall", APP_IDS[plat]]
    return ["xcrun", "simctl", "uninstall", dev, APP_IDS[plat]]
