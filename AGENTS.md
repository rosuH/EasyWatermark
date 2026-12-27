# AGENTS.md

`CLAUDE.md` is a symlink to this file. EasyWatermark tiles text or image watermarks over photos, fully offline; one Kotlin Multiplatform / Compose Multiplatform codebase ships Android, Desktop (JVM) and iOS.

## Modules

- `:shared`: Cross-platform domain, Room, session, render, Compose UI
- `:app`: Android shell: Activity, ports, MediaStore/decode/save, Koin
- `:desktopApp`: Compose Desktop window + `--headless` CLI
- `iosApp`: SwiftUI shell over `Shared.framework`
- `:cmonet`: Android wallpaper Material You only

## Commands

```bash
python3 scripts/check_repo_rules.py                # static repo rules, seconds
scripts/verify.sh                                  # verdict for the current diff
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :shared:desktopTest
./gradlew :shared:iosSimulatorArm64Test            # macOS only
./gradlew :desktopApp:run '-PewmAutoOpen=/absolute/path/to/image.jpg'
```

Before finishing, run `python3 scripts/check_repo_rules.py` and fix what it reports. A new constraint goes there as a rule, not here as a sentence.

After a product-code change, run `scripts/verify.sh` yourself and report its verdict (`PASS`, `FAIL`, `UNCOVERED`). Fix a `FAIL` the change caused and list every `UNCOVERED` item. Before a merge, run `scripts/verify.sh --tier merge`: it adds the device timings, and runs only those on a verified tree. Do not edit a flow, a golden, a performance baseline or `e2e/journeys.json` to turn a `FAIL` into a pass unless the behaviour changed on purpose; say so when you do.

## Ask first

- Ask before `git push`, opening or merging a PR, writing to GitHub Issues or PR threads, tagging or releasing, uploading to a store or Weblate, and discarding work you did not create.
- Run one Gradle build at a time across all workers (sustained load has frozen this machine); leave running any emulator or simulator you did not boot (the gate has its own: `EWM_API35`, `EWM-Verify`, droidsim/vphone `ewm-verify`).
