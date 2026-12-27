# ADR-0048: One verification gate with a machine verdict replaces Testmap replay and Human Confirm

**Status:** Accepted (owner 2026-12-26; proposed 2026-12-12). D9, the device locks: Accepted (owner 2026-12-27; proposed 2026-12-26). D10 to D12, a faster gate: Accepted (owner 2026-12-27; proposed 2026-12-27).
**Date:** 2026-12-12
**Owner direction:** “现在的技术方案和思路已经完全过时，并且使用起来非常复杂/还需要我手工确认” and “每个改动都能够自动走到测试流程，而不是需要我手动去推进”
**Supersedes:** ADR-0037 (Agent Device testmap adapter), ADR-0038 (continuous routes), ADR-0039 (model-directed journey), and the Testmap contract in `docs/testmap/historical-adr-0032-e2e-test-map-and-harness.md`
**Related:** ADR-0009 (EXIF stripped on export), ADR-0010 (golden policy), ADR-0031 (what is not a PR required check)
**Research and results:** `docs/agents/e2e-redesign-proposal.md`

## Context

The Testmap chain replayed Agent Device scripts that ended at `review_required`: it produced screenshots and video, not a verdict, so every product change needed an owner click (Human Confirm). In practice the click happened twice in four months and the last runs were `blocked`. The harness had grown to about 25,000 lines with a web console, video streaming and two model-driven controllers that spent tokens on every replay.

## Decision

- **0048-D1 — One command, one verdict.** `scripts/verify.sh` ends in `PASS`, `FAIL` or `UNCOVERED` (exit 0 / 1 / 2). There is no state that waits for a person. Human Confirm, the page token and `POST /api/confirm` are removed.
- **0048-D2 — A path counts as covered only when an assertion decides it.** Evidence without an assertion (a screenshot, a video, an “executed” step) is not coverage. An in-process test counts only through its passed, non-skipped result in the run's JUnit XML, and a platform shell (Android app, iOS app, desktop app) counts only checks that run its own code. Anything the change needs that no assertion covers is listed as `UNCOVERED`; it is never reported as passed.
- **0048-D3 — Four layers.**
  - L1 in-process: Gradle tests on `:shared` / `:app`, and Roborazzi screenshot comparison on `desktopTest`.
  - L2 device journeys: Maestro flows for cross-process paths only (system picker, share, save, permissions), each ending in assertions, with a host-side check of the exported file (decodes, same size, watermark pixels present, source EXIF/GPS gone). On desktop, L2 is the `:desktopApp` `--headless` export on the host with the same file check.
  - L3 released-version regression: install the last release built from its tag, create user state, install the current build over it, assert the state survived and export still works.
  - L4 performance tripwire: cold start, export duration, pipeline throughput and package size against recorded baselines with a tolerance. Simulator numbers only catch gross regressions; physical-device evidence is still needed for a performance claim.
- **0048-D4 — No model at replay time.** Replays are deterministic and local, with no network call. Agents use models only to write or repair flows and tests.
- **0048-D5 — The gate uses its own devices.** AVD `EWM_API35` on port 5584 (read-only) and the `EWM-Verify` simulator. It never clears data on a device it did not start unless `--reuse-device` is passed.
- **0048-D6 — Automatic, not owner-driven.** Agents run the gate after a product change and report its verdict; `scripts/verify.sh --status` says whether the current tree is already verified, and the agent stop hook and the opt-in pre-push hook query it. A nightly workflow runs the release tier. None of this is a PR required check (ADR-0031), and Roborazzi goldens stay out of PR CI (ADR-0010): goldens are recorded on macOS.
- **0048-D7 — What stays.** `docs/testmap/map.yaml` remains the path inventory (owners, platforms, priority, test refs); `e2e/journeys.json` maps journeys to its edges. Agent-driven exploration of a changed screen remains useful for visual changes but is advisory and never a gate.
- **0048-D8 — What goes.** The Testmap console and video stream, the Agent Device replay scripts and adapters, the hybrid and model-directed controllers, the Artemis remnants, `confirmations.json`, the hand-filled verify report, and the fixed three repeats.
- **0048-D9 (Accepted 2026-12-27) — Concurrent runs queue for the devices of D5 and ADR-0049.** Several sessions on one Mac run the gate in separate worktrees. A second run used to find `emulator-5584` already up and use it, so two runs drove one emulator and each cleared the other's app data.
  - One `flock` each for the emulator, the simulator and droidsim, in `~/.cache/easywatermark-verify/`, because the devices belong to the user and not to a clone. The kernel drops the lock when the gate's process dies, also after `kill -9`; the pid, worktree and time in the file are only for the waiting message.
  - A run builds first, then holds one lock at a time for that device's checks, cleanup included. So two runs cannot block each other for good, and the emulator is shut down before the iOS checks start. Only the first iOS run on a machine, which creates the simulator, builds under the lock.
  - Waiting is visible and ends: after `VERIFY_DEVICE_WAIT` seconds per lock (default 3600) the checks that need the device are `UNCOVERED` with that reason. A check that cannot get droidsim follows ADR-0049-D4: it runs on the emulator, and the report says why; in `--tier quick` it is `UNCOVERED`.
  - `--status`, a dry run, `--skip-device` and checks without a device never wait. `--reuse-device` and `e2e/run_journey.py` take the same locks.
- **0048-D10 (Accepted 2026-12-27) — A change selects the journeys that can see it, not a whole folder's.** Measured before: one shared UI file selected 21 of 27 journeys, and any file in `e2e/` that is not Markdown selected all 27.
  - Shared UI: a page (about, gallery, recovery, export, and each editor tool) has its files and its edges in one table in `e2e/verify.py`. A change inside a page selects that page's edges, plus those of any page that imports it, plus the core journey `pick-edit-export` on each platform. A shared UI file that belongs to no page (theme, icons, the component kit, editor hosts) still selects every shared UI edge. L1 is not narrowed: every shared UI change runs all of it.
  - Gate files: a flow, subflow, setup script or manifest entry selects the journeys that use it. The runner itself (`verify.py`, `verify_lib.py`, `run_journey.py`) selects one journey for each way the runner can run one. Every change in `e2e/` runs the gate's own unit tests as a check. A file with no known user selects everything.
  - Translated strings: `values-<locale>/strings.xml` selects L1 only, because the flows run in English.
- **0048-D11 (Accepted 2026-12-27) — Device timings are measured once, before the merge.** Cold start and export time on a device took 8 minutes of a change run. The default tier now defers them and names them in its report. `--tier merge` is the default tier plus those timings; when the same tree already has a `PASS`, it runs only the timings. `--status --tier merge` says whether they are still owed. Metrics that need no device (package size, method count, JVM pipeline) stay in the default tier. This amends D3 for L4.
- **0048-D12 (Accepted 2026-12-27) — Android and iOS checks run at the same time.** All builds finish first, one after the other. Then one lane per platform runs its own checks. Each lane holds at most one device lock and never waits for the other lane while it holds one, so two runs still cannot block each other. This amends D9 in two points: one lock per lane instead of one per run, and the first iOS run on a machine holds the lock only to create the simulator, not to build. Timings run after both lanes, alone, with one device up. `--serial` runs the lanes one after the other.

## Consequences

- The owner no longer sees every change before merge. Purely visual judgement (“does this look right”) is covered only as far as screenshot goldens and assertions reach; visual changes should still attach before/after captures to the report for later reading.
- Flows depend on app `testTag`s and on a few system-picker ids; a system update can break L2 without a product change. The gate retries once and records flaky passes.
- Coverage is now a list with holes that are visible. `--tier release` stays `UNCOVERED` until each edge has an assertion or an explicit decision to leave it out.
- D9: two runs that both need devices take about twice as long as one, and the order of waiting runs is not guaranteed. An older checkout without D9 still uses the devices without asking. The locks do not share out the CPU, so other work on the machine still slows device checks and performance metrics.
- D9: after `kill -9` the lock is free, but the emulator and a running Maestro flow can outlive the run and disturb the next one. A plain `kill` cleans up first.
- D9: the opt-in pre-push hook runs `--tier quick`, so a `git push` can wait for droidsim.
- D10 to D12, measured on 2026-12-27 on one Mac, all `PASS` without a flaky check: the same 27 journeys took 12.6 minutes in two lanes, 19.4 before. The change that brings D10 to D12 took 7.8 minutes, 55 seconds of them for the gate's own 108 unit tests. A one-line change in the color panel took about 7 minutes, 5 of them in Gradle tests. The export timings that it owed took 8.4 minutes in `--tier merge`. Single journeys are up to twice as slow while both devices start.
- D10: a change can break a page it does not belong to, through shared state that no import shows. The default tier can then pass. L1, the core journey and the nightly release tier on `master` are what catches it, the last one only after the merge.
- D11: a `PASS` of the default tier says nothing about device timings. Nothing forces `--tier merge`: `AGENTS.md` asks the agent that merges to run it, and the nightly run measures them on `master`.
- D12: an emulator and a simulator run together, which costs more memory and CPU at one moment. Gradle never runs at the same time as the lanes.
- Rollback: the removed harness is in Git history before the commit that deletes it. D9 goes by removing the lock calls; nothing else in the gate depends on them. D10 to D12 are independent: the page table, the `merge` tier and the lanes can each be removed alone.
