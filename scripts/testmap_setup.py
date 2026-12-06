#!/usr/bin/env python3
"""Builder-agnostic testmap device setup (Python 3 stdlib only).

map.yaml remains the only topology. Artemis and Agent Device share these
preconditions so ACTION_SEND, crash XML, density, and synthetic fixtures
are not copied into either runner.

Setup keys: home | editor | wide | crash | failure | ios

Does not replay .ad scripts, ingest layers, or mint human confirmation.
Does not reinstall, clear-app-state, uninstall production, or shut down
live emulators/simulators.
"""

from __future__ import annotations

import argparse
import base64
import contextvars
import hashlib
import json
import os
import plistlib
import re
import shlex
import shutil
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib
import uuid
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from testmap_agent_device import (  # noqa: E402
    AGENT_DEVICE_CASES_PATH as CASES_PATH,
    PINNED_VERSION as PINNED_CLI_VERSION,
    validate_agent_device_binding,
)

from testmap_stop import CLEANUP_CMD_TIMEOUT_S, RESTORE_BUDGET_S, terminate_process_group

_CLEANUP_DEADLINE = contextvars.ContextVar("setup_cleanup_deadline", default=None)
_SETUP_STOP = contextvars.ContextVar("setup_stop", default=None)
_ANDROID_AI_JOURNEY_RESTORE_BUDGET_S = 15
ANDROID_AI_JOURNEY_SCENARIOS = frozenset({"android-edit-export", "android-large-image-preview"})
ANDROID_LARGE_IMAGE_PREVIEW_SIZE = (49861, 1350)

MAP_PATH = REPO_ROOT / "docs" / "testmap" / "map.yaml"
ANDROID_PACKAGE = "me.rosuh.easywatermark.debug"
IOS_BUNDLE = "me.rosuh.easywatermark.ios"
ACTIVITY = f"{ANDROID_PACKAGE}/me.rosuh.easywatermark.ui.MainActivity"
MEDIA = "content://media/external_primary/images/media"
FIXTURE_FOLDER = "Pictures/EwmArtemis"
CRASH_PREF = "shared_prefs/sp_water_mark_crash_info.xml"
SETUPS = frozenset({"home", "editor", "wide", "crash", "failure", "ios"})
ANDROID_SETUPS = frozenset({"home", "editor", "wide", "crash", "failure"})
IOS_SETUPS = frozenset({"home", "editor", "ios", "wide"})
PNG_SIZE = (960, 640)
SETUP_BACKUPS = REPO_ROOT / "build" / "testmap" / "setup-backups"
ANDROID_CONFIG = (
    "files/datastore/sp_water_mark_config.preferences_pb",
    "files/datastore/sp_water_mark_user_config.preferences_pb",
)
EXPORT_CONTROL = "files/testmap-export-control.json"
EXPORT_EVENTS = "files/testmap-export-events.jsonl"
EXPORT_CONTROL_PATHS = (EXPORT_CONTROL, EXPORT_EVENTS)
EXPORT_RUN_ID = r"[A-Za-z0-9][A-Za-z0-9_-]{0,95}"
FONT_EXPORT_MARKER = r"(?:editorfontsystem|editorpreviewges)-[a-f0-9]{32}"
FONT_EXPORT_NAME = r"ewm_out_[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}\.png"

IOS_EXPORT_CONTROL = "Documents/testmap-export-control.json"
IOS_EXPORT_EVENTS = "Documents/testmap-export-events.jsonl"
IOS_EXPORT_FIXTURE = "Documents/testmap-export-fixture.png"
IOS_EXPORT_PATHS = (IOS_EXPORT_CONTROL, IOS_EXPORT_EVENTS, IOS_EXPORT_FIXTURE)

IOS_CONFIG = tuple("Documents/" + Path(path).name for path in ANDROID_CONFIG)


def pinned_cli() -> str:
    """Resolve the pinned agent-device binary. Never npx @latest."""
    path = shutil.which("agent-device")
    if not path:
        raise ValueError("agent-device is not on PATH; pin 0.21.2 and install locally")
    return path


def require_pinned_cli() -> str:
    exe = pinned_cli()
    result = subprocess.run([exe, "--version"], capture_output=True, text=True, timeout=15)
    version = (result.stdout or result.stderr or "").strip().splitlines()[0].strip()
    if PINNED_CLI_VERSION not in version:
        raise ValueError(
            f"agent-device must be {PINNED_CLI_VERSION}, got {version!r} from {exe}"
        )
    return exe


def adb_bin() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        candidate = Path(sdk) / "platform-tools" / "adb"
        if candidate.is_file():
            return str(candidate)
    home = Path.home() / "Library" / "Android" / "sdk" / "platform-tools" / "adb"
    if home.is_file():
        return str(home)
    found = shutil.which("adb")
    if not found:
        raise ValueError("adb is not on PATH")
    return found


def _run(argv, *, timeout=45, input_data=None, binary=False):
    deadline = _CLEANUP_DEADLINE.get()
    if deadline is not None:
        # Required restore I/O shares the remaining budget. Optional evidence
        # and failed-write cleanup already establish their own shorter deadline.
        timeout = min(timeout, deadline - time.monotonic())
        if timeout <= 0:
            raise TimeoutError("Setup restore deadline exceeded; retained backup requires recovery")
    should_stop = _SETUP_STOP.get() if deadline is None else None
    if should_stop and should_stop():
        raise InterruptedError("Setup stopped; restoring saved preferences")
    if should_stop:
        proc = subprocess.Popen(argv, stdin=subprocess.PIPE if input_data is not None else None,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True)
        expires = time.monotonic() + timeout
        pending_input = input_data
        try:
            while True:
                if should_stop():
                    raise InterruptedError("Setup stopped; restoring saved preferences")
                remaining = expires - time.monotonic()
                if remaining <= 0:
                    raise subprocess.TimeoutExpired(argv, timeout)
                try:
                    stdout, stderr = proc.communicate(input=pending_input, timeout=min(.25, remaining))
                    result = subprocess.CompletedProcess(argv, proc.returncode, stdout, stderr)
                    break
                except subprocess.TimeoutExpired:
                    pending_input = None
        except BaseException:
            terminate_process_group(proc, term_s=.2, kill_s=.2)
            for stream in (proc.stdin, proc.stdout, proc.stderr):
                if stream is not None:
                    stream.close()
            raise
    else:
        result = subprocess.run(argv, capture_output=True, timeout=timeout, input=input_data)
    if result.returncode != 0:
        err = (result.stderr or result.stdout or b"").decode(errors="replace")
        raise ValueError(f"{shlex.join(argv)} failed ({result.returncode}): {err.strip()}")
    if binary:
        return result.stdout
    return (result.stdout or b"").decode().strip()


def adb(serial, args, *, timeout=45, binary=False, input_data=None):
    if not serial or not re.fullmatch(r"[A-Za-z0-9._:\[\]-]+", serial):
        raise ValueError("--serial is required and must be a valid adb serial")
    return _run([adb_bin(), "-s", serial, *args], timeout=timeout, binary=binary, input_data=input_data)


def adb_shell(serial, *parts, timeout=45):
    return adb(serial, ["shell", shlex.join(parts)], timeout=timeout)


def _png_chunk(tag: bytes, data: bytes) -> bytes:
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)


def write_png(path: Path, width: int, height: int, row_rgb) -> Path:
    """Write an RGB PNG. row_rgb(y) -> bytes of length width*3."""
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        raw.extend(row_rgb(y))
    payload = (
        b"\x89PNG\r\n\x1a\n"
        + _png_chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
        + _png_chunk(b"IDAT", zlib.compress(bytes(raw), 9))
        + _png_chunk(b"IEND", b"")
    )
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(payload)
    return path


def _band_row(width, y, height, top, mid, bottom, band=56):
    if y < band:
        rgb = top
    elif y >= height - band:
        rgb = bottom
    else:
        rgb = mid
    return bytes(rgb) * width


def make_fixtures(folder: Path, marker: str, *, keys: tuple[str, ...] | None = None) -> dict[str, Path]:
    """Generate the standard fixture set, or a bounded subset for a focused journey."""
    folder = Path(folder)
    folder.mkdir(parents=True, exist_ok=True)
    requested = ("A", "B", "C", "icon") if keys is None else tuple(keys)
    if len(requested) != len(set(requested)) or not set(requested).issubset({"A", "B", "C", "icon"}):
        raise ValueError("Unsupported fixture subset")
    width, height = (2400, 2400) if str(marker).startswith("exportcancel") else PNG_SIZE
    paths = {key: folder / f"ewm-suite-{marker}-{key}.png" for key in requested}
    if "A" in paths:
        write_png(
            paths["A"],
            width,
            height,
            lambda y: _band_row(width, y, height, (25, 77, 128), (255, 255, 255), (232, 183, 70)),
        )
    if "B" in paths:
        write_png(
            paths["B"],
            width,
            height,
            lambda y: _band_row(width, y, height, (119, 51, 153), (255, 255, 255), (34, 136, 102)),
        )
    if "C" in paths:
        write_png(
            paths["C"],
            width,
            height,
            lambda y: _band_row(width, y, height, (16, 122, 109), (255, 255, 255), (214, 90, 36)),
        )
    if "icon" in paths:
        write_png(paths["icon"], 128, 128, lambda y: bytes((223, 48, 48)) * 128)
    return paths


def make_large_image_preview_fixture(folder: Path, marker: str) -> dict[str, Path]:
    """Build the one fixed oversized-image diagnostic fixture for Testmap."""
    if not re.fullmatch(r"e2ejourney-[a-f0-9]{32}", str(marker)):
        raise ValueError("Large-image preview fixture requires an owned Android AI journey marker")
    folder = Path(folder)
    folder.mkdir(parents=True, exist_ok=True)
    width, height = ANDROID_LARGE_IMAGE_PREVIEW_SIZE
    path = folder / f"ewm-suite-{marker}-A.png"
    write_png(
        path,
        width,
        height,
        lambda y: _band_row(width, y, height, (25, 77, 128), (255, 255, 255), (232, 183, 70)),
    )
    return {"A": path}


def push_android_fixtures(serial: str, fixtures: dict[str, Path], relative_folder: str = FIXTURE_FOLDER) -> None:
    adb_shell(serial, "mkdir", "-p", f"/sdcard/{relative_folder}")
    for path in fixtures.values():
        remote = f"/sdcard/{relative_folder}/{path.name}"
        adb(serial, ["push", str(path), remote])
        adb_shell(
            serial,
            "am",
            "broadcast",
            "-a",
            "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d",
            f"file://{remote}",
        )


def wait_media_id(serial: str, display_name: str, timeout_s: float = 15) -> str:
    deadline = time.monotonic() + timeout_s
    where = f"_display_name='{display_name}' AND relative_path='{FIXTURE_FOLDER}/'"
    while time.monotonic() < deadline:
        # adb shell argv must be one quoted command: an unquoted --where
        # with spaces is parsed as content(1) usage, so the fixture never
        # looks uniquely indexed.
        raw = adb_shell(
            serial,
            "content",
            "query",
            "--uri",
            MEDIA,
            "--projection",
            "_id",
            "--where",
            where,
        )
        ids = re.findall(r"Row: \d+ _id=(\d+)", raw)
        if len(ids) == 1:
            return ids[0]
        time.sleep(0.5)
    raise ValueError(f"Synthetic image {display_name} was not uniquely indexed in MediaStore")


def android_force_stop(serial: str) -> None:
    adb_shell(serial, "am", "force-stop", ANDROID_PACKAGE)


def android_reset_saved_config(serial: str) -> None:
    """Only called after apply_setup has durably backed up both files."""
    for name in ANDROID_CONFIG:
        adb_shell(serial, "run-as", ANDROID_PACKAGE, "rm", "-f", name)


def android_leave_system_picker(serial: str) -> None:
    """Leave a system photo picker so the next case does not open behind it."""
    try:
        adb_shell(serial, "input", "keyevent", "KEYCODE_HOME")
    except ValueError:
        pass
    for package in (
        "com.google.android.apps.photos",
        "com.google.android.photopicker",
        "com.android.photopicker",
        "com.android.providers.media.module",
    ):
        try:
            adb_shell(serial, "am", "force-stop", package)
        except ValueError:
            continue


def android_start_home(serial: str) -> None:
    """Open the launcher task. A previous share-in task must not come back as the editor."""
    # NEW_TASK | CLEAR_TASK | CLEAR_TOP. Force-stop alone still lets the next
    # plain start reuse the last SEND task on some images.
    adb_shell(
        serial,
        "am",
        "start",
        "-W",
        "-n",
        ACTIVITY,
        "-a",
        "android.intent.action.MAIN",
        "-c",
        "android.intent.category.LAUNCHER",
        "-f",
        "0x14008000",
    )


def android_frame_hash(serial: str) -> bytes:
    """Hash the framebuffer below the status bar so the clock does not count as motion."""
    raw = adb(serial, ["exec-out", "screencap"], binary=True, timeout=20)
    if len(raw) < 16:
        return hashlib.sha256(raw).digest()
    width, height = struct.unpack_from("<II", raw, 0)
    stride = width * 4
    header = 16 if len(raw) >= 16 + height * stride else 12
    skip_rows = min(120, height)
    body = raw[header + skip_rows * stride :]
    return hashlib.sha256(body).digest()


def android_ui_xml(serial: str) -> str:
    remote = "/sdcard/ewm-ready.xml"
    adb_shell(serial, "uiautomator", "dump", remote)
    xml = adb(serial, ["exec-out", "cat", remote], timeout=20)
    return xml if isinstance(xml, str) else ""


def android_ui_contains(serial: str, text: str) -> bool:
    try:
        xml = android_ui_xml(serial)
    except (ValueError, OSError, subprocess.TimeoutExpired):
        return False
    return f'text="{text}"' in xml or f'content-desc="{text}"' in xml


def _ui_has(xml: str, text: str) -> bool:
    return f'text="{text}"' in xml or f'content-desc="{text}"' in xml


def _ui_has_id(xml: str, tag: str) -> bool:
    """Compose test tags reach uiautomator as resource-id (testTagsAsResourceId)."""
    return f'resource-id="{tag}"' in xml


ANDROID_EDITOR_PRIMARY_ID = "sharedComposeSaveButton"


def android_wait_editor_ready(serial: str) -> None:
    """One editor gate for every Android editor case.

    The editor's primary action (test id sharedComposeSaveButton; its label
    reads Export since the UI refresh) must be present, and the launch and
    About markers must be absent. A primary node left under another page is
    not the editor.
    """
    previous = None
    deadline = time.time() + 12
    while time.time() < deadline:
        try:
            current = android_frame_hash(serial)
        except InterruptedError:
            raise
        except (ValueError, OSError, subprocess.TimeoutExpired):
            time.sleep(0.7)
            continue
        if previous is not None and current == previous:
            break
        previous = current
        time.sleep(0.7)
    # The preview can keep animating, so a stable frame is not required.
    ready = time.time() + 30
    last = ""
    while time.time() < ready:
        try:
            xml = android_ui_xml(serial)
        except InterruptedError:
            raise
        except (ValueError, OSError, subprocess.TimeoutExpired):
            time.sleep(1)
            continue
        last = xml
        if (
            _ui_has_id(xml, ANDROID_EDITOR_PRIMARY_ID)
            and not _ui_has(xml, "Version")
            and not _ui_has(xml, "Choose images")
        ):
            return
        time.sleep(1)
    raise ValueError(
        f"Android editor gate failed: need id {ANDROID_EDITOR_PRIMARY_ID}, "
        "with Version and Choose images absent. "
        f"dump has {ANDROID_EDITOR_PRIMARY_ID}={_ui_has_id(last, ANDROID_EDITOR_PRIMARY_ID)} "
        f"Version={_ui_has(last, 'Version')} "
        f"Choose images={_ui_has(last, 'Choose images')}"
    )


def product_version() -> tuple[str, int]:
    """NAME and CODE from ProductVersion.kt. The installed package must match both."""
    path = REPO_ROOT / "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ProductVersion.kt"
    text = path.read_text(encoding="utf-8")
    name = re.search(r'NAME: String = "([^"]+)"', text)
    code = re.search(r"CODE: Int = (\d+)", text)
    if not name or not code:
        raise ValueError(f"ProductVersion.kt has no NAME/CODE ({path})")
    return name.group(1), int(code.group(1))


def android_installed(serial: str) -> dict:
    """Package name, versionName, versionCode, and sha256 of the installed base APK."""
    dump = adb_shell(serial, "dumpsys", "package", ANDROID_PACKAGE)
    name_m = re.search(r"versionName=(\S+)", dump)
    code_m = re.search(r"versionCode=(\d+)", dump)
    path_line = adb_shell(serial, "pm", "path", ANDROID_PACKAGE)
    apk = ""
    for line in path_line.splitlines():
        if line.startswith("package:"):
            apk = line.split(":", 1)[1].strip()
            break
    if not apk:
        raise ValueError(f"pm path did not return an APK for {ANDROID_PACKAGE}")
    raw = adb(serial, ["exec-out", "cat", apk], binary=True, timeout=180)
    if not isinstance(raw, (bytes, bytearray)) or not raw:
        raise ValueError(f"could not read installed APK {apk}")
    return {
        "platform": "android",
        "package": ANDROID_PACKAGE,
        "version": name_m.group(1) if name_m else "",
        "version_code": int(code_m.group(1)) if code_m else None,
        "sha256": hashlib.sha256(raw).hexdigest(),
        "artifact": apk,
    }


def ios_installed(udid: str) -> dict:
    """Bundle id, short version, build number, and sha256 of the installed executable."""
    app = Path(simctl(udid, "get_app_container", udid, IOS_BUNDLE, "app").strip())
    info = plistlib.loads((app / "Info.plist").read_bytes())
    shared = app / "Frameworks" / "Shared.framework" / "Shared"
    exe_name = str(info.get("CFBundleExecutable") or "")
    exe = shared if shared.is_file() else (app / exe_name if exe_name else None)
    if exe is None or not exe.is_file():
        raise ValueError(f"iOS app executable missing under {app}")
    code_raw = str(info.get("CFBundleVersion") or "")
    version_code = int(code_raw) if code_raw.isdigit() else None
    return {
        "platform": "ios",
        "package": IOS_BUNDLE,
        "version": str(info.get("CFBundleShortVersionString") or ""),
        "version_code": version_code,
        "sha256": hashlib.sha256(exe.read_bytes()).hexdigest(),
        "artifact": str(exe),
    }


def android_share_in(serial: str, media_id: str) -> None:
    adb_shell(
        serial,
        "am",
        "start",
        "-W",
        "-n",
        ACTIVITY,
        "-a",
        "android.intent.action.SEND",
        "-t",
        "image/png",
        # am start bypasses Instrumentation's EXTRA_STREAM-to-ClipData migration.
        # Put the same URI in data so Android grants read access to the receiver.
        "-d",
        f"{MEDIA}/{media_id}",
        "--eu",
        "android.intent.extra.STREAM",
        f"{MEDIA}/{media_id}",
        "--grant-read-uri-permission",
        "-f",
        "1",
    )


def record_display(serial: str) -> dict[str, str]:
    return {key: adb_shell(serial, "wm", key) for key in ("size", "density")}


def restore_display(serial: str, backup: dict[str, str]) -> None:
    for key, raw in backup.items():
        match = re.search(rf"Override {key}: (\S+)", raw)
        adb_shell(serial, "wm", key, match[1] if match else "reset")


def set_wide(serial: str) -> None:
    adb_shell(serial, "wm", "size", "1600x1200")
    adb_shell(serial, "wm", "density", "160")


def set_compact(serial: str) -> None:
    adb_shell(serial, "wm", "size", "1080x1920")
    adb_shell(serial, "wm", "density", "420")


def _run_as_file(serial: str, path: str) -> bool:
    out = adb_shell(
        serial,
        "run-as",
        ANDROID_PACKAGE,
        "sh",
        "-c",
        f"if test -L {path}; then echo unsafe; elif test -f {path}; then echo yes; elif test -e {path}; then echo unsafe; else echo no; fi",
    )
    if out not in {"yes", "no"}:
        raise ValueError(f"Cannot establish private file state: {path}: {out!r}")
    return out == "yes"


def read_private(serial: str, path: str) -> bytes | None:
    if not _run_as_file(serial, path):
        return None
    return adb(serial, ["exec-out", "run-as", ANDROID_PACKAGE, "cat", path], binary=True)


def write_private(serial: str, path: str, data: bytes, timeout: int = 45) -> None:
    # Claim before streaming. Never overwrite a previous unfinished write.
    temp = path + ".testmap-restore"
    if _run_as_file(serial, temp):
        raise SetupRestoreError(f"Unfinished private write requires reviewed recovery: {temp}")
    claim = (f"mkdir -p {shlex.quote(str(Path(path).parent))} && "
             f"(set -C; : > {shlex.quote(temp)})")
    adb_shell(serial, "run-as", ANDROID_PACKAGE, "sh", "-c", claim, timeout=timeout)
    published = False
    try:
        script = f"cat > {shlex.quote(temp)} && mv {shlex.quote(temp)} {shlex.quote(path)}"
        adb(serial, ["shell", f"run-as {ANDROID_PACKAGE} sh -c {shlex.quote(script)}"],
            timeout=timeout, input_data=data)
        published = True
    finally:
        if not published:
            # A setup Stop must not suppress cleanup of the file we just claimed.
            deadline = _CLEANUP_DEADLINE.get()
            cleanup_deadline = time.monotonic() + CLEANUP_CMD_TIMEOUT_S
            token = _CLEANUP_DEADLINE.set(min(deadline, cleanup_deadline) if deadline is not None else cleanup_deadline)
            try:
                adb_shell(serial, "run-as", ANDROID_PACKAGE, "rm", "-f", temp)
                if _run_as_file(serial, temp):
                    raise ValueError("Temporary private write still exists")
            except Exception as exc:
                raise SetupRestoreError(f"Private write temporary cleanup failed: {temp}") from exc
            finally:
                _CLEANUP_DEADLINE.reset(token)


def inject_crash_gate(serial: str, version_code: str) -> dict[str, bytes | None]:
    backup: dict[str, bytes | None] = {}
    adb_shell(serial, "run-as", ANDROID_PACKAGE, "mkdir", "-p", "shared_prefs")
    for path in (CRASH_PREF, CRASH_PREF + ".bak"):
        backup[path] = read_private(serial, path)
    tree = ET.fromstring(backup[CRASH_PREF] or b"<map />")
    for key, value in (("crash_count", "2"), ("recovery_version", version_code)):
        name = f"sp_water_mark_crash_info_key_{key}"
        element = tree.find(f"int[@name='{name}']")
        if element is None:
            element = ET.SubElement(tree, "int", name=name)
        element.set("value", value)
    adb_shell(serial, "run-as", ANDROID_PACKAGE, "rm", "-f", CRASH_PREF + ".bak")
    write_private(
        serial,
        CRASH_PREF,
        ET.tostring(tree, encoding="utf-8", xml_declaration=True),
    )
    return backup


def restore_private(serial: str, backup: dict[str, bytes | None]) -> None:
    if backup:
        # Check every destination before any mutation, including absent originals.
        # A single roundtrip preserves the shared restore budget; never claim or
        # remove an existing temp, including a dangling symlink.
        checks = [f"if test -L {shlex.quote(path + '.testmap-restore')} || "
                  f"test -e {shlex.quote(path + '.testmap-restore')}; then exit 1; fi"
                  for path in backup]
        script = "# testmap-private-temp-preflight\n" + "; ".join(checks) + "; echo testmap-private-temps-clear"
        try:
            ack = adb_shell(serial, "run-as", ANDROID_PACKAGE, "sh", "-c", script)
        except ValueError as exc:
            raise SetupRestoreError("Cannot establish clear private restore temps; reviewed recovery required") from exc
        if ack != "testmap-private-temps-clear":
            raise SetupRestoreError("Ambiguous private restore temp acknowledgement")
    android_force_stop(serial)
    for path, data in backup.items():
        if data is not None:
            write_private(serial, path, data)
            restored = read_private(serial, path)
            if restored != data:
                raise ValueError(f"Preference restore byte mismatch: {path}")
    # Only delete absent originals after every present original has its byte proof.
    # Keep insertion order within the batch and verify each exact path, rather
    # than accepting rm's exit code or overlooking a dangling symlink.
    absent = [path for path, data in backup.items() if data is None]
    if absent:
        checks = [f"rm -f {shlex.quote(path)} && test ! -L {shlex.quote(path)} && "
                  f"test ! -e {shlex.quote(path)} || exit 1" for path in absent]
        script = "# testmap-private-absent-restore\n" + "; ".join(checks) + "; echo testmap-private-absent-clear"
        ack = adb_shell(serial, "run-as", ANDROID_PACKAGE, "sh", "-c", script)
        if ack != "testmap-private-absent-clear":
            raise ValueError("Ambiguous private absence restore acknowledgement")


def installed_version_code(serial: str) -> str:
    dump = adb_shell(serial, "dumpsys", "package", ANDROID_PACKAGE)
    match = re.search(r"versionCode=(\d+)", dump)
    if not match:
        raise ValueError("Could not establish installed APK version for recovery gate")
    return match[1]


def _write_existing_fixture(serial: str, remote: str, data: bytes) -> None:
    """Overwrite only an existing synthetic A fixture without replacing the file.

    adb push can unlink regular files first. Hold the existing file open, verify
    its identity, then reopen that descriptor for truncation without recreating a path.
    """
    pattern = rf"/sdcard/{re.escape(FIXTURE_FOLDER)}/ewm-suite-[A-Za-z0-9]{{1,24}}-[a-f0-9]{{32}}-A\.png"
    if not re.fullmatch(pattern, remote) or not isinstance(data, bytes) or not 0 < len(data) <= 1024 * 1024:
        raise ValueError("Fixture write requires a bounded synthetic A source")
    command = 'test -f "$1" && test ! -L "$1" && exec 3<"$1" && test /proc/self/fd/3 -ef "$1" && cat > /proc/self/fd/3'
    adb(serial, ["shell", shlex.join(["sh", "-c", command, "testmap-fixture-write", remote])],
        input_data=data, timeout=5)


def damage_source(serial: str, remote_name: str, marker: str, folder: Path) -> str:
    if (not re.fullmatch(r"[A-Za-z0-9]{1,24}-[a-f0-9]{32}", marker)
            or remote_name != f"ewm-suite-{marker}-A.png"):
        raise ValueError("Damage source must be this run's synthetic A fixture")
    remote = f"/sdcard/{FIXTURE_FOLDER}/{remote_name}"
    invalid = Path(folder) / f"ewm-invalid-{marker}.bin"
    data = f"EWM deliberate source decode failure {marker}".encode()
    invalid.write_bytes(data)
    _write_existing_fixture(serial, remote, data)
    return remote


def restore_source(serial: str, local: Path, remote: str) -> None:
    local = Path(local)
    if (remote != f"/sdcard/{FIXTURE_FOLDER}/{local.name}"
            or local.is_symlink() or not local.is_file()):
        raise ValueError("Restore source must match its regular local fixture")
    with local.open("rb") as stream:
        data = stream.read(1024 * 1024 + 1)
    _write_existing_fixture(serial, remote, data)


def repair_failure_source(state: dict, *, serial: str, run_id: str, should_stop=None) -> dict:
    """Restore only this active Android failure fixture, once, without restarting the app."""
    _validate_setup(state)
    journal, lock = Path(state["journal"]), Path(state["lock"])
    if journal.is_symlink() or lock.is_symlink() or not journal.is_file() or not lock.is_file():
        raise ValueError("Failure source recovery requires its active journal and lock")
    saved = load_setup_backup(journal)
    if (json.loads(lock.read_text()).get("journal") != str(journal)
            or any(saved.get(key) != state.get(key) for key in
                   ("phase", "platform", "setup", "serial", "marker", "fixtures", "source_id", "damaged_remote", "source_recovery"))):
        raise ValueError("Failure source recovery does not own this setup")
    control = state.get("source_recovery") or {}
    if (state["platform"] != "android" or state["setup"] != "failure" or state["phase"] != "active" or state.get("mutated") is not True
            or state["serial"] != serial or control.get("run_id") != run_id
            or not re.fullmatch(EXPORT_RUN_ID, run_id) or control.get("status") != "armed"
            or not re.fullmatch(r"exportfailurerec-[a-f0-9]{32}", state["marker"])):
        raise ValueError("Failure source recovery scope or one-shot state is invalid")
    local = Path(state["fixtures"]["A"])
    remote = f"/sdcard/{FIXTURE_FOLDER}/{local.name}"
    if state["damaged_remote"] != remote or local.is_symlink() or not local.is_file():
        raise ValueError("Failure source path is not this run's regular fixture")
    if not 0 < local.stat().st_size <= 1024 * 1024:
        raise ValueError("Failure fixture exceeds its size bound")
    valid = local.read_bytes()
    damaged = f"EWM deliberate source decode failure {state['marker']}".encode()
    if (len(valid) != control.get("size") or hashlib.sha256(valid).hexdigest() != control.get("valid_sha256")
            or hashlib.sha256(damaged).hexdigest() != control.get("damaged_sha256")):
        raise ValueError("Failure fixture identity changed")
    source_id = str(state.get("source_id") or "")
    if not re.fullmatch(r"[0-9]+", source_id):
        raise ValueError("Failure fixture has no exact MediaStore identity")
    def check_identity():
        where = f"_id={source_id} AND _display_name='{local.name}' AND relative_path='{FIXTURE_FOLDER}/'"
        raw = adb_shell(serial, "content", "query", "--uri", MEDIA, "--projection", "_id", "--where", where, timeout=5)
        if re.findall(r"Row: \d+ _id=(\d+)", raw) != [source_id]:
            raise ValueError("Failure fixture MediaStore identity changed")
        safe = adb_shell(serial, "sh", "-c", f"test -f {remote} && test ! -L {remote} && echo regular", timeout=5)
        if safe != "regular":
            raise ValueError("Failure fixture remote is not a regular file")
    token = _SETUP_STOP.set(should_stop)
    started = time.monotonic_ns()
    try:
        check_identity()
        current = adb(serial, ["exec-out", "head", "-c", "1048577", remote], binary=True, timeout=5)
        if current != damaged:
            raise ValueError("Failure fixture no longer contains this run's damaged bytes")
        control["status"] = "restoring_source"
        _save_setup(state)  # Consume before the write; never silently retry a partial repair.
        restore_source(serial, local, remote)
        check_identity()
        restored = adb(serial, ["exec-out", "head", "-c", "1048577", remote], binary=True, timeout=5)
        if restored != valid:
            raise ValueError("Failure fixture restored bytes do not match")
        control["status"] = "source_restored"
        _save_setup(state)
        return {"run_id": run_id, "serial": serial, "source_id": source_id,
                "valid_sha256": control["valid_sha256"], "damaged_sha256": control["damaged_sha256"],
                "readback_sha256": hashlib.sha256(restored).hexdigest(),
                "started_monotonic_ns": started, "finished_monotonic_ns": time.monotonic_ns()}
    finally:
        _SETUP_STOP.reset(token)


def require_android_ready(serial: str) -> None:
    if adb(serial, ["get-state"]) != "device":
        raise ValueError("An online Android device is required")
    sdk = int(adb_shell(serial, "getprop", "ro.build.version.sdk"))
    if sdk < 29:
        raise ValueError("An online Android API 29+ device is required")
    if not adb_shell(serial, "pm", "path", ANDROID_PACKAGE).startswith("package:"):
        raise ValueError("Install the debug APK before running the suite")


def simctl(udid: str, *args, timeout=45):
    if not udid or not re.fullmatch(r"[0-9A-Fa-f-]{25,}", udid):
        raise ValueError("--udid is required and must be a simulator UDID")
    return _run(["xcrun", "simctl", *args], timeout=timeout)


def ios_revoke_library_read(udid: str) -> None:
    simctl(udid, "privacy", udid, "revoke", "photos", IOS_BUNDLE)


def ios_grant_library_read(udid: str) -> None:
    simctl(udid, "privacy", udid, "grant", "photos", IOS_BUNDLE)
    simctl(udid, "privacy", udid, "grant", "photos-add", IOS_BUNDLE)


def ios_terminate(udid: str) -> None:
    """Stop the app if it is running. A missing process is already a clean start."""
    try:
        simctl(udid, "terminate", udid, IOS_BUNDLE)
    except ValueError as exc:
        if "No such process" not in str(exc) and "found nothing to terminate" not in str(exc):
            raise


IOS_SIMULATOR_DEVICES = Path.home() / "Library" / "Developer" / "CoreSimulator" / "Devices"
# TCC auth_value for the two Photos services: 0 denied, 2 allowed, 3 limited.
_IOS_PHOTOS_GRANTED = frozenset({2, 3})


def ios_photos_authorization(udid: str) -> dict[str, int | None]:
    """Read-only: the app's Photos (read/write) and Photos Add TCC decisions on a simulator.

    None is "not determined": the app's first pick or save would raise the system prompt.
    Never writes TCC; setup cannot restore an authorization state (see the "ios" setup).
    """
    if not udid or not re.fullmatch(r"[0-9A-Fa-f-]{25,}", udid):
        raise ValueError("--udid is required and must be a simulator UDID")
    device = IOS_SIMULATOR_DEVICES / udid
    if not device.is_dir():
        raise ValueError(f"iOS simulator {udid} has no CoreSimulator data directory")
    found: dict[str, int | None] = {"kTCCServicePhotos": None, "kTCCServicePhotosAdd": None}
    db = device / "data" / "Library" / "TCC" / "TCC.db"
    if not db.is_file():
        return found
    import sqlite3

    connection = sqlite3.connect(f"file:{db}?mode=ro", uri=True, timeout=5)
    try:
        rows = connection.execute(
            "SELECT service, auth_value FROM access WHERE client = ? AND service IN (?, ?)",
            (IOS_BUNDLE, *found),
        ).fetchall()
    finally:
        connection.close()
    for service, value in rows:
        found[service] = int(value)
    return found


def ios_require_photos_decided(udid: str) -> None:
    """An undecided Photos prompt is a system alert that outlives the app and covers later cases.

    Replay never answers it (it would change authorization that setup cannot restore), so the
    dedicated simulator must already hold a decision: Photos read/write decided, and Photos Add
    allowed unless read/write is. "Keep Add Only" (read/write denied, add allowed) is the state
    the Library Read upsell edges need (ADR-0029: system prompt first, then the pick-time dialog).
    """
    auth = ios_photos_authorization(udid)
    photos, add = auth["kTCCServicePhotos"], auth["kTCCServicePhotosAdd"]
    if photos is None or (photos not in _IOS_PHOTOS_GRANTED and add not in _IOS_PHOTOS_GRANTED):
        raise ValueError(
            "iOS Photos precondition is unmet: the app's Photos authorization "
            f"(photos={photos}, photos-add={add}; None = never asked) would raise a system prompt "
            "replay will not answer, or refuse the save. Prepare this dedicated simulator first, e.g. "
            f"`xcrun simctl privacy {udid} revoke photos {IOS_BUNDLE}` and "
            f"`xcrun simctl privacy {udid} grant photos-add {IOS_BUNDLE}`."
        )


class SetupRestoreError(RuntimeError):
    """App data was not fully restored; preserve evidence and fail the task."""


def _save_setup(state: dict) -> None:
    """Atomic, private journal; written before any app data or fixtures change."""
    data = dict(state)
    data["private_backup"] = {
        path: base64.b64encode(value).decode() if value is not None else None
        for path, value in state.get("private_backup", {}).items()
    }
    path = Path(state["journal"])
    tmp = path.with_suffix(".tmp")
    with tmp.open("w", encoding="utf-8") as stream:
        os.chmod(tmp, 0o600)
        json.dump(data, stream, indent=2)
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(tmp, path)


def load_setup_backup(path: Path) -> dict:
    path = Path(path).resolve()
    state = json.loads(path.read_text())
    if state.get("journal") != str(path):
        raise ValueError("Backup journal path does not match the reviewed file")
    _validate_setup(state)
    state["private_backup"] = {
        name: base64.b64decode(value, validate=True) if value is not None else None
        for name, value in state.get("private_backup", {}).items()
    }
    return state


def _setup_lock_path(platform: str, identity: str) -> Path:
    return SETUP_BACKUPS.resolve() / (platform + "-" + hashlib.sha256(identity.encode()).hexdigest()[:24] + ".json")


def _device_clock(serial: str) -> dict:
    before = time.time_ns() // 1_000_000
    mono_before = time.monotonic_ns() // 1_000_000
    raw = adb_shell(serial, "date", "+%s%N").strip()
    after = time.time_ns() // 1_000_000
    mono_after = time.monotonic_ns() // 1_000_000
    if (not re.fullmatch(r"[0-9]{19}", raw) or after < before or after - before > 2000
            or mono_after < mono_before or abs((after - before) - (mono_after - mono_before)) > 50):
        raise ValueError("Cannot establish bounded device clock for export control")
    device_ms = int(raw) // 1_000_000
    return {"device_ms": device_ms, "offset_min_ms": device_ms - after,
            "offset_max_ms": device_ms + 1 - before,
            "host_wall_ms": before, "host_monotonic_ms": mono_before}


def _ios_device_clock(udid: str) -> dict:
    # simctl spawn shares the host kernel's POSIX clock. Python monotonic uses a
    # different macOS origin, so it is used only for the independent jump guard.
    mono_before = time.monotonic_ns() // 1_000_000
    hm0 = time.clock_gettime_ns(time.CLOCK_MONOTONIC) // 1_000_000
    before = time.time_ns() // 1_000_000
    hm1 = time.clock_gettime_ns(time.CLOCK_MONOTONIC) // 1_000_000
    raw = simctl(udid, "spawn", udid, "/usr/bin/perl", "-MTime::HiRes=time,clock_gettime,CLOCK_MONOTONIC", "-e",
                 'my $m0=clock_gettime(CLOCK_MONOTONIC); my $w=time(); my $m1=clock_gettime(CLOCK_MONOTONIC); printf("%d %d %d\\n", $m0*1000, $w*1000, $m1*1000);').strip()
    hm2 = time.clock_gettime_ns(time.CLOCK_MONOTONIC) // 1_000_000
    after = time.time_ns() // 1_000_000
    hm3 = time.clock_gettime_ns(time.CLOCK_MONOTONIC) // 1_000_000
    mono_after = time.monotonic_ns() // 1_000_000
    if not re.fullmatch(r"[0-9]+ [0-9]{13} [0-9]+", raw):
        raise ValueError("Cannot establish paired iOS Simulator clock")
    dm0, device_ms, dm1 = map(int, raw.split())
    host_low, host_high = max(before - hm1, after - hm3), min(before - hm0, after - hm2)
    # Each independently floored wall/monotonic pair can differ by one ms
    # across the call; the returned offset already includes a two-ms bound.
    if (not hm0 <= hm1 <= dm0 <= dm1 <= hm2 <= hm3 or host_low > host_high + 1
            or not 0 <= after - before <= 2000 or mono_after < mono_before
            or abs((after - before) - (mono_after - mono_before)) > 50):
        raise ValueError("Unbounded or discontinuous iOS Simulator clock")
    return {"device_ms": device_ms, "offset_min_ms": device_ms - dm1 - host_high - 2,
            "offset_max_ms": device_ms - dm0 - host_low + 2,
            "host_wall_ms": before, "host_monotonic_ms": mono_before,
            "scope": "simulator-only-shared-posix-monotonic",
            "host_pair_before": [hm0, before, hm1], "device_pair": [dm0, device_ms, dm1],
            "host_pair_after": [hm2, after, hm3]}


def _ios_private_path(root: Path, name: str) -> Path:
    if name not in IOS_CONFIG + IOS_EXPORT_PATHS:
        raise ValueError("Unsupported iOS private path")
    path = root / name
    if root.is_symlink() or path.parent.is_symlink() or path.is_symlink() or (path.exists() and not path.is_file()):
        raise ValueError("Unsafe iOS private path")
    return path


def _read_ios_private(root: Path, name: str) -> bytes | None:
    path = _ios_private_path(root, name)
    return path.read_bytes() if path.exists() else None


def _ios_temp(path: Path) -> Path:
    temporary = path.with_name(path.name + ".testmap-restore")
    if temporary.exists() or temporary.is_symlink():
        raise SetupRestoreError("Existing iOS temporary file requires reviewed recovery")
    return temporary


def _write_ios_private(root: Path, name: str, data: bytes) -> None:
    path = _ios_private_path(root, name)
    temporary = _ios_temp(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    owned = False
    try:
        with temporary.open("xb") as stream:
            owned = True
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        if owned:
            temporary.unlink(missing_ok=True)  # Cleanup failure must retain journal/lock.


def _protect_ios_export_control(udid: str, original: bytes | None) -> None:
    if original is None:
        return
    try:
        value = json.loads(original)
        valid = (len(original) <= 4096 and isinstance(value, dict)
                 and set(value) == {"mode", "run_id", "fixture_id", "expires_at_ms"}
                 and value["mode"] in {"hold-next", "fail-next"}
                 and isinstance(value["run_id"], str) and re.fullmatch(EXPORT_RUN_ID, value["run_id"])
                 and value["fixture_id"] == "testmap-export-fixture"
                 and type(value["expires_at_ms"]) is int)
    except (ValueError, UnicodeError):
        valid = False
    if not valid or value["expires_at_ms"] > _ios_device_clock(udid)["device_ms"]:
        raise ValueError("Existing active or unrecognised iOS export control requires reviewed recovery")


def _arm_ios_export_control(state: dict, root: Path) -> None:
    control = state["export_control"]
    fixture = Path(state["journal"]).parent / f"ewm-suite-{state['marker']}-A.png"
    write_png(fixture, 240, 160, lambda y: bytes((25, 77, 128)) * 240)
    png = fixture.read_bytes()
    png = png[:-12] + _png_chunk(b"tEXt", b"testmap-run\0" + (control["run_id"] + ":" + uuid.uuid4().hex).encode()) + png[-12:]
    fixture.write_bytes(png)
    state["fixtures"] = {"A": str(fixture.resolve())}
    clock = _ios_device_clock(state["udid"])
    marker = {"mode": control["mode"], "run_id": control["run_id"], "fixture_id": "testmap-export-fixture",
              "expires_at_ms": clock["device_ms"] + 110000}
    control.update(fixture_id=marker["fixture_id"], fixture_sha256=hashlib.sha256(png).hexdigest(),
                   clock=clock, expires_at_ms=marker["expires_at_ms"])
    _save_setup(state)
    _write_ios_private(root, IOS_EXPORT_FIXTURE, png)
    _write_ios_private(root, IOS_EXPORT_EVENTS, b"")
    payload = json.dumps(marker, separators=(",", ":")).encode()
    _write_ios_private(root, IOS_EXPORT_CONTROL, payload)
    if _read_ios_private(root, IOS_EXPORT_CONTROL) != payload or _read_ios_private(root, IOS_EXPORT_FIXTURE) != png:
        raise ValueError("iOS export control write verification failed")
    control["armed"] = True
    _save_setup(state)


def _protect_previous_export_control(serial: str, original: bytes | None) -> None:
    if original is None:
        return
    # Never overwrite an active or unrecognised control belonging to another run.
    try:
        value = json.loads(original)
        valid = (len(original) <= 4096 and isinstance(value, dict)
                 and set(value) == {"mode", "run_id", "fixture_uri", "expires_at_ms"}
                 and value["mode"] in ("hold-next", "observe-next")
                 and isinstance(value["run_id"], str) and re.fullmatch(EXPORT_RUN_ID, value["run_id"])
                 and isinstance(value["fixture_uri"], str)
                 and re.fullmatch(r"content://media/(external|external_primary)/images/media/[0-9]+", value["fixture_uri"])
                 and type(value["expires_at_ms"]) is int)
    except (ValueError, UnicodeError):
        valid = False
    if not valid or value["expires_at_ms"] > _device_clock(serial)["device_ms"]:
        raise ValueError("Existing active or unrecognised export control requires reviewed recovery")


def _arm_export_control(state: dict) -> None:
    control = state["export_control"]
    uri = MEDIA + "/" + str(state["source_id"])
    if not re.fullmatch(r"content://media/(external|external_primary)/images/media/[0-9]+", uri):
        raise ValueError("Export control requires this setup's exact MediaStore fixture")
    clock = _device_clock(state["serial"])
    marker = {"mode": control["mode"], "run_id": control["run_id"], "fixture_uri": uri,
              "expires_at_ms": clock["device_ms"] + 110000}
    control.update(fixture_uri=uri, clock=clock, expires_at_ms=marker["expires_at_ms"])
    _save_setup(state)  # Original bytes/absence must be durable before either write.
    write_private(state["serial"], EXPORT_EVENTS, b"")
    payload = json.dumps(marker, separators=(",", ":")).encode()
    write_private(state["serial"], EXPORT_CONTROL, payload)
    if read_private(state["serial"], EXPORT_CONTROL) != payload:
        raise ValueError("Export control write verification failed")
    control["armed"] = True
    _save_setup(state)


def _capture_export_control(state: dict) -> None:
    """Publish only this run's finite events and successful returned MediaStore URI."""
    control = state.get("export_control")
    if not control or not control.get("armed"):
        return
    ios = state["platform"] == "ios"
    identity_keys = ("fixture_id", "fixture_sha256") if ios else ("fixture_uri",)
    public = {key: control[key] for key in ("mode", "run_id", "clock", "expires_at_ms") + identity_keys}
    public["events"] = []
    try:
        raw = (_read_ios_private(Path(state["container"]), IOS_EXPORT_EVENTS) if ios
               else read_private(state["serial"], EXPORT_EVENTS)) or b""
        if len(raw) > 16384:
            raise ValueError("Export event journal exceeds bound")
        for line in raw.splitlines():
            row = json.loads(line)
            if not isinstance(row, dict):
                raise ValueError("Invalid export event shape")
            if row.get("run_id") != control["run_id"]:
                continue
            success = not ios and control["mode"] == "observe-next" and row.get("event") == "outcome_success"
            if (set(row) != ({"run_id", "event", "timestamp_ms", "output_uri"} if success else {"run_id", "event", "timestamp_ms"})
                    or row["event"] not in {"ready", "entered", "cancelled", "failed", "watchdog", "cleared", "outcome_success",
                        "outcome_source_decode", "outcome_render", "outcome_encode", "outcome_permission", "outcome_io",
                        "outcome_persistence", "outcome_cancelled", "threw_exception"}
                    or (success and not re.fullmatch(r"content://media/(external|external_primary)/images/media/[1-9][0-9]*", str(row["output_uri"])))
                    or type(row["timestamp_ms"]) is not int):
                raise ValueError("Invalid current-run export event")
            public["events"].append(row)
        if ios:
            root = Path(state["container"])
            public["marker_absent"] = _read_ios_private(root, IOS_EXPORT_CONTROL) is None
            fixture = _read_ios_private(root, IOS_EXPORT_FIXTURE)
            public["fixture_matches"] = fixture is not None and hashlib.sha256(fixture).hexdigest() == control["fixture_sha256"]
            public["clock_end"] = _ios_device_clock(state["udid"])
        else:
            public["marker_absent"] = not _run_as_file(state["serial"], EXPORT_CONTROL)
            public["clock_end"] = _device_clock(state["serial"])
    except (ValueError, OSError, UnicodeError, subprocess.TimeoutExpired):
        public["capture_error"] = "Export event capture failed"
    destination = Path(state["journal"]).parent / "export-control-events.json"
    destination.write_text(json.dumps(public, indent=2) + "\n", encoding="utf-8")



EXPORT_OUTPUT_FILTER = "owner_package_name='me.rosuh.easywatermark.debug' AND relative_path='Pictures/EasyWaterMark/'"
EXPORT_OUTPUT_PROJECTION = "_id:_display_name:relative_path:owner_package_name:mime_type:is_pending:_size:width:height"


def export_media_rows(raw: str, keys: set[str]) -> list[dict]:
    """Fail closed on ambiguous bounded MediaStore projections; no guessed row selection."""
    if raw.strip() == "No result found.":
        return []
    if len(raw) > 65536:
        raise ValueError("Export MediaStore query exceeds bound")
    rows = []
    for line in raw.splitlines():
        match = re.fullmatch(r"Row: [0-9]+ (.+)", line)
        if not match:
            raise ValueError("Unknown export MediaStore response")
        parts = [part.split("=", 1) for part in match[1].split(", ")]
        row = dict(parts) if all(len(part) == 2 for part in parts) else {}
        if len(parts) != len(keys) or set(row) != keys or not re.fullmatch(r"[1-9][0-9]*", row.get("_id", "")):
            raise ValueError("Ambiguous export MediaStore identity")
        rows.append(row)
    if not rows or len(rows) > 128 or len({row["_id"] for row in rows}) != len(rows):
        raise ValueError("Export MediaStore identity collision or bound")
    return rows


def export_provider_read(serial: str, uri: str, limit: int = 16 * 1024 * 1024, *, timeout=10) -> bytes:
    if not re.fullmatch(r"content://media/(external|external_primary)/images/media/[1-9][0-9]*", uri):
        raise ValueError("Invalid exact export URI")
    command = "content read --uri " + uri + " | head -c " + str(limit + 1)
    data = adb(serial, ["exec-out", shlex.join(["sh", "-c", command])], binary=True, timeout=timeout)
    if not data or len(data) > limit:
        raise ValueError("Export provider bytes are empty or exceed bound")
    return data


def _restore_export_output(state: dict) -> None:
    claim = state.get("export_output")
    if not claim or claim.get("cleanup") == "verified_deleted":
        return
    serial, uri = state["serial"], claim["uri"]
    raw = adb_shell(serial, "content", "query", "--uri", uri, "--projection", EXPORT_OUTPUT_PROJECTION, timeout=5)
    rows = export_media_rows(raw, set(EXPORT_OUTPUT_PROJECTION.split(":")))
    if rows != [claim["fields"]] or hashlib.sha256(export_provider_read(serial, uri, timeout=5)).hexdigest() != claim["sha256"]:
        raise ValueError("Claimed output changed; retained for reviewed recovery")
    adb_shell(serial, "content", "delete", "--uri", uri, timeout=5)
    raw = adb_shell(serial, "content", "query", "--uri", uri, "--projection", "_id", timeout=5)
    if export_media_rows(raw, {"_id"}):
        raise ValueError("Owned output cleanup failed")
    claim["cleanup"] = "verified_deleted"
    _save_setup(state)


def _font_ios_outputs(root: Path) -> dict[str, Path]:
    temporary = root / "tmp"
    if temporary.is_symlink() or not temporary.is_dir() or temporary.resolve().parent != root:
        raise ValueError("Unsafe iOS font export temporary directory")
    files = {}
    for path in temporary.iterdir():
        if not re.fullmatch(FONT_EXPORT_NAME, path.name):
            continue
        if path.is_symlink() or not path.is_file() or path.resolve().parent != temporary:
            raise ValueError("Unsafe iOS font export path")
        files[path.name] = path
    if len(files) > 256:
        raise ValueError("iOS font export temporary set exceeds bound")
    return files


def begin_font_export(state: dict, run_id: str, task_id: str) -> None:
    """Snapshot only the registered font/gesture edge output namespace before replay."""
    _validate_setup(state)
    if (state["phase"] != "active" or state["setup"] != "editor"
            or not re.fullmatch(FONT_EXPORT_MARKER, state["marker"])
            or not re.fullmatch(EXPORT_RUN_ID, run_id)
            or not re.fullmatch(r"[A-Za-z0-9:@#._-]{1,160}", task_id)
            or state.get("font_export") is not None):
        raise ValueError("Font export baseline requires the exact active edge and task")
    if state["platform"] == "android":
        raw = adb_shell(state["serial"], "content", "query", "--uri", MEDIA,
                        "--projection", "_id", "--where", EXPORT_OUTPUT_FILTER, timeout=10)
        baseline = sorted((row["_id"] for row in export_media_rows(raw, {"_id"})), key=int)
        state["font_export"] = {"run_id": run_id, "task_id": task_id, "baseline_ids": baseline}
    else:
        root = Path(state["container"])
        state["font_export"] = {"run_id": run_id, "task_id": task_id,
                                "baseline_names": sorted(_font_ios_outputs(root))}
    _validate_setup(state)
    _save_setup(state)


def _font_png_size(data: bytes) -> tuple[int, int]:
    if (len(data) < 45 or len(data) > 64 * 1024 * 1024
            or data[:16] != b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR"):
        raise ValueError("Font export is not a bounded PNG")
    width, height = struct.unpack(">II", data[16:24])
    if not (0 < width <= 20000 and 0 < height <= 20000):
        raise ValueError("Font export PNG dimensions are invalid")
    return width, height


def capture_font_export(state: dict) -> dict:
    """Copy actual font-edge PNG bytes before precise output cleanup."""
    _validate_setup(state)
    font = state.get("font_export")
    if state["phase"] != "active" or not font:
        raise ValueError("Font export capture requires its active baseline")
    archive = Path(state["journal"]).parent / "font-export"
    archive.mkdir(mode=0o700, exist_ok=False)
    proof = {"run_id": font["run_id"], "task_id": font["task_id"],
             "platform": state["platform"], "source_setup": "editor", "outputs": []}
    if state["platform"] == "android":
        serial = state["serial"]
        raw = adb_shell(serial, "content", "query", "--uri", MEDIA,
                        "--projection", "_id", "--where", EXPORT_OUTPUT_FILTER, timeout=10)
        after = {row["_id"] for row in export_media_rows(raw, {"_id"})}
        before = set(font["baseline_ids"])
        added = after - before
        if len(added) != 1 or after != before | added:
            raise ValueError("Font export is not the unique new owned MediaStore row")
        output_id = next(iter(added))
        if output_id == str(state["source_id"]):
            raise ValueError("Font export aliases the source fixture")
        uri = MEDIA + "/" + output_id
        raw = adb_shell(serial, "content", "query", "--uri", uri,
                        "--projection", EXPORT_OUTPUT_PROJECTION, timeout=10)
        rows = export_media_rows(raw, set(EXPORT_OUTPUT_PROJECTION.split(":")))
        if len(rows) != 1:
            raise ValueError("Font output row is missing or ambiguous")
        row = rows[0]
        if (row["_id"] != output_id or row["owner_package_name"] != ANDROID_PACKAGE
                or row["relative_path"] != "Pictures/EasyWaterMark/"
                or row["mime_type"] != "image/png" or row["is_pending"] != "0"
                or not re.fullmatch(r"ewm_[0-9]+\.png", row["_display_name"])
                or not re.fullmatch(r"[1-9][0-9]*", row["_size"])):
            raise ValueError("Font output owner/path/publication differs")
        data = export_provider_read(serial, uri, timeout=10)
        data_again = export_provider_read(serial, uri, timeout=10)
        if data != data_again or len(data) != int(row["_size"]):
            raise ValueError("Font output bytes changed or differ from MediaStore size")
        dimensions = _font_png_size(data)
        if (str(dimensions[0]), str(dimensions[1])) != (row["width"], row["height"]):
            raise ValueError("Font output dimensions differ from MediaStore")
        source = Path(state["fixtures"]["A"])
        if source.is_symlink() or not source.is_file() or source.parent != Path(state["journal"]).parent:
            raise ValueError("Font source fixture is no longer owned")
        source_uri = MEDIA + "/" + str(state["source_id"])
        if export_provider_read(serial, source_uri, limit=1024*1024, timeout=10) != source.read_bytes():
            raise ValueError("Font source fixture bytes changed")
        image = archive / "export.png"
        image.write_bytes(data)
        digest = hashlib.sha256(data).hexdigest()
        proof.update(source_uri=source_uri, source_sha256=hashlib.sha256(source.read_bytes()).hexdigest(),
                     baseline_ids=font["baseline_ids"], after_ids=sorted(after, key=int))
        proof["outputs"].append({"uri": uri, "row": row, "path": str(image),
                                 "sha256": digest, "bytes": len(data), "dimensions": dimensions})
        state["export_output"] = {"uri": uri, "fields": row, "sha256": digest, "cleanup": "claimed"}
        _validate_setup(state)
        _save_setup(state)
    else:
        root = Path(state["container"])
        current = _font_ios_outputs(root)
        baseline = set(font["baseline_names"])
        names = set(current)
        added = sorted(names - baseline)
        if len(added) != 3 or names != baseline | set(added):
            raise ValueError("Font iOS export is not exactly three new private PNGs")
        proof.update(source_fixture="store-seed-editor (exact PhotoKit source IDs pending)",
                     baseline_names=font["baseline_names"], after_names=sorted(names),
                     photos_asset_identity="pending")
        for name in added:
            path = current[name]
            data = path.read_bytes()
            dimensions = _font_png_size(data)
            image = archive / name
            image.write_bytes(data)
            proof["outputs"].append({"private_name": name, "path": str(image),
                                     "sha256": hashlib.sha256(data).hexdigest(),
                                     "bytes": len(data), "dimensions": dimensions})
    manifest = archive / "export-font.json"
    manifest.write_text(json.dumps(proof, indent=2) + "\n", encoding="utf-8")
    if state["platform"] == "ios":
        for item in proof["outputs"]:
            private = (Path(state["container"]) / "tmp" / item["private_name"])
            if (private.is_symlink() or not private.is_file()
                    or private.resolve().parent != Path(state["container"]) / "tmp"
                    or hashlib.sha256(private.read_bytes()).hexdigest() != item["sha256"]):
                raise ValueError("Claimed iOS temporary output changed before cleanup")
        for item in proof["outputs"]:
            private = Path(state["container"]) / "tmp" / item["private_name"]
            private.unlink()
            if private.exists() or private.is_symlink():
                raise ValueError("Owned iOS temporary output cleanup failed")
        proof["private_cleanup"] = "verified_deleted"
        manifest.write_text(json.dumps(proof, indent=2) + "\n", encoding="utf-8")
    proof["manifest"] = str(manifest)
    return proof


def read_gallery_permission(serial: str) -> dict:
    """Snapshot only the debug package's runtime media-read grants and flags."""
    sdk = int(adb_shell(serial, "getprop", "ro.build.version.sdk", timeout=10))
    if sdk < 23:
        raise ValueError("Unsupported Android API for gallery permission backup")
    permission = ("android.permission.READ_MEDIA_IMAGES" if sdk >= 33
                  else "android.permission.READ_EXTERNAL_STORAGE")
    raw = adb_shell(serial, "dumpsys", "package", ANDROID_PACKAGE, timeout=15)
    names = [permission]
    if sdk >= 34:
        names.append("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
    grants = {}
    for name in names:
        matches = re.findall(re.escape(name) + r": granted=(true|false), flags=\[([^\]]*)\]", raw)
        if len(matches) != 1:
            raise ValueError(f"Missing or ambiguous {name} runtime grant for {ANDROID_PACKAGE}")
        grants[name] = {"granted": matches[0][0] == "true", "flags": matches[0][1]}
    return {"sdk": sdk, "grants": grants}


def _restore_gallery_permission(state: dict) -> None:
    saved = state.get("gallery_permission")
    if saved is None:
        return
    serial = state["serial"]
    baseline = saved["baseline"]
    permission = next(name for name in baseline["grants"] if name != "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
    current = read_gallery_permission(serial)
    if saved["granted_here"] and current["grants"][permission]["granted"]:
        adb_shell(serial, "pm", "revoke", ANDROID_PACKAGE, permission, timeout=15)
        current = read_gallery_permission(serial)
    if current != baseline:
        raise ValueError("Gallery runtime permission did not restore exactly; retained recovery backup")


def _validate_setup(state: dict) -> None:
    platform = state.get("platform")
    identity = state.get("serial") if platform == "android" else state.get("udid")
    pattern = r"[A-Za-z0-9._:\[\]-]+" if platform == "android" else r"[0-9A-Fa-f-]{25,}"
    if platform not in {"android", "ios"} or not isinstance(identity, str) or not re.fullmatch(pattern, identity):
        raise ValueError("Invalid backup platform/device identity")
    if state.get("setup") not in (ANDROID_SETUPS if platform == "android" else IOS_SETUPS):
        raise ValueError("Invalid backup setup")
    marker_value = state.get("marker")
    journey_scope = (
        platform == "android"
        and state.get("setup") == "home"
        and isinstance(marker_value, str)
        and re.fullmatch(r"e2ejourney-[a-f0-9]{32}", marker_value)
    )
    journey_run_id = state.get("android_ai_journey_run_id")
    journey_scenario = state.get("android_ai_scenario", "android-edit-export")
    if journey_run_id is not None and (
            not journey_scope or not isinstance(journey_run_id, str)
            or not re.fullmatch(EXPORT_RUN_ID, journey_run_id)
            or not isinstance(journey_scenario, str)
            or journey_scenario not in ANDROID_AI_JOURNEY_SCENARIOS):
        raise ValueError("Invalid Android AI journey identity")
    if journey_run_id is None and "android_ai_scenario" in state:
        raise ValueError("Android AI scenario is missing its run identity")
    if ("journey_control_files_cleared" in state
            and type(state["journey_control_files_cleared"]) is not bool):
        raise ValueError("Invalid Android AI journey control-file clearing proof")
    if (journey_run_id is not None and state.get("phase") == "active"
            and state.get("journey_control_files_cleared") is not True):
        raise ValueError("Android AI journey control files were not verified clear")
    gallery = state.get("gallery_permission")
    if gallery is not None:
        valid_scope = (platform == "android" and state.get("setup") == "home"
                       and isinstance(marker_value, str)
                       and re.fullmatch(r"launchtogallery-[a-f0-9]{32}", marker_value))
        baseline = gallery.get("baseline") if isinstance(gallery, dict) else None
        sdk = baseline.get("sdk") if isinstance(baseline, dict) else None
        grants = baseline.get("grants") if isinstance(baseline, dict) else None
        main = ("android.permission.READ_MEDIA_IMAGES" if isinstance(sdk, int) and sdk >= 33
                else "android.permission.READ_EXTERNAL_STORAGE")
        expected_grants = {main} | ({"android.permission.READ_MEDIA_VISUAL_USER_SELECTED"} if isinstance(sdk, int) and sdk >= 34 else set())
        if (not valid_scope or not isinstance(gallery, dict)
                or set(gallery) != {"baseline", "granted_here"}
                or type(gallery["granted_here"]) is not bool or type(sdk) is not int
                or sdk < 23 or not isinstance(grants, dict)
                or set(grants) != expected_grants
                or any(not isinstance(value, dict) or set(value) != {"granted", "flags"}
                       or type(value["granted"]) is not bool or not isinstance(value["flags"], str)
                       for value in grants.values())
                or (gallery["granted_here"] and grants[main]["granted"])):
            raise ValueError("Invalid gallery permission recovery scope")
    control = state.get("export_control")
    if control is not None and (
            state["setup"] != "editor"
            or not isinstance(control, dict)
            or control.get("mode") not in ({"hold-next", "observe-next"} if platform == "android" else {"hold-next", "fail-next"})
            or not isinstance(control.get("run_id"), str)
            or not re.fullmatch(EXPORT_RUN_ID, control["run_id"])):
        raise ValueError("Invalid export control recovery scope")
    font = state.get("font_export")
    font_scope = (state["setup"] == "editor" and isinstance(marker_value, str)
                  and re.fullmatch(FONT_EXPORT_MARKER, marker_value) is not None)
    if font is not None:
        baseline_key = "baseline_ids" if platform == "android" else "baseline_names"
        baseline = font.get(baseline_key) if isinstance(font, dict) else None
        pattern = r"[1-9][0-9]*" if platform == "android" else FONT_EXPORT_NAME
        if (not font_scope or not isinstance(font, dict)
                or set(font) != {"run_id", "task_id", baseline_key}
                or not re.fullmatch(EXPORT_RUN_ID, str(font.get("run_id", "")))
                or not re.fullmatch(r"[A-Za-z0-9:@#._-]{1,160}", str(font.get("task_id", "")))
                or not isinstance(baseline, list) or len(baseline) > 256
                or any(not isinstance(value, str) or not re.fullmatch(pattern, value) for value in baseline)
                or len(set(baseline)) != len(baseline)):
            raise ValueError("Invalid font export recovery scope")
    output = state.get("export_output")
    if output is not None:
        journey_output = journey_run_id is not None
        observed_output = bool(control and control.get("mode") == "observe-next")
        if (platform != "android" or not (journey_output or observed_output or (font_scope and font))
                or not isinstance(output, dict) or set(output) != {"uri", "fields", "sha256", "cleanup"}
                or output.get("cleanup") not in {"claimed", "verified_deleted"}
                or not re.fullmatch(r"content://media/(external|external_primary)/images/media/[1-9][0-9]*", str(output.get("uri", "")))
                or not re.fullmatch(r"[a-f0-9]{64}", str(output.get("sha256", "")))
                or not isinstance(output.get("fields"), dict)
                or set(output["fields"]) != set(EXPORT_OUTPUT_PROJECTION.split(":"))
                or output["fields"].get("_id") != output["uri"].rsplit("/", 1)[-1]
                or output["fields"].get("owner_package_name") != ANDROID_PACKAGE
                or output["fields"].get("relative_path") != "Pictures/EasyWaterMark/"
                or output["fields"].get("mime_type") != "image/png" or output["fields"].get("is_pending") != "0"):
            raise ValueError("Invalid owned export output recovery scope")
    protected_export_controls = bool(control or journey_scope)
    allowed = set(ANDROID_CONFIG + (CRASH_PREF, CRASH_PREF + ".bak") + (EXPORT_CONTROL_PATHS if protected_export_controls else ())) if platform == "android" else set(IOS_CONFIG + (IOS_EXPORT_PATHS if control else ()))
    private = state.get("private_backup")
    if not isinstance(private, dict) or not set(private).issubset(allowed):
        raise ValueError("Backup contains unsupported private paths")
    expected = set(ANDROID_CONFIG if platform == "android" else IOS_CONFIG)
    if platform == "android" and state["setup"] == "crash":
        expected.update((CRASH_PREF, CRASH_PREF + ".bak"))
    if protected_export_controls:
        expected.update(EXPORT_CONTROL_PATHS if platform == "android" else IOS_EXPORT_PATHS)
    if not isinstance(state.get("mutated"), bool) or (state["mutated"] and set(private) != expected):
        raise ValueError("Backup is missing preferences required for recovery")
    journal = Path(str(state.get("journal") or ""))
    if not journal.is_absolute() or not re.fullmatch(r"setup-backup-[a-f0-9]{32}\.json", journal.name):
        raise ValueError("Invalid backup journal path")
    if journey_run_id is not None and (
            journal.parent.name != "e2e-setup" or journal.parent.parent.name != journey_run_id):
        raise ValueError("Android AI journey journal is outside its exact Testmap run")
    if state.get("lock") != str(_setup_lock_path(platform, identity)):
        raise ValueError("Backup lock is not this repository's lock for this device")
    marker = state.get("marker") or ""
    if not re.fullmatch(r"[A-Za-z0-9]{0,24}-[a-f0-9]{32}", marker):
        raise ValueError("Invalid fixture marker in backup")
    fixtures = state.get("fixtures")
    if not isinstance(fixtures, dict) or not set(fixtures).issubset({"A", "B", "C", "icon"}):
        raise ValueError("Invalid backup fixtures")
    journey_ids = state.get("journey_output_ids_before")
    if journey_ids is not None and (
            not journey_scope or not isinstance(journey_ids, list) or len(journey_ids) > 128
            or any(not isinstance(value, str) or not re.fullmatch(r"[1-9][0-9]*", value) for value in journey_ids)
            or len(set(journey_ids)) != len(journey_ids)):
        raise ValueError("Invalid Android AI journey export baseline")
    for key, value in fixtures.items():
        path = Path(value).resolve()
        if path.parent != journal.parent or path.name != f"ewm-suite-{marker}-{key}.png":
            raise ValueError("Backup fixture is outside this setup's unique files")
    if not isinstance(state.get("display_backup"), dict) or not set(state["display_backup"]).issubset({"size", "density"}):
        raise ValueError("Invalid backup display settings")
    if state.get("phase") not in {"backing_up", "prepared", "active", "restoring", "restored"}:
        raise ValueError("Invalid backup phase")


def _claim_setup(state: dict, folder: Path) -> None:
    SETUP_BACKUPS.mkdir(parents=True, exist_ok=True, mode=0o700)
    identity = state["serial"] or state["udid"]
    lock = _setup_lock_path(state["platform"], identity)
    journal = folder / ("setup-backup-" + uuid.uuid4().hex + ".json")
    state.update(journal=str(journal.resolve()), lock=str(lock.resolve()), phase="backing_up", mutated=False)
    try:
        with lock.open("x", encoding="utf-8") as stream:
            os.chmod(lock, 0o600)
            json.dump({"journal": state["journal"]}, stream)
            stream.flush()
            os.fsync(stream.fileno())
    except FileExistsError:
        raise ValueError(f"Unfinished setup for this device. Review and explicitly restore the backup referenced by {lock}; refusing to overwrite newer device data")
    _save_setup(state)


def apply_setup(setup: str, *, platform: str, folder: Path, marker: str,
                serial: str | None = None, udid: str | None = None, should_stop=None,
                export_cancel_run_id: str | None = None, ios_export_run_id: str | None = None,
                ios_export_mode: str | None = None, failure_run_id: str | None = None,
                export_success_run_id: str | None = None,
                android_ai_journey_run_id: str | None = None,
                android_ai_scenario: str | None = None, gallery_permission: bool = False) -> dict:
    token = _SETUP_STOP.set(should_stop)
    try:
        return _apply_setup(setup, platform=platform, folder=folder, marker=marker, serial=serial, udid=udid,
                            export_cancel_run_id=export_cancel_run_id, ios_export_run_id=ios_export_run_id,
                            ios_export_mode=ios_export_mode, failure_run_id=failure_run_id,
                            export_success_run_id=export_success_run_id,
                            android_ai_journey_run_id=android_ai_journey_run_id,
                            android_ai_scenario=android_ai_scenario, gallery_permission=gallery_permission)
    finally:
        _SETUP_STOP.reset(token)


def _apply_setup(
    setup: str,
    *,
    platform: str,
    folder: Path,
    marker: str,
    serial: str | None = None,
    udid: str | None = None,
    export_cancel_run_id: str | None = None,
    ios_export_run_id: str | None = None, ios_export_mode: str | None = None,
    failure_run_id: str | None = None,
    export_success_run_id: str | None = None,
    android_ai_journey_run_id: str | None = None,
    android_ai_scenario: str | None = None,
    gallery_permission: bool = False,
) -> dict:
    """Back up before mutation; restore even when preparation itself fails."""
    platform = platform.lower()
    valid = ANDROID_SETUPS if platform == "android" else IOS_SETUPS if platform == "ios" else ()
    if setup not in valid:
        raise ValueError(f"Unsupported setup {setup!r} for {platform}")
    if not (serial if platform == "android" else udid):
        raise ValueError(f"{platform} setup requires an explicit device")
    if type(gallery_permission) is not bool or (gallery_permission and
            (platform, setup, marker) != ("android", "home", "launchtogallery")):
        raise ValueError("Gallery permission is restricted to Android launch-to-gallery home setup")
    if failure_run_id is not None and (platform != "android" or setup != "failure"
            or marker != "exportfailurerec" or not re.fullmatch(EXPORT_RUN_ID, failure_run_id)):
        raise ValueError("Source repair is restricted to the Android failure case")
    # simctl privacy cannot reliably read and restore all authorization states.
    # Never turn an existing user's grant into a denial (or vice versa).
    if platform == "ios" and setup == "ios":
        raise ValueError("iOS permission precondition is unmet: this setup requires changing Photos authorization, which cannot be safely restored; use an explicitly prepared dedicated test device")
    if export_cancel_run_id is not None and (platform != "android" or setup != "editor"
            or marker != "exportcancel" or not isinstance(export_cancel_run_id, str)
            or not re.fullmatch(EXPORT_RUN_ID, export_cancel_run_id)):
        raise ValueError("Export hold is restricted to the Android cancel case")
    if (ios_export_run_id is not None or ios_export_mode is not None) and (
            platform != "ios" or setup != "editor" or export_cancel_run_id is not None
            or (marker, ios_export_mode) not in {("exportcancel", "hold-next"), ("exportfailurerec", "fail-next")}
            or not isinstance(ios_export_run_id, str) or not re.fullmatch(EXPORT_RUN_ID, ios_export_run_id)):
        raise ValueError("iOS export control is restricted to the two export edge cases")
    if export_success_run_id is not None and (
            platform != "android"
            or (setup, marker) != ("editor", "exportsavesucces")
            or export_cancel_run_id is not None or failure_run_id is not None
            or not isinstance(export_success_run_id, str)
            or not re.fullmatch(EXPORT_RUN_ID, export_success_run_id)):
        raise ValueError("Export observation is restricted to the Android save success case")
    if android_ai_journey_run_id is not None and (
            platform != "android" or setup != "home" or marker != "e2ejourney"
            or export_success_run_id is not None or export_cancel_run_id is not None
            or failure_run_id is not None or not isinstance(android_ai_journey_run_id, str)
            or not re.fullmatch(EXPORT_RUN_ID, android_ai_journey_run_id)):
        raise ValueError("Android AI journey setup is restricted to its home fixture")
    if android_ai_scenario is not None and (
            android_ai_journey_run_id is None or not isinstance(android_ai_scenario, str)
            or android_ai_scenario not in ANDROID_AI_JOURNEY_SCENARIOS):
        raise ValueError("Android AI scenario is restricted to a validated journey setup")
    if android_ai_journey_run_id is not None and android_ai_scenario is None:
        android_ai_scenario = "android-edit-export"
    folder = Path(folder)
    if android_ai_journey_run_id is not None and (
            folder.name != "e2e-setup" or folder.parent.name != android_ai_journey_run_id):
        raise ValueError("Android AI journey setup folder must belong to its exact Testmap run")
    folder.mkdir(parents=True, exist_ok=True)
    marker = re.sub(r"[^A-Za-z0-9]", "", marker)[:24] + "-" + uuid.uuid4().hex
    state = dict(setup=setup, platform=platform, serial=serial, udid=udid,
                 marker=marker, fixtures={}, display_backup={}, private_backup={},
                 source_id=None, damaged_remote=None)
    if android_ai_journey_run_id is not None:
        state["android_ai_journey_run_id"] = android_ai_journey_run_id
        state["android_ai_scenario"] = android_ai_scenario
    if export_cancel_run_id is not None:
        state["export_control"] = {"mode": "hold-next", "run_id": export_cancel_run_id}
    if export_success_run_id is not None:
        state["export_control"] = {"mode": "observe-next", "run_id": export_success_run_id}
    if ios_export_run_id is not None:
        state["export_control"] = {"mode": ios_export_mode, "run_id": ios_export_run_id}
    _claim_setup(state, folder)
    try:
        if platform == "android":
            require_android_ready(serial)
            journey_setup = android_ai_journey_run_id is not None
            if state.get("export_control") or journey_setup:
                _protect_previous_export_control(serial, read_private(serial, EXPORT_CONTROL))
            android_force_stop(serial)
            paths = ANDROID_CONFIG + ((CRASH_PREF, CRASH_PREF + ".bak") if setup == "crash" else ())
            if state.get("export_control") or journey_setup:
                paths += EXPORT_CONTROL_PATHS
            state["private_backup"] = {path: read_private(serial, path) for path in paths}
            if gallery_permission:
                baseline = read_gallery_permission(serial)
                main = ("android.permission.READ_MEDIA_IMAGES" if baseline["sdk"] >= 33
                        else "android.permission.READ_EXTERNAL_STORAGE")
                current = baseline["grants"][main]
                partial = baseline["grants"].get("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                if not current["granted"] and ((partial and partial["granted"])
                        or "USER_SET" in current["flags"] or "USER_FIXED" in current["flags"]):
                    raise ValueError("Gallery permission has a user denial or partial grant; refusing to override")
                state["gallery_permission"] = {"baseline": baseline, "granted_here": not current["granted"]}
                state["mutated"] = True
                _save_setup(state)  # Durable before pm grant, including interrupted grant recovery.
                if not current["granted"]:
                    adb_shell(serial, "pm", "grant", ANDROID_PACKAGE, main, timeout=15)
                    observed = read_gallery_permission(serial)
                    if (observed["sdk"] != baseline["sdk"]
                            or not observed["grants"][main]["granted"]
                            or any(observed["grants"][name] != value for name, value in baseline["grants"].items() if name != main)):
                        raise ValueError("Temporary gallery permission grant changed an unrelated media grant")
            if setup == "wide":
                state["display_backup"] = record_display(serial)
            journey_setup = android_ai_journey_run_id is not None
            if state.get("android_ai_scenario") == "android-large-image-preview":
                fixtures = make_large_image_preview_fixture(folder, marker)
            else:
                fixtures = make_fixtures(folder, marker, keys=("A",) if journey_setup else None)
            if (export_success_run_id is not None
                    or (android_ai_journey_run_id is not None
                        and state.get("android_ai_scenario") != "android-large-image-preview")):
                # Owned synthetic A receives metadata before MediaStore import or editor decode.
                sentinel = "EWM-EXIF-" + marker
                value = sentinel.encode("ascii") + b"\0"
                tiff = b"II" + struct.pack("<HIH", 42, 8, 1) + struct.pack("<HHII", 270, 2, len(value), 26) + struct.pack("<I", 0) + value
                data = fixtures["A"].read_bytes()
                fixtures["A"].write_bytes(data[:33] + _png_chunk(b"eXIf", tiff) + data[33:])
                state["export_source"] = {"sentinel": sentinel, "sha256": hashlib.sha256(fixtures["A"].read_bytes()).hexdigest()}
            state["fixtures"] = {key: str(path.resolve()) for key, path in fixtures.items()}
            state.update(phase="prepared", mutated=True)
            _save_setup(state)
            if android_ai_journey_run_id is not None:
                adb_shell(
                    serial, "run-as", ANDROID_PACKAGE, "sh", "-c",
                    "rm -f " + shlex.quote(EXPORT_CONTROL) + " " + shlex.quote(EXPORT_EVENTS),
                )
                if _run_as_file(serial, EXPORT_CONTROL) or _run_as_file(serial, EXPORT_EVENTS):
                    raise ValueError("Previous Android export-control files remain after journey setup")
                state["journey_control_files_cleared"] = True
                _save_setup(state)
            push_android_fixtures(serial, fixtures)
            android_leave_system_picker(serial)
            android_reset_saved_config(serial)
            if setup == "home":
                state["source_id"] = wait_media_id(serial, fixtures["A"].name)
                _save_setup(state)
            if setup == "wide":
                set_wide(serial)
            if setup == "crash":
                inject_crash_gate(serial, installed_version_code(serial))
            if setup in {"home", "crash"}:
                android_start_home(serial)
            else:
                source_id = wait_media_id(serial, fixtures["A"].name)
                state["source_id"] = source_id
                android_share_in(serial, source_id)
            if setup == "failure":
                if failure_run_id is not None:
                    valid = fixtures["A"].read_bytes()
                    if not 0 < len(valid) <= 1024 * 1024:
                        raise ValueError("Failure fixture exceeds its size bound")
                    state["damaged_remote"] = f"/sdcard/{FIXTURE_FOLDER}/{fixtures['A'].name}"
                    state["source_recovery"] = {"run_id": failure_run_id, "status": "armed", "size": len(valid),
                        "valid_sha256": hashlib.sha256(valid).hexdigest(),
                        "damaged_sha256": hashlib.sha256(f"EWM deliberate source decode failure {marker}".encode()).hexdigest()}
                    _save_setup(state)
                state["damaged_remote"] = damage_source(serial, fixtures["A"].name, marker, folder)
            if setup not in {"home", "crash"}:
                android_wait_editor_ready(serial)
            if state.get("export_control", {}).get("mode") == "hold-next":
                _arm_export_control(state)
        else:
            ios_require_photos_decided(udid)
            root = Path(simctl(udid, "get_app_container", udid, IOS_BUNDLE, "data").strip())
            if not root.is_absolute() or not root.is_dir() or root.is_symlink():
                raise ValueError("iOS data container is unavailable")
            state["container"] = str(root.resolve())
            if state.get("export_control"):
                _protect_ios_export_control(udid, _read_ios_private(root, IOS_EXPORT_CONTROL))
            ios_terminate(udid)
            paths = IOS_CONFIG + (IOS_EXPORT_PATHS if state.get("export_control") else ())
            for name in paths:
                _ios_temp(_ios_private_path(root, name))
                state["private_backup"][name] = _read_ios_private(root, name)
            state.update(phase="prepared", mutated=True)
            _save_setup(state)
            for name in IOS_CONFIG:
                _ios_private_path(root, name).unlink(missing_ok=True)
            if state.get("export_control"):
                _arm_ios_export_control(state, root)
            if setup == "editor":
                # The .ad replay grammar cannot forward launch arguments. Launch
                # after the private fixture is armed; replay attaches without relaunch.
                simctl(udid, "launch", udid, IOS_BUNDLE, "-storeCaptureHooks")
        state["phase"] = "active"
        _save_setup(state)
        return state
    except BaseException as exc:
        try:
            restore_setup(state)
        except Exception as cleanup:
            raise SetupRestoreError(f"Setup failed ({exc}); restore failed ({cleanup}); backup: {state['journal']}") from exc
        raise


def restore_setup(state: dict) -> None:
    _validate_setup(state)
    budget = (_ANDROID_AI_JOURNEY_RESTORE_BUDGET_S
              if state.get("android_ai_journey_run_id") is not None
              else RESTORE_BUDGET_S)
    token = _CLEANUP_DEADLINE.set(time.monotonic() + budget)
    try:
        _restore_setup(state)
    finally:
        _CLEANUP_DEADLINE.reset(token)


def _restore_setup(state: dict) -> None:
    """Restore only captured data; retain the journal/lock on any failure.

    A hard-killed run cannot execute finally. Its device lock then prevents
    another setup from silently replacing the surviving recovery evidence.
    """
    _validate_setup(state)
    if state.get("phase") == "restored":
        if state.pop("restore_errors", None):
            _save_setup(state)
        return
    lock = Path(state["lock"])
    if lock.is_symlink() or not lock.is_file() or json.loads(lock.read_text()).get("journal") != state["journal"]:
        raise SetupRestoreError("Recovery lock does not match this backup; refusing to overwrite a newer setup")
    errors = []
    if state.get("mutated"):
        state["phase"] = "restoring"
        _save_setup(state)
        if state["platform"] == "android":
            serial = state["serial"]
            capture_deadline = _CLEANUP_DEADLINE.set(min(_CLEANUP_DEADLINE.get(), time.monotonic() + CLEANUP_CMD_TIMEOUT_S))
            try:
                _capture_export_control(state)
            except Exception:
                # Evidence failure must never bypass restoration. Missing public
                # evidence is rejected by the runner's cancel verdict.
                pass
            finally:
                _CLEANUP_DEADLINE.reset(capture_deadline)
            try:
                _restore_export_output(state)
            except Exception as exc:
                errors.append(str(exc))
            try:
                _restore_gallery_permission(state)
            except Exception as exc:
                errors.append(str(exc))
            try:
                restore_private(serial, state["private_backup"])
            except Exception as exc:
                errors.append(str(exc))
            if state["display_backup"]:
                try:
                    restore_display(serial, state["display_backup"])
                except Exception as exc:
                    errors.append(str(exc))
            names = [Path(path).name for path in state["fixtures"].values()]
            if names:
                try:
                    journey = state.get("android_ai_journey_run_id") is not None
                    where = "relative_path='" + FIXTURE_FOLDER + "/' AND _display_name IN (" + ",".join("'" + name + "'" for name in names) + ")"
                    if journey:
                        source_id = str(state.get("source_id") or "")
                        if not re.fullmatch(r"[1-9][0-9]*", source_id):
                            raise ValueError("Android AI journey fixture has no exact owned MediaStore source id")
                        where = "_id=" + source_id + " AND " + where
                    adb_shell(serial, "content", "delete", "--uri", MEDIA, "--where", where)
                    adb_shell(serial, "rm", "-f", *(f"/sdcard/{FIXTURE_FOLDER}/{name}" for name in names))
                    if journey:
                        where = (f"relative_path='{FIXTURE_FOLDER}/' AND _display_name IN ("
                                 + ",".join("'" + name + "'" for name in names) + ")")
                        raw = adb_shell(serial, "content", "query", "--uri", MEDIA,
                                        "--projection", "_display_name", "--where", where)
                        if export_media_rows(raw, {"_display_name"}):
                            raise ValueError("Owned Android AI journey fixture remains in MediaStore")
                        paths = " ".join(shlex.quote(f"/sdcard/{FIXTURE_FOLDER}/{name}") for name in names)
                        script = (f"for path in {paths}; do "
                                  "if test -L \"$path\" || test -e \"$path\"; then exit 1; fi; "
                                  "done; echo testmap-journey-fixtures-absent")
                        if adb_shell(serial, "sh", "-c", script) != "testmap-journey-fixtures-absent":
                            raise ValueError("Owned Android AI journey files remain on device")
                        baseline = state.get("journey_output_ids_before")
                        if baseline is not None:
                            raw = adb_shell(
                                serial, "content", "query", "--uri", MEDIA, "--projection", "_id",
                                "--where", EXPORT_OUTPUT_FILTER,
                            )
                            current = {row["_id"] for row in export_media_rows(raw, {"_id"})}
                            if current != set(baseline):
                                raise ValueError("Unexpected unclaimed Android AI journey export remains; retained for recovery")
                except Exception as exc:
                    errors.append(str(exc))
        else:
            try:
                ios_terminate(state["udid"])
                root = Path(simctl(state["udid"], "get_app_container", state["udid"], IOS_BUNDLE, "data").strip())
                if not root.is_absolute() or not root.is_dir() or root.is_symlink():
                    raise ValueError("Unsafe iOS restore container")
                root = root.resolve()
                if str(root) != state["container"]:
                    raise ValueError("iOS data container changed; refusing to restore into a different install")
                for name in state["private_backup"]:
                    _ios_temp(_ios_private_path(root, name))
                try:
                    _capture_export_control(state)
                except Exception:
                    pass  # Missing evidence is rejected; recovery remains mandatory.
                for name, data in state["private_backup"].items():
                    path = _ios_private_path(root, name)
                    if data is None:
                        path.unlink(missing_ok=True)
                    else:
                        _write_ios_private(root, name, data)
                    if _read_ios_private(root, name) != data:
                        raise ValueError("iOS private restore byte mismatch")
            except Exception as exc:
                errors.append(str(exc))
    if errors:
        state["restore_errors"] = errors
        _save_setup(state)
        raise SetupRestoreError(f"{'; '.join(errors)}; recovery backup: {state['journal']}")
    state.pop("restore_errors", None)
    state["phase"] = "restored"
    _save_setup(state)
    Path(state["lock"]).unlink(missing_ok=True)


def map_edge_ids(map_text: str | None = None) -> list[str]:
    text = map_text if map_text is not None else MAP_PATH.read_text(encoding="utf-8")
    # Only collect edge ids from the edges: block, not node ids.
    _, _, rest = text.partition("\nedges:")
    if not rest:
        raise ValueError("map.yaml has no edges block")
    ids = re.findall(r"(?m)^  - id: ([a-z0-9][a-z0-9-]*)\s*$", rest)
    if len(ids) != 29:
        raise ValueError(f"map.yaml must have 29 edges, got {len(ids)}: {ids}")
    return ids


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--restore-reviewed-backup", type=Path,
                        help="Restore an interrupted setup ONLY after checking that its saved data should replace current test-device preferences")
    args = parser.parse_args()
    if args.restore_reviewed_backup:
        state = load_setup_backup(args.restore_reviewed_backup)
        restore_setup(state)
        print(f"restored setup backup: {args.restore_reviewed_backup}")
        return 0
    ids = map_edge_ids()
    validate_agent_device_binding(ids)
    print(
        f"ok: {len(ids)} edges, setup keys {sorted(SETUPS)}, "
        f"cli {PINNED_CLI_VERSION}, payload {CASES_PATH.relative_to(REPO_ROOT)}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
