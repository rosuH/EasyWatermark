# ADR-0011: Production v2.10.0 is the UI parity baseline

**Status:** Accepted (2026-06-13) · **Plan ref:** Goal 2, C1.10; **amended 2026-12-06** (UI refresh amendment of 2026-11-29, accepted by the owner)

## Context
Developer goal: "UI fully aligned with the production version." The current Compose branch contains interim screens that drifted from production (e.g., simplified EditorScreen layouts). The latest release is **v2.10.0** (2025-10-26) — note the branch's `versionName 2.9.6` is stale.

## Decision
The visual/behavioral source of truth is the v2.10.0 release build (master). Current Compose screens are drafts to be corrected toward it. Enforcement: (a) C1.10 UI-parity audit produces a per-screen deviation backlog (production vs Compose screenshots on the same emulator); (b) every layout migration captures a production baseline first (migrate-xml skill Step 4); (c) deviations ship only with an ADR or explicit sign-off.

## Consequences
- Parity also resolves smaller calls by default: Palette background stays, pinch-to-scale stays off, quality snapping stays (ADR-0014).
- The audit needs production APK + debug build side-by-side (different applicationIds — they coexist).

## Amendment (2026-11-29, UI refresh) — accepted by the owner 2026-12-06, in force

The Decision and Consequences above remain in force until the owner signs the items below. Each item is the record on this ADR of an ADR-0042 item and is signed together with it: signing or rejecting one does the same to the other.

- **0011-A1 — Baseline: v2.10.0 → design system (R04; with 0042-D1).**
  _From:_ “The visual/behavioral source of truth is the v2.10.0 release build (master). Current Compose screens are drafts to be corrected toward it.”
  _To:_ the source of truth for product UI is the EasyWatermark design system, version 21 (2026-11-29), scoped as in ADR-0042-D1. v2.10.0 stops being a UI reference. An item that is unsigned or rejected, in ADR-0042 or any other UI-refresh draft or amendment, keeps the existing accepted rule for its subject even where version 21 says otherwise; version 21 is the reference only for subjects whose own item is signed or that no ADR governs. The enforcement clauses change with it: (a) the C1.10 parity audit against production screenshots is retired; reviews compare screens with the design system’s component pages, in both colour sets where 0042-D3 applies; (b) a layout migration still captures today’s screen first, as a before image for review, not as the target; (c) deviations from the design system ship only with an ADR or explicit owner sign-off, as deviations from v2.10.0 did.
- **0011-A2 — Forced dark ends (R03; with 0042-D3 and 0042-D4).**
  _From:_ the forced-dark appearance this ADR inherits from v2.10.0 (`Theme.Material3.Dark` parent, `AppTheme(darkTheme = true)`, iOS `.preferredColorScheme(.dark)`, Desktop dark Aqua; ADR-0027 calls it “forced-dark parity”).
  _To:_ the editor is always dark; Launch, About, Open source licences, the Android in-app gallery, Android recovery mode and the iOS faster-preview explanation follow the system setting, with a new light colour set from the design system.

**What this amendment does not change.** Render and export parity are outside the design system: goldens, the `WatermarkRenderer` oracle and ADR-0014’s surviving items (JPEG quality snapping, nearest-neighbour icon filter) stay in force on their own and no longer rest on v2.10.0 UI parity. Android component-name compatibility with v2.10.0 (ADR-0016) is not a UI matter and stays.

**Consequences.**
- Side-by-side review against the production APK is no longer needed for UI work; before/after screenshots of the debug build are.
- Where the design system is silent, today’s shipped behaviour under accepted ADRs is the reference, not v2.10.0 as such.
- On signing, the lead updates AGENTS.md (Rules → Parity, “Android production v2.10.0 on `master` is the visual/behavior baseline”) and `docs/CONTEXT.md` (“Parity baseline” term and the parity invariant). Code comments that cite “Parity (ADR-0011): forced-dark” (`ui/theme/Theme.kt`, `:app` `ui/Theme.kt`, `iOSApp.swift`) go with the implementation of 0042-D3 and 0042-D4.
