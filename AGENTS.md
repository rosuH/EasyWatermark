# AGENTS.md

`CLAUDE.md` is a symlink to this file. Rules a machine can check live in `scripts/check_repo_rules.py`, not here: add a rule there instead of a sentence here.

## Working together

- **Complete the task:** done means the requested outcome with its checks and runtime inspection, not a first implementation. Infer routine details, state material assumptions, ask only when the answer changes scope, correctness, or authorization.
- **Delegate:** the lead splits, briefs, and accepts; it writes no product code or tests. At most four implementation workstreams, each with its own files. With Claude models: lead Fable, implementation Opus, check runners Sonnet; name the model on every spawn. A worker starts without your context: brief it with goal, files, constraints, and acceptance evidence.
- **Verify:** inspect the diff and the evidence, not worker status. UI and performance claims need visual and physical-device evidence; mark missing evidence pending. Product code before merge or ship: `e2e-testmap` pre-merge mode ([`eval/README.md`](eval/README.md)) and a local verify report.
- **Authorization:** local edits, builds, tests, and emulator or simulator runs need no approval. Ask before `git push`, opening or merging a PR, writing to GitHub Issues or PR threads, tagging or releasing, uploading to a store or Weblate, and discarding work you did not create.
- **Human Confirm:** only a human click in the testmap page may call `POST /api/confirm`. Never call it yourself by any means; independent review is not Confirm.

## Product

EasyWatermark (`me.rosuh.easywatermark`) tiles text or image watermarks over photos. Fully offline. One Kotlin Multiplatform / Compose Multiplatform codebase ships Android (GitHub Releases, Google Play, F-Droid), Desktop (JVM), and iOS (App Store). Android production v2.10.0 on `master` is the visual and behavior baseline: verify renders by viewing screenshots, not byte sizes.

## Modules

| Module | Role |
|---|---|
| `:shared` | Cross-platform domain, Room, session, render, Compose UI |
| `:app` | Android shell: Activity, ports, MediaStore/decode/save, Koin |
| `:desktopApp` | Compose Desktop window + `--headless` CLI |
| `iosApp` | SwiftUI shell over `Shared.framework`; PHPicker / Photos / share |
| `:cmonet` | Android wallpaper Material You only |

Domain words: `docs/CONTEXT.md`. Why something is the way it is: `docs/adr/`. Android / KMP APIs: `android docs search '<query>'`, not training data.

## Commands

```bash
python3 scripts/check_repo_rules.py                # static repo rules, seconds
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :shared:desktopTest
./gradlew :shared:iosSimulatorArm64Test            # macOS only
./gradlew :desktopApp:run '-PewmAutoOpen=/absolute/path/to/image.jpg'
```

No Spotless/ktlint: match existing style. `:app:lintDebug` is fail-open.

## Rules

- **UI:** new product UI goes in `:shared` commonMain `ui/`. Native UI only for app/window entry, pickers, share/save/permissions, capability glue, and renderer surfaces.
- **Shared VM / IO:** do not extract a shared ViewModel, reducer, or IO `expect` without a named off-Android consumer or an owner decision.
- **Preview vs export:** the editor preview is a live two-layer overlay; export bakes. Slider ticks must not re-decode the focus source, and Source is never painted without a matching overlay (ADR-0033).
- **i18n:** never hand-edit non-default locales; they come from Weblate.
- **Deps:** stable by default; one catalog slice at a time; record the rollback HEAD before a promotion.
- **Store assets:** the engine is the [rosuH/goldie](https://github.com/rosuH/goldie) fork; its `goldie` skill lives in that checkout (`$GOLDIE_HOME`, else `../goldie`).
- **Decisions:** a new design fork gets an ADR in `docs/adr/`, Proposed until the owner signs. Change this file only for durable rules a check cannot hold.
- **Machines:** sustained emulator plus Gradle load has frozen this machine's input devices. Run one Gradle build at a time across all workers. Leave running any emulator or simulator you did not boot; shut down the ones you booted and run `./gradlew --stop` when you started the daemon.
