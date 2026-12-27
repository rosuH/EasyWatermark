# ADR-0053: vphone is the gate's standard iOS device; the simulator is its fallback

**Status:** Accepted (owner 2026-12-27; proposed 2026-12-26)
**Date:** 2026-12-26
**Owner direction:** “作为我们 e2e 验证的标准容器环境” (vphone-cli and droidsim), then “写 ADR 并接入”
**Amends:** ADR-0048 (D3 layer L2, D5 devices, D9 device locks, D10 selection, D12 lanes)
**Related:** ADR-0049 (droidsim, the Android counterpart)

## Context

Every iOS journey of the gate runs on the simulator `EWM-Verify`. The simulator runs a simulator build of the app, not the device build that ships, and Maestro drives it.

vphone-cli runs a virtual iPhone on Apple Silicon: real iOS firmware in a virtual machine, controlled over a local socket. It installs device builds. Maestro does not support physical iPhones, which is how such a guest appears, so the existing flows cannot run there through Maestro.

Measured on the owner's Mac on 2026-12-26 with vphone 3.4.6, iOS 26.6.2 and the debug device build:

| Works | Does not work as it is |
|---|---|
| New machine from the local template in 7 s; boot in 5 to 9 s | Maestro |
| Revert to a snapshot, boot, install the app and reach the photo picker: 18 s | Picker photos have the label “Photo” only, without the capture date that the flows select by |
| Compose test tags, labels, values, and the selected and disabled states; one read takes 0.03 to 0.25 s | System permission alerts are not in the element tree |
| Pick, colour, export; the exported file passes `check_export.py` | Share-sheet elements have coordinates relative to the sheet, not to the screen |
| Font search with typed text, once the guest's keyboard suggestions are off | Reinstalling the app does not give a known permission state |
| App launch and control with the guest network off | Release build, two-finger gestures, upgrade: not tried |

The two gaps in the picker and the alerts have a deterministic answer without a model. The fixture photos are flat colour blocks, so a thumbnail identifies them. Every sampled pixel is compared, not a mean, because a watermarked export of the fixture must not match: the right fixture has 0% of the pixels off, its own export 8.7%, the other fixture 100%. The alert texts are read from the screen by the text recognition in vphone, in 0.6 to 0.75 s.

Nine journeys then passed five times in a row on the same day, and all nine passed in a full gate run. On 2026-12-27 the flows of eight of them had changed on `master` (photo selection, share without saving). Those eight passed five times in a row again, and all nine passed in a full run of the gate with two lanes: 25 journeys in 12.4 minutes, no retry. One run takes 7 s (cold launch) to 61 s (first run), about as long as on the simulator with Maestro. The gain is the device build on real iOS, not speed.

**The app can crash when the element tree is read.** It happened once in the first 28 runs, and not in the 49 runs of 2026-12-27: a memory error in Compose Multiplatform 1.12.0 (`AccessibilityElement.isAlive`) when an accessibility client asked for an element while the screen was changing. The crash is in the product, so VoiceOver users could hit it too.

## Decision

- **0053-D1 — A second iOS device in L2.** The gate can run an iOS Maestro journey on vphone. The entry opts in with `"device": "vphone"`, which applies to its iOS run only. The report names the device that ran each check.
- **0053-D2 — One flow file, two drivers.** A small executor, `e2e/vphone.py`, reads the existing Maestro flow files and runs them over vphone's socket. There is no second set of flows. It supports only the commands that our iOS flows use. An unknown command or option is an error, never a skipped step.
- **0053-D3 — The same assertions.** Text and ids match as in Maestro: the whole string, as a regular expression. The executor may differ from Maestro only in how it finds something that the element tree does not show: a fixture photo by its thumbnail, a system alert by its recognised text. It answers the photo alert when `launchApp` grants access, as Maestro grants it before the launch, and restarts the running wait once after that. It is stricter in two points: the app must stay in front with the same process, and a tap that an alert swallows is a failure. It has no fixed screen positions and no model. Apple words the photo alerts differently per iOS version; a flow names each wording in full.
- **0053-D4 — Fallback is visible, and a failure is final.** When vphone is absent or does not start, the journey runs on the simulator and the report gives the reason. A machine that another gate run uses is waited for, like every device of the gate (0048-D9), and the journey falls back only after `VERIFY_DEVICE_WAIT`. A machine that was started by hand, or left by a killed run, is not waited for. A journey that fails on vphone is retried once there, from the snapshot, and is then a `FAIL`. It is not run on the simulator to get a pass. A device build that fails or does not install is a `FAIL` too, not a reason to fall back.
- **0053-D5 — Tiers.** `quick` does not use vphone, because it needs a device build. `change` and `merge` run the opted-in journeys on vphone. `release` runs them on vphone and on the simulator, because vphone's iOS is patched and because two drivers check each other.
- **0053-D6 — What stays on the simulator.** The preview-gesture XCUITest, upgrade from a released version (L3) and performance (L4). Timings from vphone are not performance numbers, so the timings of 0048-D11 stay on the simulator.
- **0053-D7 — The gate never downloads or installs vphone.** It looks for the CLI and a local machine template on disk. Without them, D4 applies. The firmware download of about 12 GB and the first setup are manual steps.
- **0053-D8 — Own machine.** The gate uses its own machine, `ewm-verify`, cloned from the local template, with the guest network off. Its snapshot holds the two fixture photos and was taken before the app was ever opened, so each run starts with unanswered permission prompts. The gate stops only a machine that it started, and does not touch other machines.
- **0053-D9 — Entry by evidence.** An entry gets `"device": "vphone"` only after five consecutive passes on vphone without a retry, and after its check was seen to fail on a deliberate product fault or a wrong expectation.
- **0053-D10 — Place in the run.** vphone is the first step of the iOS lane (0048-D12), with a device lock of its own. Its machine is stopped and the lock is free before the lane takes the simulator. The device build is made and signed before the lanes start. A change to `e2e/vphone.py` selects one journey for each way to run one on vphone (0048-D10).

## Host security

vphone is a third-party program and is not notarized by Apple. It needs no `sudo`, no change to System Integrity Protection and no Apple account on this Mac. Its helper process holds only the hypervisor entitlement. The guest gets no personal account, no personal photos and no signing key: the app is signed ad hoc for the guest. An update of vphone is a manual step with a checksum check.

## Consequences

- The iOS journeys run the device build on real iOS system processes: photo picker, permission alerts, share sheet and Photos.
- A run with vphone journeys builds the iOS app twice, for the device and for the simulator, also when no check needs the simulator. Only the lane learns whether vphone starts, and nothing is built once a lane runs. The second build took 10 to 60 s.
- On a machine without vphone, a change to `e2e/vphone.py` can pass on the simulator. The report shows the fallback, and the unit tests of the executor run in any case.
- We own a small driver. A new Maestro command in an iOS flow needs support in the executor, and its unit tests fail until then.
- To avoid the crash above, the executor reads the tree only while the screen is at rest. That makes it rarer and does not remove it. When it happens, the journey fails and the crash report is in the run's logs.
- vphone uses 3 to 4 GB of memory while it runs, now at the same time as the Android emulator, and about 35 GB of disk with firmware, template and machines.
- A pass on vphone is not a pass on an unmodified iPhone. Performance and camera or hardware claims still need a physical device.
- vphone tracks private Apple interfaces and can stop working after a macOS update. D4 keeps the gate working on the simulator in that case.
- Rollback: remove `"device": "vphone"` from the entries; they run on the simulator with Maestro.
