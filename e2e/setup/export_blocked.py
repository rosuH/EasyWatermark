#!/usr/bin/env python3
"""Setup for export-failure-recovery: the export destination is blocked until the flow unblocks it.

usage: export_blocked.py android <serial>        setup (verify.py's contract)
       export_blocked.py --serve android <serial> (internal: the detached unblock helper)

Fault (a real one, no test seam): Android saves through MediaStore into Pictures/EasyWaterMark/.
Setup moves that folder aside (Pictures/EasyWaterMark.e2e-hold) and puts a plain file at its path,
so MediaStore cannot create the folder: the export fails with the app's storage error and offers
"Retry failed". Recovery happens mid-flow: the flow's runScript (flows/scripts/unblock.js) POSTs to
this helper on 127.0.0.1:PORT, which removes the file and moves the folder back; Retry then succeeds.
The helper is a detached process started by setup: it serves exactly one /unblock, or unblocks by
itself after LIFETIME_S, then exits, so the device is never left blocked. A new setup first asks a
leftover helper (from an aborted attempt) to unblock and exit, and repairs the paths itself too.
iOS has no equivalent host-side fault that a Retry can recover from without leaving the app (add-only
Photos access, once denied, is only granted again in Settings), so this journey is Android only.
"""
import os, subprocess, sys, time, urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from prepare_media import adb, prepare  # noqa: E402

PORT = 47811
LIFETIME_S = 600
DEST = "/sdcard/Pictures/EasyWaterMark"
HOLD = DEST + ".e2e-hold"


def unblock(serial):
    """Remove the blocking file and restore the held folder; idempotent. Returns an error or None."""
    adb(serial, "shell", f"[ -f {DEST} ] && rm {DEST}; "
                         f"if [ -d {HOLD} ]; then if [ -e {DEST} ]; then mv {HOLD} {HOLD}-$(date +%s); "
                         f"else mv {HOLD} {DEST}; fi; fi; true")
    r = adb(serial, "shell", f"[ -f {DEST} ] && echo file; true").stdout.strip()
    return "destination is still a file" if r == "file" else None


def block(serial):
    unblock(serial)
    adb(serial, "shell", f"[ -d {DEST} ] && mv {DEST} {HOLD}; echo e2e-blocked > {DEST}")
    r = adb(serial, "shell", f"[ -f {DEST} ] && echo file; true").stdout.strip()
    return None if r == "file" else "could not put a file at the export folder's path"


def stop_leftover():
    try:
        urllib.request.urlopen(urllib.request.Request(f"http://127.0.0.1:{PORT}/unblock", data=b""), timeout=30)
    except OSError:
        pass


def serve(serial):
    class H(BaseHTTPRequestHandler):
        def do_POST(self):
            err = unblock(serial) if self.path == "/unblock" else "unknown path"
            body = (f"unblock failed: {err}" if err else "unblocked").encode()
            self.send_response(500 if err else 200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            self.server.done = True

        def log_message(self, *a):
            pass
    srv = HTTPServer(("127.0.0.1", PORT), H)
    srv.done, srv.timeout, deadline = False, 1, time.time() + LIFETIME_S
    while not srv.done and time.time() < deadline:
        srv.handle_request()
    if not srv.done:
        unblock(serial)
    srv.server_close()


def main():
    if sys.argv[1] == "--serve":
        serve(sys.argv[3]); return 0
    platform, serial = sys.argv[1], sys.argv[2]
    if platform != "android":
        print("EXPORT BLOCKED FAIL: Android only (see docstring)"); return 1
    stop_leftover()
    err = prepare(platform, serial) or block(serial)
    if not err:
        subprocess.Popen([sys.executable, "-I", os.path.abspath(__file__), "--serve", platform, serial],
                         stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                         start_new_session=True, env=dict(os.environ, PATH=os.environ.get("PATH", "")))
        for _ in range(50):  # until the helper listens
            try:
                urllib.request.urlopen(f"http://127.0.0.1:{PORT}/", timeout=1)
            except urllib.error.HTTPError:
                break  # GET is not served (501): it is up
            except OSError:
                time.sleep(0.1)
        else:
            err = "unblock helper did not start"
    print(f"EXPORT BLOCKED {'FAIL: ' + err if err else 'OK: ' + DEST + ' is a file; helper on :' + str(PORT)}")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
