# ADR-0044: Motion and haptics

**Status:** Proposed (2026-11-29) — pending owner sign-off
**Date:** 2026-11-29
**Owner decision:** from-scratch design system and phased UI rebuild approved (“重构编辑器并统一组件”); the items below are the motion and haptic rulings that need a record
**Amends if accepted:** ADR-0023 (route transitions, see 0023-A1 / 0023-A2)
**Related:** ADR-0032 (cold launch, unchanged here), ADR-0040 (reset view), ADR-0042 (token families, D2), ADR-0043 (phone tools), ADR-0045 (Launch backdrop motion)

## Context

- Timed motion reads `EwmMotionTokens` (`ui/theme/EwmTheme.kt`) through `motionDurationMs(policy, ms)` with `FastOutSlowInEasing`. `MotionPolicy` has three levels: Full; Reduced (durations × 0.4, infinite decorative loops stopped); Off (instant). Android derives it from the animator duration scale plus best-effort Secure reduce-motion keys, iOS from Reduce Motion, Desktop from macOS `reduceMotion` (best effort) or `EWM_MOTION_POLICY`.
- Page motion (ADR-0023, `ProductShellTransitions`): Launch→Editor slides the incoming page in from full width while the outgoing one moves −12 %, both fading, 240 ms; About is a sibling overlay that slides in at full width with a 0.75 scale while the page under it goes to 0.5 / −15 %, 340 ms; Open source licences fade, 240 ms; the Android in-app gallery (`AnimatedTransitionHost`) slides up from the bottom edge with a fade after a 50 ms delay.
- Panels and states: the option panel enters with a 60 %-height slide (300 ms) plus fade (200 ms); each export thumbnail has a wash that wipes to about 25 % when its job starts and to 100 % on success (400 ms), then a check scales 0.75→1 with a fade (200 ms); gallery selection scales the cell to 0.8 (a bouncy spring under Full, a 200 ms tween scaled under Reduced); the filmstrip scrolls to the current photo with `animateScrollToItem`’s default spring and ignores `MotionPolicy`; reset view interpolates over 240 ms and already jumps under Reduced and Off (ADR-0040). Photo switching is a hard cut (`previewCrossfadeDurationMs` = 0).
- Haptics: a photo change from the filmstrip fires Compose `LongPress` plus, on iOS, a UIKit light impact (`PlatformHaptics`); centre snap and angle snap both fire `TextHandleMove`; entering the remove zone fires `LongPress`; the gallery uses `LongPress`, `SegmentFrequentTick` and `SegmentTick`. Desktop has none.
- System back is handled by plain `BackHandler`s in `MainActivity`; nothing previews the back gesture, and the manifest does not opt into predictive back. Press feedback is Material’s ripple on Material components, with a few custom alpha presses (`EditorTopBar`’s `PressAlphaIconButton`, the Launch About button).
- The EasyWatermark design system, version 21 (2026-11-29), guide 05 (“动效与交互”) and the Motion* pages rule every transition, the three motion levels and the haptic table; guide 12 maps them onto Compose. Durations below are its tokens (`dur-fast`, `dur-quick`, `dur-panel`, `dur-view`, `dur-sheet`) and easings (`ease-standard`, `ease-exit`); where they live in code is ADR-0042 (0042-D2).

## Decision

Each item is signed or rejected on its own; an unsigned or rejected item changes nothing and the accepted rule for its subject stays, including where another signed item’s wording touches the same subject.

- **0044-D1 — One page transition (R33).** Going forward, the incoming page moves in a short distance from the end edge and fades in while the outgoing page moves the same distance toward the start edge and fades out, both `dur-view`; going back reverses it. It is the only page transition and applies to Launch ↔ Editor, About, Open source licences and the Android in-app gallery, replacing the four families above. 0023-A1 and 0023-A2 record the change on ADR-0023.
  _Open point:_ guide 12 writes this as one `AnimatedContent(route)`. `docs/CONTEXT.md` (“Product shell About overlay”) forbids swapping About through the Launch↔Editor `AnimatedContent`, because it remounts the page underneath (the Editor’s live preview, Launch’s logo). Signing this item keeps About and the gallery as overlays over a composed base page and moves the base page by the same rule; it does not sign the single-`AnimatedContent` structure.
- **0044-D2 — Reduced motion removes travel and scale (R34).** Under Reduced, every slide, rise and scale (pages, sheets, overlays, the tool dock, panels) becomes a plain fade; durations stay × 0.4; loops stop on a still frame as today; reset view and the filmstrip scroll jump to their end; the iOS/Desktop cold-launch reveal keeps only its fade (Full keeps fade and 0.97 scale), which changes today’s Reduced reveal, where the scale still animates at the shortened duration. Every travel or scale passes through one policy check next to `motionDurationMs`. Full and Off are unchanged.
- **0044-D3 — Tool panel switch is a cross-fade with a small rise (R35).** When the user switches tool, the new panel fades in rising a few dp over `dur-panel` and the old one fades out in place over `dur-fast`; nothing animates on recomposition. If ADR-0043 is rejected, this applies to today’s option panel switch.
- **0044-D4 — Exits (R36).** Small pop-up layers (Tooltip, Popover, Menu, Toast, Hint) leave with a fade only, `dur-fast`, no travel or scale. Dialog and Sheet leave the way they came, with their entry duration and `ease-exit`; the Sheet drag has no spring or overshoot.
  _Note:_ Tooltip, Popover, Menu and Hint are new components; Toast today is Android’s system `Toast`; `EwmModalBottomSheet` uses Material’s sheet motion.
- **0044-D5 — Export progress advances per item (R37).** Export progress is one determinate bar that, after each finished image, moves linearly to the new fraction over `dur-quick`; there is no timed wipe and no percentage. Depends on ADR-0042 (the ExportList and Progress components replace today’s per-thumbnail wash).
- **0044-D6 — The finished-image check only fades (R37).** A finished image’s check fades in over `dur-quick`, without today’s scale.
- **0044-D7 — Filmstrip scroll is a tween (R38).** Selecting a photo scrolls the filmstrip to it with a `dur-view` tween and `ease-standard` instead of the default spring, and honours `MotionPolicy` (0044-D2). The photo itself stays a hard cut.
- **0044-D8 — Gallery selection insets the cell (R39).** In the Android in-app gallery a selected cell insets its image and switches to the `selected` fill over `dur-quick`, replacing the scale to 0.8 and its spring.
- **0044-D9 — Photo change ticks (R40).** A photo change by the user (filmstrip tap, settling after a swipe, and previous/next where a layout has them) fires `SegmentTick` on Android and `UISelectionFeedbackGenerator` on iOS, replacing `LongPress` plus the light impact.
  _Open points:_ (a) Android’s `SEGMENT_TICK` exists from Android 14; on older versions Compose substitutes another constant (the gallery already depends on that), so the feel on API 23–33 needs a device check. (b) What Compose’s haptic types produce on iOS was not verified; guide 05 says to call UIKit from `iosMain` where the mapping differs.
- **0044-D10 — The haptic table is the design system’s (R40).** Centre snap and angle snap both fire `TextHandleMove` once per entry (both already do; this writes it down); the remove zone, long press and gallery drag keep today’s types; nothing else vibrates (buttons, switches, sliders, transitions, export results); Desktop has none; haptics ignore `MotionPolicy` and obey the system haptic setting (guide 05, MotionHaptics).
- **0044-D11 — Predictive back on Android 14+ (R41).** On Android 14 and later the back gesture previews the 0044-D1 return transition for About, Open source licences and the in-app gallery (committing or rewinding on release, rewind `dur-quick`); a Sheet follows the gesture down; an expanded tool dock and the typing state collapse on release. The Editor does not preview Launch: its back still opens the exit confirmation, after release. Depends on 0044-D1.
  _Open points:_ (a) the app must opt in (`android:enableOnBackInvokedCallback`) for Android 14–15; that also turns on the system back-to-home animation from Launch. (b) the seekable handler is Android-only API; whether it lives in `androidMain` or a common back-handler API is an implementation choice, iOS and Desktop get no preview.
- **0044-D12 — Press feedback is a colour, not a ripple (R42).** Pressed controls change background colour only (`EwmIndication`, `dur-fast`); the Material ripple is removed app-wide, as are today’s alpha presses. The keyboard focus ring appears and disappears without animation and only for keyboard focus.

### Amendment 2026-12-05 — a choice ticks, a slider shows where it started and catches key values (owner)

The owner tried the build on an iPhone and asked for more touch feedback. These two points record the owner's words only; the rest of this ADR keeps its status.

- **0044-A1 — Choosing one of several ticks (owner: “加上轻触感”).** Amends 0044-D10's "nothing else vibrates". A finger tap that changes a single choice fires `Select`: tool tabs, segments, picking a sticker or None, colour swatches, font rows, and chips that choose on tap. It is `UISelectionFeedbackGenerator` on iOS and the photo-change constant on Android (`SEGMENT_TICK` from Android 14, `CONTEXT_CLICK` before). A tap on the item already chosen, keys, and changes the app makes stay silent. Still silent: buttons, switches, checkboxes, the sticker row's Import and All, manage mode, and anything that asks before it applies (template rows, the text panel's template chips).
- **0044-A2 — A dragged slider shows its old value and catches key values (owner: “bar 拖动时展示旧的数值位置，增加关键位置的吸附效果”).** While a finger or pointer drags a slider and the value has moved, a small ring (8 dp Touch, 6 dp Pointer) stays on the track at the value the drag started from and leaves on release. Within 6 dp of track travel of a key value the slider lands on it, and entering one fires `Snap` once. Key values: the drag's own starting value; Angle 0 / 90 / 180 / 270 / 360; Size 14 (the default); Opacity 50 %; Export quality 80 (the default). Tile gaps have none of their own, since their default is the range's start. Keys, label drags, the wheel and accessibility actions stay exact. D10's "slider steps do not vibrate" stands: only key values tick.
  _Open points:_ (a) a tap within 6 dp of a key value lands on it too, without a tick; (b) the ring's size and ink were not yet judged on a device; (c) the design system's Slider and haptics pages do not show either point yet.
- **0044-A3 — A key value catches only after the drag has been away from it (owner, 2026-12-06 on a device: “seekbar 在拖动过程中很卡”).** A2's catch held the thumb at the start of every drag, because the starting value was a key value, and around every key value the slider rested on. Now a key value (the starting value included) catches only once the finger has been at least 12 dp of track away from it during this drag (on touch, at least the touch slop plus the catch distance), and lets go as soon as the finger is outside the catch distance. The catch distance is 4 dp, not 6. A tap lands on a caller's key value within 4 dp, never on the value before the tap. This replaces A2's “within 6 dp” and its open point (a).
  _Open points:_ (a) once a key value can catch, the values within 4 dp of it cannot be reached on that drag; (b) 4 dp and 12 dp were not yet judged on a device.

## What does not change

- `MotionPolicy`’s three levels, their platform sources (including Desktop’s macOS detection and env override, which guide 05 does not mention) and `motionDurationMs`’ × 0.4 / 0 mapping.
- The cold launch (ADR-0032): Android’s first frame is opaque; iOS and Desktop keep the process-first fade and 0.97 scale (under Reduced, fade only: 0044-D2).
- Hard-cut photo switching; reset view behaviour (ADR-0040) apart from its token name; no LaunchView springs (ADR-0023).

## Consequences

- **Code:** `ProductShellHost` / `ProductShellTransitions` and the About under-cover scale, `AnimatedTransitionHost` (gallery), `OpenSourceOverlayHost`, `EditorBottomControlsShell`, `EwmContentDialog`, `ExportProgressOverlay` and the export list, `EditorPhotoStrip`, `GalleryImageGrid`, `PreviewGestures` and `PlatformHaptics.*` (haptics), `MainActivity`’s back handling and the Android manifest, `MotionPolicy.kt`, the root theme (indication).
- **Tests that pin today’s motion:** `MotionPolicyTest` (token presence and the 0.97 floor), `RestrainedMotionSeamsTest` (Open source fade, dialog seams, top-bar alpha press), `FontPanelMotionSeamsTest` (`optionPanelSlideMs`, `optionPanelFadeMs`, `contentSizeMs`), `L1ProductUiTest.aboutEnter_*` (timed against `shellMediumMs`).
- **Not ruled by the design system:** today’s first-preview alpha reveal (`firstPreviewRevealMs`, 450 ms, Android), the caret blink loop in the text summary (`textCaretBlinkMs`; guide 05 allows no decorative loop besides the Launch drift and the busy spinner) and the gallery host’s 50 ms enter delay. Each needs a ruling in the design system or stays as is.
- **Docs:** `docs/CONTEXT.md` “I3 motion” and “Product shell About overlay” change wording once signed.
- **User-visible:** one consistent page motion, calmer Reduced mode, a lighter photo-change tick, back-gesture previews on Android 14+, no ripples.

## Considered options (rejected)

| Option | Why not |
| --- | --- |
| Keep ADR-0023’s per-page families | Four different motions for the same act of moving between pages; About’s 0.5 scale underneath needs special layering (CONTEXT) |
| Reduced only shortens durations | Travel and scale are what Reduce Motion asks to remove; shorter slides still slide |
| Predictive back that previews Launch from the Editor | Leaving the Editor discards the session; the confirmation must come first |
| Keep the ripple on Android only | Press feedback would differ by platform; guide 09 allows no such fork |
