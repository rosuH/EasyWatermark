"""Helpers for e2e/verify.py: process runner, build lock, Gradle output parsing, device locks and bring-up."""
import fcntl, json, os, re, shutil, signal, socket, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP_IDS = {"android": "me.rosuh.easywatermark.debug", "ios": "me.rosuh.easywatermark.ios"}
AVD, AVD_PORT, SIM_NAME = "EWM_API35", "5584", "EWM-Verify"
# The gate's own droidsim (ADR-0049-D7); other instances are never touched.
DROIDSIM_PORT, DROIDSIM_INSTANCE = int(os.environ.get("VERIFY_DROIDSIM_PORT", "5611")), "ewm-verify"
ANIM_KEYS = ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")


class Stopped(BaseException):
    """Ends a lane's thread at its next step after stop_children(). Not an Exception: no check may take it for a result."""


_stop, _children, _children_lock, _thread = threading.Event(), {}, threading.Lock(), threading.local()


def stopping():
    """Must this thread stop now? Not while it runs cleanups: those finish."""
    return _stop.is_set() and not getattr(_thread, "unwinding", False)


def pause(seconds):
    """time.sleep that stop_children() ends."""
    if getattr(_thread, "unwinding", False):
        time.sleep(seconds)
    elif _stop.wait(seconds):
        raise Stopped


def stop_children():
    """End what sh() runs in any thread, with its descendants, except cleanups. From now on sh() and pause() raise
    Stopped, but not in this thread: the caller has only cleanups left."""
    _thread.unwinding = True
    _stop.set()
    with _children_lock:  # none starts between the flag and this look
        pids = [p.pid for p, cleanup in list(_children.items()) if not cleanup and p.poll() is None]
    for pid in pids:
        kill_tree(pid)


def kill_tree(pid):
    """SIGKILL a child of this process and its descendants. Only in a cleanup: else stop_children() can refuse the `ps`."""
    for p in process_tree(pid):
        try:
            os.kill(p, signal.SIGKILL)
        except OSError:
            pass


def sh(cmd, log=None, timeout=None, env=None):
    """Run cmd in ROOT. With log: append output there, else capture stdout. Returns (rc, stdout)."""
    with open(log or os.devnull, "a") as f:
        f.write(f"$ {' '.join(map(str, cmd))}\n"); f.flush()
        try:
            with _children_lock:
                if stopping():
                    raise Stopped
                p = subprocess.Popen(cmd, cwd=ROOT, stdout=f if log else subprocess.PIPE, stderr=f if log else
                                     subprocess.DEVNULL, text=True, env=env)
                _children[p] = getattr(_thread, "unwinding", False)
            try:
                out = p.communicate(timeout=timeout)[0]
            except BaseException:  # a timeout, or a signal in the main thread
                try:
                    unwind([lambda: kill_tree(p.pid)])  # not only p: `lockf gradlew` and run_tests.py are not the worker
                finally:
                    p.kill(); p.wait()
                raise
            finally:
                _children.pop(p, None)
            if stopping():
                raise Stopped
            return p.returncode, out or ""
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


def use_adb():
    """adb's path, also put on PATH (verify.py and check_export.py call plain adb), or None."""
    adb = sdk_tool("adb", "platform-tools")
    if adb and not shutil.which("adb"):
        os.environ["PATH"] = os.path.dirname(adb) + os.pathsep + os.environ["PATH"]
    return adb


def try_lock(path):
    """The lock file, open and locked, or None while another process has it. The kernel drops an flock with its process,
    SIGKILL included; children do not inherit it, so an emulator that outlives a killed run does not keep the lock."""
    path.parent.mkdir(parents=True, exist_ok=True)
    while True:
        f = open(path, "a+")
        try:
            fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
            if os.path.samestat(os.fstat(f.fileno()), os.stat(path)):
                return f
        except BlockingIOError:
            f.close(); return None
        except FileNotFoundError:
            pass
        f.close()  # someone's `lockf` without -k removed the file: a lock on the old one excludes nobody


def lock_holder(path):
    """What the holder wrote into the lock file. Only information: the flock decides."""
    try:
        h = json.loads(path.read_text())
        os.kill(h["pid"], 0)  # a killed run leaves its record behind
        return f"held by pid {h['pid']} ({h['worktree']}) since {h['since']}"
    except (OSError, ValueError, KeyError, TypeError):
        return "holder unknown"


def lock_device(name, cleanups, waits):
    """Queue for the devices of one kind (android, ios, droidsim), which all gate runs on this machine share. Returns
    why it was not locked, or None; then its release is on cleanups. A wait of 1 s or more is added to waits."""
    path = Path(os.environ.get("VERIFY_LOCK_DIR") or Path.home() / ".cache/easywatermark-verify") / f"{name}.lock"
    limit, start = int(os.environ.get("VERIFY_DEVICE_WAIT", "3600")), time.monotonic()
    told, who, why = 0, None, None
    try:
        while not (f := try_lock(path)):
            waited, was, who = time.monotonic() - start, who, lock_holder(path)
            if waited >= limit:
                why = f"{name} device lock not free after {limit} s, {who}"; break
            if who != was or waited - told >= 60:
                told = waited
                print(f"verify: waiting for the {name} device lock, {who}; waited {waited:.0f} s of {limit} s\n",
                      end="", file=sys.stderr, flush=True)  # one write: the other lane may print too
            pause(1)
        else:
            f.truncate(0)
            f.write(json.dumps({"pid": os.getpid(), "worktree": str(ROOT), "since": time.strftime("%Y-%m-%d %H:%M:%S")}))
            f.flush()
    except OSError as e:
        return f"{name} device lock cannot be used: {e}"
    waited = time.monotonic() - start
    if waited >= 1:
        waits.append({"lock": name, "waited_s": round(waited, 1), "holder": who})

    def release():
        if not f.closed:  # unwind() repeats it when a SIGTERM came in between
            f.truncate(0); f.close()
    if not why:
        cleanups.append(release)
    return why


def unwind(cleanups):
    """Run the cleanups, newest first. Each goes only after it ran, so the next unwind finishes an interrupted one."""
    was, _thread.unwinding = getattr(_thread, "unwinding", False), True
    try:
        while cleanups:
            cleanups[-1]()
            cleanups.pop()
    finally:
        _thread.unwinding = was


def android_device(cleanups, log, reuse=False):
    adb, emu = use_adb(), sdk_tool("emulator", "emulator")
    if not adb:
        return None, "adb not found"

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
            pause(3)
    for k in ANIM_KEYS:
        sh([adb, "-s", serial, "shell", "settings", "put", "global", k, "0"])
    return serial, None


def process_tree(pid):
    """pid and its descendants (droidsim runs the app in a process group of its own)."""
    kids = {}
    for line in sh(["ps", "-axo", "pid=,ppid="])[1].splitlines():
        child, parent = map(int, line.split())
        kids.setdefault(parent, []).append(child)
    out = [pid]
    for p in out:
        out += kids.get(p, [])
    return out


class Droidsim:
    """The gate's own droidsim device (ADR-0049): `android apksim -- adbd` on DROIDSIM_PORT, instance
    DROIDSIM_INSTANCE. check() and start() return why it cannot be used, or None; that reason is final for the
    run. Nothing is downloaded: calling `android apksim` without its pack would fetch it, and the `android`
    launcher fetches the CLI itself when that is missing, so the pack directory is looked at before either runs."""

    def __init__(self, log):
        self.serial, self.log = f"127.0.0.1:{DROIDSIM_PORT}", log
        self.home = Path(os.environ.get("ANDROID_USER_HOME") or Path.home() / ".android")
        self.data = Path.home() / ".apksim"
        self.proc = self.why = self.cli = self.version = None

    def apksim(self, *args):
        return ["android", "--no-metrics", "apksim", "--", *map(str, args)], dict(os.environ, ANDROID_CLI_APKSIM="1")

    def check(self):
        if self.why or self.cli:
            return self.why
        packs, never = self.home / "cli/packs", "the gate never downloads it"
        if not use_adb():
            self.why = "adb not found"
        elif not any(packs.glob("*/apksim/bin/apksim")):
            self.why = f"droidsim is not installed (no pack in {packs}; {never})"
        elif not shutil.which("android"):
            self.why = "Android CLI (android) not found"
        else:
            cli = sh(["android", "--version"], timeout=30)[1].strip()
            if not cli or not (packs / cli / "apksim/bin/apksim").is_file():
                self.why = f"no droidsim pack for Android CLI {cli or '(version unknown)'} ({never})"
            else:
                cmd, env = self.apksim("version")
                self.version = sh(cmd, timeout=30, env=env)[1].partition("; packaged")[0].partition("(commit")[0].strip()
                self.cli = cli
        return self.why

    def start(self):
        """Start a new instance, so the app has no data; a start that does not come up is retried once."""
        if self.check():
            return self.why
        for _ in (1, 2):
            self.stop()
            with socket.socket() as s:
                if s.connect_ex(("127.0.0.1", DROIDSIM_PORT)) == 0:
                    self.why = (f"droidsim port {DROIDSIM_PORT} is in use (left by a killed run, a run of an older "
                                "checkout without the device lock, or another program)")
                    return self.why
            shutil.rmtree(self.data / "run" / DROIDSIM_INSTANCE, ignore_errors=True)  # left by a killed run
            cmd, env = self.apksim("adbd", "--port", DROIDSIM_PORT, "--headless", "--instance", DROIDSIM_INSTANCE)
            with open(self.log, "a") as f:
                f.write(f"$ {' '.join(cmd)}\n"); f.flush()
                self.proc = subprocess.Popen(cmd, stdout=f, stderr=subprocess.STDOUT, env=env, start_new_session=True)
            deadline = time.time() + int(os.environ.get("VERIFY_DROIDSIM_TIMEOUT", "30"))
            while self.proc.poll() is None and time.time() < deadline:
                sh(["adb", "connect", self.serial], timeout=10)
                if sh(["adb", "-s", self.serial, "shell", "getprop", "ro.droidsim.instance"],
                      timeout=10)[1].strip() == DROIDSIM_INSTANCE:
                    return None
                time.sleep(0.2)
        self.stop()
        self.why = f"droidsim did not start, twice (see {Path(self.log).name})"
        return self.why

    def stop(self):
        """Stop only what start() started, and remove its instance."""
        if self.proc is None:
            return
        tree = process_tree(self.proc.pid)

        def alive(pid):
            if pid == self.proc.pid:
                return self.proc.poll() is None
            try:
                os.kill(pid, 0); return True
            except OSError:
                return False
        try:
            os.killpg(self.proc.pid, signal.SIGTERM)  # start_new_session: its own group; adbd then ends the app
        except OSError:
            pass
        deadline = time.time() + 10
        while any(map(alive, tree)) and time.time() < deadline:
            time.sleep(0.1)
        for pid in filter(alive, tree):
            try:
                os.kill(pid, signal.SIGKILL)
            except OSError:
                pass
        self.proc.wait()
        sh(["adb", "disconnect", self.serial], timeout=15)
        shutil.rmtree(self.data / "run" / DROIDSIM_INSTANCE, ignore_errors=True)
        for f in (self.data / "logs").glob(f"adbd-instr-{DROIDSIM_INSTANCE}-[0-9]*.log"):  # kept with the run's logs
            shutil.move(f, Path(self.log).parent / f"droidsim-{f.name}")
        self.proc = None  # last: a SIGTERM in between makes the final cleanup finish the job


def sim_devices():
    rc, out = sh(["xcrun", "simctl", "list", "devices", "-j"])
    return None if rc != 0 else [(rt, d) for rt, ds in json.loads(out)["devices"].items() if "iOS" in rt for d in ds]


def own_sims(devs):
    """udids of the gate's simulator in sim_devices(): none before the first run on this machine created it."""
    return [d["udid"] for _, d in devs or [] if d["name"] == SIM_NAME and d.get("isAvailable", True)]


def own_sim(devs):
    """(udid, None) of the gate's simulator, which is created on the first run on this machine, or (None, why)."""
    if own_sims(devs):
        return own_sims(devs)[0], None
    # Newest runtime that runs an iPhone (device-specific runtimes list no device types).
    rts = [r for r in json.loads(sh(["xcrun", "simctl", "list", "runtimes", "-j"])[1] or "{}").get("runtimes", [])
           if r.get("isAvailable") and "iOS" in r.get("identifier", "")
           and any(t.get("productFamily") == "iPhone" for t in r.get("supportedDeviceTypes", []))]
    rts.sort(key=lambda r: [int(x) for x in re.findall(r"\d+", r.get("version", "0"))])
    types = [t for t in (rts[-1].get("supportedDeviceTypes", []) if rts else []) if t.get("productFamily") == "iPhone"]
    if not types:
        return None, "no iOS runtime with an iPhone device type installed"
    rc, out = sh(["xcrun", "simctl", "create", SIM_NAME, types[-1]["identifier"], rts[-1]["identifier"]])
    return (out.strip(), None) if rc == 0 else (None, f"could not create simulator {SIM_NAME}")


def sim_to_build_for(cleanups, waits, reuse=False):
    """(udid, None) of a simulator for xcodebuild to name; it need not be free or booted. Else (None, why). The first
    run on a machine creates the gate's own here, under its lock, which is free again before the build."""
    devs = sim_devices()
    if devs is None:
        return None, "simctl unavailable" if shutil.which("xcrun") else "xcrun not found"
    have = own_sims(devs) or [d["udid"] for _, d in devs if reuse and d["state"] == "Booted"]
    if have:
        return have[0], None
    why = lock_device("ios", cleanups, waits)
    got = (None, why) if why else own_sim(sim_devices())  # again: the run we waited for may have created it
    unwind(cleanups)
    return got


def ios_device(cleanups, log, reuse=False):
    devs = sim_devices()
    if devs is None:
        return None, "simctl unavailable"
    booted = [d["udid"] for _, d in devs if d["state"] == "Booted"]
    own_up = [d["udid"] for _, d in devs if d["state"] == "Booted" and d["name"] == SIM_NAME]
    if own_up or (reuse and booted):
        return (own_up or booted)[0], None
    udid, why = own_sim(devs)
    if why:
        return None, why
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
