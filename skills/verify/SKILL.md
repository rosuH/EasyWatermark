---
name: verify
description: >
  Verify an EasyWatermark change with the local gate and get a machine verdict
  (PASS / FAIL / UNCOVERED). Use after any product-code change, for 验证, 跑测试,
  跑链路, 合入前, 上线前, run e2e, or when a device journey, screenshot golden or
  performance baseline needs to be added or repaired. Docs-only changes do not
  need it.
---

# verify

Name this skill when used. Decision records: `docs/adr/0048-verify-gate-replaces-testmap-confirm.md` (D9 for concurrent runs), `docs/adr/0049-droidsim-fast-android-device.md` for droidsim, and `docs/adr/0053-vphone-ios-device.md` for vphone.

## Run it

```bash
scripts/verify.sh                 # default tier "change": checks selected from the diff
scripts/verify.sh --tier quick    # in-process and droidsim checks, for fast iteration
scripts/verify.sh --tier merge    # before a merge: "change" plus the device timings; only those when the tree already passed
scripts/verify.sh --tier release  # everything on every platform
scripts/verify.sh --status        # is the current tree already verified? (no builds)
scripts/verify.sh --status --tier merge   # ... and are its device timings measured?
```

- Exit code and last line are the verdict: `0 PASS`, `1 FAIL`, `2 UNCOVERED`.
- The report is `build/verify/latest.md` (and `latest.json`); each run keeps its own folder under `build/verify/runs/`.
- Useful flags: `--platform android,ios,desktop`, `--skip-device`, `--skip-build`, `--rerun` (force Gradle tests to execute), `--serial` (Android and iOS checks one after the other), `--base <ref>`.
- When other Gradle work may be running, set `VERIFY_GRADLE_LOCK=<file>` so builds queue instead of overlapping. Keep to one Gradle build at a time (`AGENTS.md`, Ask first).
- Android and iOS checks run at the same time, after all builds. Do not start a build of your own next to them: it slows the device checks.
- Runs from other worktrees share the gate's devices, so a run may wait. It prints which run holds the device and for how long it has waited. Let it wait; do not stop the other run and do not delete the lock file. After `VERIFY_DEVICE_WAIT` seconds (default 3600) the affected checks are `UNCOVERED`: report that and run the gate again later. To drive a gate device by hand, take its lock first (`e2e/README.md`, "Several runs at once").
- The gate boots and shuts down its own devices. Do not pass `--reuse-device` unless the owner asked: it clears the app's data on that device.
- Entries with `"device": "droidsim"` run on droidsim (`android apksim`) when its pack is installed. The gate never installs or updates it. Without it they run on the emulator, or are `UNCOVERED` in `quick`; the report line `droidsim unavailable:` gives the reason. Report that line.
- iOS journeys with `"device": "vphone"` run on a virtual iPhone (vphone, machine `ewm-verify`) with a device build when vphone and a machine template are on disk. The gate never downloads them. Without them they run on the simulator; the report line `vphone unavailable:` gives the reason. Report that line.

What runs it without anyone asking:

- **Claude Code Stop hook** (`.claude/settings.json` → `scripts/verify-stop-hook.sh`): an agent cannot end its turn while product files differ from the last verified tree. It runs no builds; it only reads `--status`, and blocks once per stop.
- **Pre-push hook** (`scripts/hooks/pre-push`), opt-in per clone with `git config core.hooksPath scripts/hooks`: an unverified tree runs the quick tier (droidsim checks included); `FAIL` blocks the push. It waits when another run holds droidsim.
- **Nightly workflow** (`.github/workflows/verify-nightly.yml`): release tier on `master`.

## Read the verdict

- **PASS:** every selected check ran and passed. Report it with the run folder.
- **FAIL:** open the failing check's log from the summary. Fix the product code when the change caused it. Only change a flow, golden or baseline when the behaviour changed on purpose, and say so in your report.
- **UNCOVERED:** nothing failed, but something the diff needs has no assertion or could not run. List every item to the owner. Do not describe the change as verified.
- The line `device timings owed before the merge` is not a gap in the verdict. Report it, and run `scripts/verify.sh --tier merge` before the merge.
- A check marked `flaky` passed on its one retry; mention it.
- A test that fails on droidsim, or a journey that fails on vphone, is a `FAIL`. Do not move it to the emulator or the simulator to get a pass.

## What the diff selects

`VERIFY_DRY_RUN=1 scripts/verify.sh` prints the selection and why it is small; nothing runs. A change inside a shared UI page (about, gallery, recovery, export, an editor tool) runs that page's journeys and `pick-edit-export`; shared UI outside a page runs every shared UI journey. To register a new page, add its files and edges to `PAGES` in `e2e/verify.py`. The rules are in `e2e/README.md`, "What a change selects".

## Layers

| Layer | What | Where |
|---|---|---|
| L1 in-process | Gradle tests, Roborazzi screenshot compare; after a change in `e2e/`, the gate's own tests | `shared/src/*Test`, `app/src/test`, goldens in `shared/src/desktopTest/roborazzi/`, `e2e/test_*.py` |
| L2 device journeys | Maestro flows for cross-process paths, plus the exported-file check; on desktop, the `:desktopApp` `--headless` export with the same check | `e2e/flows/`, `e2e/journeys.json`, `e2e/check_export.py` |
| L2 instrumented tests | Render and codec tests, editor smoke test, preview gestures: on droidsim, in the release tier on the emulator too | `app/src/androidTest`, entries with `"kind": "instrumented"` in `e2e/journeys.json` |
| L3 released-version regression | Install the last release, create state, install the current build over it | journeys with `baseline` in `e2e/journeys.json` |
| L4 performance tripwire | Cold start and export time (tiers `merge` and `release` only), pipeline throughput, package size against baselines | `e2e/perf/` |

`docs/testmap/map.yaml` is the inventory of paths (edges) with owners and test refs. A path is covered when a passing journey lists it in `covers`, or a test it references passed (not skipped) in this run's JUnit results of a task that compiles the changed code. A platform shell (`app`, `iosApp`, `desktopApp`) counts only journeys on its own platform and refs tagged `platform:` with it.

## Add or repair coverage

1. **Prefer in-process.** If the path does not leave the app's process, write a test in `shared/src/uiTest` or `desktopTest` (inject a fake pick result; see `L1ProductUiTest`) and reference it from the edge in `docs/testmap/map.yaml` (add the `copy.yaml` rows the guard test asks for).
2. **Device journey only for cross-process paths** (system picker, share, save, permission prompts). Write a Maestro flow under `e2e/flows/` that ends in assertions; use app `testTag` ids, no coordinate taps; pick media by its 2099 label. Inspect the screen with `maestro hierarchy`. Register it in `e2e/journeys.json` with the edges it asserts. Prove three consecutive passes per platform before registering. Maestro cannot pinch or rotate: for a two-finger gesture register an XCUITest (`"kind": "xcuitest"`) or an `app/src/androidTest` class (`"kind": "instrumented"`) instead; see `e2e/README.md`.
   **Needs a real Android runtime but stays in our app** (Android raster, codecs, the live preview): an instrumented test with `"device": "droidsim"`. It must pass on the emulator too, so no MediaStore, picker or other app.
3. **Golden:** tests live in `desktopTest`. Record with `./gradlew --max-workers=8 :shared:recordRoborazziDesktop --tests '<class>'`, check the image by eye, verify with `:shared:verifyRoborazziDesktop`. Goldens are recorded on macOS.
4. **Performance baseline:** `scripts/verify.sh --perf-record` on the gate's devices, only for an intended change. Simulator numbers catch gross regressions; a performance claim still needs physical-device evidence.
5. Prove a new check can fail: break the product code it guards once, see `FAIL`, revert.

## Limits

- Replays use no model and no network. Use model-driven exploration (Agent Device, mobile-mcp) only to look at a changed screen or to author a flow; it never decides the verdict.
- Flows match English UI strings on en-US devices.
- For a visual change, attach before/after captures to your report; goldens cover only the listed surfaces.
