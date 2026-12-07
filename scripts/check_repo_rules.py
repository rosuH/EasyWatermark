#!/usr/bin/env python3
"""Static repository rules that replace prose in AGENTS.md.

Every rule has a stable id and a self-sufficient failure message: it says what
to do instead. Stdlib only; no Gradle. Run from anywhere:

    python3 scripts/check_repo_rules.py            # check this checkout
    python3 scripts/check_repo_rules.py --root DIR # check another tree
    python3 scripts/check_repo_rules.py --list     # print rule ids + messages
    python3 scripts/check_repo_rules.py --print-baseline  # current violations as baseline lines

Known, pre-existing violations live in scripts/repo_rules_baseline.txt as
`<rule-id> <path>:<hash>` lines (hash of the offending line content, so the
entry survives line shifts). New violations fail. Baseline entries that no
longer match anything also fail, so the baseline only shrinks.
"""

from __future__ import annotations

import argparse
import functools
import hashlib
import os
import plistlib
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

DEFAULT_ROOT = Path(__file__).resolve().parents[1]
BASELINE_REL = "scripts/repo_rules_baseline.txt"

# Size budget for AGENTS.md in bytes. Lower it after pruning; never raise it
# without moving content into a linked doc first.
AGENTS_MD_MAX_BYTES = 2000

WALK_SKIP_DIRS = {
    ".git", ".gradle", ".kotlin", ".idea", "build", "node_modules", "__pycache__",
    "DerivedData", ".scratch",
}


@dataclass(frozen=True)
class Violation:
    rule: str
    path: str
    line: int
    text: str  # offending line content (hashed for the baseline key)
    detail: str = ""

    @property
    def key(self) -> str:
        norm = " ".join(self.text.split())
        digest = hashlib.sha1(norm.encode("utf-8")).hexdigest()[:12]
        return f"{self.rule} {self.path}:{digest}"


class Repo:
    def __init__(self, root: Path):
        self.root = root.resolve()
        self.is_git = (self.root / ".git").exists()
        self._text: dict[str, str | None] = {}
        self.skips: dict[str, str] = {}  # rule id -> reason it could not run here
        self.files = self._list_files()

    def _list_files(self) -> list[str]:
        if self.is_git:
            out = subprocess.run(
                ["git", "-C", str(self.root), "ls-files", "-z", "--cached", "--others",
                 "--exclude-standard"],
                check=True, capture_output=True,
            ).stdout.decode("utf-8", "surrogateescape")
            files = {p for p in out.split("\0") if p}
            return sorted(p for p in files if os.path.lexists(self.root / p))
        found = []
        for dirpath, dirnames, filenames in os.walk(self.root):
            rel_dir = os.path.relpath(dirpath, self.root)
            dirnames[:] = [
                d for d in dirnames
                if d not in WALK_SKIP_DIRS
                and not (rel_dir == ".claude" and d == "worktrees")
            ]
            for f in filenames:
                rel = os.path.normpath(os.path.join(rel_dir, f)).replace(os.sep, "/")
                found.append(rel)
        return sorted(found)

    def git(self, *args: str) -> str:
        return subprocess.run(
            ["git", "-C", str(self.root), *args], capture_output=True, check=False
        ).stdout.decode("utf-8", "surrogateescape")

    def text(self, rel: str) -> str | None:
        if rel not in self._text:
            p = self.root / rel
            try:
                self._text[rel] = p.read_text(encoding="utf-8") if p.is_file() else None
            except (UnicodeDecodeError, OSError):
                self._text[rel] = None
        return self._text[rel]

    def lines(self, rel: str) -> list[str]:
        t = self.text(rel)
        return t.splitlines() if t is not None else []

    def select(self, pattern: str) -> list[str]:
        rx = re.compile(pattern)
        return [f for f in self.files if rx.search(f)]


RULES: list[tuple[str, str, object]] = []


def rule(rule_id: str, message: str):
    def deco(fn):
        RULES.append((rule_id, message, fn))
        return fn
    return deco


TEST_PATH = r"(/(test|commonTest|desktopTest|iosTest|uiTest|androidTest|androidUnitTest|androidInstrumentedTest|jvmTest|commonPureTest)/|Test\.kt$)"
KOTLIN_MAIN = r"\.(kt|kts)$"


def is_test(path: str) -> bool:
    return re.search(TEST_PATH, path) is not None


def is_comment(line: str) -> bool:
    s = line.strip()
    return s.startswith(("//", "*", "/*", "#"))


def strip_line_comment(line: str) -> str:
    """Drop a trailing `// ...` comment (not `://` in URLs)."""
    return re.sub(r"(?<!:)//.*$", "", line)


def scan(repo: Repo, files, regex: str, rule_id: str, *, flags=0, skip_comments=True, detail="",
         strip_trailing=False):
    rx = re.compile(regex, flags)
    out = []
    for f in files:
        for i, line in enumerate(repo.lines(f), 1):
            if skip_comments and is_comment(line):
                continue
            if rx.search(strip_line_comment(line) if strip_trailing else line):
                out.append(Violation(rule_id, f, i, line, detail))
    return out


def product_sources(repo: Repo, exts=r"\.(kt|swift)$"):
    return [
        f for f in repo.select(r"^(shared|app|desktopApp|iosApp|cmonet)/")
        if re.search(exts, f) and not is_test(f)
    ]


# --------------------------------------------------------------------------- rules


@rule("no-viewinfo-androidview",
      "Do not reintroduce the retired `ViewInfo` type, `WaterMarkImageView` or an `AndroidView(` "
      "renderer; the editor preview is the Compose two-layer overlay in shared/commonMain/ui.")
def _no_viewinfo(repo: Repo):
    return scan(repo, product_sources(repo), r"\bViewInfo\b|\bWaterMarkImageView\b|\bAndroidView\s*\(",
                "no-viewinfo-androidview", strip_trailing=True)


@rule("no-common-datastore-factory",
      "DataStore stays plain per-platform functions: no `expect`/`actual` store factory in "
      "shared, and Android keeps `PreferenceDataStoreFactory.create(produceFile, migrations)`.")
def _no_common_datastore(repo: Repo):
    rx = r"^\s*(public\s+|internal\s+|private\s+)?(expect|actual)\s+(fun|class|object|val|interface)\b.*(DataStore|dataStore|Preferences|[Ss]tore[A-Z(<]|[Ss]tore\b)"
    files = [f for f in repo.select(r"^shared/src/[^/]+/kotlin/.*\.kt$") if not is_test(f)]
    out = scan(repo, files, rx, "no-common-datastore-factory")
    android = repo.select(r"^shared/src/androidMain/.*\.kt$") + repo.select(r"^app/src/main/.*\.kt$")
    if android and not any("PreferenceDataStoreFactory.create(" in (repo.text(f) or "") for f in android):
        out.append(Violation("no-common-datastore-factory", "shared/src/androidMain", 0,
                             "missing PreferenceDataStoreFactory.create(",
                             "Android DataStore no longer built with PreferenceDataStoreFactory.create("))
    return out


@rule("no-cmonet-in-compose",
      "`CMonet` is wallpaper Material You only: call it from the Android `DynamicColorCapability` "
      "glue (app/.../platform, MyApp), never from shared code or Compose screens.")
def _no_cmonet(repo: Repo):
    files = [f for f in repo.select(r"\.kt$") if not is_test(f)
             and (f.startswith("shared/") or "/ui/" in f)
             and not f.startswith("cmonet/")]
    return scan(repo, files, r"\bCMonet\b", "no-cmonet-in-compose")


LAYOUT_DEF_FILES = {
    "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorLayoutClass.kt",
    "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/LargeScreenPresentation.kt",
}


@rule("large-screen-via-helper",
      "Do not compare widths against the 800 dp breakpoint directly: use "
      "`editorLayoutClass(widthDp)` / `EditorLayoutSpec` and `usesLargeScreenDialog(layoutClass)` so every "
      "surface switches together.")
def _large_screen(repo: Repo):
    files = [f for f in product_sources(repo) if f not in LAYOUT_DEF_FILES]
    rx = (r"(>=?|<=?)\s*800(\.0)?(f|\.dp)?\b|\b800(\.0)?(f|\.dp)?\s*(>=?|<=?)"
          r"|\bEDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP\b|\bEDITOR_LAYOUT_WIDE_MIN_WIDTH_DP\b")
    return scan(repo, files, rx, "large-screen-via-helper")


FONT_EXT = r"\.(ttf|otf|ttc|woff2?)$"
# UI-only fonts (not watermark fonts): Geist Mono for UI digits, ADR-0042-D7.
UI_FONT_FILES = {
    "shared/src/commonMain/composeResources/font/geist_mono_regular.ttf",
    "shared/src/commonMain/composeResources/font/geist_mono_medium.ttf",
}


@rule("no-bundled-watermark-fonts",
      "Text watermarks use system-default fonts: no font files in iOS, desktopMain, "
      "desktopApp or composeResources other than the UI-digit fonts in UI_FONT_FILES; no Room seed "
      "DBs in composeResources (seeds stay in app assets / iosApp Resources/Seed / desktopMain "
      "resources/seed).")
def _no_fonts(repo: Repo):
    out = []
    font_scope = r"^(iosApp/|shared/src/(iosMain|desktopMain)/|desktopApp/src/main/)|/composeResources/"
    for f in repo.files:
        lower = f.lower()
        if re.search(FONT_EXT, lower) and re.search(font_scope, f) and f not in UI_FONT_FILES:
            out.append(Violation("no-bundled-watermark-fonts", f, 0, f, "font file"))
        elif "/composeResources/" in f and re.search(r"\.(db|sqlite3?)$", lower):
            out.append(Violation("no-bundled-watermark-fonts", f, 0, f, "Room seed DB"))
    return out


SHARED_STRINGS = "shared/src/commonMain/composeResources/values/strings.xml"
APP_STRINGS = "app/src/main/res/values/strings.xml"


def _string_entries(repo: Repo, rel: str):
    text = repo.text(rel)
    if text is None:
        return None
    entries = {}
    for el in ET.fromstring(text):
        name = el.get("name")
        if name:
            entries[(el.tag, name)] = ET.tostring(el, encoding="unicode").strip().split(">", 1)[1]
    return entries


@rule("i18n-dual-write",
      "Default-EN strings are dual-written: every key in shared composeResources/values/strings.xml "
      "must also be in app/src/main/res/values/strings.xml (Weblate source) with identical text, "
      "and app/values must not have keys missing from shared. Never hand-edit other locales.")
def _i18n(repo: Repo):
    shared = _string_entries(repo, SHARED_STRINGS)
    app = _string_entries(repo, APP_STRINGS)
    if shared is None or app is None:
        return [Violation("i18n-dual-write", SHARED_STRINGS if shared is None else APP_STRINGS, 0,
                          "missing", "default-locale strings.xml not found")]
    shared_lines = repo.lines(SHARED_STRINGS)
    app_lines = repo.lines(APP_STRINGS)

    def line_of(lines, name):
        needle = f'name="{name}"'
        for i, line in enumerate(lines, 1):
            if needle in line:
                return i
        return 0

    out = []
    for (tag, name), body in shared.items():
        if (tag, name) not in app:
            out.append(Violation("i18n-dual-write", SHARED_STRINGS, line_of(shared_lines, name),
                                 f"{tag}:{name}", f"`{name}` missing from {APP_STRINGS}"))
        elif app[(tag, name)] != body:
            out.append(Violation("i18n-dual-write", APP_STRINGS, line_of(app_lines, name),
                                 f"{tag}:{name}:text", f"`{name}` text differs from {SHARED_STRINGS}"))
    for (tag, name) in app:
        if (tag, name) not in shared:
            out.append(Violation("i18n-dual-write", APP_STRINGS, line_of(app_lines, name),
                                 f"{tag}:{name}:app-only", f"`{name}` missing from {SHARED_STRINGS}"))
    return out


PR_WORKFLOW = ".github/workflows/pr_pre_check.yml"


@rule("no-golden-strict-in-pr-ci",
      "Do not set WATERMARK_GOLDEN_STRICT=true in PR CI: strict goldens are pinned-host "
      "pixel hashes; run them locally with `WATERMARK_GOLDEN_STRICT=true ./gradlew :app:testDebugUnitTest`.")
def _golden(repo: Repo):
    return scan(repo, [PR_WORKFLOW] if repo.text(PR_WORKFLOW) is not None else [],
                r"WATERMARK_GOLDEN_STRICT\s*[:=]\s*[\"']?true", "no-golden-strict-in-pr-ci")


REQUIRED_JOB_NAMES = (
    "Compile + migration safety net (assembleDebug, :shared:desktopTest, app unit tests)",
    "iOS simulator tests + host build (macos)",
)


@rule("pr-ci-shape",
      "PR Checks must start on every PR (no `paths:`/`paths-ignore:` filter; docs-only PRs skip "
      "Gradle inside the jobs), keep the two required job names unchanged, and not package "
      "Desktop installers (unsigned packaging is slow and not a required check).")
def _pr_ci_shape(repo: Repo):
    text = repo.text(PR_WORKFLOW)
    if text is None:
        return [Violation("pr-ci-shape", PR_WORKFLOW, 0, "missing", "workflow file missing")]
    out = scan(repo, [PR_WORKFLOW], r"^\s*paths(-ignore)?\s*:", "pr-ci-shape", detail="path filter")
    out += scan(repo, [PR_WORKFLOW],
                r"\bpackage(Dmg|Msi|Deb|Rpm|Exe|Pkg|DistributionForCurrentOS|Release\w*|UberJarForCurrentOS)\b",
                "pr-ci-shape", detail="desktop packaging")
    for name in REQUIRED_JOB_NAMES:
        if not re.search(r"^\s*name:\s*" + re.escape(name) + r"\s*$", text, re.M):
            out.append(Violation("pr-ci-shape", PR_WORKFLOW, 0, f"job:{name}",
                                 f"required job name missing: {name}"))
    return out


@rule("no-jfilechooser",
      "Swing `JFileChooser` is allowed only as the non-macOS fallback inside "
      "shared/src/desktopMain/.../desktop/DesktopExportFolderChooser.kt; macOS folders use AWT "
      "`FileDialog` directory mode. Route folder picks through `DesktopExportFolderChooser.choose`.")
def _jfilechooser(repo: Repo):
    allowed = "shared/src/desktopMain/kotlin/me/rosuh/easywatermark/desktop/DesktopExportFolderChooser.kt"
    files = [f for f in repo.select(r"^(desktopApp/|shared/src/desktopMain/).*\.kt$")
             if f != allowed and not is_test(f)]
    return scan(repo, files, r"\bJFileChooser\b", "no-jfilechooser")


TRACKING_RX = (
    r"com\.google\.firebase|firebase-|crashlytics|io\.sentry|sentry-(android|kotlin|cocoa)|"
    r"com\.bugsnag|bugsnag-|com\.microsoft\.appcenter|appcenter-|com\.mixpanel|mixpanel-|"
    r"com\.amplitude|amplitude-|com\.appsflyer|appsflyer|com\.adjust\.sdk|adjust-android|"
    r"com\.facebook\.android|facebook-(android|ios|core)|com\.umeng|umeng|com\.tencent\.bugly|bugly|"
    r"play-services-(ads|analytics|measurement)|com\.google\.gms\.google-services|"
    r"com\.datadoghq|com\.newrelic|instabug|flurry|com\.segment\.analytics|onesignal"
)


@rule("no-tracking-sdks",
      "EasyWatermark is fully offline: do not add analytics, crash-reporting, attribution or ads "
      "SDKs (Firebase, Crashlytics, Sentry, Bugsnag, AppCenter, Mixpanel, Amplitude, AppsFlyer, "
      "Adjust, Facebook, Umeng, Bugly, play-services-ads/analytics/measurement, ...).")
def _tracking(repo: Repo):
    files = repo.select(r"(^gradle/libs\.versions\.toml$|\.gradle\.kts$|^buildSrc/.*\.kt$|"
                        r"\.pbxproj$|Package\.resolved$|^gradle\.properties$)")
    return scan(repo, files, TRACKING_RX, "no-tracking-sdks", flags=re.I)


@rule("no-coil-in-pipeline",
      "Coil is for gallery/filmstrip/save thumbs, icon and theme seed only: watermark "
      "preview and export decode stay on the render pipeline — no `coil` imports in render/, "
      "session/ or app utils/bitmap.")
def _coil(repo: Repo):
    files = [f for f in repo.select(r"^(shared|app)/src/.*\.kt$")
             if not is_test(f)
             and re.search(r"/easywatermark/(render|session)/|/easywatermark/utils/bitmap/", f)]
    return scan(repo, files, r"^\s*import\s+coil3?\.", "no-coil-in-pipeline")


@rule("no-swift-export",
      "The iOS production framework is classic ObjC `Shared.framework` "
      "(`binaries.framework { baseName = \"Shared\" }`); do not enable Kotlin Swift export.")
def _swift_export(repo: Repo):
    files = repo.select(r"(\.gradle\.kts$|^gradle\.properties$|^gradle/libs\.versions\.toml$|\.pbxproj$)")
    out = scan(repo, files, r"\bswiftExport\b|swift-export|embedSwiftExportForXcode|SwiftExport",
               "no-swift-export")
    shared = repo.text("shared/build.gradle.kts")
    if shared is not None and not re.search(
            r"binaries\.framework\s*\{[^}]*baseName\s*=\s*\"Shared\"", shared, re.S):
        out.append(Violation("no-swift-export", "shared/build.gradle.kts", 0, "framework",
                             "`binaries.framework { baseName = \"Shared\" }` not found"))
    return out


# Exact line contents that may mention the human-only endpoint. Anything else fails.
CONFIRM_ALLOWED_LINES = {
    "scripts/testmap_console.py": {  # server route definitions + status text
        '"human_confirmation": "console POST /api/confirm only; independent review is not human confirmed",',
        'if path == "/api/confirm":',
    },
    "tests/testmap/web/src/Confirm.tsx": {  # the page's own click handler
        'await post("/api/confirm", { ...payload, token });',
    },
    "tests/testmap/web/src/api-types.ts": {
        "/** POST /api/confirm — ONLY from a human click in the page. Token from",
    },
    "tests/testmap/web/test/behavior.test.tsx": {  # fetch mock assertions, no real call
        'if (path === "/api/confirm") return new Response("{}");',
        '.filter(([path]) => path === "/api/confirm")',
        'path === "/api/confirm"',
    },
    "scripts/testmap_agent_device.py": {"human_confirmation always false here; console POST /api/confirm only"},
    "scripts/testmap_artemis.py": {"human_confirmation console POST /api/confirm only"},
}
CONFIRM_ALLOWED_FILES = {
    "tests/testmap/web/dist/index.html",  # built bundle of Confirm.tsx
    "scripts/check_repo_rules.py",
    "scripts/test_check_repo_rules.py",
}


@rule("confirm-endpoint-human-only",
      "Only a human click in the testmap page may call `POST /api/confirm`; scripts, tests, flows "
      "and agents must not call it (use mocks). If you changed the page handler or server route, "
      "update CONFIRM_ALLOWED_LINES in scripts/check_repo_rules.py.")
def _confirm(repo: Repo):
    out = []
    rx = re.compile(r"api/confirm\b")
    for f in repo.files:
        if f.endswith(".md") or f in CONFIRM_ALLOWED_FILES:
            continue
        text = repo.text(f)
        if text is None or "api/confirm" not in text:
            continue
        allowed = CONFIRM_ALLOWED_LINES.get(f, set())
        for i, line in enumerate(text.splitlines(), 1):
            if rx.search(line) and line.strip() not in allowed:
                out.append(Violation("confirm-endpoint-human-only", f, i, line))
    return out


@rule("store-outputs-untracked",
      "Store-asset outputs and installs stay untracked: goldie/out/, goldie-play/out/ and "
      "node_modules/ must be gitignored and have no tracked files (do not patch node_modules/goldie).")
def _store_outputs(repo: Repo):
    if not repo.is_git:
        return [Violation("store-outputs-untracked", ".gitignore", 0, "no-git", "needs a git checkout")]
    out = []
    probes = ("goldie/out/x.png", "goldie-play/out/x.png", "node_modules/x/index.js")
    ignored = set(repo.git("check-ignore", "--no-index", *probes).splitlines())
    for probe in probes:
        if probe not in ignored:
            out.append(Violation("store-outputs-untracked", ".gitignore", 0, probe, f"{probe} is not ignored"))
    tracked = repo.git("ls-files", "-z").split("\0")
    for f in tracked:
        if re.search(r"^goldie(-play)?/out/|(^|/)node_modules/", f):
            out.append(Violation("store-outputs-untracked", f, 0, f, "tracked output file"))
    return out


SKILL_MIRRORS = ("skills", ".claude/skills", ".agents/skills")
# Markdown under docs/ or eval/ that code reads as data or that documents a data/asset folder
# (not agent instructions).
PROSE_DATA_FILES = {
    "eval/templates/verify.md",  # template filled by scripts/testmap_eval.py (TEMPLATE)
    "docs/design/README.md",  # tokens.json provenance, pinned by EwmDesignTokensTest
    "docs/design/icons/README.md",  # icon SVG sources + generator for EwmIcons
    "docs/design/sticker-pack/README.md",  # built-in sticker sources + regeneration steps
}
# GitHub Release body text; a new one lands with every release.
RELEASE_NOTES_RX = re.compile(r"^docs/release/\d+\.\d+\.\d+-release-notes\.md$")
# Owner decisions recorded after the 2026-12 prose audit; the owner chose to keep them (2026-12-07).
# Their citations of deleted ADRs are left as written (docs-links-resolve skips them).
OWNER_KEPT_ADRS = {
    "docs/adr/0041-reusable-sticker-asset-library.md",
    "docs/adr/0042-design-system-visual-baseline.md",
    "docs/adr/0043-phone-editor-five-tools.md",
    "docs/adr/0044-motion-and-haptics.md",
    "docs/adr/0045-launch-backdrop-and-framing.md",
    "docs/adr/0046-ui-refresh-micro-decisions.md",
    "docs/adr/0047-macos-traffic-lights-on-toolbar-line.md",
}


@rule("no-agent-prose-regrowth",
      "The 2026-12 ablation found skills and docs prose did not improve agent work; encode the "
      "constraint as a rule in scripts/check_repo_rules.py or a test instead")
def _no_prose(repo: Repo):
    out = []
    for f in repo.files:
        if any(f == m or f.startswith(m + "/") for m in SKILL_MIRRORS):
            out.append(Violation("no-agent-prose-regrowth", f, 0, f, "skill file"))
        elif (re.match(r"^(docs|eval)/.*\.md$", f, re.I) and f not in PROSE_DATA_FILES
              and not RELEASE_NOTES_RX.match(f)
              and f not in OWNER_KEPT_ADRS):
            out.append(Violation("no-agent-prose-regrowth", f, 0, f, "markdown prose"))
    return out


MOTION_RX = (r"\b(ewmT|t)ween\s*(<[^>]*>)?\s*\(\s*[1-9]\d*\b"
             r"|\bewmTween\s*(<[^>]*>)?\s*\([^,()]+,\s*[1-9]\d*\b"
             r"|\b(durationMillis|delayMillis|durationMs)\s*=\s*[1-9]\d*\b"
             r"|\bmotionDurationMs\s*\([^,()]+,\s*[1-9]\d*\b")


@rule("motion-tokens",
      "Animation durations in shared commonMain UI come from `EwmTheme.motion` tokens via "
      "`motionDurationMs(policy, EwmTheme.motion.x)` (or `ewmTween(policy, EwmTheme.motion.x, ...)`), "
      "not integer literals in `tween(`, `ewmTween(`, `durationMillis =`, `durationMs =` or "
      "`delayMillis =` (0 for instant is fine). Add a token to `EwmMotion` if none fits.")
def _motion(repo: Repo):
    files = [f for f in repo.select(r"^shared/src/commonMain/.*/ui/.*\.kt$")
             if not f.endswith(("/ui/theme/EwmTheme.kt", "/ui/theme/EwmMotion.kt"))]
    return scan(repo, files, MOTION_RX, "motion-tokens")


MD_LINK_RX = re.compile(r"!?\[[^\]\n]*\]\(\s*<?([^)\s>]+)>?(?:\s+\"[^\"]*\")?\s*\)")
ADR_REF_RX = re.compile(r"\bADR[- ](\d{4})\b|docs/adr/(\d{4})")


def _strip_code(line: str) -> str:
    return re.sub(r"`[^`]*`", "", line)


@rule("docs-links-resolve",
      "Relative links in repository markdown (AGENTS.md, READMEs, ...) must resolve to an existing "
      "file, and ADR-NNNN / docs/adr/NNNN citations must name an ADR that exists; fix the path, or "
      "drop the link or citation and keep the reason in words.")
def _docs_links(repo: Repo):
    adrs = {m.group(1) for f in repo.select(r"^docs/adr/\d{4}-")
            for m in [re.match(r"docs/adr/(\d{4})-", f)] if m}
    files = [f for f in repo.files if f.lower().endswith(".md")
             and not re.search(r"(^|/)node_modules/", f)
             and not os.path.islink(repo.root / f)]
    out = []
    for f in files:
        in_fence = False
        base = (repo.root / f).parent
        for i, raw in enumerate(repo.lines(f), 1):
            if raw.lstrip().startswith(("```", "~~~")):
                in_fence = not in_fence
                continue
            if in_fence:
                continue
            line = _strip_code(raw)
            for m in MD_LINK_RX.finditer(line):
                target = m.group(1)
                if re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*:", target) or target.startswith(("#", "{")):
                    continue
                path = target.split("#", 1)[0].split("?", 1)[0]
                if not path:
                    continue
                path = re.sub(r"%20", " ", path)
                resolved = (repo.root / path.lstrip("/")) if path.startswith("/") else (base / path)
                if not os.path.lexists(resolved):
                    out.append(Violation("docs-links-resolve", f, i, raw, f"broken link: {target}"))
            if f in OWNER_KEPT_ADRS:
                continue
            for m in ADR_REF_RX.finditer(raw):
                num = m.group(1) or m.group(2)
                if num not in adrs:
                    out.append(Violation("docs-links-resolve", f, i, raw, f"no ADR {num} in docs/adr/; drop the citation"))
    return out


@rule("agents-md-budget",
      f"AGENTS.md must stay ≤ {AGENTS_MD_MAX_BYTES} bytes (encode a constraint as a rule here or a "
      "test instead of adding prose) and CLAUDE.md must be a symlink to AGENTS.md.")
def _agents_budget(repo: Repo):
    out = []
    agents = repo.root / "AGENTS.md"
    if not agents.is_file():
        return [Violation("agents-md-budget", "AGENTS.md", 0, "missing", "AGENTS.md missing")]
    size = agents.stat().st_size
    if size > AGENTS_MD_MAX_BYTES:
        out.append(Violation("agents-md-budget", "AGENTS.md", 0, "size",
                             f"{size} bytes > {AGENTS_MD_MAX_BYTES}"))
    claude = repo.root / "CLAUDE.md"
    if not claude.is_symlink() or os.readlink(claude) != "AGENTS.md":
        out.append(Violation("agents-md-budget", "CLAUDE.md", 0, "symlink",
                             "CLAUDE.md is not a symlink to AGENTS.md"))
    return out


@rule("gradle-workers-cap",
      "gradle.properties must keep `org.gradle.workers.max=8` (sustained emulator + Gradle load "
      "freezes the dev machine); CI may pass a lower --max-workers explicitly.")
def _workers(repo: Repo):
    text = repo.text("gradle.properties")
    if text is None or not re.search(r"^\s*org\.gradle\.workers\.max\s*=\s*([1-8])\s*$", text, re.M):
        return [Violation("gradle-workers-cap", "gradle.properties", 0, "workers.max",
                          "org.gradle.workers.max missing or > 8")]
    return []


NETWORK_PERMISSION_RX = r"android\.permission\.(INTERNET|ACCESS_NETWORK_STATE)\b"


@rule("no-internet-permission",
      "EasyWatermark is fully offline: no `android.permission.INTERNET` or `ACCESS_NETWORK_STATE` "
      "in app/, shared/ or cmonet/ AndroidManifest.xml files. If a dependency merges one in, strip "
      "it with `tools:node=\"remove\"` instead of declaring it.")
def _no_internet(repo: Repo):
    files = [f for f in repo.select(r"^(app|shared|cmonet)/src/[^/]+/AndroidManifest\.xml$")
             if not is_test(f)]
    out = []
    rx = re.compile(NETWORK_PERMISSION_RX)
    for f in files:
        for i, line in enumerate(repo.lines(f), 1):
            if rx.search(line) and 'tools:node="remove"' not in line:
                out.append(Violation("no-internet-permission", f, i, line))
    return out


RENDERER_FILE = "app/src/main/java/me/rosuh/easywatermark/render/WatermarkRenderer.kt"


@rule("renderer-is-oracle-only",
      "`:app` `WatermarkRenderer` is the measurement/golden oracle only: production preview and "
      "export go through `CommonWatermarkPipeline`. Call `WatermarkRenderer` only from tests "
      "(app/src/test, androidTest); KDoc/comment mentions are fine.")
def _renderer_oracle(repo: Repo):
    files = [f for f in repo.select(r"^(app|shared|desktopApp|cmonet)/src/.*\.kt$")
             if not is_test(f) and f != RENDERER_FILE]
    return scan(repo, files, r"\bWatermarkRenderer\b", "renderer-is-oracle-only", strip_trailing=True)


@rule("photokit-fast-path-ios-only",
      "`PreviewPurpose.SourceFastPath` is the iOS-only PhotoKit photo-layer slot under a matching overlay: "
      "commonMain declares and evicts it, iosMain fills it; never use it from app/, "
      "shared/androidMain, shared/desktopMain or desktopApp/.")
def _fast_path(repo: Repo):
    files = [f for f in repo.select(
        r"^(app/src/main/|shared/src/(androidMain|desktopMain)/|desktopApp/src/main/).*\.kt$")]
    return scan(repo, files, r"\bSourceFastPath\b", "photokit-fast-path-ios-only", strip_trailing=True)


@rule("no-palette-no-livedata",
      "Do not reintroduce `androidx.palette` (the per-photo content editor theme is retired; colours "
      "come from `EwmTheme`) or `LiveData` "
      "(shared ViewModels expose `StateFlow`; KMP has no LiveData).")
def _palette_livedata(repo: Repo):
    code = [f for f in repo.select(r"^(app|shared|desktopApp|cmonet)/src/.*\.kt$") if not is_test(f)]
    out = scan(repo, code, r"LiveData\b|\bandroidx\.palette\b", "no-palette-no-livedata",
               strip_trailing=True)
    build = repo.select(r"(^gradle/libs\.versions\.toml$|\.gradle\.kts$|^buildSrc/.*\.kt$)")
    out += scan(repo, build, r"androidx\.palette|\bpalette(-ktx)?\b|livedata", "no-palette-no-livedata",
                flags=re.I, strip_trailing=True)
    return out


IOS_INFO_PLIST = "iosApp/iosApp/Info.plist"
LAUNCH_COLORSET = "iosApp/iosApp/Assets.xcassets/LaunchBackground.colorset/Contents.json"


@rule("ios-launch-screen",
      "iosApp Info.plist `UILaunchScreen` must be a dict with `UIColorName` = `LaunchBackground` "
      "(backed by Assets.xcassets/LaunchBackground.colorset) and no `UIImageName`: the iOS launch "
      "fill matches the first screen, no icon. No `UILaunchStoryboardName`.")
def _launch_screen(repo: Repo):
    def bad(detail):
        return Violation("ios-launch-screen", IOS_INFO_PLIST, 0, f"UILaunchScreen:{detail}", detail)
    raw = repo.root / IOS_INFO_PLIST
    if not raw.is_file():
        return [bad("Info.plist missing")]
    try:
        plist = plistlib.loads(raw.read_bytes())
    except Exception as exc:  # noqa: BLE001 - any parse failure is a violation
        return [bad(f"unparseable: {exc}")]
    out = []
    ls = plist.get("UILaunchScreen")
    if not isinstance(ls, dict) or not ls:
        out.append(bad("UILaunchScreen missing or empty"))
    else:
        if ls.get("UIColorName") != "LaunchBackground":
            out.append(bad("UIColorName is not LaunchBackground"))
        if "UIImageName" in ls:
            out.append(bad("UIImageName present"))
    if "UILaunchStoryboardName" in plist:
        out.append(bad("UILaunchStoryboardName present"))
    if LAUNCH_COLORSET not in repo.files:
        out.append(bad("LaunchBackground.colorset missing"))
    return out


@rule("no-dorny-actions",
      "Do not use `dorny/*` GitHub Actions (e.g. dorny/paths-filter): they download from "
      "codeload at job setup and intermittently fail required checks. Classify paths "
      "with `git diff --name-only` inside the job instead.")
def _dorny(repo: Repo):
    files = repo.select(r"^\.github/(workflows|actions)/.*\.ya?ml$")
    return scan(repo, files, r"^\s*-?\s*uses:\s*['\"]?dorny/", "no-dorny-actions")


def _step_run_block(text: str, step_id: str) -> str | None:
    """Return the dedented `run: |` script of the workflow step whose `id:` is step_id."""
    lines = text.splitlines()
    for i, line in enumerate(lines):
        if not re.match(r"^\s*id:\s*['\"]?" + re.escape(step_id) + r"['\"]?\s*$", line):
            continue
        # Step body starts at the `- ` line before the id; search both directions within the step.
        start = i
        while start > 0 and not re.match(r"^\s*-\s", lines[start]):
            start -= 1
        step_indent = len(lines[start]) - len(lines[start].lstrip())
        j = start + 1
        while j < len(lines):
            cur = lines[j]
            ind = len(cur) - len(cur.lstrip())
            if cur.strip() and ind <= step_indent:
                break
            m = re.match(r"^(\s*)run:\s*\|[-+]?\s*$", cur)
            if m:
                run_indent = len(m.group(1))
                body = []
                k = j + 1
                while k < len(lines):
                    b = lines[k]
                    if b.strip() and len(b) - len(b.lstrip()) <= run_indent:
                        break
                    body.append(b)
                    k += 1
                while body and not body[-1].strip():
                    body.pop()
                pad = min((len(b) - len(b.lstrip()) for b in body if b.strip()), default=0)
                return "\n".join(b[pad:] for b in body) + "\n"
            j += 1
        return None
    return None


CLASSIFY_CASES = (
    # (name, must_be_product)
    ("unresolvable BASE_SHA", True),
    ("unresolvable HEAD_SHA (git diff fails after the base resolves)", True),
    ("docs-only diff", False),
    ("Kotlin change", True),
    ("product file renamed to *.md", True),
)


@functools.lru_cache(maxsize=8)
def run_classify_cases(script: str) -> tuple[tuple[str, str], ...]:
    """Execute the classify script in throwaway git repos. Returns (case, problem) failures."""
    failures = []
    git_env = {
        **{k: v for k, v in os.environ.items() if not k.startswith("GIT_")},
        "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1",
        "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.invalid",
        "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.invalid",
        "GIT_TERMINAL_PROMPT": "0",
    }

    def git(cwd, *args):
        return subprocess.run(["git", "-C", str(cwd), *args], env=git_env, check=True,
                              capture_output=True).stdout.decode().strip()

    for name, must_product in CLASSIFY_CASES:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp) / "repo"
            repo.mkdir()
            git(repo, "init", "-q")
            (repo / "README.md").write_text("readme\n", encoding="utf-8")
            (repo / "app").mkdir()
            (repo / "app" / "Main.kt").write_text("fun main() {}\n" * 20, encoding="utf-8")
            git(repo, "add", "-A")
            git(repo, "commit", "-q", "-m", "base")
            base = git(repo, "rev-parse", "HEAD")
            if name == "docs-only diff" or name.startswith("unresolvable"):
                (repo / "README.md").write_text("readme v2\n", encoding="utf-8")
            elif name == "Kotlin change":
                (repo / "app" / "Main.kt").write_text("fun main() { }\n" * 20, encoding="utf-8")
            else:  # rename a product file to *.md, content unchanged (100% similarity)
                git(repo, "mv", "app/Main.kt", "app/Main.md")
            git(repo, "add", "-A")
            git(repo, "commit", "-q", "-m", "head")
            head = git(repo, "rev-parse", "HEAD")
            # A remote that has no such object, so a fetch cannot rescue a bad SHA.
            git(repo, "remote", "add", "origin", str(repo))
            if name == "unresolvable BASE_SHA":
                base = "0" * 39 + "1"
            elif name.startswith("unresolvable HEAD_SHA"):
                head = "0" * 39 + "2"
            out_file = Path(tmp) / "github_output"
            out_file.write_text("", encoding="utf-8")
            script_file = Path(tmp) / "classify.sh"
            script_file.write_text(script, encoding="utf-8")
            env = {**git_env, "EVENT_NAME": "pull_request", "BASE_SHA": base, "HEAD_SHA": head,
                   "GITHUB_OUTPUT": str(out_file)}
            try:
                proc = subprocess.run(["bash", str(script_file)], cwd=repo, env=env,
                                      capture_output=True, timeout=60)
            except subprocess.TimeoutExpired:
                failures.append((name, "script timed out"))
                continue
            values = re.findall(r"^product=(\S*)\s*$", out_file.read_text(encoding="utf-8"), re.M)
            last = values[-1] if values else None
            if must_product:
                if proc.returncode == 0 and last != "true":
                    failures.append((name, f"exit 0 with product={last} (must be product=true or a "
                                           "non-zero exit)"))
            elif proc.returncode != 0 or last != "false":
                failures.append((name, f"exit {proc.returncode} with product={last} (must be "
                                       "exit 0 and product=false)"))
    return tuple(failures)


@rule("pr-classifier-fails-closed",
      "The `classify` step in .github/workflows/pr_pre_check.yml must fail closed: when `git diff` "
      "cannot list the PR's files it must emit product=true (or exit non-zero), docs-only diffs "
      "give product=false, and a product file renamed to *.md still counts as product. Capture "
      "`git diff --no-renames --name-only` into a variable with its exit status checked instead "
      "of reading it through process substitution.")
def _classifier(repo: Repo):
    text = repo.text(PR_WORKFLOW)
    if text is None:
        return [Violation("pr-classifier-fails-closed", PR_WORKFLOW, 0, "missing", "workflow file missing")]
    script = _step_run_block(text, "classify")
    if script is None:
        return [Violation("pr-classifier-fails-closed", PR_WORKFLOW, 0, "no-classify-step",
                          "no step with `id: classify` and a `run: |` block")]
    if shutil.which("bash") is None or shutil.which("git") is None:
        repo.skips["pr-classifier-fails-closed"] = "bash or git not on PATH; classify script not executed"
        return []
    return [Violation("pr-classifier-fails-closed", PR_WORKFLOW, 0, f"case:{name}", f"{name}: {problem}")
            for name, problem in run_classify_cases(script)]


@rule("no-themecompat",
      "`ThemeCompat` is retired: colours, type and shapes come from `EwmTheme` "
      "(shared/commonMain/ui/theme); do not reintroduce a `ThemeCompat` bridge.")
def _no_themecompat(repo: Repo):
    files = [f for f in repo.select(r"^(shared|app|desktopApp|iosApp|cmonet)/.*\.(kt|kts|swift)$")
             if not is_test(f)]
    return scan(repo, files, r"\bThemeCompat\b", "no-themecompat", strip_trailing=True)


@rule("no-material-bottom-sheets",
      "Do not use Material 3 bottom sheets (`ModalBottomSheet`, `BottomSheetScaffold`, "
      "`rememberModalBottomSheetState`): sheets are the kit's `EwmSheet` in "
      "shared/commonMain/ui/kit/overlays.")
def _no_material_sheets(repo: Repo):
    return scan(repo, product_sources(repo, r"\.kt$"),
                r"\b(ModalBottomSheet|BottomSheetScaffold|rememberModalBottomSheetState|"
                r"rememberBottomSheetScaffoldState)\b",
                "no-material-bottom-sheets", strip_trailing=True)


# The only places that may touch platform haptics: the EwmHaptics fallback and the
# per-platform implementations it delegates to.
HAPTICS_IMPL_FILES = {
    "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/haptics/EwmHaptics.kt",
    "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/haptics/IosEwmHaptics.kt",
    "app/src/main/java/me/rosuh/easywatermark/platform/AndroidEwmHaptics.kt",
}


@rule("haptics-via-ewmhaptics",
      "Haptics go through `EwmHaptics` (`currentEwmHaptics().perform(EwmHapticEvent.X)`) and the "
      "events of `EwmHapticEvent`: no `LocalHapticFeedback`, `performHapticFeedback`, `HapticFeedbackConstants`, "
      "UIKit feedback generators or `Vibrator` outside the EwmHaptics implementations "
      "(HAPTICS_IMPL_FILES). Add an event to `EwmHapticEvent` only with an owner decision.")
def _haptics(repo: Repo):
    files = [f for f in product_sources(repo) if f not in HAPTICS_IMPL_FILES]
    rx = (r"\bLocalHapticFeedback\b|\bperformHapticFeedback\s*\(|\bHapticFeedbackConstants\b"
          r"|\bUI(Impact|Selection|Notification)FeedbackGenerator\b|\bVibrator(Manager)?\b"
          r"|\bNSHapticFeedbackManager\b")
    return scan(repo, files, rx, "haptics-via-ewmhaptics", strip_trailing=True)


# --------------------------------------------------------------------------- runner


def load_baseline(root: Path) -> Counter:
    p = root / BASELINE_REL
    c: Counter = Counter()
    if p.is_file():
        for line in p.read_text(encoding="utf-8").splitlines():
            line = line.split("  #", 1)[0].strip()
            if line and not line.startswith("#"):
                c[line] += 1
    return c


def run(root: Path, out=sys.stdout, use_baseline=True) -> tuple[int, dict[str, list[Violation]]]:
    repo = Repo(root)
    baseline = load_baseline(repo.root) if use_baseline else Counter()
    remaining = Counter(baseline)
    results: dict[str, list[Violation]] = {}
    failed = 0
    messages = {rid: msg for rid, msg, _ in RULES}
    for rid, msg, fn in RULES:
        violations = fn(repo)
        results[rid] = violations
        new = []
        baselined = 0
        for v in violations:
            if remaining[v.key] > 0:
                remaining[v.key] -= 1
                baselined += 1
            else:
                new.append(v)
        if new:
            failed += 1
            print(f"FAIL {rid}: {msg}", file=out)
            for v in new:
                loc = f"{v.path}:{v.line}" if v.line else v.path
                extra = f" ({v.detail})" if v.detail else ""
                print(f"  {loc}: [{rid}]{extra} {v.text.strip()[:160]}", file=out)
        elif rid in repo.skips:
            print(f"SKIP {rid}: {repo.skips[rid]}", file=out)
        else:
            note = f" ({baselined} baselined in {BASELINE_REL})" if baselined else ""
            print(f"PASS {rid}{note}", file=out)
    stale = [k for k, n in remaining.items() for _ in range(n)]
    if stale:
        failed += 1
        print(f"FAIL baseline: {len(stale)} stale entr{'y' if len(stale) == 1 else 'ies'} in "
              f"{BASELINE_REL} no longer match a violation; delete these lines:", file=out)
        for k in sorted(stale):
            rid = k.split(" ", 1)[0]
            if rid not in messages:
                k += "  (unknown rule id)"
            print(f"  {k}", file=out)
    return failed, results


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", type=Path, default=DEFAULT_ROOT)
    ap.add_argument("--list", action="store_true", help="print rule ids and messages")
    ap.add_argument("--print-baseline", action="store_true",
                    help="print every current violation as a baseline line (ignores the baseline)")
    args = ap.parse_args(argv)
    if args.list:
        for rid, msg, _ in RULES:
            print(f"{rid}: {msg}")
        return 0
    start = time.monotonic()
    if args.print_baseline:
        _, results = run(args.root, out=open(os.devnull, "w"), use_baseline=False)
        for rid, vs in results.items():
            for v in vs:
                print(f"{v.key}  # {v.path}:{v.line} {v.text.strip()[:80]}")
        return 0
    failed, _ = run(args.root)
    took = time.monotonic() - start
    total = len(RULES)
    if failed:
        print(f"repo rules: {failed} failing ({total} rules, {took:.2f}s)")
        return 1
    print(f"repo rules: all {total} rules pass ({took:.2f}s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
