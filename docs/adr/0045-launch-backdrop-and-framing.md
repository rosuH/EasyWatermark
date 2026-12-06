# ADR-0045: Launch backdrop and framing

**Status:** Accepted (owner 2026-12-06; proposed 2026-11-29)
**Date:** 2026-11-29
**Owner decision:** from-scratch design system and phased UI rebuild approved (“重构编辑器并统一组件”); the items below are the new Launch behaviour that needs a record
**Related:** ADR-0032 (cold launch, unchanged), ADR-0025 / ADR-0035 (watermark fonts), ADR-0041 (sticker files), ADR-0042 (baseline, light theme), ADR-0044 (motion levels), ADR-0026 and its proposed amendment (window classes)

## Context

- `LaunchScreen` (shared, all three hosts) is one layout at every window size: a 180 dp `BrandLogo` at 20 % height, a square-cornered Material `Button` (“pick images”) below centre, and an About `IconButton` at the bottom centre, on `MaterialTheme.colorScheme.background`. There is no app name text and no backdrop. The logo’s gradient sweep is the only decoration; it runs under Full only, ticks every 80 ms to keep idle CPU low, and pauses while `LocalShellObscured` is true (About overlay, Launch↔Editor swap).
- Launch reads no watermark settings. The watermark config is a DataStore `Flow` (`WaterMarkRepository.waterMark`), available only after the first emission.
- Desktop already imports files dropped anywhere on the window (`dragAndDropTarget` in `DesktopWindow`), but Launch shows no drop affordance. iOS has no drop handling.
- ADR-0032: Android’s first Compose frame is opaque Launch (no fade, no hold); iOS and Desktop fade Launch in once per process.
- The EasyWatermark design system, version 21 (2026-11-29), rebuilds Launch: LaunchPhone, LaunchTablet, LaunchDesktop and LaunchDesktopDrop, guide 05 (Launch backdrop and framing rows) and guide 12 (“Launch 的取景”). Sizes, spacing, opacities, durations and clearances stay there.

## Decision

Each item is signed or rejected on its own; an unsigned or rejected item changes nothing and the accepted rule for its subject stays, including where another signed item’s wording touches the same subject.

- **0045-D1 — Launch is a Lockup and one primary button (R21).** Launch centres a Lockup of the logo (design-system Launch size) above the app name in the `display` style, with the primary “pick images” button below (in the thumb zone on phones) and About at the end of a top bar row. The logo keeps today’s gradient sweep under Full (static otherwise) and uses a monochrome mark in the light theme. Depends on ADR-0042 for the light theme.
  _Open point:_ guide 05 allows no decorative loop besides the backdrop drift and the busy spinner, while LaunchPhone keeps the logo sweep; the design system should settle which wins.
- **0045-D2 — Wide windows get a drop area (R21).** Windows of the medium (not tall), expanded and wide classes show a crop-marked drop area around the Lockup; phones, short windows and tall medium windows keep the phone layout. On Desktop the Lockup text is “Drag images into the window” instead of the app name; dropping images anywhere on the window enters the editor as today.
  _Open point:_ LaunchTablet expects iPad drag-in from other apps, which needs a new drop handler at the iOS edge; Android tablets are not mentioned. Sign for Desktop only, or also commission the iPad drop.
- **0045-D3 — The backdrop is the user’s own watermark, large, in two layers (R21).** A full-window backdrop tiles the last saved watermark (text with its lines, style and font, or the sticker; colour; angle; not its size, gaps or opacity) as a near and a far layer at fixed opacities, always tiled even if the saved mode is Single, sized from the window’s short side, in a staggered row layout whose resting position keeps the Lockup in a gap and fades out toward it. With no saved watermark, the default watermark is used. It is decoration: not focusable, not announced, drawn outside `CommonWatermarkPipeline`.
  _Open points:_ (a) the first frame must be the resting arrangement (ADR-0032), but the saved config arrives asynchronously; the options are a synchronous read before first draw (cold-start cost), drawing the default and swapping (a visible jump), or fading the backdrop in after the first frame (a third motion at cold start). (b) drawn outside the pipeline, text must still resolve fonts like the pipeline (system default, imported fonts that may be missing) and stickers must decode from their saved files; a mismatch would show a different watermark than the user saved. (c) the watermark text, often a name or handle, becomes visible on the opening screen, in the recent-apps snapshot and in screenshots where it was not before.
- **0045-D4 — The backdrop drifts (R21).** Under Full both layers move along the watermark angle at a constant speed, each covering one grid step per cycle (near and far cycles differ, giving parallax), looping without a seam; only translation animates. It does not run under Reduced or Off, before the window is shown, when Launch is not resumed or visible, or while the shell is obscured. Depends on 0045-D3.
  _Open point:_ a continuous full-window redraw is new cost on minSdk 23 devices and on Desktop’s software-GL fallback; the logo sweep’s 80 ms ticking trick would make the drift visibly step. Needs a frame-time and idle-power check before sign-off of the implementation.
- **0045-D5 — Framing (R22).** Under Full, three times per far-layer cycle and not before about three seconds after opening, one far-layer mark is framed by editor-style crop marks: it stops, turns upright, grows (never taller than a Lockup text line), rises to the framed opacity (with a shade on the glyph in the light theme) while the rest of the backdrop recedes; it holds, then turns back and slides into the drift. It keeps the design system’s clearance from the Lockup, the button, system bars and About, and only picks positions that satisfy it. It never appears in windows shorter than the design-system height floor, under Reduced or Off, or when Launch is not visible, and is withdrawn at once when Launch leaves the screen. Plain drawing only (no shader or `RenderEffect`), identical on every API level and platform; no haptics. Depends on 0045-D3 and 0045-D4. Today’s Launch has nothing like it.

## What does not change

- ADR-0032: Android’s first frame is opaque and is the resting arrangement; iOS and Desktop keep the process-first fade.
- The pick flows (Android system picker or in-app gallery, iOS PHPicker with its permission dialog, Desktop file dialog), share-in going straight to the editor, system back leaving the app, Desktop drop staying import-only.
- `CommonWatermarkPipeline`, the preview, export and goldens: the backdrop never renders through them and they never read it.

## Consequences

- **Code:** `LaunchScreen` / `LaunchScreenShell` are replaced (Lockup, layouts, new `LaunchBackdrop`); the three hosts (`MainActivity`, `IosProductRootHost`, `DesktopWindow`) pass the saved watermark and the window class; new strings for the Desktop drop hint (default English dual-written to `app/src/main/res/values/`).
- **Tests and probes:** L1 and iOS UI tests that find Launch by `sharedComposeLaunchScreen`, `launchPickImageButton`, `launchAboutButton`; `RestrainedMotionSeamsTest.coldLaunch_*`; `StartupTrace` `first_screen` and the startup bench (the backdrop must not delay first draw); testmap Launch nodes. No golden changes.
- **Store screenshots** (`goldie/`) that show Launch need recapture.
- **User-visible:** Launch shows the user’s own watermark drifting behind the logo; on wide windows it reads as a drop target.

## Considered options (rejected)

| Option | Why not |
| --- | --- |
| Keep today’s Launch | A phone layout scaled up on tablets and Desktop, with no sign that dropping works |
| Small dense tiling, as the watermark sits on a photo | Reads as a watermarked screenshot and competes with the Lockup |
| Shader or `RenderEffect` drawing | Differs by Android API level and platform; plain drawing is the same everywhere |
| Static backdrop only | Possible fallback: sign 0045-D3 and reject 0045-D4 and 0045-D5 |
