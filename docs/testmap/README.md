# E2E test map

`map.yaml` is the single source of truth for product paths. Nodes are screens, overlays, sheets, and dialogs; editor tabs and layout classes are states of the editor node. Each edge lists its owners, priority, per-platform drive, and the test cases (`cases[].ref`, layers L0–L3) that cover it. English and Chinese titles live in `copy.yaml`, keyed by node, edge, and case ref. Do not create a second topology.

Device journeys in [`e2e/journeys.json`](../../e2e/journeys.json) name the edges they cover; [`scripts/verify.sh`](../../scripts/verify.sh) selects edges from a diff by their `owners` ([ADR-0048](../adr/0048-verify-gate-replaces-testmap-confirm.md)). The original map contract is the [historical test-map ADR](historical-adr-0032-e2e-test-map-and-harness.md); current ADR-0032 concerns splash motion.

## Drive labels

Each edge declares per-platform drive coverage:

| Drive | Meaning |
|---|---|
| `real` | The script operates the app's own control. |
| `seam` | The check bypasses a system boundary, for example fixture input or an injected path. |
| `none` | No script reaches this platform path. |

Walking a system photo picker, native file dialog, share sheet, or permission prompt does not turn a seam into real coverage. Unsupported paths stay visible as gaps.

## Checks

```sh
python3 scripts/generate_testmap.py
./gradlew --max-workers=8 :shared:desktopTest
```

The generator validates the map and titles and writes `map.mmd` and `coverage.md`; do not hand-edit those two files. `TestMapGuardTest` checks that node sources, trigger tags, and case refs exist in code and that `copy.yaml` has a title for each. Preserve the `screens_ref` links to the [archived parity inventory](https://github.com/rosuH/EasyWatermark/blob/dae43630/docs/parity/v2.10.0/inventory/screens.md).
