# ADR-0043: Phone editor — five tools, fixed panel, expanded dock, text input state

**Status:** Accepted (owner 2026-12-06; proposed 2026-11-29)  
**Date:** 2026-11-29  
**Source:** the EasyWatermark design system, version 21 (2026-11-29): guide 07 (Editor), components Dock, ToolTabs, EditorPhone, EditorPhoneTyping; sign-off rows R18, R19, R20  
**Depends on:** ADR-0042 (the design system replaces v2.10.0 as the visual and behaviour baseline). Without it, every item below is a parity break under ADR-0011.  
**Supersedes if signed:** ADR-0015 item B on phone (modal "Edit watermark" sheet)  
**Related:** ADR-0026 and its 2026-11-29 amendment (which windows get the phone stack), ADR-0035-A3 (font list in the dock), ADR-0040-A5 (second tap on a selected text watermark), ADR-0041-A3 (sticker library in the dock), ADR-0044 (panel and dock motion), ADR-0046-D8 (confirmation on template pick)

## Context

The phone editor (and the 600–799 dp stack, ADR-0026 M1) has two levels: three tabs, Content · Style · Layout (`EditorBottomTabRow`), each with a horizontal option carousel (`EditorOptionCarousel`), above a fixed 96 dp option panel (`OptionControlPanelHeight` in `EditorBottomControlsShell`). The option lists come from `EditorOptionCatalog` in `EditorOptionSpec.kt`, which copies v2.10.0 `contentFunList` / `styleFunList` / `layoutFunList`: Content = Text, Icon; Style = TileMode, TextSize, TextTypeFace (font row + Fill/Stroke + weight), Color, Alpha, Degree; Layout = Horizon, Vertical. Image mode filters TextTypeFace and Color out of Style. The phone switches watermark mode implicitly when text or an icon is applied; only the inspector has an explicit Text | Sticker segment (`WatermarkConfigChange.MarkMode`). The inspector builds its form from the same catalog.

Text is edited in a modal bottom sheet (`WatermarkTextEditSheet`, ADR-0015 B); the phone panel shows a two-line summary row (`WatermarkTextFieldDefaults.summaryMaxLines = 2`) and the sheet commits only on Confirm. Templates, fonts and the sticker library open as sheets or a docked panel.

The design system replaces this with one level of five tools in a fixed-height panel, a dock that grows upward for lists, and a separate typing state.

## Decision

Each item can be signed or rejected on its own unless it names a dependency. An unsigned or rejected item changes nothing, and the accepted rule for its subject stays in force, even where another signed item's wording touches the same subject.

- **0043-D1 (R18)** — The phone editor has one level of five tools in this order: Content · Font · Color · Adjust · Tile. Tapping a tool tab shows its controls directly; the second-level option carousel is removed. The inspector group titles use the same five names, order and icons (how the inspector lays them out is ADR-0026's amendment).
- **0043-D2 (R18)** — Every tool has one panel of the same fixed height (design system, Dock), and switching tools never moves or resizes the photo. The panel grows only when the system font size needs it, and never clips. Transient notices (low resolution, style reset) never go into the panel. Depends on D1.
- **0043-D3 (R19)** — Grouping: Adjust = size, opacity, angle; Tile = tile mode (Repeat / Single), horizontal gap, vertical gap. The other three follow from D1: Content = mode switch, then the text field with the template-list button and template chips, or the sticker row; Font = font row, Fill / Stroke, weight; Color = the color picker shown inside the panel. Depends on D1.
- **0043-D4 (R19, from guide 07; the row does not say this)** — In Single, the horizontal and vertical gap sliders are disabled. Today they stay enabled. Open point: the watermark cell bakes gap padding, so before signing, someone should check whether the gaps change anything visible in CLAMP today. If they do, disabling them freezes a value the user cannot reset.
- **0043-D5 (R18)** — Content's first row is an explicit Text / Sticker segmented control on phone, writing the existing `WatermarkConfigChange.MarkMode` as the inspector already does. In Sticker mode the Font and Color tools are hidden, not greyed out. The three remaining tabs keep their width and are centred. If the current tool is hidden, the editor returns to Content. Depends on D1.
- **0043-D6 (R18)** — The dock has an expanded state: it grows upward, the photo shrinks above it and keeps updating live, and there is no scrim. The filmstrip hides while the dock is expanded. The expanded dock has a title and a close button. Close, system Back, Esc or switching tools collapses it. D6 defines this container only. A list moves into it only when that list's own item is signed: 0041-A3 for the sticker library, 0035-A3 for the font list, D10 for the template list.
- **0043-D7 (R20)** — On phone, typing the watermark text is a separate input state. Tapping the panel's text field enters it. Whether a second tap on a selected text watermark also enters it is decided by 0040-A5 alone, not by this item. The top bar becomes Cancel · Edit watermark · Done. The dock gives way to an input bar attached to the keyboard: template-list button plus field, scrolling inside the field after three lines. The photo stays fully visible in the remaining space and updates on every keystroke. Done commits; it is disabled while the text is empty. Cancel or Back restores the original text. The draft renders like a gesture draft (cell only, no photo re-decode) and is not persisted before Done. Open point: Desktop windows narrower than the inspector threshold also get the dock, and they have no soft keyboard, so the input bar needs a bottom-anchored fallback.
- **0043-D8 (R20)** — The panel's text field shows only the first line of a multi-line watermark, ending in an ellipsis. Today's summary shows two lines. Depends on D7.
- **0043-D9 (R20, from guide 07; the row does not say this)** — In the input state, the template-list button swaps the keyboard area for the template list at the keyboard's last height. Inside the input state, picking a template replaces the draft and returns to the keyboard; Cancel still restores the original. Whether a confirmation is shown follows 0046-D8. Editing a template uses the same state, titled "Edit template", and the photo does not follow it. Open point: the swap needs the IME height on Android and iOS. Desktop has none, so it needs a fixed fallback height. Depends on D7.
- **0043-D10 (no sign-off row; from guide 07)** — On phone, the template list opens in the expanded dock instead of a sheet. Its title row ends in a + icon button for adding a template. Depends on D6.

### Amendment 2026-12-04 — panel density on Touch (owner: “选 A”)

On the owner's iPhone the Font panel read as crowded: three 40 dp bars 8 dp apart, and two neighbouring segments looked glued. The design system's own table disagrees with itself here: `dock-panel` is three 48 dp rows plus 8 above and below, which leaves 8 dp between 40 dp bodies, while the spacing table gives `space-12` between rows. The owner was shown the current panel, A (segmented track 32 dp, panel stays 160 dp) and B (rows 12 dp apart, panel 184 dp) side by side and chose A. This amendment records that choice only; the rest of this ADR keeps its status.

- **0043-A1 — Segmented track is `control-sm-touch` (32 dp) on Touch.** The selected block is 28 dp with `radius-sm` inside the `radius-md` track; the hit target stays 48 dp. The panel stays 160 dp (D2 unchanged) and the photo keeps its size. In the Font panel the gaps become 12 / 12 / 16 / 16 dp. Pointer density is unchanged.
- **0043-A2 — Segments sit `space-2` apart** inside the track, on Touch and Pointer, as stacked segments already do. Reason: `pressed` and `selected` share one colour, so two neighbours in a filled state merged into one block.
- **0043-A3 — One rhythm.** The short-window tabbed inspector lays a tool's panel out as the dock does; the font row's trigger gets the 48 dp target; the sticker row sits the same distance under the mode switch as the text row; tool-tab labels keep `space-2` on each side.

- **0043-A4 — Adjust is Angle, Size, Opacity (owner 2026-12-04: “按这个改”).** D3 fixed the grouping, not the order. As the last row the angle scale's numbers ended about 8 dp above the tool-tab icons, against about 21 dp on the other panels. As the first row the scale rises 8 dp into the panel's top padding on Touch; its numbers end 18 dp above the Size row and Opacity ends 21 dp above the tabs, like Tile's last row. The Angle track sits 8 dp above the row grid; the panel stays 160 dp. The inspector's Adjust group follows the same order.

### Amendment 2026-12-05 — a selected tool tab fills the whole tab (owner: “肯定是 B”)

The owner asked why a selected tool tab filled only a 56 × 28 block behind its icon. Shown both on the ToolTabs card (A: the block; B: the whole tab), the owner chose B and asked for the edges, margins, label and icon paddings and visual alignment to be handled.

- **0043-A5 — The selected tool tab is one filled block.** On Touch the block is 52 dp high in the 60 dp bar (`space-4` above and below), `radius-lg`; on Pointer 40 dp in the 48 dp bar, `radius-md`. Blocks are `space-4` apart, and the first and last block end on the gutter of the panel above (16 dp in the dock, 12 dp in the short-window inspector), so the bar lines up with the panel's controls. Hover and pressed fill the same block. The bar and the dock keep their height. The hit area still covers the bar edge to edge.
- **0043-A6 — A tool name never leaves its block.** One line, 12 → 10 sp in steps of 1, then “…”. This replaces “never cut, overflow evenly”. Measured with the system fonts of the design render: at 390 dp only ru «Содержимое» and uk «Налаштування» are cut; at 320 dp nine names in es, it, nl, ru, ta and uk are. Shorter translations go through Weblate.
- **0043-A7 — The focus ring of a tool tab is drawn inside the block's edge**, so it never fills the gap to a neighbour.

Not decided here: the sticker row's long action names in some languages, and the Color panel's density. The published design system still shows the 40 dp track; it needs the same change.

### Amendment 2026-12-05 — the sticker row is a rail and wells (owner: “方向 2”)

On the iPhone the owner read the blank under the 64 dp sticker row as misalignment, rejected taller tiles (“A 和 B 都不对… icon + label + 选中态的要重新设计，参考成熟的设计吧”) and, shown three redrawn directions, chose the second. This amendment records that choice only; the rest of this ADR keeps its status.

- **0043-A8 — The row is a rail of two controls, square wells, and a last well that opens the library.** The rail is 48 dp wide with None over Import (glyphs only, 48 × 48 targets on Touch); `space-12` after it, square wells on a `field` ground at least `space-8` apart share what is left (56 to 72 dp) and the last one ends on the gutter. It shows the number of stickers not in the row as “+N” (a caret when there are none) and opens the library. A 390 dp phone shows three stickers, 320 two, 430 four. The block is centred in the panel's double row; the panel stays 160 dp (D2 unchanged).
- **0043-A9 — The applied sticker is a `selected` well with the filmstrip's bar under it; None applied is a `selected` rail button in `accent-text`.** No tile in the row draws a name; the names stay as what a screen reader says.
  _Open points:_ (a) the row depends on the glyphs being recognised, and “+N” can be read as “add N”; (b) the library's tiles keep their old look (no ground, names shown), so row and library differ; (c) the design system's StickerGrid page still shows the old row.
- **0043-A10 — The phone editor's top bar lines up by ink on the 16 dp gutter, and its icons share one ink (owner, 2026-12-06: “感觉顶部有点违和，好像没视觉对齐”, then “第四行”).** On Touch the Back arrow's ink starts 16 dp from the edge (its 48 dp target moves 4 dp outward) and Export's fill ends 16 dp from the other edge, the gutter the tool tabs and panels use; About's ink is as far from Export's fill as from AddPhotos' ink (28 dp). AddPhotos and About on an editor bar draw in `ink` like Back (`EwmIconButton` Strong, which is no longer only “the way out”); Plain keeps `ink-2` everywhere else. The add-photos glyph is redrawn at 24 / 20 / 16 with a larger frame (17.5 of 24) and the “+” centred on its corner, so `docs/design/icons` is no longer unchanged from design system v21 for this one glyph. Pointer bars, the macOS title-bar inset, and the Typing, Toolbar and Page bars keep their geometry.
  _Open points:_ (a) the launch screen's About and the inspector rail's About stay Plain; (b) at 1× the new 24 glyph's frame falls on half pixels; (c) the design system's TopBar, IconButton and icon pages still show the old ink and glyph.

## What does not change

- The watermark config model, the render pipeline and the live two-layer preview (ADR-0033). Slider ticks still must not re-decode the focus source.
- Gesture targets on the photo (ADR-0040), including where the second tap on text leads; that is 0040-A5's decision.
- Value ranges (`WatermarkConfigRules`). The slider-range test carries over.
- Which windows get the phone stack, and the short-window floating panel. Those belong to ADR-0026 and its amendment and are not decided here.
- ADR-0015 A (back arrow) and C (segmented tile mode): the design system keeps both, so they stop being divergences and become baseline.

## Consequences

- **Code:** `EditorBottomControlsShell`, `EditorBottomTabRow`, `EditorOptionCarousel` and `EditorOptionControlFrame` give way to the design system's Dock and ToolTabs. `EditorOptionCatalog` (three v2.10.0 lists) and `EditorStyleAppearance` become a five-tool catalog: TileMode moves from Style to Tile, and gaps move from Layout to Tile. The inspector form (`EditorInspectorPanel`, `EditorInspectorFormFields`) reads the same catalog. `WatermarkTextEditSheet` and the phone use of `EditorTemplateSheetHost`, `TemplateListSheet` and `CustomColorPickerSheet` go away. On phone, the color picker lives inside the Color panel, which no row names separately. `StickerPanelSheet`'s docked mode becomes the dock's expanded state.
- **Tests that pin today's behaviour** and must be rewritten, not deleted: `EditorOptionCatalogTest` (all v2.10.0 order assertions and its parity doc comment); `ProductUiArchitectureTest.editorOptionCatalog_matchesAndroidContentStyleLayoutOrder`; `EditorInspectorFormFieldsTest.style_and_layout_match_catalog_order`; `L1ProductUiTest.editorTabAndTileModeUpdatesConfig` (`editorTab-1` → TileMode) and `textEditSheetUpdatesWatermark`; iOS `PickerFlowUITests` (`editorTab-N`, `watermarkTextContent`); the testmap catalog (`docs/testmap/map.yaml`, `coverage.md`) and `.argent/flows/store-preview-tour.yaml`. Test tags `editorTab-*`, `editorOption-*` and `editorControl-*` need a new, stable scheme.
- **User-visible:** one tap fewer to reach any control; tile mode moves out of the style group; the text sheet becomes a full input state with a live preview; store screenshots (`goldie/`) need a reshoot.
- **ADR-0015:** if D7 is signed, item B no longer holds on phone. The inspector keeps its inline field. Its index line should say so.
- **ADR-0040:** its text-edit bullet ("opens the existing WatermarkTextEditSheet") is not changed by this ADR. Where the second tap on a selected text watermark leads is 0040-A5's decision alone.
- **Strings:** new tool names (Font, Color, Adjust, Tile); "Adjust" is a new string. They go in the default EN `composeResources` and dual-write to `app/src/main/res/values/`; other locales come through Weblate.

## Options considered

| Option | Why not |
|---|---|
| Keep three tabs and the carousel, restyle only | Keeps the second tap, and keeps tile mode in Style apart from the gaps |
| Five tools with panels sized to their content | The photo jumps on every tool switch |
| Scrollable tab row, or a sixth "More" tab | Hides tools; the ToolTabs page rules it out |
| Keep the modal text sheet | Covers the photo; no live result while typing |
