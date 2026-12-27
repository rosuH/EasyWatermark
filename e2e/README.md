# e2e

Device journeys and Android instrumented tests (L2), the desktop shell check (L2, host), released-version checks (L3) and performance
tripwires (L4) of the verify gate.
Run them through `scripts/verify.sh`; the skill is `skills/verify/SKILL.md`, the decisions ADR-0048
(D9: device locks), ADR-0049 (droidsim) and ADR-0053 (vphone).

## Layout

| Path | What |
|---|---|
| `verify.py`, `verify_lib.py`, `verify_record.py` | The gate: selection from the diff, devices, runs, verdict, records. Schema of `journeys.json` in `verify.py`'s docstring. |
| `test_verify.py` | Gate tests with stub `gradlew` / `adb` / `android` / `maestro` / `xcrun` / `xcodebuild` / `sw_vers` (macOS). One of them: `python3 -I e2e/test_verify.py VerifyTest.<test>` |
| `vphone.py`, `test_vphone.py` | The virtual iPhone: its machine, the device build, and the executor that runs the flow files there; its tests, with a stub guest and a stub `vphone-cli`. |
| `run_tests.py` | Runs every `test_*.py` in up to 6 processes: `python3 -I e2e/run_tests.py`. The gate runs it when a file in `e2e/` changed. |
| `journeys.json` | One entry per journey: flow, platforms, setup, export check, and the `docs/testmap/map.yaml` edges it `covers`. |
| `flows/` | Maestro flows; `flows/subflows/` shared steps (pick, open editor, export); `flows/scripts/` host JS a flow calls. |
| `setup/` | Per-journey setup scripts (device state before a flow). |
| `prepare_media.py` | Puts fixtures A (2099) and B (2098) into the device's photo library; the default setup. |
| `check_export.py` | Host-side oracle for an exported file: decodes, fixture size, watermark pixels present, EXIF/GPS gone. `desktop <folder>` reads a folder instead of a device. |
| `fixtures/` | The fixture JPEGs and `make_fixture.py`, which regenerates them. |
| `perf/` | L4: `verify_perf.py` and the recorded `baseline.json`. |
| `run_journey.py` | Runs one Maestro journey N times without the gate. |

## What a change selects

`VERIFY_DRY_RUN=1 scripts/verify.sh` prints the selection without running it, with one note for each rule below.

| Change | Runs |
|---|---|
| Shared UI page (`PAGES` in `verify.py`) | All in-process tests, the journeys on the page's edges and on those of the pages that import it, and `pick-edit-export` |
| Other shared UI (theme, icons, kit, editor hosts) | All in-process tests and the journeys on every shared UI edge |
| A flow, subflow, setup script or fixture | The journeys that use it, and the timings of those with `perf`. No known user: every journey |
| `journeys.json` | The entries that were added or changed, and their timings |
| `verify.py`, `verify_lib.py`, `run_journey.py` | One journey for each way to run one |
| `vphone.py` | The same, of the iOS journeys on vphone only |
| `verify_record.py`, `run_tests.py`, `test_*.py`, `perf/` | No journey (`perf/`: all performance metrics) |
| `values-<language>/strings.xml` | In-process tests only |
| Gradle files | Everything except release-only journeys |

Any change in `e2e/` other than Markdown also runs the gate's own unit tests.

To register a page: add its files and its `docs/testmap/map.yaml` edges to `PAGES`. Do this only for code that
nothing but its host screens uses. Imports between pages are found by themselves; use without an import, from the
same package, is not.

## Tiers

| Tier | Runs |
|---|---|
| `quick` | In-process tests and droidsim. The rest of the selection is `UNCOVERED` |
| `change` (default) | Everything the change selects except device timings (cold start, export time). The report names the ones still owed |
| `merge` | `change` plus those timings. Run it once, before the merge |
| `release` | Everything on every platform; the gate's own unit tests only when `--platform` includes `desktop` (the default) |

If a `PASS` run already covers the tree, `merge` runs only the owed timings and names that run in its report. If
nothing is owed, it ends at once. A failed timing leaves the tree verified for `--status`; `--status --tier merge`
says whether timings are still owed.

## Run one journey

The app must already be built and installed on the device (`scripts/verify.sh` does both; or
`:app:assembleDebug` + `adb install`, or the gate's iOS build in `build/verify/ios-derived`).

```bash
python3 -I e2e/run_journey.py pick-edit-export android emulator-5584 --times 3
python3 -I e2e/run_journey.py pick-edit-export ios <EWM-Verify udid>
python3 -I e2e/vphone.py build && python3 -I e2e/run_journey.py pick-edit-export ios vphone --times 5
```

It runs setup, the flow and the export check like the gate, with no retry. Logs go to
`build/verify/logs/local-<id>-<platform>-<n>.log`. Entries with a `kind` are not Maestro journeys:
run an `xcuitest` with `xcodebuild ... -only-testing:<target> test` (the gate builds the UI tests first and
then uses `test-without-building`), an `instrumented` one with
`adb shell am instrument -w -e class <target> me.rosuh.easywatermark.debug.test/androidx.test.runner.AndroidJUnitRunner`
after installing `:app:assembleDebugAndroidTest` (several classes: separate them with commas). It works the same
on the emulator and on a droidsim started with `ANDROID_CLI_APKSIM=1 android apksim -- adbd --port <port>
--headless --instance <name>`; use another port and name than the gate's 5611 and `ewm-verify`.

## Order of a run

1. Gradle tests, and the JVM metric.
2. Every build: the Android app and its test APK, the iOS app for vphone (built and signed) and for the simulator, and its
   UI tests. Then the size metrics and the desktop check.
3. Two lanes at the same time. Android: droidsim, then the emulator. iOS: vphone, then the simulator. A lane with
   nothing to run does not start.
4. Timings on a device (cold start, export), after both lanes, with one device up at a time.

Nothing is built while a lane runs. `--serial` runs the iOS lane after the Android lane, for debugging or a weak
machine. The report lists Android before iOS, whichever was faster. When a lane breaks with an exception, or the run
gets Ctrl-C or a plain `kill`, both lanes stop their device and give back their lock before the run exits.

## Several runs at once

Every run on this machine uses the same devices, so runs from different worktrees queue. There is one lock
per device, a file in `~/.cache/easywatermark-verify/`:

| Lock | Device |
|---|---|
| `android.lock` | the emulator (`emulator-5584`) |
| `ios.lock` | the simulator `EWM-Verify` |
| `droidsim.lock` | the droidsim instance `ewm-verify` |
| `vphone-ewm-verify.lock` | the vphone machine `ewm-verify` |

- A lane holds a lock only while it uses that device, including its shutdown, and never two at once. No lane
  waits for the other one, so two runs cannot block each other. The run builds before it queues; the first iOS
  run on a machine takes the lock once more, briefly, to create the simulator.
- A waiting run prints the holder's pid and worktree, since when it has the lock, and how long this run has
  waited. The report lists each wait.
- `VERIFY_DEVICE_WAIT` is the longest wait per lock in seconds (default 3600, `0` = do not wait). After that,
  the checks that need the device are `UNCOVERED` with the reason. droidsim entries then run on the emulator,
  or are `UNCOVERED` in `quick`; vphone entries run on the simulator.
- `--status`, `VERIFY_DRY_RUN=1`, `--skip-device` and checks without a device never wait. `quick` waits only for
  droidsim.
- `--reuse-device` takes the same lock, whichever device it ends up on. The lock does not protect that device from
  its owner.
- `run_journey.py` takes the lock when its device is one of the gate's.
- When a run dies, even from `kill -9`, the lock is free at once. Do not delete the lock files. After `kill -9`
  the emulator, and a Maestro flow that was running, can outlive the run and disturb the next one: stop a run
  with a plain `kill`, which cleans up.
- A checkout without this change does not know the locks and uses the devices at any time.

To use a gate device by hand, hold its lock for as long as your command runs. Keep `-k`: without it, `lockf`
deletes the file. Do not wrap `scripts/verify.sh` or `run_journey.py` like this: they take the lock themselves
and would wait for yours.

```bash
mkdir -p ~/.cache/easywatermark-verify
lockf -k ~/.cache/easywatermark-verify/android.lock <command>
```

The lock does not limit CPU load: builds in other sessions still slow device checks and performance metrics.

## Add a journey

1. Only for a cross-process path (system picker, share, save, permission prompts). Anything that stays
   in the app's process gets an in-process test instead (see the skill).
2. Write the flow under `flows/`. Use app `testTag` ids, no coordinate taps; select media by its
   capture-date label (`2099`, `2098`); end with assertions. `maestro hierarchy` shows the screen.
3. Register it in `journeys.json` with the edges it asserts in `covers`.
4. Prove it stable: `run_journey.py <id> <platform> <device> --times 3` on each platform.
5. Break the product code it guards once, see it fail, revert.

Gestures Maestro cannot do (two-finger pinch and rotate) use a platform test registered with a
`kind`: `xcuitest` (`iosApp/iosAppUITests`, target `iosAppUITests/<Class>/<test>`) or
`instrumented` (`app/src/androidTest`, target `<package>.<Class>[#method]` or a list of them; every
attempt starts on empty app data). Both cover their edges like a journey.

## Instrumented tests and droidsim

An instrumented entry with `"device": "droidsim"` runs on droidsim, the `android apksim` subcommand of
Google's Android CLI: our app on the Android 17 framework as a host process, ready in 1 to 2 seconds.

| Tier | Where these entries run |
|---|---|
| `quick` | droidsim. Not available: `UNCOVERED` |
| `change`, `merge` | droidsim, before the emulator boots. Not available: the emulator |
| `release` | droidsim and the emulator |

- "Not available" means that the pack `~/.android/cli/packs/<android --version>/apksim` is missing, port
  5611 is taken, two starts failed, or another run held droidsim for longer than `VERIFY_DEVICE_WAIT`. The
  report gives the reason. The gate never downloads the pack; the first manual
  `ANDROID_CLI_APKSIM=1 android apksim -- version` does (about 277 MB).
- A test that fails on droidsim is retried once there, then it is a `FAIL`. It is not tried on the emulator.
- The gate starts a new instance `ewm-verify` for each attempt and removes it afterwards.
- Only for tests that stay in our app's process. droidsim has no MediaStore and no Photo Picker, Maestro
  does not start there, and `pm clear` / `am force-stop` hang while the app runs. Get a photo from
  `DevicePhoto` (`ui/DeviceUi.kt`): it shares a file through the app's own FileProvider.
- The test must pass on the emulator too, or the fallback loses coverage.
- `"paths"` lists the changed paths, besides the test's own source, that select the entry: the code it
  checks and its helpers.
- Timings on droidsim are not performance numbers.

## iOS journeys on vphone

An iOS journey with `"device": "vphone"` runs on vphone, a virtual iPhone with real iOS: the device build,
the real picker, permission alerts and share sheet. Maestro cannot drive it, so `vphone.py` runs the same
flow file over the machine's socket. The key applies to the entry's iOS run only.

| Tier | Where these entries run |
|---|---|
| `quick` | nowhere: `UNCOVERED` |
| `change`, `merge` | vphone, before the simulator boots. Not available: the simulator |
| `release` | vphone and the simulator |

- "Not available" means that `~/.local/share/vphone` has no CLI, there is neither the machine `ewm-verify` with
  its snapshot `photos` nor a template (`vphone-cli vm template list`), another run held the machine for longer
  than `VERIFY_DEVICE_WAIT`, it was started by hand, or two starts failed. The report gives the reason.
  `python3 -I e2e/vphone.py check` says without a run whether it is on disk.
- Only the lane finds out whether the machine starts, and it builds nothing. So the simulator's app is built before
  the lanes too, also when every iOS journey of the run is on vphone.
- The gate never downloads vphone, firmware or a template: set those up by hand. With a template on disk it
  clones and seeds a missing machine itself, in about a minute. To seed it again: `vphone-cli vm delete ewm-verify`.
- A journey that fails on vphone is retried once there, from the snapshot, then it is a `FAIL`.
- The executor supports only the commands that our iOS flows use (`COMMANDS` in `vphone.py`). Anything else is an
  error before the flow starts; add it there with Maestro's semantics and a test in `test_vphone.py`.
- It finds the fixture photos by their colour blocks and system alerts by text recognition. A flow that reads an
  alert must match the text of that iOS version.
- To opt an entry in: five passes in a row with `run_journey.py <id> ios vphone --times 5`, and one failure on a
  wrong expectation. It must pass on the simulator too, or the fallback loses coverage.
- `kind` entries, `baseline` entries and every timing stay on the simulator.

The desktop shell has no device: `"kind": "desktop-headless"` (platforms `["desktop"]`) runs
`:desktopApp:run --args='--headless <fixture> <out>'` once and then `check_export.py desktop <out>`.
It covers only the edges its headless save path asserts (`export-save-success`). The window's own
paths (pick, add more, sticker import, show in folder, font then export, preview gestures) are
covered in-process by `desktopApp/src/test/.../DesktopWindowShellTest`, which drives the real window
composition with only its OS edges (`DesktopWindowEdges`: native file dialogs, `Desktop.open`, the
`SwingWindow`) replaced; those edges themselves never run in a check.

## Setup scripts and export checks

- `setup` runs as `python3 -I <setup> <platform> <device>` before every attempt; non-zero fails the
  attempt. Scripts import `prepare_media.py` for fixtures and `adb` helpers. Examples: `media_ab.py`
  (fixtures A and B), `share_in.py` (Android ACTION_SEND into the editor), `export_blocked.py`
  (blocks the export folder; the flow unblocks it through a one-shot host helper on 127.0.0.1),
  `crash_twice.py`, `ios_privacy_reset.py`.
- `"exportCheck": true` runs `check_export.py <platform> <device> <start>` after the flow; only files
  created after the flow started count. `exportCheckArgs` are appended: `--format png`,
  `--any-colour` (sticker watermark, not Black text), `--count N` or `--count android=N,ios=M`.
- L3 entries (`baseline`, `baselineFlow`) need the released build cached in
  `build/verify/baseline/<tag>/` (`*.apk`, `*.app`); the gate never builds or downloads it. Build the
  tag's debug app in a scratch `git worktree` and copy it there.
- A `perf` entry (`"metric": "export_ms"`, `from` / `to` Maestro steps) feeds L4 export time; keep
  nothing conditional between the two steps. `"tier": "release"` keeps an expensive entry out of
  the default tier.

## Known limits

- Flows match English UI strings; the gate's devices are en-US.
- System picker and share-sheet ids can change with an OS update and break L2 without a product
  change; the gate retries once and reports a pass on retry as flaky.
- The L1 Roborazzi goldens are compared only on the macOS major version they were recorded on (`GOLDEN_MACOS`
  in `verify.py`), because text edges differ on others; elsewhere the comparison is `UNCOVERED`.
- Android journeys need macOS `sips` or ImageMagick (`magick` / `convert`) on the host for the
  export check.
- Simulator and emulator timings only catch gross regressions; a performance claim needs a
  physical device.
- iOS has no share-in or open-in, and no export-failure journey: add-only Photos access, once
  denied, is only granted again in Settings.
