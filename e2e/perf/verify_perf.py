"""L4 for e2e/verify.py: a gross-regression tripwire, not a benchmark.

Emulator / simulator / shared-host timings are noisy, and performance claims still need physical-device
evidence (AGENTS.md). So a metric only FAILs when its median is far above the recorded baseline for the
same device profile, twice in a row; a metric with no baseline for the current profile is UNCOVERED.

Per metric: n samples (VERIFY_PERF_SAMPLES, else baseline.json "samples", else 7); timing metrics drop
the first as warm-up. Compare the median with
    threshold = baseline median * (1 + max(minRelative, spreadFactor * baseline spread))
where spread = median absolute deviation / median of the baseline samples (relative). Over the
threshold: measure the whole set once more; over again = FAIL, under = flaky (passes, listed).
Baselines (e2e/perf/baseline.json, or VERIFY_PERF_BASELINE) are written only by
`scripts/verify.sh --perf-record`, keyed by metric then device profile (device model, OS, host).
"""
import json, os, platform, re, select, statistics, subprocess, time, zipfile
from pathlib import Path

from verify_lib import APP_IDS, ROOT, sim_devices

HERE = Path(__file__).resolve().parent
PROBE_OUT = ROOT / "build/verify/perf/pipeline.json"
PROBE_TEST = "me.rosuh.easywatermark.perf.PipelinePerfProbeTest"
ANDROID_ACTIVITY = "me.rosuh.easywatermark.ui.MainActivity"
IOS_MARK = "EWM_STARTUP mark=fully_drawn"  # shared StartupTrace, printed with the -ewmStartupTrace launch arg
DEFAULT_TOLERANCE = {"minRelative": 0.25, "spreadFactor": 3.0}
SETTLE_S = float(os.environ.get("VERIFY_PERF_SETTLE_S", "1"))  # pause between cold-start samples

# needs: gradle = the desktopTest probe; build = the built app only; device = a booted device + installed app.
METRICS = {
    "jvm_pipeline_ms": {"platform": "jvm", "needs": "gradle", "warmup": 1,
                        "what": "CommonWatermarkPipeline compose of the e2e fixture (desktopTest probe)"},
    "android_apk_bytes": {"platform": "android", "needs": "build", "warmup": 0, "what": "debug APK size"},
    "android_dex_method_refs": {"platform": "android", "needs": "build", "warmup": 0,
                                "what": "method_ids summed over the debug APK's dex files"},
    "android_cold_start_ms": {"platform": "android", "needs": "device", "warmup": 1,
                              "what": "am start -W -S TotalTime (debug build)"},
    "android_export_ms": {"platform": "android", "needs": "device", "warmup": 1, "journey_metric": "export_ms",
                          "what": "perf journey: tap export -> success counts (Maestro command timestamps)"},
    "ios_cold_launch_ms": {"platform": "ios", "needs": "device", "warmup": 1,
                           "what": "simctl launch -> StartupTrace fully_drawn on the console (debug build)"},
    "ios_export_ms": {"platform": "ios", "needs": "device", "warmup": 1, "journey_metric": "export_ms",
                      "what": "perf journey: tap export -> success counts (Maestro command timestamps)"},
}
RENDER = ["jvm_pipeline_ms", "android_export_ms", "ios_export_ms"]
EXPORT = ["android_export_ms", "ios_export_ms"]
SIZE = ["android_apk_bytes", "android_dex_method_refs"]
A_START, I_START = ["android_cold_start_ms"], ["ios_cold_launch_ms"]
# Changed path -> metrics it selects in the change tier. Every matching glob applies (fnmatch: * crosses /).
PERF_RULES = [
    ("shared/src/*Main/*/render/*", RENDER), ("app/src/main/*/render/*", EXPORT),
    ("shared/src/desktopTest/*/perf/*", ["jvm_pipeline_ms"]), ("e2e/perf/*", list(METRICS)),
    ("shared/src/*Main/*/session/*", EXPORT), ("shared/src/*Main/*/platform/*", EXPORT),
    ("app/src/main/*/session/*", EXPORT), ("app/src/main/*/platform/*", EXPORT),
    ("iosApp/iosApp/ImageExport.swift", ["ios_export_ms"]), ("iosApp/iosApp/WatermarkWorkflow.swift", ["ios_export_ms"]),
    ("app/src/main/*", A_START + SIZE), ("shared/src/androidMain/*", A_START + SIZE),
    ("shared/src/commonMain/*", SIZE), ("cmonet/*", A_START + SIZE),
    ("shared/src/*Main/*/ui/*Launch*", A_START + I_START), ("shared/src/*Main/*/ui/StartupTrace*", A_START + I_START),
    ("shared/src/commonMain/*/ui/ProductShell*", A_START + I_START), ("*/di/*", A_START + I_START),
    ("shared/src/iosMain/*", I_START), ("iosApp/iosApp/iOSApp.swift", I_START), ("iosApp/iosApp/ContentView.swift", I_START),
    ("*.gradle.kts", list(METRICS)), ("gradle/*", list(METRICS)), ("buildSrc/*", list(METRICS)),
    ("gradle.properties", list(METRICS)), ("app/proguard-rules.pro", SIZE),
]


def selected(paths, fnmatch):
    return sorted({m for p in paths for g, ms in PERF_RULES if fnmatch(p, g) for m in ms})


def baseline_path():
    return Path(os.environ.get("VERIFY_PERF_BASELINE") or HERE / "baseline.json")


def load():
    try:
        data = json.loads(baseline_path().read_text())
    except (OSError, ValueError):
        data = {}
    data.setdefault("tolerance", dict(DEFAULT_TOLERANCE)); data.setdefault("metrics", {})
    return data


def save(data):
    p = baseline_path()
    tmp = p.with_name(f".{p.name}.{os.getpid()}")
    tmp.write_text(json.dumps(data, indent=2, sort_keys=False) + "\n"); os.replace(tmp, p)


def sample_count(data):
    return max(2, int(os.environ.get("VERIFY_PERF_SAMPLES") or data.get("samples") or 7))


def host():
    if os.environ.get("VERIFY_PERF_HOST"):
        return os.environ["VERIFY_PERF_HOST"]
    cpu = platform.machine()
    try:
        if platform.system() == "Darwin":
            cpu = subprocess.run(["sysctl", "-n", "hw.model"], capture_output=True, text=True).stdout.strip() or cpu
        else:
            cpu = next((l.split(":", 1)[1].strip() for l in open("/proc/cpuinfo") if l.startswith("model name")), cpu)
    except OSError:
        pass
    return f"{cpu} x{os.cpu_count()}"


def summarize(values, warmup):
    kept = values[warmup:] if len(values) > warmup else values
    med = statistics.median(kept)
    mad = statistics.median([abs(v - med) for v in kept])
    return {"median": round(med, 1), "spread": round(mad / med, 4) if med else 0.0, "samples": len(kept),
            "values": values}


def threshold(base, tol):
    return base["median"] * (1 + max(tol.get("minRelative", 0.25), tol.get("spreadFactor", 3.0) * base.get("spread", 0)))


def evaluate(metric, profile, collect, data, record=False):
    """collect() -> (values, None) or (None, reason). Returns the check fields (status + numbers)."""
    warmup = METRICS[metric]["warmup"]
    vals, why = collect()
    c = {"metric": metric, "profile": profile}
    if vals is None:
        return dict(c, status="not-run", reason=why)
    c.update(summarize(vals, warmup))
    if record:
        return dict(c, status="recorded")
    base = data["metrics"].get(metric, {}).get(profile)
    if not base:
        return dict(c, status="no-baseline", reason=f"no baseline for profile '{profile}' "
                    f"(measured median {c['median']}); record one with scripts/verify.sh --perf-record")
    limit = threshold(base, data["tolerance"])
    c.update(baseline=base["median"], threshold=round(limit, 1))
    if c["median"] <= limit:
        return dict(c, status="pass")
    if warmup == 0:  # deterministic (sizes): measuring again gives the same number
        return dict(c, status="fail", reason=f"{c['median']} > threshold {c['threshold']} (baseline {base['median']})")
    vals2, why2 = collect()
    if vals2 is None:
        return dict(c, status="fail", reason=f"median {c['median']} > threshold {c['threshold']}; re-measure failed: {why2}")
    c["remeasured"] = summarize(vals2, warmup)
    if c["remeasured"]["median"] <= limit:
        return dict(c, status="flaky", reason=f"first median {c['median']} > {c['threshold']}, re-measure "
                    f"{c['remeasured']['median']} passed")
    return dict(c, status="fail", reason=f"median {c['median']} then {c['remeasured']['median']} > threshold "
                f"{c['threshold']} (baseline {base['median']} on '{profile}')")


def record(data, check, sha):
    data["metrics"].setdefault(check["metric"], {})[check["profile"]] = {
        "median": check["median"], "spread": check["spread"], "samples": check["samples"],
        "recordedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "sha": sha, "values": check["values"]}


def run(cmd, log, timeout=60):
    try:
        r = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True, timeout=timeout)
        out, rc = r.stdout + r.stderr, r.returncode
    except (OSError, subprocess.TimeoutExpired) as e:
        out, rc = f"verify: {e}\n", 127
    with open(log, "a") as f:
        f.write(f"$ {' '.join(map(str, cmd))}\n{out}")
    return rc, out


# --- profiles -------------------------------------------------------------------------------------------
def android_profile(dev, log):
    props = [run(["adb", "-s", dev, "shell", "getprop", k], log)[1].strip() or "?"
             for k in ("ro.product.model", "ro.build.version.sdk", "ro.product.cpu.abi")]
    return f"android {props[0]} api{props[1]} {props[2]} @ {host()}"


def ios_profile(udid):
    for rt, d in sim_devices() or []:
        if d.get("udid") == udid:
            return f"ios {d.get('deviceTypeIdentifier', d.get('name', '?')).split('.')[-1]} {rt.split('.')[-1]} @ {host()}"
    return f"ios {udid} @ {host()}"


def jvm_profile():
    return f"jvm @ {host()}"


# --- collectors: each returns (values, None) or (None, reason) -------------------------------------------
def apk_values(apk, metric):
    if metric == "android_apk_bytes":
        return [os.path.getsize(apk)], None
    total = 0
    try:
        with zipfile.ZipFile(apk) as z:
            for name in (n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)):
                head = z.open(name).read(0x5C)
                if head[:4] != b"dex\n" or len(head) < 0x5C:
                    return None, f"{name} is not a dex file"
                total += int.from_bytes(head[0x58:0x5C], "little")  # header.method_ids_size
    except (OSError, zipfile.BadZipFile) as e:
        return None, f"cannot read {apk}: {e}"
    return ([total], None) if total else (None, f"no classes*.dex in {apk}")


def android_cold_start(dev, n, log):
    comp, vals = f"{APP_IDS['android']}/{ANDROID_ACTIVITY}", []
    for i in range(n):
        rc, out = run(["adb", "-s", dev, "shell", "am", "start", "-W", "-S", "-n", comp], log)
        m = re.search(r"TotalTime:\s*(\d+)", out)
        if rc or not m:
            return None, f"am start -W printed no TotalTime (sample {i + 1}, see {log})"
        vals.append(int(m.group(1))); time.sleep(SETTLE_S)
    run(["adb", "-s", dev, "shell", "am", "force-stop", APP_IDS["android"]], log)
    return vals, None


def ios_cold_launch(udid, n, log, timeout=30):
    bundle, vals = APP_IDS["ios"], []
    for i in range(n):
        run(["xcrun", "simctl", "terminate", udid, bundle], log); time.sleep(SETTLE_S)
        t0, ms, buf = time.monotonic(), None, b""
        p = subprocess.Popen(["xcrun", "simctl", "launch", "--console-pty", udid, bundle, "-ewmStartupTrace"],
                             cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        while ms is None and time.monotonic() - t0 < timeout:
            if select.select([p.stdout], [], [], 0.2)[0]:
                chunk = os.read(p.stdout.fileno(), 4096)
                if not chunk:
                    break
                buf += chunk
                if IOS_MARK.encode() in buf:
                    ms = round((time.monotonic() - t0) * 1000)
            elif p.poll() is not None:
                break
        p.terminate()
        try:
            p.wait(5)
        except subprocess.TimeoutExpired:
            p.kill()
        with open(log, "a") as f:
            f.write(f"$ simctl launch --console-pty (sample {i + 1}): {ms} ms\n{buf.decode(errors='replace')}\n")
        if ms is None:
            return None, f"no '{IOS_MARK}' on the simulator console within {timeout} s (sample {i + 1}, see {log})"
        vals.append(ms)
    run(["xcrun", "simctl", "terminate", udid, bundle], log)
    return vals, None


def _match(spec, kind, body):
    spec = spec if isinstance(spec, dict) else {"contains": spec}
    return (not spec.get("command") or spec["command"] == kind) and spec.get("contains", "") in body


def maestro_span(out_dir, frm, to):
    """ms from the start of the first command matching frm to the end of the next one matching to,
    read from Maestro's commands*.json (--test-output-dir). frm/to: "substring" or {command, contains}."""
    files = sorted(Path(out_dir).rglob("commands*.json"), key=os.path.getmtime)
    if not files:
        return None
    try:
        cmds = json.loads(files[-1].read_text())
    except (OSError, ValueError):
        return None
    start = None
    for c in cmds:
        body, meta = c.get("command") or {}, c.get("metadata") or {}
        kind = next((k for k, v in body.items() if v), "")
        if kind in ("runFlowCommand", "repeatCommand", "retryCommand") or meta.get("status") != "COMPLETED":
            continue
        text = json.dumps(body, ensure_ascii=False)
        if start is None and _match(frm, kind, text):
            start = meta["timestamp"]
        elif start is not None and _match(to, kind, text):
            return meta["timestamp"] + meta.get("duration", 0) - start
    return None


def probe_values(since):
    """Samples the desktopTest probe wrote to build/verify/perf/pipeline.json during this run."""
    try:
        if PROBE_OUT.stat().st_mtime < since:
            return None, f"{PROBE_OUT.relative_to(ROOT)} was not rewritten (probe test did not run?)"
        vals = json.loads(PROBE_OUT.read_text())["samplesMs"]
    except (OSError, ValueError, KeyError) as e:
        return None, f"no probe output at {PROBE_OUT.relative_to(ROOT)}: {e}"
    return (vals, None) if vals else (None, "probe wrote no samples")
