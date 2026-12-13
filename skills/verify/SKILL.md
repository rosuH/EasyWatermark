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

Name this skill when used. Decision record: `docs/adr/0048-verify-gate-replaces-testmap-confirm.md`.

## Run it

```bash
scripts/verify.sh                 # default tier "change": checks selected from the diff
scripts/verify.sh --tier quick    # in-process only, for fast iteration
scripts/verify.sh --tier release  # everything on every platform
scripts/verify.sh --status        # is the current tree already verified? (no builds)
```

- Exit code and last line are the verdict: `0 PASS`, `1 FAIL`, `2 UNCOVERED`.
- The report is `build/verify/latest.md` (and `latest.json`); each run keeps its own folder under `build/verify/runs/`.
- Useful flags: `--platform android,ios,desktop`, `--skip-device`, `--skip-build`, `--rerun` (force Gradle tests to execute), `--base <ref>`.
- When other Gradle work may be running, set `VERIFY_GRADLE_LOCK=<file>` so builds queue instead of overlapping. Keep to one Gradle build at a time (`AGENTS.md`, Machines).
- The gate boots and shuts down its own devices. Do not pass `--reuse-device` unless the owner asked: it clears the app's data on that device.

What runs it without anyone asking:

- **Claude Code Stop hook** (`.claude/settings.json` → `scripts/verify-stop-hook.sh`): an agent cannot end its turn while product files differ from the last verified tree. It runs no builds; it only reads `--status`, and blocks once per stop.
- **Pre-push hook** (`scripts/hooks/pre-push`), opt-in per clone with `git config core.hooksPath scripts/hooks`: an unverified tree runs the quick tier; `FAIL` blocks the push.
- **Nightly workflow** (`.github/workflows/verify-nightly.yml`): release tier on `master`.

## Read the verdict

- **PASS:** every selected check ran and passed. Report it with the run folder.
- **FAIL:** open the failing check's log from the summary. Fix the product code when the change caused it. Only change a flow, golden or baseline when the behaviour changed on purpose, and say so in your report.
- **UNCOVERED:** nothing failed, but something the diff needs has no assertion or could not run. List every item to the owner. Do not describe the change as verified.
- A check marked `flaky` passed on its one retry; mention it.

## Layers

| Layer | What | Where |
|---|---|---|
| L1 in-process | Gradle tests, Roborazzi screenshot compare | `shared/src/*Test`, `app/src/test`, goldens in `shared/src/desktopTest/roborazzi/` |
| L2 device journeys | Maestro flows for cross-process paths, plus the exported-file check; on desktop, the `:desktopApp` `--headless` export with the same check | `e2e/flows/`, `e2e/journeys.json`, `e2e/check_export.py` |
| L3 released-version regression | Install the last release, create state, install the current build over it | journeys with `baseline` in `e2e/journeys.json` |
| L4 performance tripwire | Cold start, export time, pipeline throughput, package size against baselines | `e2e/perf/` |

`docs/testmap/map.yaml` is the inventory of paths (edges) with owners and test refs. A path is covered when a passing journey lists it in `covers`, or a test it references passed (not skipped) in this run's JUnit results of a task that compiles the changed code. A platform shell (`app`, `iosApp`, `desktopApp`) counts only journeys on its own platform and refs tagged `platform:` with it.

## Add or repair coverage

1. **Prefer in-process.** If the path does not leave the app's process, write a test in `shared/src/uiTest` or `desktopTest` (inject a fake pick result; see `L1ProductUiTest`) and reference it from the edge in `docs/testmap/map.yaml` (add the `copy.yaml` rows the guard test asks for).
2. **Device journey only for cross-process paths** (system picker, share, save, permission prompts). Write a Maestro flow under `e2e/flows/` that ends in assertions; use app `testTag` ids, no coordinate taps; pick media by its 2099 label. Inspect the screen with `maestro hierarchy`. Register it in `e2e/journeys.json` with the edges it asserts. Prove three consecutive passes per platform before registering. Maestro cannot pinch or rotate: for a two-finger gesture register an XCUITest (`"kind": "xcuitest"`) or an `app/src/androidTest` class (`"kind": "instrumented"`) instead; see `e2e/README.md`.
3. **Golden:** tests live in `desktopTest`. Record with `./gradlew --max-workers=8 :shared:recordRoborazziDesktop --tests '<class>'`, check the image by eye, verify with `:shared:verifyRoborazziDesktop`. Goldens are recorded on macOS.
4. **Performance baseline:** `scripts/verify.sh --perf-record` on the gate's devices, only for an intended change. Simulator numbers catch gross regressions; a performance claim still needs physical-device evidence.
5. Prove a new check can fail: break the product code it guards once, see `FAIL`, revert.

## Limits

- Replays use no model and no network. Use model-driven exploration (Agent Device, mobile-mcp) only to look at a changed screen or to author a flow; it never decides the verdict.
- Flows match English UI strings on en-US devices.
- For a visual change, attach before/after captures to your report; goldens cover only the listed surfaces.
