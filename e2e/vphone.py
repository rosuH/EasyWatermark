#!/usr/bin/env python3
"""The gate's virtual iPhone (ADR-0053): the machine `ewm-verify`, and an executor for our Maestro flows on it.

usage: vphone.py test <device> -e APP_ID=<id> [-e K=V ..] --test-output-dir <dir> <flow.yaml>   one flow; exit 0 / 1
       vphone.py check [<flow.yaml> ..]     can the gate use vphone here; do these flows parse and are they supported
       vphone.py build                      the device build, signed ad hoc: build/verify/vphone/EasyWatermark.ipa
A device is named "vphone:<machine>". verify.py and run_journey.py lock, start and stop it (class Vphone).

Maestro cannot drive a physical iPhone, which is what the guest looks like, so `Runner` runs the same flow files over
the machine's socket. Its rules are those of Maestro 2.14 (Orchestra.kt, Filters.kt, ViewHierarchy.kt, IOSDriver.kt):
  - text and id are regular expressions for the WHOLE string, ignoring case, `.` also matching a newline; text is the
    label or the value, also tried with newlines as spaces; id also without its "prefix/"; the deepest match counts;
    an element that shows less than 10% of itself is not there;
  - every wait is counted from the end of the last action: 17 s for tapOn and assertVisible, 7 s with `optional` and
    for `when: visible`, `timeout` for extendedWaitUntil; "not visible" waits for the element to go;
  - before and after an action the screen gets up to 3 s to come to rest; launchApp grants photo access unless the
    flow says `permissions: {all: unset}`.
Commands and options: see COMMANDS. Everything else, also inside a subflow, raises before the flow starts; only what
runs `when: platform: Android` is left out. It adds three checks: the app must be the one in front, with the process
that launchApp started, and a tap that changes nothing while a system alert is up is a failure.

What the element tree does not show is found on the screen, never by a fixed position:
  - a fixture photo in the system picker. Its cells carry no date, so `.*2099.*` / `.*2098.*` look for the thumbnail
    whose colour blocks are the fixture's (thumbnail_is). No match is "not visible".
  - a system permission alert, by text recognition: it is up when "Don't Allow" and "Allow" / "Allow Full Access" are
    read. Its title, message and buttons are then what a text selector can match; other text on the screen never is.
    When launchApp granted access the executor answers a Photos alert with Allow; otherwise only the flow taps it.
"""
import fcntl, glob, json, os, plistlib, re, shutil, signal, socket, sys, time
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ in e2e/
HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE / "fixtures")]  # python3 -I does not add the script dir
from check_export import decode  # noqa: E402
from make_fixture import BLOCKS  # noqa: E402
from verify_lib import APP_IDS, ROOT, Stopped, locked, pause, sh, stopping  # noqa: E402

MACHINE, SNAPSHOT = "ewm-verify", "photos"
PREFIX = "vphone:"
APP = APP_IDS["ios"]
GUEST_IPA, DCIM = "/private/var/mobile/ewm-verify/EasyWatermark.ipa", "/private/var/mobile/Media/DCIM"
CRASHES = "/private/var/mobile/Library/Logs/CrashReporter"
DERIVED, IPA = "build/verify/ios-device-derived", ROOT / "build/verify/vphone/EasyWatermark.ipa"
INSTALLED = ROOT / "build/verify/vphone-installed"  # <machine>.ipa: what install() took, for every reset of that run
NEVER = "the gate never downloads it"


class FlowError(Exception):
    """A step failed: the journey's verdict."""


class Unsupported(Exception):
    """The flow uses something the executor does not implement: raised before the flow starts."""


# --- Flow files -------------------------------------------------------------------------------------------------------
# PyYAML is not part of Python and the gate runs whatever `python3` is first on PATH, so this reads the YAML subset that
# the flows are written in and refuses the rest. test_vphone.py compares it with PyYAML on every flow, where installed.

ESCAPES = {'"': '"', "\\": "\\", "/": "/", "n": "\n", "t": "\t"}


def yaml_scalar(s, where):
    if s[0] == '"':
        m = re.fullmatch(r'"((?:[^"\\]|\\.)*)"\s*(?:#.*)?', s)
        if not m or any(c not in ESCAPES for c in re.findall(r"\\(.)", m[1])):
            raise Unsupported(f"{where}: cannot read the string {s}")
        return re.sub(r"\\(.)", lambda e: ESCAPES[e[1]], m[1])
    if s[0] == "'":
        m = re.fullmatch(r"'((?:[^']|'')*)'\s*(?:#.*)?", s)
        if not m:
            raise Unsupported(f"{where}: cannot read the string {s}")
        return m[1].replace("''", "'")
    s = re.split(r"\s#", s)[0].rstrip()
    if s[0] in "[]{}&*!|>%@`," or re.search(r":(\s|$)", s):
        raise Unsupported(f"{where}: YAML syntax outside the supported subset: {s}")
    if s in ("true", "false"):
        return s == "true"
    if re.fullmatch(r"\d+", s):
        return int(s)
    if re.fullmatch(r"(?i)~|null|yes|no|on|off|true|false|[-+.\d][\d_.:eExXa-f+-]*", s):
        raise Unsupported(f"{where}: quote the ambiguous scalar {s}")
    return s


KEY = re.compile(r"([A-Za-z_][\w.-]*):(?:\s+(.*))?$")


def yaml_block(lines, i, indent):
    """The mapping or sequence whose lines start at column `indent`, from lines[i]. Returns (value, next index)."""
    out, seq = None, lines[i][1].startswith("-")
    while i < len(lines) and lines[i][0] == indent:
        _, text, where = lines[i]
        if seq:
            m = re.match(r"-\s+(?=\S)", text)
            if not m:
                raise Unsupported(f"{where}: expected '- item': {text}")
            out = [] if out is None else out
            if KEY.match(text[m.end():]):  # "- key: ..." opens a mapping at the key's column
                lines[i] = (indent + m.end(), text[m.end():], where)
                value, i = yaml_block(lines, i, indent + m.end())
            else:
                value, i = yaml_scalar(text[m.end():], where), i + 1
            out.append(value)
            continue
        m = KEY.match(text)
        if not m:
            raise Unsupported(f"{where}: expected 'key: value': {text}")
        out = {} if out is None else out
        if m[1] in out:
            raise Unsupported(f"{where}: duplicate key {m[1]}")
        i += 1
        if m[2] and not m[2].startswith("#"):
            out[m[1]] = yaml_scalar(m[2], where)
        elif i < len(lines) and (lines[i][0] > indent or lines[i][0] == indent and lines[i][1].startswith("- ")):
            out[m[1]], i = yaml_block(lines, i, lines[i][0])
        else:
            raise Unsupported(f"{where}: key {m[1]} has no value")
    if i < len(lines) and lines[i][0] > indent:
        raise Unsupported(f"{lines[i][2]}: unexpected indentation: {lines[i][1]}")
    return out, i


def read_flow(path):
    """(config mapping, command list) of a Maestro flow file."""
    docs = [[]]
    for n, raw in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        if raw.rstrip() == "---":
            docs.append([])
        elif raw.strip() and not raw.lstrip().startswith("#"):
            if "\t" in raw[:len(raw) - len(raw.lstrip())]:
                raise Unsupported(f"{Path(path).name}:{n}: tab indentation")
            docs[-1].append((len(raw) - len(raw.lstrip()), raw.strip(), f"{Path(path).name}:{n}"))
    out = []
    for doc in docs:
        value, end = yaml_block(doc, 0, doc[0][0]) if doc else (None, 0)
        if end != len(doc):
            raise Unsupported(f"{doc[end][2]}: unexpected indentation: {doc[end][1]}")
        out.append(value)
    if len(out) != 2 or not isinstance(out[0], dict) or not isinstance(out[1], list):
        raise Unsupported(f"{Path(path).name}: expected a config mapping, '---' and a list of commands")
    return out


def expand(value, env, where):
    """${NAME} and ${NAME == 'text'}: the JavaScript our flows use. An unset NAME equals nothing, and cannot be inserted."""
    def one(m):
        e = re.fullmatch(r"\s*(\w+)\s*(?:==\s*'([^']*)')?\s*", m[1])
        if not e:
            raise Unsupported(f"{where}: unsupported expression ${{{m[1]}}}")
        if e[2] is not None:
            return "true" if env.get(e[1]) == e[2] else "false"
        if e[1] not in env:
            raise Unsupported(f"{where}: ${{{e[1]}}} is not set")
        return env[e[1]]
    return re.sub(r"\$\{([^}]*)\}", one, value) if isinstance(value, str) else value


# command -> its options, and the type of each. A string instead of the mapping is a text selector (inputText: the text).
SELECTOR = {"text": str, "id": str, "enabled": bool, "selected": bool}
COMMANDS = {
    "launchApp": {"clearState": bool, "stopApp": bool, "permissions": dict},
    "tapOn": dict(SELECTOR, optional=bool), "assertVisible": dict(SELECTOR, optional=bool),
    "assertNotVisible": dict(SELECTOR, optional=bool),
    "extendedWaitUntil": {"visible": object, "notVisible": object, "timeout": int, "optional": bool},
    "scrollUntilVisible": {"element": object, "direction": str, "timeout": int, "optional": bool},
    "swipe": {"from": dict, "direction": str},
    "inputText": {}, "pressKey": {},
    "copyTextFrom": dict(SELECTOR, optional=bool),
    "runFlow": {"file": str, "commands": list, "when": dict, "env": dict},
}
WHEN = {"platform": str, "visible": object, "true": object}
COPIED = re.compile(r"\$\{\s*maestro\.copiedText\s*==\s*'([^']*)'\s*\}")  # known only while the flow runs
FIXTURE_A, FIXTURE_B = "ewm-e2e-fixture.jpg", "ewm-e2e-fixture-b.jpg"
YEARS = {"2099": FIXTURE_A, "2098": FIXTURE_B}  # the picker's label on the simulator


class Selector:
    def __init__(self, spec, env, where):
        spec = {"text": spec} if isinstance(spec, str) else spec
        options(spec, SELECTOR, where)
        self.text, self.id = (expand(spec.get(k), env, where) for k in ("text", "id"))
        self.state = {k: spec[k] for k in ("enabled", "selected") if k in spec}
        if self.text is None and self.id is None:
            raise Unsupported(f"{where}: a selector needs text or id")
        try:
            self.text_re, self.id_re = (re.compile(p, re.I | re.S | re.M) if p is not None else None
                                        for p in (self.text, self.id))
        except re.error as e:
            raise Unsupported(f"{where}: bad regular expression: {e}")
        self.fixture = next((f for y, f in YEARS.items() if f".*{y}.*" in (self.text or "").split("|")), None)
        # Can an alert's text match, so that wait() looks for one at once? Not a selector for a photo and nothing else.
        self.alert_text = self.text is not None and self.id is None and not (self.fixture and "|" not in self.text)

    def __str__(self):
        return ", ".join([f"{k} {v!r}" for k, v in (("text", self.text), ("id", self.id)) if v is not None]
                         + [f"{k}={v}" for k, v in self.state.items()])

    def text_matches(self, value):
        return any(self.text_re.fullmatch(v) or v == self.text for v in {value, value.replace("\n", " ")})

    def matches(self, node):
        return ((self.text is None or any(self.text_matches(v) for v in (node["label"], node["value"])))
                and (self.id is None or any(self.id_re.fullmatch(v) for v in {node["id"], node["id"].rpartition("/")[2]}))
                and all(node[k] is v for k, v in self.state.items()))  # None (state unknown) matches neither


def options(spec, allowed, where):
    if not isinstance(spec, dict):
        raise Unsupported(f"{where}: expected options, got {spec!r}")
    for k, v in spec.items():
        if k not in allowed:
            raise Unsupported(f"{where}: unsupported option {k}")
        if allowed[k] is not object and type(v) is not allowed[k]:
            raise Unsupported(f"{where}: {k} must be {allowed[k].__name__}, got {v!r}")


def compile_flow(path, env):
    """The flow and its subflows as a list of steps (command, options), after checking every command and option."""
    path = Path(path)
    config, commands = read_flow(path)
    options(config, {"appId": str, "name": str}, path.name)
    if expand(config.get("appId"), env, path.name) != env.get("APP_ID"):
        raise Unsupported(f"{path.name}: appId must be ${{APP_ID}}")
    return compile_commands(commands, env, path)


def compile_commands(commands, env, path):
    steps = []
    for n, item in enumerate(commands, 1):
        name, spec = next(iter(item.items())) if isinstance(item, dict) and len(item) == 1 else (item, None)
        where = f"{path.name}: command {n} ({name})"
        if not isinstance(name, str) or name not in COMMANDS or spec is None:
            raise Unsupported(f"{where}: unsupported command")
        if name == "inputText":
            if not isinstance(spec, str):
                raise Unsupported(f"{where}: expected a string")
            text = expand(spec, env, where)
            if not text.isascii():
                raise Unsupported(f"{where}: only ASCII text can be typed")
            steps.append((name, {"text": text}))
            continue
        if name == "pressKey":
            if spec != "Enter":
                raise Unsupported(f"{where}: only Enter is supported")
            steps.append((name, {}))
            continue
        if isinstance(spec, str):
            if name in ("launchApp", "extendedWaitUntil", "scrollUntilVisible", "swipe"):
                raise Unsupported(f"{where}: expected options")
            spec = {"file": spec} if name == "runFlow" else {"text": spec}
        options(spec, COMMANDS[name], where)
        if name == "runFlow":
            steps += compile_run_flow(spec, env, path, where)
            continue
        opts = {"optional": spec.get("optional", False)}
        if name == "launchApp":
            opts = dict(spec)
            if spec.get("permissions", {"all": "allow"}) not in ({"all": "allow"}, {"all": "unset"}):
                raise Unsupported(f"{where}: permissions can only be all: allow or all: unset")
        elif name == "extendedWaitUntil":
            keys = [k for k in ("visible", "notVisible") if k in spec]
            if len(keys) != 1 or "timeout" not in spec:
                raise Unsupported(f"{where}: needs a timeout and either visible or notVisible")
            opts.update(selector=Selector(spec[keys[0]], env, where), gone=keys[0] == "notVisible", timeout=spec["timeout"])
        elif name == "scrollUntilVisible":
            if spec.get("direction") != "DOWN" or not {"element", "timeout"} <= set(spec):
                raise Unsupported(f"{where}: needs element, timeout and direction DOWN")
            opts.update(selector=Selector(spec["element"], env, where), timeout=spec["timeout"])
        elif name == "swipe":
            if spec.get("direction") != "DOWN" or "from" not in spec:
                raise Unsupported(f"{where}: needs from and direction DOWN")
            opts = {"selector": Selector(spec["from"], env, where)}
        else:
            opts["selector"] = Selector({k: v for k, v in spec.items() if k != "optional"}, env, where)
        steps.append((name, opts))
    return steps


def compile_run_flow(spec, env, path, where):
    when = spec.get("when", {})
    options(when, WHEN, where)
    if ("file" in spec) == ("commands" in spec):
        raise Unsupported(f"{where}: needs either file or commands")
    if "platform" in when:
        if when["platform"] not in ("Android", "iOS"):
            raise Unsupported(f"{where}: unknown platform {when['platform']}")
        if when["platform"] == "Android":
            return []  # never runs here: may use commands this executor does not have
    inner = dict(env)
    for k, v in spec.get("env", {}).items():
        inner[k] = str(expand(v, env, where))
    if "file" in spec:
        steps = compile_flow(path.parent / expand(spec["file"], env, where), inner)
    else:
        steps = compile_commands(spec["commands"], inner, path)
    copied = COPIED.fullmatch(str(when.get("true")))
    if copied:
        steps = [("whenCopied", {"text": copied[1], "steps": steps})]
    elif "true" in when and str(expand(when["true"], env, where)).lower() in ("false", "", "0", "undefined", "null"):
        return []
    if "visible" in when:
        return [("when", {"selector": Selector(when["visible"], env, where), "steps": steps})]
    return steps


# --- The machine's socket ---------------------------------------------------------------------------------------------

class Guest:
    """One JSON line in, one out (vphone.sock). The first calls after boot can answer "guest not connected"."""

    def __init__(self, machine=MACHINE):
        self.sock = library() / machine / "vphone.sock"

    def call(self, request, timeout=60):
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as s:
            s.settimeout(timeout)
            s.connect(str(self.sock))
            s.sendall(json.dumps(request).encode() + b"\n")
            data, end = b"", time.time() + timeout
            s.settimeout(0.5)  # short reads: a lane that stop_children() ends must not wait for the reply
            while not data.endswith(b"\n"):
                try:
                    chunk = s.recv(1 << 16)
                except socket.timeout:
                    if stopping():
                        raise Stopped
                    if time.time() > end:
                        raise
                    continue
                if not chunk:
                    break
                data += chunk
        return json.loads(data)

    def ask(self, request, timeout=60):
        """The reply of a request that must succeed; a guest that is not connected is asked again for 15 s."""
        deadline, name = time.time() + 15, request.get("method", request["t"])
        while True:
            try:
                reply = self.call(request, timeout)
            except (OSError, ValueError) as e:
                reply = {"error": f"not connected: {e}"}
            if reply.get("ok"):
                return reply.get("result") or {}
            if "not connected" not in str(reply.get("error")) or time.time() > deadline:
                raise FlowError(f"vphone {name}: {reply.get('error')}")
            pause(0.3)

    def rpc(self, method, **params):
        return self.ask({"t": "rpc", "method": method, "params": params})

    def screenshot(self, path):
        self.ask({"t": "screenshot", "path": str(path)})

    def glance(self):
        """A small image of the screen, only to tell whether it changed."""
        try:
            return self.call({"t": "screenshot", "save": False}).get("image")
        except (OSError, ValueError):
            return None


# --- The element tree -------------------------------------------------------------------------------------------------

SELECTED = 0x8  # UIAccessibilityTraits


def frame_of(e):
    f = e.get("frame") or {}
    return tuple(float(f.get(k) or 0) for k in ("x", "y", "width", "height"))


class Tree:
    """The front app's elements. The nested read has the containers (Compose test tags) and the structure, the flat read
    has value, enabled and selected and what lies below the nested read's depth limit; an element is in both when id,
    label and frame are equal. State that no read gives is None. Frames below a remote view (share sheet) are relative to
    it: they are moved to screen points here."""

    def __init__(self, nested, flat):
        self.app, self.pid = (nested.get("foreground_after") or {}).get("bundle_id"), nested.get("pid")
        self.complete = not set(nested.get("truncation_reasons") or []) - {"max_depth"}
        self.flat = [e for e in flat.get("elements") or []]
        state = {(e.get("identifier") or "", e.get("label") or "", tuple(map(round, frame_of(e)))): e for e in self.flat}
        self.size = (0.0, 0.0)
        self.roots = [self.node(r, state, (0.0, 0.0), None, False) for r in nested.get("roots") or []]
        if self.roots:
            self.size = self.roots[0]["frame"][2:]
        self.roots += [self.leaf(e, e, frame_of(e), False) for e in state.values()]  # not in the nested read
        self.roots = [n for n in map(self.on_screen, self.roots) if n]

    @staticmethod
    def leaf(e, s, frame, covered):
        return {"id": e.get("identifier") or "", "label": e.get("label") or "", "frame": frame, "covered": covered,
                "value": str(s.get("value") or "") if s else "", "enabled": bool(s.get("enabled")) if s else None,
                "selected": bool(int(s.get("traits") or 0) & SELECTED) if s else None, "children": []}

    def node(self, e, state, offset, parent, covered):
        raw = frame_of(e)
        if e.get("role") == "AXRemoteElement" and parent:
            offset = (parent[0] - raw[0], parent[1] - raw[1])
        frame = (raw[0] + offset[0], raw[1] + offset[1], raw[2], raw[3])
        s = state.pop((e.get("identifier") or "", e.get("label") or "", tuple(map(round, raw))), None)
        n = self.leaf(e, s, frame, covered)
        kids = [k for k in e.get("children") or [] if "ref" not in k]
        layers = [i for i, k in enumerate(kids) if k.get("role") == "UITransitionView"]  # presented screens: the last is on top
        n["children"] = [self.node(k, state, offset, frame, covered or (i in layers and i != layers[-1]))
                         for i, k in enumerate(kids)]
        return n

    def on_screen(self, n):
        n["children"] = [k for k in map(self.on_screen, n["children"]) if k]
        (x, y, w, h), (sw, sh_) = n["frame"], self.size
        seen = max(0, min(x + w, sw) - max(x, 0)) * max(0, min(y + h, sh_) - max(y, 0))
        return n if n["children"] or w * h > 0 and seen / (w * h) >= 0.1 else None

    def find(self, sel, covered=False):
        """Deepest matches in tree order. covered: also what a presented screen hides ("not visible" must be sure)."""
        def deepest(n):
            below = [m for k in n["children"] for m in deepest(k)]
            return below or ([n] if (covered or not n["covered"]) and sel.matches(n) else [])
        return [m for r in self.roots for m in deepest(r)]

    def cells(self):
        """(frame, selected) of the photo cells of the system picker, [] when it is not up."""
        return [(frame_of(e), bool(int(e.get("traits") or 0) & SELECTED)) for e in self.flat if e.get("identifier") == "PXGGridLayout-Info"]


def centre(frame):
    return frame[0] + frame[2] / 2, frame[1] + frame[3] / 2


# --- What the tree does not show --------------------------------------------------------------------------------------

THUMB_DELTA, THUMB_SHARE = 16, 0.004  # measured: fixture 0 pixels off (largest difference 2), its export 8.7%, B for A 100%


def thumbnail_is(image, frame, fixture, selected=False, scale=3):
    """Is the square picker cell at `frame` (points) the fixture? image: (w, h, rgb). The thumbnail is the middle square of
    the 4x3 colour blocks. Every sampled pixel away from the block edges is compared, not a mean: an export is the same
    blocks with a thin watermark, and that must not pass. A selected cell has 25% white over it, and a check mark in
    its last quarter, which is left out."""
    w, h, px = image
    blocks, off, total = {FIXTURE_A: BLOCKS, FIXTURE_B: BLOCKS[::-1]}[fixture], 0, 0
    for r in range(48):
        for c in range(48):
            u, v = (c + 0.5) / 48 * 3 + 0.5, (r + 0.5) / 48 * 3  # in blocks: columns 0.5 to 3.5 of 4 are visible
            if min(u % 1, 1 - u % 1, v % 1, 1 - v % 1) < 0.08 or selected and min(r, c) >= 34:
                continue
            x = int((frame[0] + (c + 0.5) / 48 * frame[2]) * scale)
            y = int((frame[1] + (r + 0.5) / 48 * frame[3]) * scale)
            if not (0 <= x < w and 0 <= y < h):
                return False
            i, block = (y * w + x) * 3, blocks[int(v) * 4 + int(u)]
            block = [b + (255 - b) / 4 for b in block] if selected else block
            total += 1
            off += max(abs(a - b) for a, b in zip(px[i:i + 3], block)) > THUMB_DELTA
    return off / total <= THUMB_SHARE


class Alert:
    """A system permission alert, from recognised text blocks (x and y are centres, in points), or None from read()."""

    @classmethod
    def read(cls, blocks):
        def left(b):
            return b["x"] - b["width"] / 2

        def button(pattern):
            return next((b for b in blocks if re.fullmatch(pattern, b["text"].strip())), None)
        deny, allow = button("Don.t Allow"), button("Allow Full Access") or button("Allow")
        if not (deny and allow):
            return None
        self = cls()
        self.allow = allow
        buttons = [b for b in blocks if b in (deny, allow) or re.fullmatch(r"Limit Access.*", b["text"])]
        above = [b for b in blocks if b["y"] < min(k["y"] for k in buttons) - 10]
        # The alert's text shares one left edge, and its title, the first line, quotes the app's name.
        columns = [[b for b in above if abs(left(b) - left(a)) <= 8] for a in above]
        lines = sorted(max(columns, key=len, default=[]), key=lambda b: b["y"])
        lines = lines[next((i for i, b in enumerate(lines) if re.search('["\u201c\u201d]', b["text"])), 0):]
        end = next((i for i, b in enumerate(lines) if re.search(r"[.?]$", b["text"].strip())), len(lines) - 1) + 1
        self.title, message = (" ".join(b["text"].strip() for b in part) for part in (lines[:end], lines[end:]))
        self.items = [(self.title, lines[0] if lines else deny), (message, lines[-1] if lines else deny)] \
            + [(b["text"].strip(), b) for b in buttons]
        return self

    def find(self, sel):
        """A text-only selector against the title, the message and the buttons, each as a whole."""
        if sel.id is not None or sel.state:
            return None
        return next(({"frame": (b["x"], b["y"], 0, 0), "label": text} for text, b in self.items
                     if text and sel.text_matches(text)), None)


# --- Running a flow ---------------------------------------------------------------------------------------------------

LOOKUP, OPTIONAL_LOOKUP, SETTLE = 17.0, 7.0, 3.0
READ_REST, POLL = 2.0, 0.2
CHANGING = "Foreground application changed", "Cannot bind accessibility coordinates to a unique foreground scene"


class Runner:
    def __init__(self, guest, env, out):
        self.g, self.env, self.out = guest, env, Path(out)
        self.grant, self.pid, self.last, self.t0 = True, None, time.time(), time.time()
        self.depth, self.granted = 0, 0  # granted: alerts answered here
        self.copied = None  # maestro.copiedText
        self.rest, self.restless = None, False  # the last image of the screen; it did not come to rest since the last action

    def log(self, text):
        print(f"{time.time() - self.t0:7.2f}s {'  ' * self.depth}{text}", flush=True)

    # screen reads

    def tree(self):
        # Never while the screen changes: Compose 1.12 crashes the app when an accessibility client asks for an element
        # that is being disposed (AccessibilityElement.isAlive, compose-multiplatform issue 5543).
        if not self.restless:
            self.settle(READ_REST, READ_REST + 1, self.rest)
        begin = time.time()
        t = Tree(self.read_tree(nested=True, timeout_ms=8000), self.read_tree())
        if time.time() - begin > 3:
            self.log(f"slow: reading the element tree took {time.time() - begin:.1f} s")
        if t.app != self.env["APP_ID"]:
            raise FlowError(f"{self.env['APP_ID']} is not in front: {t.app}")
        if self.pid and t.pid != self.pid:
            raise FlowError(f"the app's process changed from {self.pid} to {t.pid}: it crashed or was restarted")
        return t

    def read_tree(self, **params):
        """The guest's reply. It has none while one app takes over from another: right after a launch (often the first one
        after a boot), or when the app has just crashed. That is asked again for 5 s; the reply then says who is in front."""
        end = time.time() + 5
        while True:
            try:
                return self.g.rpc("ui.tree", max_elements=2000, **params)
            except FlowError as e:
                if not any(t in str(e) for t in CHANGING) or time.time() > end:
                    raise
            time.sleep(POLL)

    def alert(self):
        """The system alert that is up, or None. With granted access a Photos alert is answered here, and is then gone."""
        a = Alert.read(self.g.rpc("ui.ocr").get("blocks") or [])
        if a and self.grant:
            if "photo" not in a.title.lower():
                raise FlowError(f"unexpected system alert: {a.title}")
            self.settle()  # an alert that is still moving in or out does not take the tap
            again = Alert.read(self.g.rpc("ui.ocr").get("blocks") or [])
            if not again or (again.allow["x"] - a.allow["x"]) ** 2 + (again.allow["y"] - a.allow["y"]) ** 2 > 4:
                return None
            self.log(f"grant photo access: {a.allow['text']!r} on {a.title!r}")
            self.g.rpc("input.tap", x=a.allow["x"], y=a.allow["y"])
            self.granted += 1
            self.settle()
            return None
        return a

    def settle(self, limit=SETTLE, trees_after=1.5, image=None):
        """Wait up to `limit` seconds for the screen to come to rest: two equal images. The system picker and the launch
        screen always move: after a while, 0.5 s of equal trees count as well, and later reads do not wait. `image`: the
        screen when it was last at rest, if nothing was done since. Returns the image."""
        begin, tree, since = time.time(), None, 0.0
        while True:
            now = self.g.glance()
            self.restless = not now or now != image
            if not self.restless:
                break
            image, t = now, time.time()
            if t - begin >= trees_after:
                roots = self.read_tree(nested=True, timeout_ms=8000).get("roots")
                if roots != tree:
                    tree, since = roots, t
                elif t - since >= 0.5:
                    break
            if t - begin >= limit:
                break
        self.rest = image
        return image

    # lookups

    def look(self, sel, covered=False):
        """One look at the tree; a fixture selector at the picker's thumbnails."""
        t = self.tree()
        if sel.fixture and t.cells():
            shot = self.out / "picker.png"
            self.g.screenshot(shot)
            image = decode(str(shot))
            hit = next((f for f, on in t.cells() if image and thumbnail_is(image, f, sel.fixture, on)), None)
            return hit and {"frame": hit, "label": sel.fixture}, t
        hits = t.find(sel, covered)
        return (hits[0] if hits else None), t

    def left(self, seconds):
        return max(0.0, seconds - (time.time() - self.last))

    def wait(self, sel, seconds):
        """The element, or None after `seconds`. A system alert is looked for when the tree has no match: at once for a
        text selector, after a second for any other. The time starts again, once, when an alert was granted here: under
        Maestro there is none, and what the flow waits for only starts to load after it."""
        begin, checked, granted = time.time(), 0.0, self.granted
        while True:
            hit, _ = self.look(sel)
            if hit:
                return hit
            now = time.time()
            if now - checked >= 1 and (now - begin >= 1 or sel.alert_text):
                a, checked = self.alert(), time.time()
                hit = a and a.find(sel)
                if hit:
                    return hit
                if granted is not None and self.granted > granted:
                    begin, granted = time.time(), None
            if time.time() >= begin + seconds:
                return None
            time.sleep(POLL)

    def wait_gone(self, sel, seconds):
        end = time.time() + seconds
        while True:
            hit, t = self.look(sel, covered=True)
            if not hit and t.complete:
                a = self.alert() if sel.text is not None and sel.id is None else None
                if not (a and a.find(sel)):
                    return True
            if time.time() >= end:
                return False
            time.sleep(POLL)

    # commands

    def run(self, steps):
        for name, opts in steps:
            self.log(f"{name} {opts.get('selector') or opts.get('text') or opts}")
            self.depth += 1
            try:
                getattr(self, f"do_{name}")(**opts)
            except FlowError as e:
                if not opts.get("optional"):
                    raise
                self.log(f"optional, so not a failure: {e}")
            finally:
                self.depth -= 1

    def acted(self):
        image = self.settle()
        self.last = time.time()
        return image

    def do_launchApp(self, clearState=False, stopApp=True, permissions=None):
        self.grant = (permissions or {"all": "allow"}) == {"all": "allow"}
        app = self.env["APP_ID"]
        if clearState:
            reinstall(self.g)
        elif stopApp:
            self.g.rpc("apps.terminate", bundle_id=app)
        self.pid = self.g.rpc("apps.launch", bundle_id=app).get("pid")
        self.acted()

    def do_tapOn(self, selector, optional=False):
        if not self.wait(selector, self.left(OPTIONAL_LOOKUP if optional else LOOKUP)):
            raise FlowError(f"tapOn: no element with {selector}")
        before = self.settle()
        hit = self.wait(selector, 0)  # where it is now that the screen is at rest
        if not hit:
            raise FlowError(f"tapOn: the element with {selector} went away before the tap")
        x, y = centre(hit["frame"])
        self.log(f"tap ({x:.0f}, {y:.0f}) {hit['label']!r}")
        self.g.rpc("input.tap", x=x, y=y)
        after = self.acted()
        if before and after == before:  # nothing moved: an alert from before the tap swallows it
            a = Alert.read(self.g.rpc("ui.ocr").get("blocks") or [])
            if a:
                raise FlowError(f"tapOn {selector}: a system alert was in the way: {a.title}")

    def do_assertVisible(self, selector, optional=False):
        if not self.wait(selector, self.left(OPTIONAL_LOOKUP if optional else LOOKUP)):
            raise FlowError(f"assertVisible: no element with {selector}")

    def do_assertNotVisible(self, selector, optional=False):
        if not self.wait_gone(selector, self.left(OPTIONAL_LOOKUP if optional else LOOKUP)):
            raise FlowError(f"assertNotVisible: still there: {selector}")

    def do_extendedWaitUntil(self, selector, gone, timeout, optional=False):
        if not (self.wait_gone if gone else self.wait)(selector, self.left(timeout / 1000)):
            raise FlowError(f"extendedWaitUntil: {'still there' if gone else 'no element'} after {timeout} ms: {selector}")

    def do_scrollUntilVisible(self, selector, timeout, optional=False):
        end = time.time() + timeout / 1000
        while not self.wait(selector, 0.5):
            if time.time() >= end:
                raise FlowError(f"scrollUntilVisible: no element after {timeout} ms: {selector}")
            w, h = self.tree().size
            self.g.rpc("input.swipe", **{"from": [w / 2, h / 2], "to": [w / 2, h * 0.1]}, seconds=0.6)
            self.settle()
        self.last = time.time()

    def do_swipe(self, selector):
        """DOWN from the middle of the element to 90% of the screen's height, in Maestro's default 400 ms."""
        if not self.wait(selector, self.left(LOOKUP)):
            raise FlowError(f"swipe: no element with {selector}")
        self.settle()
        hit = self.wait(selector, 0)
        if not hit:
            raise FlowError(f"swipe: the element with {selector} went away before the swipe")
        (x, y), end = centre(hit["frame"]), self.tree().size[1] * 0.9
        self.log(f"swipe ({x:.0f}, {y:.0f}) to ({x:.0f}, {end:.0f})")
        self.g.rpc("input.swipe", **{"from": [x, y], "to": [x, end]}, seconds=0.4)
        self.acted()

    def do_inputText(self, text):
        self.g.rpc("input.type", text=text)
        self.acted()

    def do_pressKey(self):
        self.g.rpc("input.key", name="return")
        self.acted()

    def do_copyTextFrom(self, selector, optional=False):
        """The value, else the label, as Maestro reads it; of a fixture photo its file name, since a cell has no date."""
        hit = self.wait(selector, self.left(OPTIONAL_LOOKUP if optional else LOOKUP))
        if not hit:
            raise FlowError(f"copyTextFrom: no element with {selector}")
        self.copied = hit.get("value") or hit["label"]
        self.log(f"copied {self.copied!r}")

    def do_whenCopied(self, text, steps):
        if self.copied == text:
            self.run(steps)
        else:
            self.log("condition not met, skipped")

    def do_when(self, selector, steps):
        if self.wait(selector, self.left(OPTIONAL_LOOKUP)):
            self.run(steps)
        else:
            self.log("condition not met, skipped")

    def evidence(self):
        """Screen, tree and recognised text at the point of failure, and the app's crash reports from this flow."""
        try:
            for f in self.g.rpc("files.list", path=CRASHES, limit=1000)["entries"]:
                if f["name"].startswith("iosApp") and f["mtime"] >= self.t0:
                    self.g.ask({"t": "pull", "path": f["path"], "local": str(self.out / f["name"])})
                    self.log(f"THE APP CRASHED: saved {self.out / f['name']}")
        except (FlowError, OSError, KeyError) as e:
            self.log(f"no crash reports: {e}")
        for name, get in (("failure.png", lambda p: self.g.screenshot(p)),
                          ("tree.json", lambda p: p.write_text(json.dumps(
                              {"nested": self.g.rpc("ui.tree", nested=True, max_elements=2000, timeout_ms=8000),
                               "flat": self.g.rpc("ui.tree", max_elements=2000)}, ensure_ascii=False, indent=1))),
                          ("ocr.json", lambda p: p.write_text(json.dumps(self.g.rpc("ui.ocr"), ensure_ascii=False, indent=1)))):
            try:
                get(self.out / name)
                self.log(f"saved {self.out / name}")
            except (FlowError, OSError, ValueError) as e:
                self.log(f"no {name}: {e}")


def test(device, flow, env, out):
    """Run one flow; 0 when it passed."""
    runner = Runner(Guest(machine_of(device)), env, out)
    try:
        steps = compile_flow(flow, env)
    except (Unsupported, OSError) as e:
        print(f"FLOW ERROR: {e}")
        return 1
    Path(out).mkdir(parents=True, exist_ok=True)
    try:
        runner.run(steps)
        runner.tree()  # still in front, same process
    except (FlowError, OSError, ValueError) as e:
        runner.log(f"FLOW FAIL: {e}")
        runner.evidence()
        return 1
    runner.log("FLOW PASS")
    return 0


# --- The machine ------------------------------------------------------------------------------------------------------

def library():
    return Path(os.environ.get("VPHONE_LIBRARY_ROOT") or Path.home() / ".vphone/machines")


def is_vphone(device):
    return str(device).startswith(PREFIX)


def machine_of(device):
    if not is_vphone(device):
        raise SystemExit(f"not a vphone device: {device}")
    return device[len(PREFIX):]


def runner(device):
    """The command that runs a flow on this device: Maestro, or on vphone the executor, with the same arguments."""
    return [sys.executable, "-I", str(HERE / "vphone.py"), "test", device] if is_vphone(device) else \
        ["maestro", "--device", device, "test"]


def cli():
    """The newest installed vphone-cli, or None. (version folder: ~/.local/share/vphone/<version>/)"""
    found = glob.glob(str(Path.home() / ".local/share/vphone/*/VPhone.bundle/Contents/MacOS/vphone-cli"))
    return max(found, key=lambda p: [int(n) for n in re.findall(r"\d+", p.split("/vphone/")[1].split("/")[0])], default=None)


def vm(*args, log=None, timeout=60):
    """`vphone-cli vm ...`: (exit code, output)."""
    return sh([cli(), "vm", *map(str, args)], log, timeout)


def hold(machine):
    """vphone-cli's own launch lock, an flock on the machine's folder, as a file descriptor; None while someone has it.
    `vm launch` takes it at once, seconds before the socket is there, and it is held until the machine has stopped."""
    fd = os.open(library() / machine, os.O_RDONLY)
    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        return fd
    except OSError:
        os.close(fd)


def let_go(fd):
    """Unlock, not only close: a process that the other lane is starting has a copy of fd until it runs its program."""
    fcntl.flock(fd, fcntl.LOCK_UN)
    os.close(fd)


def running(machine):
    """Is it up, or coming up?"""
    try:
        fd = hold(machine)
    except FileNotFoundError:
        return False
    if fd is not None:
        let_go(fd)
    return fd is None


def restore(machine, log):
    """A stopped machine as its snapshot has it: both fixtures in Photos, the app never opened, no permission answered.
    Returns why not, or None. Under the launch lock: the revert itself refuses only once the machine's process runs."""
    fd = hold(machine)
    if fd is None:
        return "it is in use"
    try:
        if vm("snapshot", "revert", machine, SNAPSHOT, "--force", log=log)[0]:
            return f"snapshot {SNAPSHOT} could not be restored"
    finally:
        let_go(fd)


def boot(machine, log):
    """Start a stopped machine without a window and pass the Lock Screen. Returns why it did not come up, or None."""
    seconds = int(os.environ.get("VERIFY_VPHONE_TIMEOUT", "60"))
    if vm("launch", machine, "--headless", "--detach", "--timeout", seconds, log=log, timeout=seconds + 30)[0]:
        return "it did not boot"
    guest, end = Guest(machine), time.time() + seconds
    while time.time() < end:
        try:
            if guest.rpc("screen.unlock").get("locked") is False:
                # The simulator has a hardware keyboard, this guest has the one on the screen: without its introduction
                # and its row of suggestions it leaves the app the same elements to tap.
                for key, value in (("DidShowContinuousPathIntroduction", True), ("KeyboardPrediction", False)):
                    guest.rpc("settings.set", domain="com.apple.keyboard.preferences", key=key, value=value)
                return None
        except FlowError:
            pass
        pause(0.5)
    return "it did not unlock"


def push_ipa(guest, machine):
    """Put the app that this run installed where launchApp's clearState installs it from."""
    guest.ask({"t": "push", "local": str(INSTALLED / f"{machine}.ipa"), "path": GUEST_IPA})


def reinstall(guest):
    """The app without any data. push_ipa put the IPA in the guest; apps.install deletes the file it is given."""
    copy = f"{GUEST_IPA}.{time.time_ns()}.ipa"
    guest.rpc("files.copy", **{"from": GUEST_IPA, "to": copy})
    if guest.call({"t": "rpc", "method": "apps.info", "params": {"bundle_id": APP}}).get("ok"):
        guest.rpc("apps.uninstall", bundle_id=APP, force=True)
    guest.rpc("apps.install", path=copy)


def photos(guest):
    """The files of the photo library."""
    return [f for d in guest.rpc("files.list", path=DCIM)["entries"] if d["is_directory"] and d["name"][:3].isdigit()
            for f in guest.rpc("files.list", path=d["path"], limit=1000)["entries"] if f["type"] == "file"]


def reset(device, log=None):
    """The snapshot's state for a machine that start() started: setup of the first-run journeys, and before a retry.
    Returns why it failed, or None."""
    machine = machine_of(device)
    vm("stop", machine, log=log)
    why = restore(machine, log) or boot(machine, log)
    try:
        return why or push_ipa(Guest(machine), machine)  # the snapshot is older than the pushed app
    except FlowError as e:
        return str(e)


def prepare(device):
    """Setup of the picker journeys: both fixtures are in the snapshot, and the flows find them by their picture. The
    picker lists exports first, so the snapshot clears those before they push the fixtures off its first rows."""
    try:
        guest = Guest(machine_of(device))
        language = guest.rpc("settings.get", domain=".GlobalPreferences", key="AppleLanguages").get("value") or ["en"]
        if not language[0].startswith("en"):
            return f"the guest's language is {language[0]}; the flows need English (en-*)"
        n = len(photos(guest))
        if n < 2:
            return f"the photo library holds {n} photos, expected at least the two fixtures"
        return reset(device) if n > 8 else None
    except FlowError as e:
        return str(e)


def exports(device, start, folder):
    """Photos that were added at/after `start`, pulled into `folder`. The guest's clock is the host's."""
    guest, out = Guest(machine_of(device)), []
    for f in photos(guest):
        if f["mtime"] >= start:
            out.append(str(Path(folder) / f["name"]))
            guest.ask({"t": "pull", "path": f["path"], "local": out[-1]})
    return out


class Vphone:
    """The gate's own machine. check() says before the builds whether it is on disk at all; start() needs the device lock
    `lock` (verify_lib.lock_device). Both return why it cannot be used, or None; that reason is final for the run.
    Nothing is downloaded: a missing machine is only cloned from a template that is on disk, by its id."""

    def __init__(self, log, machine=None):
        self.machine, self.log = machine or os.environ.get("VERIFY_VPHONE_MACHINE", MACHINE), log
        self.device, self.lock = PREFIX + self.machine, f"vphone-{self.machine}"
        self.why = self.version = self.ios = self.template = None
        self.started = False

    def check(self):
        if self.why or self.version:
            return self.why
        found = cli()
        if not found:
            self.why = f"vphone is not installed ({NEVER})"
        elif not self.seeded():
            self.template = self.newest_template()
            if not self.template:
                self.why = f"no vphone machine {self.machine} with snapshot {SNAPSHOT}, and no template on disk ({NEVER})"
        if not self.why:
            self.version = found.split("/vphone/")[1].split("/")[0]
        return self.why

    def seeded(self):
        return (library() / self.machine / "Snapshots" / SNAPSHOT).is_dir()

    @staticmethod
    def newest_template():
        try:
            found = [t for t in json.loads(vm("template", "list", "--json")[1])["templates"]
                     if t["key"]["Device"].startswith("iPhone") and t.get("frozenAt")]
        except (ValueError, KeyError, TypeError):
            return None
        return max(found, key=lambda t: t["frozenAt"])["id"] if found else None

    def start(self):
        """The machine in its snapshot's state; a start that does not come up is retried once."""
        if self.check() or self.started:
            return self.why
        if running(self.machine):  # not a gate run: that would hold the device lock
            self.why = f"vphone machine {self.machine} is in use (started by hand, or left by a run that was killed: " \
                       f"`vphone-cli vm stop {self.machine}`)"
            return self.why
        if self.seeded():  # maybe by the run that had the lock before
            self.template = None
        for _ in (1, 2):
            why = self.seed() if self.template else restore(self.machine, self.log) or self.launch()
            if not why:
                self.ios = self.ios_version()
                return None
            if not self.started and running(self.machine):  # by hand, just now: leave it alone
                self.why = f"vphone machine {self.machine} is in use"
                return self.why
            self.stop()
        self.why = f"vphone machine {self.machine}: {why}, twice (see {Path(self.log).name})"
        return self.why

    def launch(self):
        """boot(), and whether the machine is now ours to stop: a launch that started it prints its pid, also when the
        guest then does not answer; a launch that vphone-cli refuses does not."""
        begin = os.path.getsize(self.log) if os.path.exists(self.log) else 0
        self.started = True  # before the launch: a SIGTERM during it must stop the machine
        why = boot(self.machine, self.log)
        if why:
            with open(self.log, "rb") as f:
                f.seek(begin)
                self.started = re.search(rb"^pid \d+", f.read(), re.M) is not None
        return why

    def ios_version(self):
        try:
            v = json.loads((library() / self.machine / "restore-info.json").read_text())["ios"]
            return f"{v['version']} ({v['build']})"
        except (OSError, ValueError, KeyError):
            return None

    def seed(self):
        """Clone the machine from the template, put the fixtures into Photos and take the snapshot; then start from it."""
        if not (library() / self.machine).is_dir() and vm(
                "create", self.machine, "--template", self.template, "--cpu", 6, "--memory", 8192, "--network", "none",
                "--no-template-upgrade", "--skip-first-boot", log=self.log, timeout=300)[0]:
            return "it could not be cloned from the template"
        why = self.launch()
        if why:
            return why
        try:
            guest = Guest(self.machine)
            for name in (FIXTURE_B, FIXTURE_A)[len(photos(guest)):]:  # the rest, when an earlier run was cut short
                import_photo(guest, HERE / "fixtures" / name)
        except FlowError as e:
            return f"the fixtures could not be imported: {e}"
        self.stop()
        if vm("snapshot", "create", self.machine, SNAPSHOT, "--note", "e2e fixtures", log=self.log)[0]:
            return "the snapshot could not be taken"
        self.template = None
        return restore(self.machine, self.log) or self.launch()

    def install(self, ipa):
        """Returns why the app could not be installed, or None. Keeps a copy: a build replaces the original."""
        try:
            INSTALLED.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ipa, INSTALLED / f"{self.machine}.ipa")
            guest = Guest(self.machine)
            push_ipa(guest, self.machine)
            reinstall(guest)
        except (FlowError, OSError) as e:
            return str(e)

    def stop(self):
        """Stop the machine only if start() started it."""
        if self.started:
            vm("stop", self.machine, log=self.log)
            self.started = False  # last: a SIGTERM in between makes the final cleanup finish the job


def import_photo(guest, photo):
    """Files app -> Share -> Save Image: the guest has no call that adds a photo. iOS rewrites the file."""
    def until(what, get, seconds=15):
        end = time.time() + seconds
        while time.time() < end:
            hit = get()
            if hit:
                return hit
            pause(0.5)
        raise FlowError(f"{photo.name}: no {what}")
    before, drop = len(photos(guest)), f"/private/var/tmp/{photo.name}"
    guest.ask({"t": "push", "local": str(photo), "path": drop})
    saved = guest.rpc("files.save_to_files_app", path=drop, name=photo.name)["path"]
    guest.rpc("apps.open_url", url="shareddocuments://" + saved)

    def element(label):
        return next((e for e in guest.rpc("ui.tree", max_elements=500).get("elements") or [] if e.get("label") == label), None)

    def share():
        e = element("Share")
        if e:
            return e
        canvas = element("Image canvas")
        if canvas:  # the bars are hidden: a tap on the picture shows them
            guest.rpc("input.tap", x=canvas["x"], y=canvas["y"])
    e = until("Share button", share)
    pause(1)
    guest.rpc("input.tap", x=e["x"], y=e["y"])
    b = until("Save Image action", lambda: next((b for b in guest.rpc("ui.ocr")["blocks"]
                                                 if b["text"].startswith("Save Image")), None))
    guest.rpc("input.tap", x=b["x"], y=b["y"] - 40)
    until("new photo in the library", lambda: len(photos(guest)) > before)


# --- The device build -------------------------------------------------------------------------------------------------

def build_cmd():
    return locked(["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp", "-configuration", "Debug",
                   "-sdk", "iphoneos", "-destination", "generic/platform=iOS", "-derivedDataPath", DERIVED,
                   "CODE_SIGNING_ALLOWED=NO", "GRADLE_OPTS=-Dorg.gradle.workers.max=8", "build"])  # Kotlin/Native: Gradle


def build(log):
    """The device build as an ad-hoc signed IPA; None when it failed (see log)."""
    return package(log) if sh(build_cmd(), log)[0] == 0 else None


def built_apps():
    return [a for a in glob.glob(str(ROOT / DERIVED / "Build/Products/Debug-iphoneos/*.app")) if "UITests" not in a]


def package(log):
    """Sign the built device app ad hoc and zip it as IPA. No key, no Apple account. Returns the path, or None."""
    apps = built_apps()
    if not apps:
        return None
    work = IPA.parent
    shutil.rmtree(work, ignore_errors=True)
    app = work / "Payload" / Path(max(apps, key=os.path.getmtime)).name
    shutil.copytree(max(apps, key=os.path.getmtime), app, symlinks=True)
    entitlements = work / "entitlements.plist"
    entitlements.write_bytes(plistlib.dumps({"application-identifier": APP, "get-task-allow": True}))
    nested = sorted(p for p in app.rglob("*") if p.suffix in (".framework", ".dylib", ".appex"))[::-1]  # inner first
    for p in nested:
        if sh(["codesign", "-f", "-s", "-", str(p)], log)[0]:
            return None
    if sh(["codesign", "-f", "-s", "-", "--entitlements", str(entitlements), str(app)], log)[0] \
            or sh(["ditto", "-c", "-k", "--keepParent", str(work / "Payload"), str(IPA)], log)[0]:
        return None
    return str(IPA)


def main():
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    args = sys.argv[1:]
    if args[:1] == ["test"]:
        env, rest = {}, args[1:]
        while "-e" in rest:
            i = rest.index("-e")
            key, _, env[key] = rest[i + 1].partition("=")
            del rest[i:i + 2]
        i = rest.index("--test-output-dir")
        out = rest[i + 1]
        del rest[i:i + 2]
        device, flow = rest
        return test(device, flow, env, out)
    if args == ["build"]:
        ipa = build(None)
        print(ipa or "device build failed")
        return 0 if ipa else 1
    if args[:1] == ["check"]:
        for flow in args[1:]:
            print(f"{flow}: {len(compile_flow(flow, {'APP_ID': APP}))} steps, supported")
        phone = Vphone(os.devnull)
        why = phone.check() or (f"machine {phone.machine} is in use" if running(phone.machine) else None)
        print(f"vphone: {why or 'available'}")
        return 1 if why else 0
    sys.exit(__doc__)


if __name__ == "__main__":
    sys.exit(main())
