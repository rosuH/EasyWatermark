# ADR-0023: Launch↔Editor uses product-shell route transitions

**Status:** Accepted (2026-08-07); **amended 2026-12-06** (UI refresh amendment of 2026-11-29, accepted by the owner)  
**Context slice:** Motion / parity vs Compose navigation  
**Related:** ADR-0011, ADR-0015, I3 MotionPolicy

## Context

Production v2.10.0 morphs Launch→Editor with **in-place SpringAnimation** lists on
`LaunchView` (staggered appear/disappear). The Compose product shell is a **route
destination** model (`ProductShellHost` / `ProductShellNav`): Launch and Editor are
distinct routes, so transitions are **horizontal slide + fade** at
`EwmTheme.motion.shellShortMs` (240ms Full), already scaled by `MotionPolicy`.

Re-implementing spring morph across route boundaries is expensive and fights Navigation
composition. Owner (2026-08-07) authorized shipping the shell route family as intentional.

## Decision

1. **Keep** Launch↔Editor as short H-slide + fade under `MotionPolicy` (not LaunchView springs).
2. Document as intentional divergence from production morph choreography (parity is control
   structure + chrome, not this enter/exit family).
3. Continue wiring other product timed animations to `motionDurationMs` (option panel,
   gallery host/FAB, export wipe, About activity-style transition).

## Consequences

- **Positive:** predictable, policy-aware route motion; no fragile dual-tree spring port.
- **Trade-off:** Launch↔Editor feel differs from v2.10.0 morph (accepted).
- **Revert path:** only with a new ADR and a dedicated spring-parity slice.

## Amendment (2026-11-29, UI refresh) — accepted by the owner 2026-12-06, in force

Decisions 1–3 above stay in force until the owner signs an item below; an unsigned or rejected item changes nothing and the accepted rule for its subject stays, including where another signed item’s wording touches the same subject. The page motion of the UI refresh is decided in ADR-0044 (EasyWatermark design system, version 21, guide 05 “动效与交互”); these items only point this ADR at it.

- **0023-A1 — Launch↔Editor uses the single page transition (R33).** Decision 1, from: Launch↔Editor is a short horizontal slide plus fade at `shellShortMs` (incoming page from full width, outgoing page −12 %). To: Launch↔Editor uses the page transition of 0044-D1, the same one as About, Open source licences and the Android in-app gallery. Still a route transition under `MotionPolicy`, still no LaunchView springs. Depends on 0044-D1.
- **0023-A2 — Decision 3’s page entries point to ADR-0044 (R33).** Decision 3, from: About keeps its activity-style transition and the gallery host its own slide. To: About and the gallery host use 0044-D1. The option-panel and export-wipe entries of Decision 3 are not changed by this item; they are changed by 0044-D3 / 0044-D5 / 0044-D6 if those are signed. The rule that every timed animation takes its duration from `motionDurationMs` stays. Depends on 0044-D1.

**Consequences if signed:** decision 2 (“intentional divergence from the v2.10.0 morph”) remains true but its reference point moves from v2.10.0 to the design system (ADR-0042, 0042-D1). Code and tests are listed in ADR-0044 (Consequences): `ProductShellTransitions`, `AnimatedTransitionHost`, `RestrainedMotionSeamsTest`, `L1ProductUiTest.aboutEnter_*`. The index line becomes “Accepted; amendment proposed 2026-11-29”.
