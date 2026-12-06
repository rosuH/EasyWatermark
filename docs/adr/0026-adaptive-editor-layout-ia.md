# ADR-0026: Adaptive editor layout IA (Supporting-pane + optional Three-zone)

**Status:** Accepted (2026-08-09); **amended 2026-08-10** (drop three-zone left rail); **amended 2026-08-16** (dual-pane threshold 840 → 800 dp); **amended 2026-12-06** (UI refresh amendment of 2026-11-29, accepted by the owner)  
**Owner decision:** grill-with-docs Round 1–2 + UX demo sign-off (“符合预期”); 2026-08-10 live Desktop review — left session library “毫无意义”, use dual-pane only; 2026-08-16 iOS iPad route B review — lower the dual-pane floor so 11" iPads are not stuck on the phone stack  
**UX demo:** [`easywatermark-adaptive-layout-ux-demo.html`](https://github.com/rosuH/EasyWatermark/blob/dae43630/docs/superpowers/research/easywatermark-adaptive-layout-ux-demo.html)  
**Research:** [`2026-08-09-large-screen-layout-synthesis.md`](https://github.com/rosuH/EasyWatermark/blob/dae43630/docs/superpowers/research/2026-08-09-large-screen-layout-synthesis.md)

## Context

The shared editor already has a hand-rolled width class (`EditorLayoutClass`) with dual-pane only at **≥1024 dp** (Expanded) and a vertical stack for Compact/Medium. Desktop fullscreen showed supporting-pane polish issues (letterbox padding, right-rail clip). Official Window Size Class treats Expanded width as **≥840 dp**; media-tool guidance maps to **supporting pane** (preview primary, tools secondary), not list-detail.

Product research compared three schemes: **A** Supporting Pane Studio, **B** Immersive Canvas density, **C** Three-Zone Batch. Owner locked a hybrid IA before implementation so breakpoints, Scheme C scope, and collapse rules do not thrash during CMP layout work.

## Decision

1. **Product default (H1):** Hybrid **A/B**. Compact prioritizes canvas height (B density / stacked chrome). Medium+ default chrome is **Supporting Pane Studio (A)** when width allows dual-pane.
2. **Dual-pane threshold (D1, amended 2026-08-16):** Supporting-pane (preview | inspector) starts at window width **≥800 dp**. Originally **≥840 dp** to match WSC Expanded; lowered because the entire 11" iPad class lands just under that line in portrait (iPad Air 11" **820 pt**, iPad Pro 11" **834 pt**) and fell back to the phone stack on a physically large tablet. The inspector is a fixed 360 dp rail, so the preview pane still gets ~416 dp at the 800 floor — wider than any phone the Compact path already serves. 800 rather than 820 keeps headroom against safe-area inset consumption; nothing in the iPad lineup sits between iPad mini (744 pt) and 820 pt, so the two values are equivalent for iPad but 800 is the robust one. Today’s **1024** Expanded gate is superseded for product policy. **iPad landscape is a separate matter and is NOT unlocked by this amendment:** opening `UISupportedInterfaceOrientations~ipad` was measured on an iPad Pro 11" simulator and the Compose scene kept its pre-rotation 834 pt width, squaring the content and leaving ~376 pt of black — a known CMP-in-SwiftUI relayout problem (compose-multiplatform #2855 / #3215 / #4899), not a breakpoint issue. iPad therefore ships portrait-only, which still reaches dual-pane at this 800 floor.
3. **Medium (M1, amended 2026-08-16):** **600–799 dp** uses the **same vertical stack skeleton as Compact** (preview → filmstrip → bottom controls). No forced narrow side pane on Medium. iPad mini (744 pt portrait) stays on this stack.
4. **Wide band retained for classification only (C-W1 amended):** Window width **≥1440 dp** may still classify as `EditorLayoutClass.Wide`, but **chrome matches Expanded dual-pane** (preview + filmstrip | form inspector). **No third left zone.**
5. **Scheme C three-zone left rail withdrawn (C3 / C-L4 superseded 2026-08-10):** Owner rejected the session-image left library as redundant with the filmstrip (“左侧毫无意义”). Templates stay on the existing sheet/entry. Do **not** reintroduce a left session rail without a new ADR.
6. **Collapse (ex C-F1):** Crossing the 1440 band no longer mounts/dismounts a left pane — dual-pane is continuous for all ≥800 dp. Selection and watermark config follow **session**.
7. **Filmstrip (F1):** Always owned by the **primary preview pane** (under canvas). Sole multi-image switcher on Expanded/Wide; does not span under the inspector.
8. **Desktop fullscreen (P1):** Fix **A quality** for all dual-pane widths (including fullscreen / ≥1440). Fullscreen is **not** a separate layout scheme.
9. **Fold (K1):** No `FoldingFeature` / tabletop / book posture in this period. Width (and existing height constraints for dual-pane) only.
10. **API (S1):** Keep **hand-rolled** layout class (`Compact` / `Medium` / `Expanded` / `Wide` width bands). Do **not** require Material3 `SupportingPaneScaffold` or Nav3 `SupportingPaneSceneStrategy` for this editor surface in this period.
11. **Terminology (T1):** Domain name **Supporting-pane editor**; “Three-zone batch editor” is **historical / withdrawn** for product chrome (see glossary).

## Considered options (rejected)

| Option | Why not |
| --- | --- |
| Dual-pane only at 1024 | Leaves many tablet landscape windows single-column vs WSC |
| Medium half-pane / forced ≤280 side rail | Crushes canvas ~700 dp; deferred complexity |
| Scheme C deferred (C1/C2) | Originally owner chose C3; **C3 left rail later withdrawn 2026-08-10** |
| C at ≥1200 or always-on Desktop | Too early / platform-skewed |
| C left = templates or dual Tab v1 | Heavier nav; templates already have sheet |
| Soft C collapse (rail / sheet merge) | Two half-layouts to maintain |
| Fullscreen → special third layout or force C | Masks A bugs; diverges from width policy |
| Adaptive scaffold / Nav3 SceneStrategy now | Editor is one tool scene; scaffold tax without multi-pane nav state |
| Keep empty left session library at ≥1440 | Owner: redundant with filmstrip; wastes canvas |

## Consequences

- **Implementation spine:** (1) Expanded@800 dual-pane + A polish, (2) Medium stays stack, (3) ≥1440 same dual-pane (Wide class optional), (4) fold/scaffold later.
- **2026-08-10 amendment:** remove `EditorSessionImageLibrary` left rail; filmstrip-only multi-image switch on dual-pane.
- **Gallery** remains feed/grid adaptive (existing min-cell policy); this ADR does not redefine gallery as list-detail.
- **iOS multi-window** remains out of scope (ADR-0020); adaptive rules apply to the single shared editor window size.
- **Docs:** glossary terms in `docs/CONTEXT.md`; archived interactive morph demo in Git history (`dae43630`, demo may still show historical C — product chrome is dual-pane).

## Glossary delta

- **Supporting-pane editor** — editor chrome: primary preview + secondary tools pane (official supporting-pane mapping). Product default for all **≥800 dp** widths.
- **Three-zone batch editor** — **withdrawn** for product chrome (2026-08-10). Was: session images | canvas | inspector at ≥1440. Do not reintroduce without ADR.
- **Editor layout class** — width-derived layout band driving stack vs supporting-pane (implementation may name Compact/Medium/Expanded/Wide; Wide no longer implies a third pane).

## Amendment (2026-11-29, UI refresh) — accepted by the owner 2026-12-06, in force

An unsigned or rejected item below changes nothing: the accepted rule for its subject (decisions 1–11, or the presentation rule another ADR sets) stays in force, even where a signed item's wording touches the same subject. The owner approved a from-scratch design system and a plan to rebuild the editor on it. Its layout rulings live in the EasyWatermark design system, version 21 (2026-11-29): guide 04 (spacing and windows), guide 07 (editor), guide 08 (overlays), and the Inspector, Stage, EditorFold, EditorLandscape, EditorPhoneShort, EditorTablet, EditorWide and ExportDesktop pages. Numbers (breakpoints, widths, heights) stay there; this section names the rules.

### Context: what is in force today

- `editorLayoutClass(widthDp, heightDp)` (`shared/.../ui/EditorLayoutClass.kt`) classifies by width only; the height argument is ignored. 600–799 dp is `Medium` and renders the phone stack (D3). `EditorLayoutClassTest` pins 600 × 800 and 799 × 800 as `Medium`, and 600 × 100 as `Medium` (`thresholds_widthPrimary_adr0026`).
- The ≥800 dp branch of `EditorScreen` renders the top bar, preview + filmstrip, and `EditorInspectorPanel` at a fixed `EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP` = 360 dp. The inspector has three tabs (Content / Style / Layout); store capture and Desktop E2E select a tab with `initialInspectorTab` / `-Dewm.desktop.inspectorTab`.
- `usesLargeScreenDialog(layoutClass)` (`ui/LargeScreenPresentation.kt`) is true only for `Expanded` / `Wide`. On those windows export (`SaveExportSheetShell`), the template list (`TemplateListSheet`) and the font panel (`EditorFontSheetHost`) open in a centred `EwmContentDialog`; below 800 dp they are `EwmModalBottomSheet`s. The custom colour picker is the shared `CustomColorPickerSheet` bottom sheet on iOS and Desktop and the native View colour dialog (`ColorPickerDialog`, via `:app`'s `ColorOption`) on Android, at every width; the preview text editor (`WatermarkTextEditSheet`) is a bottom sheet at every width. The sticker library is already inline in the inspector (ADR-0041).
- Android phones are portrait-locked (`app/src/main/AndroidManifest.xml`, `screenOrientation="portrait"`); iPhone and iPad are portrait-only (`iosApp/iosApp/Info.plist`, D2).

### Items

- **0026-A1 — Inspector on landscape-ish medium windows** (R05). From D1 (supporting pane only at ≥800 dp) and D3 / M1 (600–799 dp always uses the phone stack) to: a 600–799 dp window whose height is at most 1.3 × its width uses the inspector layout (stage + filmstrip | inspector at its narrowest width); a taller 600–799 dp window keeps the phone stack. The ratio 1.3 is provisional and must be measured on a foldable inner screen and a narrow desktop window before the implementation is accepted. *Open point:* this reopens the option this ADR rejected ("Medium half-pane / forced narrow side rail — crushes canvas"). At the 600 dp floor the narrowest inspector leaves the stage about 280 dp wide before stage padding, narrower than any phone the Compact path serves. iPad mini portrait stays on the stack (its ratio is above 1.3).
- **0026-A2 — Short windows get a rail and a tabbed inspector** (R06). From D1 / D3 (layout by width only) and F1 (the filmstrip always sits under the canvas) to: a window at least 600 dp wide and under 560 dp high, at any width including ≥800 dp, uses a third shape. A start-edge rail holds back, a vertical filmstrip and add-images. The stage takes the full height. The inspector shows tool tabs with one panel at a time and Export at its foot; there is no top toolbar. This shape wins over A1 and over Expanded / Wide. *Open points:* (1) the design system's example is a phone in landscape, which cannot happen today because Android phones and iPhones are portrait-locked. The shape is reached by short desktop windows, Android split-screen and freeform windows, and Android large screens where the OS ignores the portrait lock (Android 16 does this on large screens for apps targeting API 36; confirm on a device). Unlocking phone landscape is a separate decision and is not part of this item. (2) The design system contradicts itself on About in the rail: guide 04 lists it, while guide 07 and EditorLandscape keep About out of the editor. This item assumes no About in the rail, matching the About ruling proposed for ADR-0046.
- **0026-A3 — Compact short windows fold the filmstrip into the top bar** (no sign-off row; design system guide 04 and EditorPhoneShort). From F1 to: a window under 600 dp wide and under 560 dp high (phone split-screen) replaces the filmstrip with a "‹ n / m ›" counter in the top bar. When the stage would be shorter than the tool panel, the panel stops being permanent: only the tool tabs show, and tapping a tool floats its panel over the lower part of the stage with no scrim; tapping the same tool or the stage closes it. ADR-0043 defines the panel itself and leaves this window class to this ADR. *Open point:* this fork is ruled in the design system but missing from its sign-off table, so it is listed here for the owner to sign or reject. Its Reset view / Done cell is covered by ADR-0040-A1.
- **0026-A4 — Inspector without tabs** (R07). From today's three-tab inspector (Content / Style / Layout; this ADR only says "form inspector") to: the inspector shows the editor's tool groups all at once with the same names, order and icons as the phone tools, separated by lines. It scrolls inside itself when they do not fit. Group headers can collapse below 1440 dp and cannot collapse at 1440 dp and wider. Short windows (A2) are the only inspector with tabs. Depends on ADR-0043-D1 (five tools) for the group list. If that decision is rejected, this item still removes the tabs but shows today's three sections instead of five groups.
- **0026-A5 — Inspector width follows the window** (R07). From the fixed 360 dp rail (D2's reasoning, `EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP`) to: three inspector widths chosen by window width (narrow below 1280 dp, medium to 1919 dp, wide from 1920 dp; values in guide 04). Extra width still goes to the stage, and there is still no third column (D4, D5). At the 800 dp floor the stage gains width, because the narrow inspector is narrower than today's rail.
- **0026-A6 — Export takes over the inspector** (R08). From the centred export dialog on ≥800 dp windows to: on every window that uses the inspector (A1, A2, Expanded, Wide), export replaces the inspector content as a sub-page, and the toolbar's Export shows as pressed. ‹, Esc, or Export pressed again returns to the tools. While an export runs, ‹ is disabled and Esc cancels the export. *Open points:* (1) the item does not say what Android system Back does during an export on a touch inspector window: the guide's Back rule closes the top layer, but ‹ is disabled. (2) The design system also marks each filmstrip thumbnail with its export state while the page is open (ExportDesktop). That marking is not in the sign-off row and is not decided by this item.
- **0026-A7 — Template list inline in the Content group** (R08). From D5's "templates stay on the existing sheet/entry" (today a centred dialog on ≥800 dp) to: on inspector windows the template list sits inline under the text field in the Content group. It shows at most five rows and scrolls beyond that; tapping a row uses the template, and editing happens in the row. Whether applying a template still asks for confirmation is decided separately (ADR-0046).
- **0026-A8 — No dialogs or sheets for editor content on inspector windows** (R08). On its own this item decides one surface: on inspector windows the custom colour picker expands inside the colour group, replacing the shared sheet on iOS and Desktop and the native colour dialog on Android. For every other surface the rule "no sheet or centred dialog on inspector windows" holds only where that surface's own item is signed: export (A6), template list (A7), font list (ADR-0035-A1/A2), and the text editor opened from the preview (ADR-0040-A5). Where that item is unsigned, the surface keeps today's presentation. The sticker library is already inline (ADR-0041). The phone-side counterpart (a sheet only for export on phone-stack windows) is decided per surface in ADR-0043. Destructive confirmations and the iOS photo-permission explanation are not covered by this item.

### What does not change

- D2's iPad landscape exclusion: iPad stays portrait-only. The design system's iPad landscape layout (EditorTablet, "横放") is unreachable on iPad until the Compose relayout problem in D2 is solved and the owner reopens it.
- D4 and D5: no third column and no left session rail, at any width.
- D6, D8 (fullscreen is not a separate scheme), D9 / K1 (no `FoldingFeature`, hinge or tabletop handling; the design system says the same), D10 / S1 (hand-rolled layout class, no adaptive scaffold).
- F1 for every window except A2 and A3: the filmstrip belongs to the primary preview pane and does not run under the inspector.
- Session, watermark config, render pipeline and live overlay (ADR-0033) are untouched. Layout is a pure function of window width and height, never of platform.

### Consequences

- **Code:** `EditorLayoutClass` gains height input and new classes for compact-short, short and tall-medium. Breakpoints move to the design system's breakpoint tokens. `usesLargeScreenDialog` becomes "this window uses the inspector" and is true for A1 and A2 windows as well, so every host that routes through it (`MainActivity`, `AndroidEditorScreen`, `DesktopWindow`, `IosProductRootHost`, `EditorScreen`) changes behaviour together. `EditorInspectorPanel` and `EditorInspectorFormFields` are replaced by the design system's Inspector. Export, template list, font and colour picker presentation change as A6–A8 describe. The `initialInspectorTab` / `-Dewm.desktop.inspectorTab` capture hooks lose their meaning and need a replacement for store captures.
- **Tests that pin today's behaviour:** `EditorLayoutClassTest` (the 600 × 800, 799 × 800 and 600 × 100 fixtures, the 360 dp rail test), `LargeScreenPresentationTest` (Medium → no large dialog), `L1ProductUiTest` (`editorLayoutExpanded` / `editorExpandedControlsPane` tags), and `StickerPanelSheetUiTest` (inspector routing through `usesLargeScreenDialog`). The ADR-0041 acceptance tests for the inline inspector body stay valid.
- **User-visible:** foldable inner screens and narrow desktop windows get the inspector instead of a stretched phone stack. Short desktop and split-screen windows get a rail. Large windows lose every centred dialog in the editor. The inspector loses its tabs.
- **Migration:** none for data. Group collapse state lasts one session and is not persisted.
- **Docs on signing:** the AGENTS.md editor-layout rule (dual-pane at ≥800 dp; route large-surface checks through `usesLargeScreenDialog`) and the CONTEXT.md "Editor layout class" entry must be rewritten to match the signed items.

### Options considered (rejected)

| Option | Why not |
| --- | --- |
| Keep width-only classes (status quo) | A 700 × 820 window (foldable inner screen, narrow desktop) gets a phone stack with wide empty margins; short windows get a stage squeezed between a top bar, filmstrip and tool panel |
| Use Material window height classes instead of the 560 dp line | The design system ties the line to its own fixed chrome heights; S1 already keeps the layout class hand-rolled |
| Keep a centred dialog for export on large windows | It covers the stage and filmstrip that export reports on; a sub-page keeps both visible |
| Keep inspector tabs | At 1280 × 800 all groups fit at once (design system Inspector page); tabs hide controls behind a click when there is room to show them |
