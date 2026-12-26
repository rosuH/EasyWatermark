# ADR-0049: droidsim is the gate's fast Android device; the emulator keeps the cross-process paths

**Status:** Accepted (owner 2026-12-26)
**Date:** 2026-12-26
**Owner direction:** “作为我们 e2e 验证的标准容器环境” (vphone-cli and droidsim), then “接入 droidsim”
**Amends:** ADR-0048 (D3 layer L2, D5 devices, and what `--tier quick` runs)
**Related:** ADR-0010 (golden policy), ADR-0031 (what is not a PR required check)

## Context

Every Android device check of the gate runs on the emulator `EWM_API35`. `--tier quick` therefore has no Android runtime at all, and the instrumented render tests in `app/src/androidTest` are not run by the gate.

droidsim is the `android apksim` subcommand of Google's Android CLI. It runs one app on the Android 17 (API 37) framework as a host process. Measured on the owner's Mac on 2026-12-26 with CLI 1.1.17205650 and the debug app:

| Works | Does not work |
|---|---|
| Device ready in about 1 s; first frame in about 0.3 s | Maestro: its instrumentation does not start |
| Launch, editor, live watermark preview, taps, pinch | MediaStore: every insert returns null |
| The 11 render and export-codec instrumented tests, in about 2 s | Photo Picker: no activity handles `PICK_IMAGES` |
| UiAutomation: Compose test tags as view ids, two-finger input, screenshots | `am force-stop` and `pm clear` hang while the app runs |

The three entries that this ADR adds took 3 to 12 s each on droidsim on a quiet machine, with a new instance and both installs included. On an emulator that was already up they took 4 to 18 s, and the editor checks came down to 4 to 5 s after several runs in a row. So the gain is the emulator boot that `quick` does not need, not a faster test.

The subcommand is hidden behind `ANDROID_CLI_APKSIM=1` and has no stability promise.

## Decision

- **0049-D1 — A second Android device in L2.** The gate can run an `instrumented` entry of `e2e/journeys.json` on droidsim. The entry opts in with `"device": "droidsim"`. The report names the device that ran each check.
- **0049-D2 — Only our own app, in one process.** droidsim runs: launch and editor-panel checks, the Android render and codec tests, and the preview gestures. The system picker, the in-app gallery, share, permissions, export to the gallery, crash recovery, upgrade (L3) and performance (L4) stay on the emulator.
- **0049-D3 — Tests, not a second UI driver.** These checks are instrumented tests that pass on the emulator too. The gate does not script droidsim's own control commands, so losing droidsim loses speed and not coverage.
- **0049-D4 — Fallback is visible, and a failure is final.** When droidsim is absent or does not start, the entry runs on the emulator and the report gives the reason. In `--tier quick` there is no emulator, so the entry is `UNCOVERED`. A test that fails on droidsim, or an app that does not install there, is retried once on droidsim and is then a `FAIL`. It is not run on the emulator to get a pass.
- **0049-D5 — `quick` runs L1 plus the droidsim entries.** `--tier release` runs these entries on both devices, because droidsim is API 37 only and is not a shipping device.
- **0049-D6 — The gate never downloads.** Calling `android apksim` without its pack starts a download of about 277 MB, and the `android` launcher downloads the CLI itself when that is missing. So the gate looks for the pack folder on disk before it runs `android` at all. Installing or updating it is a manual step.
- **0049-D7 — Own instance.** The gate uses its own port and instance, starts each entry on empty app data, and removes the instance at the end. It does not touch other droidsim instances.

## Not decided here

vphone-cli (a virtual iPhone) is the owner's intended iOS counterpart. It has not been tried. Maestro does not support physical iPhones, which is how a vphone guest appears, so the iOS journeys cannot move to it as they are. It needs its own spike and ADR.

## Consequences

- An Android runtime check becomes cheap enough for every change, before the emulator boots.
- The render tests in `app/src/androidTest` join the gate.
- These tests get their photo from the app's own FileProvider and not from MediaStore, so the preview-gesture test no longer covers a MediaStore source. The emulator journeys still do.
- UiAutomation can answer from a stale node cache, which made a correct screen look wrong. The test helper clears that cache before each read; the call needs API 34.
- A pass on droidsim says nothing about MediaStore, vendor behaviour, API 23–36 or R8.
- A CLI update can change or remove droidsim. D3 and D4 keep the gate working on the emulator in that case.
- Rollback: remove `"device": "droidsim"` from the entries; they run on the emulator.
