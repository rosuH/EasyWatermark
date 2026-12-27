#!/usr/bin/env python3
"""Self-test for scripts/check_repo_rules.py.

Builds a minimal clean fixture tree, proves it passes, then seeds one violation
per rule and proves that rule (and only a failure exit) is reported. Also
checks baseline semantics (baselined violation passes; stale entry fails).
"""

from __future__ import annotations

import io
import os
import shutil
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_repo_rules as rules  # noqa: E402

PKG = "kotlin/me/rosuh/easywatermark"
STRINGS = '<resources>\n    <string name="ok">OK</string>\n</resources>\n'
CLASSIFY_FIXED = """          set -euo pipefail
          if [ "$EVENT_NAME" != "pull_request" ]; then
            echo "product=true" >> "$GITHUB_OUTPUT"
            exit 0
          fi
          if ! git cat-file -e "${BASE_SHA}^{commit}"; then
            git fetch --no-tags --prune --depth=1 origin "$BASE_SHA"
          fi
          if ! changed="$(git diff --no-renames --name-only "$BASE_SHA" "$HEAD_SHA")"; then
            echo "product=true" >> "$GITHUB_OUTPUT"
            exit 0
          fi
          product=false
          while IFS= read -r f; do
            [ -z "$f" ] && continue
            if [[ "$f" == *.md || "$f" == fastlane/* ]]; then
              continue
            fi
            product=true
            break
          done <<< "$changed"
          echo "product=$product" >> "$GITHUB_OUTPUT"
"""
# The pre-fix shape: process substitution hides a failing git diff, and rename detection
# reports only the new *.md path.
CLASSIFY_OLD_READ = """          product=false
          while IFS= read -r f; do
            [ -z "$f" ] && continue
            if [[ "$f" == *.md || "$f" == fastlane/* ]]; then
              continue
            fi
            product=true
            break
          done < <(git diff --name-only "$BASE_SHA" "$HEAD_SHA")
"""
WORKFLOW = """name: PR Checks
on:
  pull_request:
    branches: [master]
jobs:
  classify:
    runs-on: ubuntu-latest
    steps:
      - name: Classify product vs docs-only
        id: classify
        env:
          BASE_SHA: x
        run: |
""" + CLASSIFY_FIXED + """
  build:
    name: Compile + migration safety net (assembleDebug, :shared:desktopTest, app unit tests)
    runs-on: ubuntu-latest
    steps:
      # WATERMARK_GOLDEN_STRICT=true stays local only
      - run: ./gradlew :app:testDebugUnitTest
  ios:
    name: iOS simulator tests + host build (macos)
    runs-on: macos-latest
    steps:
      - run: ./gradlew :shared:iosSimulatorArm64Test --max-workers=4
"""

PLIST = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>UILaunchScreen</key>
	<dict>
		<key>UIColorName</key>
		<string>LaunchBackground</string>
	</dict>
</dict>
</plist>
"""
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="28" />
</manifest>
"""

CLEAN = {
    "AGENTS.md": "# Agents\n\nSee [readme](README.md).\n",
    "README.md": "# App\n\nBack to [agents](AGENTS.md).\n",
    "docs/testmap/map.yaml": "nodes: []\n",
    "iosApp/iosApp/Info.plist": PLIST,
    "iosApp/iosApp/Assets.xcassets/LaunchBackground.colorset/Contents.json": "{}\n",
    "app/src/main/AndroidManifest.xml": MANIFEST,
    ".github/workflows/repo_rules.yml": "jobs:\n  r:\n    steps:\n      - uses: actions/checkout@v4\n",
    f"app/src/main/java/me/rosuh/easywatermark/render/WatermarkRenderer.kt":
        "/** Oracle only. */\nobject WatermarkRenderer { fun compose() = Unit }\n",
    f"app/src/test/java/me/rosuh/easywatermark/render/WatermarkRendererGoldenTest.kt":
        "val x = WatermarkRenderer.compose()\n",
    f"app/src/main/java/me/rosuh/easywatermark/ui/about/AboutViewModel.kt":
        "// was LiveData via asLiveData(); now StateFlow\nval s = MutableStateFlow(0)\n",
    f"shared/src/commonMain/{PKG}/render/PreviewPurpose.kt": "enum class PreviewPurpose { SourceFastPath }\n",
    f"shared/src/iosMain/{PKG}/ui/IosHost.kt": "val p = PreviewPurpose.SourceFastPath\n",
    "gradle.properties": "org.gradle.workers.max=8\n",
    "gradle/libs.versions.toml": '[libraries]\ncoil = { module = "io.coil-kt.coil3:coil" }\n',
    ".gitignore": "out/\nnode_modules/\n",
    ".github/workflows/pr_pre_check.yml": WORKFLOW,
    "shared/build.gradle.kts": 'kotlin {\n  iosArm64().binaries.framework {\n    baseName = "Shared"\n  }\n}\n',
    f"shared/src/androidMain/{PKG}/data/CreateDataStore.android.kt":
        "fun create() = PreferenceDataStoreFactory.create(produceFile = { f }, migrations = m)\n",
    f"shared/src/commonMain/{PKG}/ui/EditorLayoutClass.kt":
        "const val EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP: Float = 800f\n"
        "fun editorLayoutClass(w: Float) = w >= EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP\n",
    f"shared/src/commonMain/{PKG}/ui/Panel.kt":
        "val fadeMs = motionDurationMs(policy, EwmTheme.motion.durPanel)\n"
        "val spec = tween<Float>(durationMillis = fadeMs)\nval snap = tween<Float>(durationMillis = 0)\n"
        "val ease = ewmTween<Float>(policy, EwmTheme.motion.durView, EwmTheme.motion.easeStandard)\n"
        "currentEwmHaptics().perform(EwmHapticEvent.Select)\n"
        "// ViewInfo, CMonet, ThemeCompat and ModalBottomSheet are retired; >= 800 in a comment is fine\n",
    f"shared/src/commonMain/{PKG}/ui/image/Thumbs.kt": "import coil3.ImageLoader\n",
    f"shared/src/desktopMain/{PKG}/desktop/DesktopExportFolderChooser.kt":
        "import javax.swing.JFileChooser\nval c = JFileChooser()\n",
    "shared/src/desktopTest/resources/fonts/NotoSans-Regular.ttf": "font",
    "shared/src/commonMain/composeResources/font/geist_mono_regular.ttf": "ui font",  # UI_FONT_FILES
    f"shared/src/commonMain/{PKG}/ui/haptics/EwmHaptics.kt":
        "fun currentEwmHaptics() = ComposeEwmHaptics(LocalHapticFeedback.current)\n",
    f"shared/src/iosMain/{PKG}/ui/haptics/IosEwmHaptics.kt": "val g = UISelectionFeedbackGenerator()\n",
    "app/src/main/java/me/rosuh/easywatermark/platform/AndroidEwmHaptics.kt":
        "fun play(v: View) = v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)\n",
    f"shared/src/uiTest/{PKG}/uitest/haptics/RecordingFeedback.kt":
        "CompositionLocalProvider(LocalHapticFeedback provides fake) { content() }\n",
    # A pending owner-decision ADR may cite ADRs deleted by the audit, and is not prose regrowth.
    "docs/adr/0041-reusable-sticker-asset-library.md": "# 0041\n\nRelated: ADR-0011, ADR-0042.\n",
    "docs/design/README.md": "# Design tokens\n",  # PROSE_DATA_FILES
    "skills/verify/SKILL.md": "# verify\n",  # OWNER_KEPT_SKILLS
    "docs/release/9.9.9-release-notes.md": "notes\n",  # RELEASE_NOTES_RX
    "shared/src/commonMain/composeResources/values/strings.xml": STRINGS,
    "app/src/main/res/values/strings.xml": STRINGS,
    f"app/src/main/java/me/rosuh/easywatermark/platform/AndroidDynamicColorCapability.kt": "val x = CMonet.isDynamicColorAvailable()\n",
}


def build(root: Path, extra: dict[str, str] | None = None, drop: tuple[str, ...] = ()):
    files = dict(CLEAN)
    files.update(extra or {})
    for rel, content in files.items():
        if rel in drop:
            continue
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")
    if "CLAUDE.md" not in files:
        os.symlink("AGENTS.md", root / "CLAUDE.md")
    subprocess.run(["git", "init", "-q", str(root)], check=True)
    subprocess.run(["git", "-C", str(root), "add", "-A"], check=True)


def check(root: Path):
    buf = io.StringIO()
    failed, results = rules.run(root, out=buf)
    return failed, results, buf.getvalue()


def seed(path: str, content: str):
    return lambda root: _write(root / path, content)


def _write(p: Path, content: str):
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(content, encoding="utf-8")


def _append(rel: str, text: str):
    def apply(root: Path):
        with open(root / rel, "a", encoding="utf-8") as fh:
            fh.write(text)
    return apply


def _replace(rel: str, old: str, new: str):
    def apply(root: Path):
        p = root / rel
        content = p.read_text(encoding="utf-8")
        assert old in content, (rel, old)
        p.write_text(content.replace(old, new), encoding="utf-8")
    return apply


def _track_output(root: Path):
    _write(root / "goldie/out/shot.png", "png")
    subprocess.run(["git", "-C", str(root), "add", "-f", "goldie/out/shot.png"], check=True)


def _unignore(root: Path):
    (root / ".gitignore").write_text("node_modules/\n", encoding="utf-8")


def _claude_not_symlink(root: Path):
    (root / "CLAUDE.md").unlink()
    _write(root / "CLAUDE.md", "copy\n")


PUSH_WITH_FILTER = "  push:\n    branches:\n      - master\n    # Cache fill only.\n    paths-ignore:\n      - '**.md'\n"

# Allowed shapes that sit close to a violation: every rule must still pass.
POSITIVE = [
    ("path filter under push, after pull_request",
     _replace(".github/workflows/pr_pre_check.yml", "    branches: [master]\n",
              "    branches: [master]\n" + PUSH_WITH_FILTER)),
    ("path filter under push, before pull_request",
     _replace(".github/workflows/pr_pre_check.yml", "  pull_request:\n", PUSH_WITH_FILTER + "  pull_request:\n")),
]

NEGATIVE = [
    ("no-viewinfo-androidview", seed(f"app/src/main/java/me/rosuh/easywatermark/ui/Old.kt",
                                     "val v: ViewInfo = ViewInfo()\n")),
    ("no-viewinfo-androidview", seed(f"shared/src/androidMain/{PKG}/ui/Preview.kt",
                                     "AndroidView(factory = { ctx -> View(ctx) })\n")),
    ("no-common-datastore-factory", seed(f"shared/src/commonMain/{PKG}/data/Store.kt",
                                         "expect fun createDataStore(): DataStore<Preferences>\n")),
    ("no-common-datastore-factory", _replace(f"shared/src/androidMain/{PKG}/data/CreateDataStore.android.kt",
                                             "PreferenceDataStoreFactory.create(", "DataStoreFactory.create(")),
    ("no-cmonet-in-compose", seed(f"shared/src/commonMain/{PKG}/ui/Theme.kt", "val c = CMonet.getColor()\n")),
    ("large-screen-via-helper", seed(f"shared/src/commonMain/{PKG}/ui/Pane.kt",
                                     "if (maxWidth >= 800.dp) DualPane() else Stack()\n")),
    ("large-screen-via-helper", seed(f"shared/src/commonMain/{PKG}/ui/Pane2.kt",
                                     "val wide = w >= EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP\n")),
    ("no-bundled-watermark-fonts", seed("shared/src/desktopMain/resources/fonts/NotoSans-Regular.ttf", "f")),
    ("no-bundled-watermark-fonts", seed("iosApp/iosApp/Resources/NotoSansSC.otf", "f")),
    ("no-bundled-watermark-fonts", seed("shared/src/commonMain/composeResources/files/ewm-db-eng.db", "db")),
    ("no-bundled-watermark-fonts", seed("shared/src/commonMain/composeResources/font/noto_sans_sc.otf", "f")),
    ("i18n-dual-write", seed("shared/src/commonMain/composeResources/values/strings.xml",
                             STRINGS.replace("</resources>", '    <string name="new_key">New</string>\n</resources>'))),
    ("i18n-dual-write", seed("app/src/main/res/values/strings.xml", STRINGS.replace(">OK<", ">Okay<"))),
    ("no-golden-strict-in-pr-ci", _append(".github/workflows/pr_pre_check.yml",
                                          "      - run: WATERMARK_GOLDEN_STRICT=true ./gradlew :app:testDebugUnitTest\n")),
    ("no-golden-strict-in-pr-ci", _append(".github/workflows/pr_pre_check.yml",
                                          "    env:\n      WATERMARK_GOLDEN_STRICT: 'true'\n")),
    ("pr-ci-shape", _replace(".github/workflows/pr_pre_check.yml", "    branches: [master]\n",
                             "    branches: [master]\n    paths-ignore: ['**.md']\n")),
    ("pr-ci-shape", _replace(".github/workflows/pr_pre_check.yml", "  pull_request:\n    branches: [master]\n",
                             PUSH_WITH_FILTER + "  pull_request:\n    branches:\n      - master\n"
                             "  # Comment at another indent.\n    paths:\n      - 'app/**'\n")),
    ("pr-ci-shape", _replace(".github/workflows/pr_pre_check.yml", "host build (macos)", "host build")),
    ("pr-ci-shape", _append(".github/workflows/pr_pre_check.yml",
                            "      - run: ./gradlew :desktopApp:packageDistributionForCurrentOS\n")),
    ("no-jfilechooser", seed(f"desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
                             "val chooser = JFileChooser()\n")),
    ("no-tracking-sdks", _append("gradle/libs.versions.toml",
                                 'firebase-bom = { module = "com.google.firebase:firebase-bom" }\n')),
    ("no-tracking-sdks", seed("app/build.gradle.kts",
                              'dependencies { implementation("io.sentry:sentry-android:7.0.0") }\n')),
    ("no-coil-in-pipeline", seed(f"shared/src/commonMain/{PKG}/render/Decode.kt", "import coil3.ImageLoader\n")),
    ("no-swift-export", _append("shared/build.gradle.kts", "kotlin { swiftExport { moduleName = \"Shared\" } }\n")),
    ("no-swift-export", seed("shared/build.gradle.kts", "kotlin { iosArm64() }\n")),
    ("store-outputs-untracked", _track_output),
    ("store-outputs-untracked", _unignore),
    ("no-agent-prose-regrowth", seed("skills/foo/SKILL.md", "# foo\n")),
    ("no-agent-prose-regrowth", seed(".claude/skills/foo/scripts/run.py", "print(1)\n")),
    ("no-agent-prose-regrowth", seed(".agents/skills/foo/SKILL.md", "# foo\n")),
    ("no-agent-prose-regrowth", seed("docs/adr/0050-new-fork.md", "# ADR 0050\n")),
    ("no-agent-prose-regrowth", seed("docs/CONTEXT.md", "# Context\n")),
    ("no-agent-prose-regrowth", seed("eval/README.md", "# Eval\n")),
    ("motion-tokens", seed(f"shared/src/commonMain/{PKG}/ui/Fade.kt", "fadeIn(tween(300))\n")),
    ("motion-tokens", seed(f"shared/src/commonMain/{PKG}/ui/compose/Size.kt",
                           "val s = tween<IntSize>(durationMillis = 220, easing = Linear)\n")),
    ("motion-tokens", seed(f"shared/src/commonMain/{PKG}/ui/Delay.kt", "val d = motionDurationMs(policy, 120)\n")),
    ("motion-tokens", seed(f"shared/src/commonMain/{PKG}/ui/kit/Chip.kt",
                           "val s = ewmTween<Color>(policy, 160, EwmTheme.motion.easeStandard)\n")),
    ("motion-tokens", seed(f"shared/src/commonMain/{PKG}/ui/kit/Fill.kt", "val s = ewmTween(160)\n")),
    ("docs-links-resolve", seed("README.md", "See [missing](./nope.md).\n")),
    ("docs-links-resolve", seed("iosApp/README.md", "See [adr](../docs/adr/0029-x.md).\n")),
    ("docs-links-resolve", seed("AGENTS.md", "Per ADR-0099 we do this.\n")),
    ("docs-links-resolve", _append("docs/adr/0041-reusable-sticker-asset-library.md",
                                   "See [spec](./missing-spec.md).\n")),
    ("agents-md-budget", seed("AGENTS.md", "x" * (rules.AGENTS_MD_MAX_BYTES + 1))),
    ("agents-md-budget", _claude_not_symlink),
    ("gradle-workers-cap", seed("gradle.properties", "org.gradle.parallel=true\n")),
    ("gradle-workers-cap", seed("gradle.properties", "org.gradle.workers.max=16\n")),
    ("no-viewinfo-androidview", seed(f"shared/src/androidMain/{PKG}/ui/Legacy.kt",
                                     "val v = WaterMarkImageView(ctx)\n")),
    ("no-internet-permission", _replace("app/src/main/AndroidManifest.xml", "</manifest>",
                                        '    <uses-permission android:name="android.permission.INTERNET" />\n</manifest>')),
    ("no-internet-permission", seed("cmonet/src/main/AndroidManifest.xml",
                                    '<manifest><uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/></manifest>\n')),
    ("renderer-is-oracle-only", seed(f"app/src/main/java/me/rosuh/easywatermark/ui/MainViewModel.kt",
                                     "val bmp = WatermarkRenderer.compose() // export\n")),
    ("renderer-is-oracle-only", seed(f"app/src/main/java/me/rosuh/easywatermark/render/Bridge.kt",
                                     "import me.rosuh.easywatermark.render.WatermarkRenderer\n")),
    ("photokit-fast-path-ios-only", seed(f"shared/src/desktopMain/{PKG}/render/DesktopPreview.kt",
                                         "repo.put(PreviewPurpose.SourceFastPath, bmp)\n")),
    ("photokit-fast-path-ios-only", seed(f"app/src/main/java/me/rosuh/easywatermark/render/Fast.kt",
                                         "val p = PreviewPurpose.SourceFastPath\n")),
    ("no-palette-no-livedata", seed(f"app/src/main/java/me/rosuh/easywatermark/ui/VM.kt",
                                    "val state = MutableLiveData<Int>()\n")),
    ("no-palette-no-livedata", seed(f"app/src/main/java/me/rosuh/easywatermark/ui/Seed.kt",
                                    "import androidx.palette.graphics.Palette\n")),
    ("no-palette-no-livedata", _append("gradle/libs.versions.toml",
                                       'palette = { module = "androidx.palette:palette-ktx" }\n')),
    ("ios-launch-screen", _replace("iosApp/iosApp/Info.plist", "LaunchBackground", "SystemBackground")),
    ("ios-launch-screen", _replace("iosApp/iosApp/Info.plist", "\t</dict>\n</dict>",
                                   "\t\t<key>UIImageName</key>\n\t\t<string>LaunchIcon</string>\n\t</dict>\n</dict>")),
    ("ios-launch-screen", _replace("iosApp/iosApp/Info.plist",
                                   "\t\t<key>UIColorName</key>\n\t\t<string>LaunchBackground</string>\n", "")),
    ("pr-classifier-fails-closed", _replace(".github/workflows/pr_pre_check.yml",
                                            CLASSIFY_FIXED[CLASSIFY_FIXED.index("          if ! changed"):],
                                            CLASSIFY_OLD_READ
                                            + '          echo "product=$product" >> "$GITHUB_OUTPUT"\n')),
    ("pr-classifier-fails-closed", _replace(".github/workflows/pr_pre_check.yml",
                                            "git diff --no-renames --name-only", "git diff --name-only")),
    ("pr-classifier-fails-closed", _replace(".github/workflows/pr_pre_check.yml",
                                            '          if ! changed="$(git diff --no-renames --name-only "$BASE_SHA" "$HEAD_SHA")"; then\n'
                                            '            echo "product=true" >> "$GITHUB_OUTPUT"\n'
                                            '            exit 0\n'
                                            '          fi\n',
                                            '          changed="$(git diff --no-renames --name-only "$BASE_SHA" "$HEAD_SHA" || true)"\n')),
    ("pr-classifier-fails-closed", _replace(".github/workflows/pr_pre_check.yml", "id: classify", "id: paths")),
    ("no-dorny-actions", _append(".github/workflows/repo_rules.yml", "      - uses: dorny/paths-filter@v3\n")),
    ("privileged-workflow-no-pr-code", seed(".github/workflows/after.yml",
                                            "on:\n  workflow_run:\n    workflows: [PR Checks]\njobs:\n  a:\n"
                                            "    steps:\n      - uses: actions/checkout@v4\n")),
    ("no-themecompat", seed("app/src/main/java/me/rosuh/easywatermark/ui/Theme.kt",
                            "val c = ThemeCompat.colorScheme()\n")),
    ("no-themecompat", seed(f"shared/src/commonMain/{PKG}/ui/theme/ThemeCompat.kt",
                            "object ThemeCompat { val x = 1 }\n")),
    ("no-material-bottom-sheets", seed(f"shared/src/commonMain/{PKG}/ui/TemplateSheet.kt",
                                       "import androidx.compose.material3.ModalBottomSheet\n")),
    ("no-material-bottom-sheets", seed(f"shared/src/commonMain/{PKG}/ui/Panel2.kt",
                                       "val st = rememberModalBottomSheetState()\n")),
    ("haptics-via-ewmhaptics", seed(f"shared/src/commonMain/{PKG}/ui/kit/Tap.kt",
                                    "LocalHapticFeedback.current.performHapticFeedback(HapticFeedbackType.LongPress)\n")),
    ("haptics-via-ewmhaptics", seed("app/src/main/java/me/rosuh/easywatermark/ui/Buzz.kt",
                                    "view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)\n")),
    ("haptics-via-ewmhaptics", seed(f"shared/src/iosMain/{PKG}/ui/IosTap.kt",
                                    "UIImpactFeedbackGenerator().impactOccurred()\n")),
]


def main():
    failures = []
    with TemporaryDirectory() as tmp:
        clean = Path(tmp) / "clean"
        clean.mkdir()
        build(clean)
        failed, results, output = check(clean)
        if failed:
            failures.append(f"clean fixture should pass:\n{output}")

        covered = set()
        for i, (rule_id, mutate) in enumerate(NEGATIVE):
            root = Path(tmp) / f"neg{i}"
            shutil.copytree(clean, root, symlinks=True)
            mutate(root)
            failed, results, output = check(root)
            hit = [rid for rid, vs in results.items() if vs]
            if not failed or rule_id not in hit:
                failures.append(f"#{i} {rule_id}: seeded violation not reported (hit={hit})\n{output}")
            elif hit != [rule_id]:
                failures.append(f"#{i} {rule_id}: unrelated rules also fired: {hit}\n{output}")
            elif f"FAIL {rule_id}:" not in output:
                failures.append(f"#{i} {rule_id}: no FAIL line\n{output}")
            covered.add(rule_id)

        for i, (name, mutate) in enumerate(POSITIVE):
            root = Path(tmp) / f"pos{i}"
            shutil.copytree(clean, root, symlinks=True)
            mutate(root)
            failed, _, output = check(root)
            if failed:
                failures.append(f"{name}: should pass:\n{output}")

        missing = {rid for rid, _, _ in rules.RULES} - covered
        if missing:
            failures.append(f"rules without a negative test: {sorted(missing)}")

        # Baseline: a baselined violation passes; the entry goes stale once fixed.
        root = Path(tmp) / "baseline"
        shutil.copytree(clean, root, symlinks=True)
        seed(f"shared/src/commonMain/{PKG}/ui/Fade.kt", "fadeIn(tween(300))\n")(root)
        _, results, _ = check(root)
        key = results["motion-tokens"][0].key
        _write(root / rules.BASELINE_REL, f"# header\n{key}  # Fade.kt\n")
        failed, _, output = check(root)
        if failed or "PASS motion-tokens (1 baselined" not in output:
            failures.append(f"baselined violation should pass:\n{output}")
        (root / f"shared/src/commonMain/{PKG}/ui/Fade.kt").write_text("fadeIn(tween(fadeMs))\n", encoding="utf-8")
        failed, _, output = check(root)
        if not failed or "stale" not in output:
            failures.append(f"stale baseline entry should fail:\n{output}")
        # Line shifts keep the key stable.
        (root / f"shared/src/commonMain/{PKG}/ui/Fade.kt").write_text("\n\n  fadeIn(tween(300))\n", encoding="utf-8")
        failed, _, output = check(root)
        if failed:
            failures.append(f"baseline key should survive line shifts:\n{output}")

        # No bash/git: the classifier rule prints a visible SKIP instead of passing silently.
        real_which = rules.shutil.which
        rules.shutil.which = lambda name: None if name == "bash" else real_which(name)
        try:
            failed, _, output = check(clean)
        finally:
            rules.shutil.which = real_which
        if failed or "SKIP pr-classifier-fails-closed:" not in output:
            failures.append(f"missing bash should SKIP the classifier rule visibly:\n{output}")

    # The live workflow's classify step passes every case.
    live = (Path(__file__).resolve().parents[1] / rules.PR_WORKFLOW).read_text(encoding="utf-8")
    script = rules._step_run_block(live, "classify")
    if script is None:
        failures.append("live pr_pre_check.yml has no classify run block")
    elif rules.run_classify_cases(script):
        failures.append(f"live classify step fails: {rules.run_classify_cases(script)}")

    assert not failures, "\n\n".join(failures)
    print(f"PASS: clean fixture + {len(NEGATIVE)} seeded violations across "
          f"{len(rules.RULES)} rules + {len(POSITIVE)} allowed shapes + baseline semantics")


if __name__ == "__main__":
    main()
