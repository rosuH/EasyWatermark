#!/usr/bin/env python3
"""Tests for e2e/vphone.py and its use by scripts/verify.sh: a stub guest on a socket and a stub vphone-cli.

No real machine, build or network; the gate runs in test_verify.py's throwaway repo. macOS.
usage: python3 -I e2e/test_vphone.py [-v]
       test_vphone.py guest <socket> <state dir>      the stub guest as a process (started by the stub vphone-cli)
"""
import fcntl, json, os, re, shutil, signal, socket, subprocess, sys, tempfile, threading, time, unittest
from pathlib import Path
from unittest import mock

REPO = Path(__file__).resolve().parent.parent
sys.dont_write_bytecode = True  # no __pycache__ in e2e/
sys.path[:0] = [str(REPO / "e2e"), str(REPO / "e2e/fixtures")]
import make_fixture  # noqa: E402
import test_verify  # noqa: E402
import vphone  # noqa: E402

ENV, INSTALLED = {"APP_ID": vphone.APP}, vphone.INSTALLED
W, H = 393, 852
# Text blocks (text, x, y, width, height) that the guest's recognition read on 2026-12-26 (iOS 26.6.2), with some of
# the app's own text around the alert.
READ_ALERT = [
    ("6:45", 71, 30, 41, 15), ("RIBUTE", 260, 88, 61, 61), ('"Easy Watermark" would like full', 195, 248, 260, 22),
    ("access to your Photo Library.", 182, 272, 232, 18), ("Used to show faster previews of the", 188, 298, 247, 15),
    ("photos you pick. Everything is", 169, 319, 204, 16), ("4 Photos", 89, 467, 57, 12),
    ("Photos may contain data associated with", 184, 492, 247, 14), ("Limit Access...", 197, 601, 114, 15),
    ("Allow Full Access", 196, 655, 135, 15), ("Don't Allow", 196, 711, 89, 16), ("Choose images", 208, 771, 113, 19)]
ADD_ALERT = [
    ("Export", 336, 87, 51, 17), ("WOO NOT REDISTRIBUTE", 96, 244, 60, 56), ("Ex", 27, 457, 21, 15),
    ('"Easy Watermark" would like to', 190, 419, 251, 24), ("add to your Photos.", 144, 443, 157, 17),
    ("Save your watermarked photo to", 177, 469, 221, 15), ("your library.", 107, 489, 83, 15),
    ("Don't Allow", 122, 541, 89, 16), ("Allow", 271, 541, 44, 15), ("- Destination: Photos", 82, 603, 130, 15)]


def ocr(blocks):
    return [dict(zip(("text", "x", "y", "width", "height"), b)) for b in blocks]


def el(id="", label="", value="", frame=(20, 100, 100, 40), enabled=True, traits=0):
    return {"identifier": id, "label": label, "value": value, "enabled": enabled, "traits": traits,
            "frame": dict(zip(("x", "y", "width", "height"), frame)), "x": frame[0] + frame[2] / 2, "y": frame[1] + frame[3] / 2}


class StubGuest:
    """vphone.sock: `elements` are on the screen, `alert` is recognised text over them; tap(x, y) may change both."""

    def __init__(self, sock):
        self.elements, self.nested, self.alert, self.files, self.requests = [], None, [], [], []
        self.pid, self.app, self.down, self.picture = 100, vphone.APP, 0, None
        self.tap = self.launched = self.opened = lambda *a: None
        self.server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.server.bind(str(sock)); self.server.listen(16)
        threading.Thread(target=self.serve, daemon=True).start()

    def serve(self):
        while True:
            try:
                c, _ = self.server.accept()
            except OSError:
                return
            with c:
                line = c.makefile("rb").readline()
                if line:
                    try:
                        reply = {"ok": True, "result": self.answer(json.loads(line))}
                    except Exception as e:  # noqa: BLE001  the real one answers every request
                        reply = {"ok": False, "error": str(e)}
                    if reply["ok"] and "image" in (reply["result"] or {}):
                        reply.update(reply["result"])
                    try:
                        c.sendall(json.dumps(reply).encode() + b"\n")
                    except OSError:
                        pass

    def answer(self, r):
        self.requests.append(r)
        if r.get("method") == os.environ.get("STUB_GUEST_HANGS", "-"):
            time.sleep(300)
        if self.down:
            self.down -= 1
            raise Exception("guest not connected")
        p, name = r.get("params") or {}, r.get("method", r["t"])
        if name == "screenshot":
            if r.get("save") is False:
                return {"image": json.dumps([self.elements, self.alert])}
            shutil.copyfile(self.picture, r["path"]) if self.picture else Path(r["path"]).write_bytes(b"")
        elif name == "pull":
            shutil.copyfile(next(f["local"] for f in self.files if f["path"] == r["path"]), r["local"])
        elif name == "screen.unlock":
            return {"locked": False}
        elif name == "settings.get":
            return {"value": ["en"]}
        elif name == "apps.launch":
            self.launched()
            return {"pid": self.pid}
        elif name == "apps.open_url":
            self.opened()
        elif name == "files.save_to_files_app":
            return {"path": "/files/" + p["name"]}
        elif name == "files.list":
            return {"entries": self.files if p["path"] != vphone.DCIM else
                    [{"name": "100APPLE", "path": vphone.DCIM + "/100APPLE", "is_directory": True, "type": "directory"}]}
        elif name == "ui.tree" and p.get("nested"):
            return {"foreground_after": {"bundle_id": self.app}, "pid": self.pid, "truncation_reasons": [],
                    "roots": self.nested or [dict(el(frame=(0, 0, W, H)), children=self.elements)]}
        elif name == "ui.tree":
            return {"elements": self.elements}
        elif name == "ui.ocr":
            return {"blocks": ocr(self.alert)}
        elif name == "input.tap":
            self.tap(p["x"], p["y"])
        return {}


class FlowFileTest(unittest.TestCase):
    """Reading and checking flow files; nothing is sent to a device."""

    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp)

    def flow(self, body, name="f.yaml"):
        p = self.tmp / name
        p.write_text("appId: ${APP_ID}\nname: x\n---\n" + body)
        return p

    def refused(self, body, why):
        with self.assertRaisesRegex(vphone.Unsupported, why):
            vphone.compile_flow(self.flow(body), ENV)

    def test_every_flow_reads_as_in_pyyaml(self):
        try:
            import yaml
        except ImportError:
            self.skipTest("PyYAML is not installed")
        flows = sorted((REPO / "e2e/flows").rglob("*.yaml"))
        self.assertGreater(len(flows), 15)

        def keys(v):  # PyYAML makes the key of `when: true: ..` a boolean; Maestro reads every key as a string
            return {"true" if k is True else k: keys(x) for k, x in v.items()} if isinstance(v, dict) else \
                [keys(x) for x in v] if isinstance(v, list) else v
        for f in flows:
            self.assertEqual(vphone.read_flow(f), keys(list(yaml.safe_load_all(f.read_text(encoding="utf-8")))), f)

    def test_flows_of_the_vphone_entries_are_supported(self):
        for j in json.loads((REPO / "e2e/journeys.json").read_text()):
            if j.get("device") == "vphone":
                self.assertTrue(vphone.compile_flow(REPO / j["flow"], ENV), j["id"])

    def test_yaml_outside_the_subset_is_refused(self):
        for body in ('- tapOn: [a, b]\n', '- tapOn: &x a\n', '- tapOn: |\n    a\n', '- tapOn: "a\n', '- tapOn:\n',
                     '- tapOn:\n    id: a\n    id: b\n', '- tapOn:\n    id: a\n      text: b\n', '- tapOn: "\\u00e9"\n'):
            self.refused(body, "")

    def test_unsupported_commands_and_options_are_refused(self):
        self.refused("- back\n", "command 1 \\(back\\): unsupported command")
        self.refused("- tapOn: a\n- hideKeyboard: x\n", "command 2 \\(hideKeyboard\\): unsupported command")
        self.refused("- pressKey: Home\n", "only Enter is supported")
        self.refused("- tapOn: ${maestro.copiedText}\n", "unsupported expression")
        self.refused("- tapOn:\n    id: a\n    index: 1\n", "unsupported option index")
        self.refused("- assertVisible:\n    id: a\n    checked: true\n", "unsupported option checked")
        self.refused("- assertVisible:\n    id: a\n    enabled: 1\n", "enabled must be bool")
        self.refused("- extendedWaitUntil:\n    visible: a\n", "needs a timeout")
        self.refused("- launchApp:\n    permissions:\n      all: deny\n", "permissions can only be")
        self.refused("- tapOn: \"${OTHER}\"\n", "OTHER} is not set")
        self.refused("- tapOn: \"(\"\n", "bad regular expression")

    def test_a_subflow_is_checked_before_the_flow_starts(self):
        self.flow("- back\n", "sub.yaml")
        body = "- launchApp:\n    clearState: true\n- runFlow:\n    when:\n      %s\n    file: sub.yaml\n"
        self.refused(body % "platform: iOS", "sub.yaml: command 1")
        self.refused(body % "visible: a", "sub.yaml: command 1")
        self.assertEqual(len(vphone.compile_flow(self.flow(body % "platform: Android"), ENV)), 1)  # never runs here
        out = subprocess.run([sys.executable, "-I", str(REPO / "e2e/vphone.py"), "test", "vphone:none", "-e",
                              f"APP_ID={vphone.APP}", "--test-output-dir", str(self.tmp / "out"),
                              str(self.flow(body % "platform: iOS"))], capture_output=True, text=True)
        self.assertEqual(out.returncode, 1); self.assertIn("FLOW ERROR", out.stdout); self.assertNotIn("launchApp {", out.stdout)

    def test_env_and_true_conditions(self):
        self.flow("- tapOn: ${WHICH}\n- runFlow:\n    when:\n      true: ${WHICH == 'b'}\n    commands:\n      - tapOn: x\n", "sub.yaml")
        steps = lambda v: [str(o["selector"]) for _, o in vphone.compile_flow(self.flow(  # noqa: E731
            f"- runFlow:\n    file: sub.yaml\n    env:\n      WHICH: {v}\n"), ENV)]
        self.assertEqual((steps("a"), steps("b")), (["text 'a'"], ["text 'b'", "text 'x'"]))


class GuestCase(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="vp", dir="/tmp"))  # a socket path has at most 104 characters
        self.addCleanup(shutil.rmtree, self.tmp)
        (self.tmp / "m").mkdir()
        self.g = StubGuest(self.tmp / "m/vphone.sock")
        self.addCleanup(self.g.server.close)
        for p in (mock.patch.dict(os.environ, VPHONE_LIBRARY_ROOT=str(self.tmp)), mock.patch("builtins.print"),
                  mock.patch.object(vphone, "LOOKUP", 0.6), mock.patch.object(vphone, "OPTIONAL_LOOKUP", 0.3)):
            p.start(); self.addCleanup(p.stop)
        self.r = vphone.Runner(vphone.Guest("m"), ENV, self.tmp)

    def run_flow(self, body):
        p = self.tmp / "f.yaml"
        p.write_text("appId: ${APP_ID}\nname: x\n---\n" + body)
        self.r.last = time.time()
        self.r.run(vphone.compile_flow(p, ENV))

    def fails(self, body, why):
        with self.assertRaisesRegex(vphone.FlowError, why):
            self.run_flow(body)

    def taps(self):
        return [(r["params"]["x"], r["params"]["y"]) for r in self.g.requests if r.get("method") == "input.tap"]


class MatchingTest(GuestCase):
    def test_text_and_id_match_the_whole_string_ignoring_case(self):
        self.g.elements = [el("pkg:id/saveButton", "Photo 1 of 1\nExported", "80")]
        for ok in ("text: photo 1 .*", "text: 'Photo 1 of 1 Exported'", "text: '80'", "id: savebutton", "id: 'pkg:id/saveButton'",
                   "id: save.*\n    text: .*Exported"):
            self.run_flow(f"- assertVisible:\n    {ok}\n")
        for bad in ("text: Photo", "text: Exported", "text: '8'", "id: save", "id: saveButton\n    text: other"):
            self.fails(f"- assertVisible:\n    {bad}\n", "no element")

    def test_state_must_be_known_and_equal(self):
        self.g.elements = [el("a", enabled=False, traits=vphone.SELECTED)]
        self.run_flow("- assertVisible:\n    id: a\n    enabled: false\n    selected: true\n")
        self.fails("- assertVisible:\n    id: a\n    enabled: true\n", "no element")
        self.fails("- assertVisible:\n    id: a\n    selected: false\n", "no element")
        self.g.nested, self.g.elements = [dict(el(frame=(0, 0, W, H)), children=[el("a")])], []  # no state in the nested read
        self.run_flow("- assertVisible:\n    id: a\n")
        for state in ("enabled: true", "selected: false"):
            self.fails(f"- assertVisible:\n    id: a\n    {state}\n", "no element")

    def test_the_deepest_match_on_the_screen_is_tapped(self):
        self.g.nested = [dict(el(frame=(0, 0, W, H)), children=[
            dict(el(label="Go", frame=(0, 0, 300, 300)), children=[el(label="Go", frame=(10, 20, 100, 40))]),
            el("low", frame=(0, H - 3, 100, 40))])]
        self.run_flow("- tapOn: Go\n")
        self.assertEqual(self.taps(), [(60, 40)])
        self.fails("- assertVisible:\n    id: low\n", "no element")  # 3 of 40 points are on the screen

    def test_an_element_behind_a_presented_screen_is_neither_visible_nor_gone(self):
        layer = lambda *c: dict(el(frame=(0, 0, W, H)), role="UITransitionView", children=list(c))  # noqa: E731
        self.g.nested = [dict(el(frame=(0, 0, W, H)), children=[layer(el("old")), layer(el("new"))])]
        self.run_flow("- assertVisible:\n    id: new\n")
        self.fails("- assertVisible:\n    id: old\n", "no element")
        self.fails("- assertNotVisible:\n    id: old\n", "still there")

    def test_waits_for_an_element_to_come_and_to_go(self):
        self.g.elements = [el("old")]
        t = threading.Timer(0.25, lambda: setattr(self.g, "elements", [el("new")])); t.start()
        self.run_flow("- assertVisible:\n    id: new\n- assertNotVisible:\n    id: old\n")
        self.fails("- extendedWaitUntil:\n    notVisible:\n      id: new\n    timeout: 200\n", "still there after 200 ms")
        self.run_flow("- tapOn:\n    id: gone\n    optional: true\n")

    def test_another_app_or_process_in_front_fails(self):
        self.g.elements = [el("a")]
        self.run_flow("- launchApp:\n    clearState: true\n- assertVisible:\n    id: a\n")
        self.g.pid = 101
        self.fails("- assertVisible:\n    id: a\n", "process changed")
        self.g.pid, self.g.app = 100, "com.apple.springboard"
        self.fails("- assertNotVisible:\n    id: b\n", "not in front")

    def test_swipe_goes_from_the_element_to_90_percent_of_the_screen(self):
        self.g.elements = [el("sheet", frame=(10, 480, 374, 362))]
        self.run_flow("- swipe:\n    from:\n      id: sheet\n    direction: DOWN\n")
        (swipe,) = [r["params"] for r in self.g.requests if r.get("method") == "input.swipe"]
        self.assertEqual((swipe["from"], swipe["to"], swipe["seconds"]), ([197, 661], [197, H * 0.9], 0.4))
        for bad in ("from:\n      id: sheet\n    direction: UP", "direction: DOWN", "from:\n      id: sheet\n    direction: DOWN\n    duration: 9"):
            with self.subTest(bad), self.assertRaises(vphone.Unsupported):
                self.run_flow(f"- swipe:\n    {bad}\n")

    def test_press_enter_is_the_return_key(self):
        self.run_flow("- pressKey: Enter\n")
        self.assertEqual([r["params"] for r in self.g.requests if r.get("method") == "input.key"], [{"name": "return"}])

    def test_copied_text_decides_a_condition_while_the_flow_runs(self):
        flow = "- copyTextFrom: One|Two\n- runFlow:\n    when:\n      true: ${maestro.copiedText == 'Two'}\n" \
               "    commands:\n      - tapOn:\n          id: b\n"
        for element, taps in ((el("a", "One"), 0), (el("a", "Two"), 1), (el("a", "One", "Two"), 1), (el("a", "Two", "One"), 0)):
            self.g.requests.clear(); self.g.elements = [element, el("b", frame=(0, 300, 100, 40))]
            self.run_flow(flow)
            self.assertEqual(len(self.taps()), taps, element)  # the value comes before the label, as in Maestro
        self.fails("- copyTextFrom: Three\n", "copyTextFrom: no element")
        self.r.copied = None  # nothing was copied yet
        self.run_flow(flow[flow.index("- runFlow"):])
        self.assertEqual(len(self.taps()), 0)

    def test_the_tree_is_not_read_while_the_screen_changes(self):
        self.g.elements, frames = [el("a")], iter(range(5))
        answer = self.g.answer
        self.g.answer = lambda r: {"image": str(next(frames, "still"))} if r["t"] == "screenshot" and answer(r) else answer(r)
        self.run_flow("- assertVisible:\n    id: a\n")
        names = [r.get("method", r["t"]) for r in self.g.requests]
        self.assertGreaterEqual(names.index("ui.tree"), 7, names)  # five changing images, then two equal ones

    def test_a_tree_that_is_not_there_while_apps_change_is_asked_for_again(self):
        self.g.elements, answer = [el("a")], self.g.answer
        for error, tries, ok in ((vphone.CHANGING[1], 3, True), (vphone.CHANGING[1], 10 ** 6, False), ("Other error", 1, False)):
            left = iter(range(tries))

            def reply(r):
                if r.get("method") == "ui.tree" and next(left, None) is not None:
                    raise RuntimeError(error)
                return answer(r)
            self.g.answer = reply
            with self.subTest(error, tries=tries):
                if ok:
                    self.run_flow("- assertVisible:\n    id: a\n")
                else:
                    self.fails("- assertVisible:\n    id: a\n", error)

    def test_a_crash_is_named_and_its_report_saved(self):
        def crash():
            self.g.app = "com.apple.springboard"
            (self.tmp / "r").write_text("report")
            self.g.files = [{"name": n, "path": f"/{n}", "mtime": t, "local": str(self.tmp / "r")}
                            for n, t in (("iosApp-now.ips", time.time() + 1), ("iosApp-old.ips", 1), ("other.ips", time.time() + 1))]
        self.g.elements, self.g.launched = [el("a")], crash
        flow = self.tmp / "f.yaml"
        flow.write_text("appId: ${APP_ID}\nname: x\n---\n- launchApp:\n    stopApp: true\n- assertVisible:\n    id: a\n")
        self.assertEqual(vphone.test("vphone:m", flow, ENV, self.tmp / "out"), 1)
        self.assertEqual([p.name for p in (self.tmp / "out").glob("*.ips")], ["iosApp-now.ips"])

    def test_a_guest_that_is_not_connected_yet_is_asked_again(self):
        self.g.elements, self.g.down = [el("a")], 2
        self.run_flow("- assertVisible:\n    id: a\n")

    def test_a_failure_leaves_evidence(self):
        self.g.elements = [el("a")]
        flow = self.tmp / "f.yaml"
        flow.write_text("appId: ${APP_ID}\n---\n- extendedWaitUntil:\n    visible: b\n    timeout: 100\n")
        self.assertEqual(vphone.test("vphone:m", flow, ENV, self.tmp / "out"), 1)
        self.assertEqual({p.name for p in (self.tmp / "out").iterdir()}, {"failure.png", "tree.json", "ocr.json"})


class AlertTest(GuestCase):
    LAUNCH = "- launchApp:\n    clearState: true\n"
    UNSET = LAUNCH + "    permissions:\n      all: unset\n"

    def up(self, blocks):
        """The alert is up after the launch; a tap on one of its buttons closes it and shows `next`."""
        def tap(x, y):
            if self.g.alert and any(b[0] in ("Allow", "Allow Full Access", "Don't Allow") and (x, y) == b[1:3] for b in blocks):
                self.g.alert, self.g.elements = [], [el("next")]
        self.g.elements, self.g.tap = [el("behind", "Behind")], tap
        self.g.launched = lambda: setattr(self.g, "alert", blocks)

    def test_title_message_and_buttons_are_read_without_the_apps_text(self):
        a = vphone.Alert.read(ocr(READ_ALERT))
        self.assertEqual(a.title, '"Easy Watermark" would like full access to your Photo Library.')
        self.assertEqual([t for t, _ in a.items[2:]], ["Limit Access...", "Allow Full Access", "Don't Allow"])
        self.assertEqual(vphone.Alert.read(ocr(ADD_ALERT)).title, '"Easy Watermark" would like to add to your Photos.')
        self.assertIsNone(vphone.Alert.read(ocr([b for b in ADD_ALERT if b[0] != "Don't Allow"])))

    def test_the_first_run_flow_tells_the_two_photos_alerts_apart_in_both_wordings(self):
        titles = {"read": ("Allow \u201cEasy Watermark\u201d to access your photo library?",  # iOS 27.0, gate logs
                           vphone.Alert.read(ocr(READ_ALERT)).title),                    # iOS 26.6.2
                  "add": ("Allow \u201cEasy Watermark\u201d to add photos and videos to your photo library?",
                          vphone.Alert.read(ocr(ADD_ALERT)).title)}
        commands = vphone.read_flow(vphone.HERE / "flows/ios-first-run.yaml")[1]
        waits = [c["extendedWaitUntil"]["visible"] for c in commands if "extendedWaitUntil" in c]
        read, add = (vphone.Selector(w, ENV, "flow") for w in waits if isinstance(w, str) and "library" in w.lower())
        for name, sel in (("read", read), ("add", add)):
            for alert, both in titles.items():
                for title in both:
                    with self.subTest(pattern=name, title=title):
                        self.assertIs(sel.text_matches(title), name == alert)

    def test_launch_app_grants_photo_access_by_default(self):
        self.up(READ_ALERT)
        self.run_flow(self.LAUNCH + "- extendedWaitUntil:\n    visible:\n      id: next\n    timeout: 9000\n")
        self.assertEqual(self.taps(), [(196, 655)])

    def test_the_time_of_a_wait_starts_again_after_a_grant(self):
        self.up(READ_ALERT)
        close = self.g.tap

        def tap(x, y):
            close(x, y)
            self.g.elements = []
            threading.Timer(3, lambda: setattr(self.g, "elements", [el("next")])).start()
        self.g.tap = tap
        self.run_flow(self.LAUNCH + "- extendedWaitUntil:\n    visible:\n      id: next\n    timeout: 3000\n")

    def test_an_alert_that_stays_up_does_not_wait_for_ever(self):
        self.up(READ_ALERT)
        self.g.tap = lambda x, y: None
        begin = time.time()
        self.fails(self.LAUNCH + "- extendedWaitUntil:\n    visible:\n      id: next\n    timeout: 2000\n", "no element")
        self.assertLess(time.time() - begin, 25)

    def test_with_permissions_unset_only_the_flow_answers(self):
        self.up(ADD_ALERT)
        self.fails(self.UNSET + "- extendedWaitUntil:\n    visible:\n      id: next\n    timeout: 2500\n", "no element")
        self.assertEqual(self.taps(), [])
        self.run_flow("- assertVisible: '.*would like to add to your photos\\.'\n- tapOn: Allow\n- assertVisible:\n    id: next\n")
        self.assertEqual(self.taps(), [(271, 541)])

    def test_text_around_an_alert_is_not_matched(self):
        self.up(ADD_ALERT)
        self.fails(self.UNSET + "- assertVisible: '- Destination: Photos'\n", "no element")
        self.fails("- assertVisible: 'would like to add'\n", "no element")  # the whole title, or nothing

    def test_a_tap_that_an_alert_swallows_fails(self):
        self.up(READ_ALERT)
        self.fails(self.UNSET + "- tapOn: Behind\n", "a system alert was in the way")

    def test_an_alert_that_is_not_about_photos_is_never_granted(self):
        self.up([('"Easy Watermark" would like to find devices.', 190, 419, 251, 24)] + ADD_ALERT[-3:-1])
        self.fails(self.LAUNCH + "- assertVisible: next\n", "unexpected system alert")
        self.assertEqual(self.taps(), [])


def picker(cells, scale):
    """A screenshot of a picker: cells {(x, y, side): (blocks, watermarked, selected)}, sizes in points."""
    w, h = W * scale, H * scale
    px = bytearray(b"\xff" * (w * h * 3))
    for (x0, y0, side), (blocks, marked, selected) in cells.items():
        n = side * scale
        for y in range(n):
            for x in range(n):
                c = blocks[int(y / n * 3) * 4 + int(x / n * 3 + 0.5)]
                if marked and (x + y) % 60 < 6:
                    c = tuple(v // 3 for v in c)
                if selected:
                    c = tuple(int(v + (255 - v) / 4) for v in c)
                i = ((y0 * scale + y) * w + x0 * scale + x) * 3
                px[i:i + 3] = bytes(c)
    return w, h, bytes(px)


class FixtureTest(GuestCase):
    A, B = make_fixture.BLOCKS, make_fixture.BLOCKS[::-1]
    LEFT, MID, RIGHT = (0, 300, 130), (131, 300, 130), (262, 300, 130)

    def show(self, cells):
        self.g.elements = [el("PXGGridLayout-Info", "Photo", frame=(x, y, s, s), traits=vphone.SELECTED if c[2] else 0)
                           for (x, y, s), c in cells.items()]
        image = picker(cells, 3)
        p = mock.patch.object(vphone, "decode", lambda path: image)
        p.start(); self.addCleanup(p.stop)

    def test_each_fixture_is_found_by_its_picture_wherever_it_is(self):
        self.show({self.LEFT: (self.A, True, False), self.MID: (self.B, False, False), self.RIGHT: (self.A, False, False)})
        self.run_flow("- tapOn: '.*2099.*'\n- tapOn: '.*2098.*'\n")
        self.assertEqual(self.taps(), [(327, 365), (196, 365)])

    def test_a_fixture_or_the_button_of_an_alert(self):
        """subflows/pick-ios.yaml waits for whichever comes first."""
        either = "'.*2099.*|Allow Full Access'"
        self.show({self.LEFT: (self.B, False, False)})
        self.fails(f"- assertVisible: {either}\n", "no element")
        self.show({self.LEFT: (self.B, False, False), self.RIGHT: (self.A, False, False)})
        self.run_flow(f"- copyTextFrom: {either}\n")
        self.assertEqual(self.r.copied, vphone.FIXTURE_A)
        self.g.elements, self.g.alert, self.r.grant = [el("behind")], READ_ALERT, False
        self.run_flow(f"- extendedWaitUntil:\n    visible: {either}\n    timeout: 5000\n- copyTextFrom: {either}\n")
        self.assertEqual(self.r.copied, "Allow Full Access")

    def test_a_watermarked_export_is_not_the_fixture(self):
        self.show({self.LEFT: (self.A, True, False), self.MID: (self.A, True, True), self.RIGHT: (self.B, True, False)})
        self.fails("- tapOn: '.*2099.*'\n", "no element")
        self.fails("- tapOn: '.*2098.*'\n", "no element")
        self.assertEqual(self.taps(), [])

    def test_a_selected_fixture_is_still_found(self):
        self.show({self.LEFT: (self.B, False, True), self.MID: (self.A, False, True)})
        self.run_flow("- assertVisible: '.*2099.*'\n- tapOn: '.*2099.*'\n")
        self.assertEqual(self.taps(), [(196, 365)])

    def test_pictures_count_only_in_the_picker_and_only_for_the_two_labels(self):
        self.show({self.LEFT: (self.A, False, False)})
        self.fails("- assertVisible: '.*2097.*'\n", "no element")
        self.g.elements = [el("other", "Photo", frame=(0, 300, 130, 130))]
        self.fails("- assertVisible: '.*2099.*'\n", "no element")


# --- The gate ---------------------------------------------------------------------------------------------------------

# vphone-cli: machines are folders of $VPHONE_LIBRARY_ROOT, a running one has $STUB_DIR/vm-<name>.pid. `vm launch` fails
# the first $STUB_VPHONE_START_FAILS times. `vm create` without --template, or with one that is not on disk, is the
# download that must never happen.
CLI = r'''#!/bin/bash
echo "vphone-cli $*" >> "$STUB_LOG"; L="${VPHONE_LIBRARY_ROOT:?}"; S="${STUB_DIR:?}"; name="$3"; pid="$S/vm-$name.pid"
case "$1 $2" in
  "vm launch") n=$(cat "$S/launch-n" 2>/dev/null || echo 0); echo $((n+1)) > "$S/launch-n"
    [ -f "$pid" ] && { echo "VM '$name' is running"; exit 1; }
    [ "$n" -lt "${STUB_VPHONE_START_FAILS:-0}" ] && { sleep 300 & echo $! > "$pid"; echo "pid $(cat "$pid")"; exit 1; }  # no answer, still up
    "$STUB_PYTHON" -I "$STUB_GUEST" guest "$L/$name/vphone.sock" "$S" > /dev/null 2>&1 & echo $! > "$pid"
    for i in $(seq 100); do [ -S "$L/$name/vphone.sock" ] && break; sleep 0.05; done; echo "pid $(cat "$pid")" ;;
  "vm stop") if [ -f "$pid" ]; then kill "$(cat "$pid")"; rm -f "${S:?}/vm-${name:?}.pid" "${L:?}/${name:?}/vphone.sock"
    else echo "$name: not running"; fi ;;
  "vm snapshot") name="$4"; [ -f "$S/vm-$name.pid" ] && exit 1
    case "$3" in create) mkdir -p "$L/$name/Snapshots/$5" ;; revert) [ -d "$L/$name/Snapshots/$5" ] || exit 1 ;; esac ;;
  "vm template") cat "$S/templates.json" ;;
  "vm create") case "$*" in *"--template 75ad"*"--network none"*) mkdir "$L/$name" ;; *) echo DOWNLOAD >> "$STUB_LOG"; exit 9 ;; esac ;;
  *) exit 9 ;;
esac'''
# xcodebuild -sdk iphoneos: the device app, or a failure with STUB_DEVICE_BUILD_FAILS; everything else is test_verify's stub.
XCODEBUILD = r'''#!/bin/bash
case "$*" in *"-sdk iphoneos "*) echo "xcodebuild $*" >> "$STUB_LOG"; [ -n "$STUB_DEVICE_BUILD_FAILS" ] && exit 65
  a=build/verify/ios-device-derived/Build/Products/Debug-iphoneos/EasyWatermark.app; mkdir -p "$a/Frameworks/Shared.framework"
  echo x > "$a/EasyWatermark"; exit 0 ;; esac
exec "$(dirname "$0")/xcodebuild-sim" "$@"'''
CODESIGN = '#!/bin/bash\necho "codesign $*" >> "$STUB_LOG"; [ -z "$STUB_CODESIGN_FAILS" ]'
HOME_FLOW = "appId: ${APP_ID}\nname: home\n---\n- launchApp:\n    clearState: true\n- extendedWaitUntil:\n" \
            "    visible:\n      id: launchPickImageButton\n    timeout: 300\n"
HOME = {"id": "home", "flow": "e2e/flows/home.yaml", "device": "vphone", "platforms": ["android", "ios"],
        "setup": "e2e/prepare_media.py", "exportCheck": True, "covers": ["pick-to-editor"]}


def guest_process(sock, state):
    """The guest for the gate: the app's first screen (missing on the first $STUB_FLOW_FAILS launches); every launch
    adds an export, and takes as long as $STUB_DIR/hold-vphone exists. The Files app imports a photo as import_photo() expects it."""
    lock = os.open(Path(sock).parent, os.O_RDONLY)  # as the real one, as long as it runs
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    g, state, photos = StubGuest(sock), Path(state), Path(sock).parent / "photos"

    def photo(name, mtime):
        g.files.append({"name": name, "path": f"/{name}", "type": "file", "is_directory": False, "mtime": mtime,
                        "local": str(state / os.environ.get("STUB_VPHONE_EXPORT", "export.jpg"))})

    def launched():
        n = int((state / "flow-n").read_text()) if (state / "flow-n").exists() else 0
        (state / "flow-n").write_text(str(n + 1))
        while (state / "hold-vphone").exists():
            time.sleep(0.05)
        g.elements = [] if n < int(os.environ.get("STUB_FLOW_FAILS", "0")) else [el("launchPickImageButton", "Choose images")]
        photo(f"IMG_1{n}.JPG", time.time())

    def tap(x, y):
        if g.elements and g.elements[0]["label"] == "Share":
            g.elements, g.alert = [], [("Save Image", 100, 700, 60, 15)]
        elif g.alert:
            g.alert = []
            photo(f"IMG_000{len(g.files) + 1}.JPG", 1); photos.write_text(str(len(g.files)))
    g.launched, g.tap, g.opened = launched, tap, lambda: setattr(g, "elements", [el(label="Share")])
    for i in range(int(photos.read_text()) if photos.exists() else 0):
        photo(f"IMG_000{i + 1}.JPG", 1)
    signal.pthread_sigmask(signal.SIG_BLOCK, [signal.SIGTERM])
    signal.sigwait([signal.SIGTERM])


# On the simulator only: beside HOME in the iOS lane.
PLAIN = {"id": "plain", "flow": "e2e/flows/cold-launch.yaml", "platforms": ["android", "ios"], "exportCheck": False, "covers": []}


class GateTest(unittest.TestCase):
    """scripts/verify.sh with vphone entries, in test_verify.py's repo (its helpers, not its tests)."""
    BUILDS, DEVICE_USE = test_verify.VerifyTest.BUILDS, test_verify.VerifyTest.DEVICE_USE
    journeys, write_baseline, write_results, git, change, verify, calls, check, held, is_free, start, until = (
        getattr(test_verify.VerifyTest, n)
        for n in ("journeys", "write_baseline", "write_results", "git", "change", "verify", "calls", "check", "held", "is_free",
                  "start", "until"))

    def setUp(self):
        test_verify.VerifyTest.setUp(self)
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.library = Path(tempfile.mkdtemp(prefix="vp", dir="/tmp"))
        self.addCleanup(shutil.rmtree, self.library, ignore_errors=True)
        self.addCleanup(self.kill)
        self.machine = f"test-{self.library.name}"
        self.cli = self.tmp / "home/.local/share/vphone/9.8.7/VPhone.bundle/Contents/MacOS/vphone-cli"
        bin_ = self.stub / "bin"
        (bin_ / "xcodebuild").rename(bin_ / "xcodebuild-sim")
        for p, body in ((self.cli, CLI), (bin_ / "xcodebuild", XCODEBUILD), (bin_ / "codesign", CODESIGN)):
            p.parent.mkdir(parents=True, exist_ok=True); p.write_text(body + "\n"); p.chmod(0o755)
        self.templates([])
        (self.library / self.machine / "Snapshots/photos").mkdir(parents=True)
        (self.library / self.machine / "photos").write_text("2")
        (self.library / self.machine / "restore-info.json").write_text('{"ios": {"version": "26.6.2", "build": "23G90"}}')
        self.lock = f"vphone-{self.machine}"
        self.env.update(VPHONE_LIBRARY_ROOT=str(self.library), VERIFY_VPHONE_MACHINE=self.machine, VERIFY_VPHONE_TIMEOUT="30",
                        STUB_PYTHON=sys.executable, STUB_GUEST=str(REPO / "e2e/test_vphone.py"))
        (self.repo / "e2e/flows/home.yaml").write_text(HOME_FLOW)
        self.journeys([HOME])
        self.git("add", "-A"); self.git("commit", "-qm", "home"); self.git("branch", "-f", "master")
        self.change("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/X.kt")

    def kill(self):
        for p in self.stub.glob("vm-*.pid"):
            try:
                os.kill(int(p.read_text()), signal.SIGKILL)
            except OSError:
                pass

    def ios(self, *args, **env):
        return self.verify("--platform", "ios", *args, **env)

    def templates(self, ids):
        (self.stub / "templates.json").write_text(json.dumps({"building": [], "templates": [
            {"id": i, "frozenAt": "2026-12-26T10:17:35Z", "key": {"Device": "iPhone17,3"}} for i in ids]}))

    def launches(self):
        return self.calls().count("vphone-cli vm launch")

    def names(self):
        """The iOS device checks that this run reports."""
        return [c["name"] for c in self.report["checks"] if c["layer"] == "L2" and not c["name"].endswith("@android")]

    def assert_stopped(self):
        self.assertEqual(list(self.stub.glob("vm-*.pid")), [])
        self.assertNotIn("DOWNLOAD", self.calls())

    def assert_fell_back(self, why, launches=0):
        self.ios()
        c = self.check("journey home@ios")
        self.assertEqual((c["status"], c["device"]), ("pass", "NEW-SIM"), self.out)
        self.assertIn(why, c["fallback"]); self.assertIn(why, self.report["vphone"]["unavailable"])
        self.assertIn("instead of vphone: " + c["fallback"], self.out)
        self.assertEqual((self.names(), self.launches()), (["journey home@ios"], launches))
        self.assert_stopped()
        self.assert_builds_come_first()

    def assert_builds_come_first(self):
        calls = self.calls()
        builds, uses = ([m.start() for m in re.finditer(r, calls, re.M)] for r in (
            self.BUILDS + r"|^codesign .*$", self.DEVICE_USE + r"|^vphone-cli vm (?:launch|snapshot|create) .*$"))
        self.assertLess(max(builds), min(uses), calls)

    def hold(self, *devices):
        """Every flow on these devices runs until release(device); "vphone" is the machine."""
        for d in devices:
            (self.stub / f"hold-{d}").touch()

    def release(self, device):
        (self.stub / f"hold-{device}").unlink()

    def in_flow(self, device):
        """A flow is running there."""
        return (self.stub / "flow-n").exists() if device == "vphone" else f"maestro --device {device}" in self.calls()

    def is_up(self):
        return bool(list(self.stub.glob("vm-*.pid")))

    # --- the iOS lane: vphone, then the simulator ---------------------------------------------------------
    def test_the_ios_lane_gives_vphone_back_before_it_takes_the_simulator(self):
        self.journeys([PLAIN, HOME])
        self.hold("vphone", "NEW-SIM")
        p = self.start("--tier", "release", "--platform", "ios")
        self.until(lambda: self.in_flow("vphone"))
        self.assertEqual(json.loads((self.locks / f"{self.lock}.lock").read_text())["pid"], p.pid)
        self.assertFalse(self.is_free(self.lock)); self.assertTrue(self.is_free("ios")); self.assertTrue(self.is_up())
        self.assertNotIn("simctl boot", self.calls())
        self.release("vphone")
        self.until(lambda: self.in_flow("NEW-SIM"))
        self.assertTrue(self.is_free(self.lock)); self.assertFalse(self.is_free("ios")); self.assertFalse(self.is_up())
        self.release("NEW-SIM")
        self.assertIn(p.wait(60), (0, 2), p.text())
        self.assertLess(self.calls().index("vphone-cli vm stop"), self.calls().index("simctl boot"))
        self.assertTrue(self.is_free("ios")); self.assert_builds_come_first()
        self.report = json.loads((self.repo / "build/verify/latest.json").read_text())
        self.assertEqual(self.names(), ["journey home@vphone", "journey plain@ios", "journey home@ios"])

    def test_vphone_runs_beside_the_android_lane_after_every_build(self):
        self.journeys([PLAIN, HOME])
        self.change("build.gradle.kts")
        self.hold("vphone", "emulator-5584")
        p = self.start()
        self.until(lambda: self.in_flow("vphone") and self.in_flow("emulator-5584"))  # neither can end: they overlap
        self.assertFalse(self.is_free(self.lock)); self.assertFalse(self.is_free("android")); self.assertTrue(self.is_free("ios"))
        self.assertEqual(self.calls().count("-sdk iphoneos "), 1)
        self.release("vphone")
        self.until(lambda: "simctl shutdown NEW-SIM" in self.calls() and self.is_free("ios"))  # the whole iOS lane
        self.assertFalse(self.is_free("android"))
        self.release("emulator-5584")
        p.wait(60)
        self.report = json.loads((self.repo / "build/verify/latest.json").read_text())
        ran = {c["name"]: c["status"] for c in self.report["checks"] if c.get("journey")}
        self.assertEqual(ran, dict.fromkeys(["journey plain@android", "journey home@android", "journey home@vphone",
                                             "journey plain@ios"], "pass"), p.text())
        self.assert_builds_come_first(); self.assert_stopped()

    def test_a_run_waits_for_the_machine_and_then_falls_back(self):
        why = f"{self.lock} device lock not free after 1 s, {test_verify.HELD}"
        self.env["VERIFY_DEVICE_WAIT"] = "1"
        with self.held(self.lock):
            self.assert_fell_back(why)
        self.assertNotIn("vphone-cli", self.calls())
        self.assertIn(f"verify: waiting for the {self.lock} device lock, {test_verify.HELD}; waited 0 s of 1 s", self.out)
        self.assertEqual([w["lock"] for w in self.report["device_waits"]], [self.lock])

    def test_a_run_uses_the_machine_once_the_run_before_it_has_finished(self):
        shutil.rmtree(self.library / self.machine); self.templates(["75ad2f4d2440"])  # the other run makes it
        with self.held(self.lock):
            p = self.start("--platform", "ios")
            self.until(lambda: f"waiting for the {self.lock} device lock" in p.text())
            (self.library / self.machine / "Snapshots/photos").mkdir(parents=True)
            (self.library / self.machine / "photos").write_text("2")
        p.wait(60)
        self.report = json.loads((self.repo / "build/verify/latest.json").read_text())
        self.assertEqual(self.check("journey home@vphone")["status"], "pass", p.text())
        self.assertNotIn("vm create", self.calls()); self.assert_stopped()

    def test_a_signal_during_a_vphone_step_stops_every_device(self):
        self.journeys([PLAIN, HOME])
        self.change("build.gradle.kts")
        # In a flow (a process of its own), and while this process waits for the guest: it unlocks, it installs the app.
        for hangs in (None, "screen.unlock", "apps.install"):
            with self.subTest(hangs=hangs):
                for f in ("calls.log", "flow-n", "pids", "devices.log"):
                    (self.stub / f).unlink(missing_ok=True)
                self.hold("emulator-5584", "vphone")
                p = self.start(**{"STUB_GUEST_HANGS": hangs} if hangs else {})
                self.until(lambda: self.in_flow("emulator-5584") and (self.is_up() if hangs else self.in_flow("vphone")))
                if hangs:
                    time.sleep(1)  # into the request
                begin = time.time()
                p.send_signal(signal.SIGTERM)
                self.assertEqual(p.wait(30), 143, p.text())
                self.assertLess(time.time() - begin, 20)
                self.assert_stopped(); self.assertIn("vphone-cli vm stop", self.calls())
                self.assertIn("emulator-5584 kill", (self.stub / "devices.log").read_text())
                for lock in (self.lock, "android", "ios"):
                    self.assertTrue(self.is_free(lock), lock)
                self.assertNotIn("simctl boot", self.calls()); self.assertNotIn("VERDICT", p.text())

    def test_change_tier_runs_the_entry_on_vphone_and_boots_no_simulator(self):
        self.ios(STUB_NO_SIM="1")
        c = self.check("journey home@vphone")
        self.assertEqual((c["layer"], c["status"], c["attempts"], c["device"]), ("L2", "pass", 1, f"vphone:{self.machine}"), self.out)
        self.assertEqual(self.names(), ["journey home@vphone"])
        self.assertEqual(self.report["vphone"], {"version": "9.8.7", "ios": "26.6.2 (23G90)", "unavailable": None})
        self.assertIn("- vphone: 9.8.7, iOS 26.6.2 (23G90)", self.out)
        log = (self.repo / c["log"]).read_text()
        self.assertIn("FLOW PASS", log); self.assertIn("EXPORT CHECK PASS: 1 watermarked", log)
        calls = self.calls()
        for absent in ("simctl boot", "simctl install", "maestro"):
            self.assertNotIn(absent, calls)
        # The simulator's app too: the lane cannot build it when vphone does not start.
        self.assertEqual((calls.count("-sdk iphoneos "), calls.count("-sdk iphonesimulator "), self.launches()), (1, 1, 1))
        self.assertLess(calls.index("snapshot revert"), calls.index("vm launch"))
        self.assertRegex(calls, r"codesign -f -s - \S+Shared.framework\ncodesign -f -s - --entitlements \S+ \S+EasyWatermark.app\n")
        self.assert_stopped()

    def test_a_pass_on_vphone_covers_ios_edges(self):
        edges = re.findall(r"^  - id: (\S+)", (self.repo / "docs/testmap/map.yaml").read_text(), re.M)
        self.journeys([dict(HOME, covers=edges)])
        self.change("shared/src/iosMain/kotlin/X.kt")
        self.ios()
        used = {h["iosApp"] for h in self.report["edge_coverage"].values() if "iosApp" in h}
        self.assertEqual(used, {"journey home"}, self.out)

    def test_quick_tier_does_not_use_vphone(self):
        self.assertEqual(self.verify("--tier", "quick"), 2, self.out)
        self.assertTrue(any(u.startswith("journey home@ios: not run in --tier quick") for u in self.report["uncovered"]))
        self.assertNotIn("vphone-cli", self.calls())

    def test_skip_device_and_other_platforms_do_not_use_vphone(self):
        self.ios("--skip-device")
        self.assertIn("journey home@ios: --skip-device", self.report["uncovered"])
        self.verify("--platform", "android")
        self.assertNotIn("vphone-cli", self.calls())

    def test_release_tier_runs_the_entry_on_vphone_and_on_the_simulator(self):
        self.ios("--all")
        self.assertEqual((self.check("journey home@vphone")["status"], self.check("journey home@ios")["device"]), ("pass", "NEW-SIM"))
        self.assertNotIn("fallback", self.check("journey home@ios"))
        self.assert_stopped()

    def test_not_installed_falls_back(self):
        shutil.rmtree(self.tmp / "home/.local")
        self.assert_fell_back("vphone is not installed (the gate never downloads it)")
        self.assertNotIn("-sdk iphoneos ", self.calls())

    def test_no_machine_and_no_template_falls_back(self):
        shutil.rmtree(self.library / self.machine)
        self.assert_fell_back("no template on disk (the gate never downloads it)")

    def test_a_machine_in_use_falls_back_and_is_left_alone(self):
        subprocess.run([str(self.cli), "vm", "launch", self.machine], env=self.env, check=True, capture_output=True)
        (self.stub / "calls.log").unlink()
        self.ios()
        self.assertIn("is in use", self.check("journey home@ios")["fallback"])
        self.assertNotIn("vphone-cli", self.calls())
        os.kill(int((self.stub / f"vm-{self.machine}.pid").read_text()), 0)  # still running

    def test_a_machine_that_is_coming_up_falls_back_and_is_left_alone(self):
        fd = os.open(self.library / self.machine, os.O_RDONLY)  # vphone-cli's launch lock; no process, no socket yet
        self.addCleanup(os.close, fd)
        fcntl.flock(fd, fcntl.LOCK_EX)
        self.ios()
        self.assertIn("is in use", self.check("journey home@ios")["fallback"])
        self.assertNotIn("vphone-cli", self.calls())

    def test_start_is_retried_once(self):
        self.ios(STUB_VPHONE_START_FAILS="1")
        self.assertEqual((self.check("journey home@vphone")["status"], self.launches()), ("pass", 2))

    def test_a_second_failed_start_falls_back(self):
        self.env["STUB_VPHONE_START_FAILS"] = "2"
        self.assert_fell_back("it did not boot, twice", launches=2)

    def test_a_missing_machine_is_cloned_from_the_template_on_disk_and_seeded(self):
        shutil.rmtree(self.library / self.machine)
        (self.library / "someone-else").mkdir()
        self.templates(["75ad2f4d2440"])
        self.ios()
        self.assertEqual(self.check("journey home@vphone")["status"], "pass", self.out)
        calls = self.calls()
        self.assertIn(f"vm create {self.machine} --template 75ad2f4d2440", calls); self.assertIn("snapshot create", calls)
        self.assertEqual((self.library / self.machine / "photos").read_text(), "2")
        self.assertNotIn("someone-else", calls)
        self.assert_stopped()

    def test_one_retry_from_the_snapshot_then_a_failure_is_final(self):
        self.ios(STUB_FLOW_FAILS="1")
        c = self.check("journey home@vphone")
        self.assertEqual((c["status"], c["attempts"], self.report["flaky"], self.launches()),
                         ("flaky", 2, ["journey home@vphone"], 2), self.out)
        (self.stub / "flow-n").unlink()
        self.assertEqual(self.ios(STUB_FLOW_FAILS="2"), 1, self.out)
        self.assertEqual((self.check("journey home@vphone")["status"], self.names()), ("fail", ["journey home@vphone"]))
        self.assertNotIn("simctl boot", self.calls())
        self.assert_stopped()

    def test_an_export_without_a_watermark_fails(self):
        self.assertEqual(self.ios(STUB_VPHONE_EXPORT="plain.jpg"), 1, self.out)
        self.assertIn("no watermark", (self.repo / self.check("journey home@vphone")["log"]).read_text())

    def test_a_failed_device_build_fails_and_is_not_replaced_by_the_simulator(self):
        self.assertEqual(self.ios(STUB_DEVICE_BUILD_FAILS="1"), 1, self.out)
        self.assertEqual((self.check("build vphone")["status"], self.names()), ("fail", ["journey home@vphone"]))
        self.assertEqual((self.check("journey home@vphone")["status"], self.launches()), ("not-run", 0))
        self.assertNotIn("simctl create", self.calls())

    def test_what_vphone_settles_is_not_settled_for_android(self):
        self.assertEqual(self.verify(STUB_DEVICE_BUILD_FAILS="1"), 1, self.out)
        self.assertEqual([self.check(f"journey home@{on}")["status"] for on in ("android", "vphone")], ["pass", "not-run"])

    def test_a_failed_signature_fails_with_and_without_a_build(self):
        for args in ((), ("--skip-build",)):
            with self.subTest(args):
                self.assertEqual(self.ios(*args, STUB_CODESIGN_FAILS="1"), 1, self.out)
                self.assertEqual([c["status"] for c in self.report["checks"] if c["name"] == "build vphone"], ["fail"])
                self.assertEqual((self.check("journey home@vphone")["status"], self.launches()), ("not-run", 0))

    def test_skip_build_without_a_built_app_is_not_run(self):
        self.assertEqual(self.ios("--skip-build"), 2, self.out)
        self.assertEqual(self.check("build vphone")["status"], "not-run")

    def test_the_device_build_takes_the_gradle_lock(self):
        self.ios(VERIFY_GRADLE_LOCK=str(self.tmp / "lock"))
        self.assertRegex(self.calls(), r"lockf \S+/lock xcodebuild\nxcodebuild .*-sdk iphoneos ")

    def test_run_journey_repeats_on_vphone(self):
        ipa = self.repo / "build/verify/vphone/EasyWatermark.ipa"
        ipa.parent.mkdir(parents=True); ipa.write_text("x")
        cmd = [sys.executable, "-I", "e2e/run_journey.py", "home", "ios", "vphone", "--times", "3"]
        run = lambda **env: subprocess.run(cmd, cwd=self.repo, env=dict(self.env, **env), capture_output=True, text=True)  # noqa: E731
        with self.held(self.lock):
            r = run(VERIFY_DEVICE_WAIT="0")
        self.assertEqual((r.returncode, self.launches()), (1, 0)); self.assertIn("device lock not free after 0 s", r.stderr)
        r = run()
        self.assertEqual((r.returncode, r.stdout.count(": pass "), self.launches()), (0, 3, 1), r.stdout + r.stderr)
        self.assert_stopped(); self.assertTrue(self.is_free(self.lock))
        self.hold("vphone"); (self.stub / "flow-n").unlink()
        p = subprocess.Popen(cmd, cwd=self.repo, env=self.env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.until(lambda: self.in_flow("vphone"))
        p.send_signal(signal.SIGTERM)
        self.assertEqual(p.wait(30), 143)
        self.assert_stopped(); self.assertTrue(self.is_free(self.lock))


class MachineTest(unittest.TestCase):
    """Whose machine it is, and which app is on it: in this process, `vm` and the guest replaced."""

    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp)
        self.folder = self.tmp / "machines/m"
        (self.folder / "Snapshots/photos").mkdir(parents=True)
        self.calls, self.held, self.pushed = [], [], []
        env = {"VPHONE_LIBRARY_ROOT": str(self.tmp / "machines")}
        for p in (mock.patch.dict(os.environ, env), mock.patch.object(vphone, "vm", self.vm),
                  mock.patch.object(vphone, "cli", lambda: "/x/vphone/9.8.7/vphone-cli"), mock.patch.object(vphone, "Guest", self.guest),
                  mock.patch.object(vphone, "INSTALLED", self.tmp / "installed")):
            p.start(); self.addCleanup(p.stop)
        self.addCleanup(lambda: [os.close(fd) for fd in self.held])
        self.on, self.log = {}, self.tmp / "log"
        self.log.write_text("pid 1\n")  # of an earlier start
        self.phone = vphone.Vphone(self.log, "m")

    def vm(self, *args, log=None, timeout=0):
        self.calls.append(" ".join(map(str, args[:2])))
        return self.on.get(args[0], lambda: 0)(), ""

    def guest(self, machine):
        g = mock.Mock()
        g.rpc.return_value, g.call.return_value = {"locked": False}, {"ok": False}
        g.ask.side_effect = lambda r: self.pushed.append(Path(r["local"]).read_text())
        return g

    def someone_starts_it(self):
        self.held.append(os.open(self.folder, os.O_RDONLY))
        fcntl.flock(self.held[-1], fcntl.LOCK_EX | fcntl.LOCK_NB)
        return 1

    def test_started_by_someone_after_the_check(self):
        self.assertIsNone(self.phone.check())
        self.someone_starts_it()
        self.assertIn("is in use", self.phone.start())
        self.phone.stop()
        self.assertEqual(self.calls, [])

    def test_a_launch_that_is_refused_stops_nothing(self):
        self.on["launch"] = self.someone_starts_it
        self.assertIn("is in use", self.phone.start())
        self.phone.stop()
        self.assertEqual(self.calls, ["snapshot revert", "launch m"])

    def test_nobody_can_start_it_during_the_revert(self):
        self.on["snapshot"] = lambda: self.assertRaises(BlockingIOError, self.someone_starts_it) and 0
        self.assertIsNone(self.phone.start())
        self.assertTrue(self.phone.started)

    def test_a_launch_that_gets_no_answer_is_ours_to_stop(self):
        self.on["launch"] = lambda: self.log.write_text(self.log.read_text() + "pid 7\nvphoned did not answer\n") and 1
        self.assertIn("it did not boot, twice", self.phone.start())
        self.assertEqual(self.calls, ["snapshot revert", "launch m", "stop m"] * 2)

    def test_every_reset_brings_back_the_app_that_was_installed(self):
        ipa = self.tmp / "app.ipa"
        ipa.write_text("this run")
        self.assertIsNone(self.phone.install(ipa))
        ipa.write_text("another build")
        self.assertIsNone(vphone.reset("vphone:m"))
        ipa.unlink()
        self.assertIsNone(vphone.reset("vphone:m"))
        self.assertEqual(self.pushed, ["this run"] * 3)
        self.assertNotIn(vphone.IPA.parent, (INSTALLED, *INSTALLED.parents))  # package() deletes that folder


if __name__ == "__main__":
    if sys.argv[1:2] == ["guest"]:
        guest_process(*sys.argv[2:])
    else:
        unittest.main()
