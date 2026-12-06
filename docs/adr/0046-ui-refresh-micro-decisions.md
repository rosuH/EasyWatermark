# ADR-0046: UI refresh micro-decisions

**Status:** Accepted (owner 2026-12-06; proposed 2026-11-29)
**Date:** 2026-11-29
**Owner decision:** from-scratch design system and phased UI rebuild approved (“重构编辑器并统一组件”); the items below are small, independent rulings, recorded together in the manner of ADR-0014
**Related:** ADR-0014 (earlier micro-decisions), ADR-0026 (large-window presentation), ADR-0042 (baseline; Button and ListRow components), ADR-0043 (phone typing state), ADR-0044 (motion)

## Context

Each ruling below is small, changes one behaviour, and can be signed or rejected without the others. The rules live in the EasyWatermark design system, version 21 (2026-11-29): the About, AboutDesktop, Button, ColorPicker, SegmentedControl, TemplateRow, EditorDesktop, EditorDesktopMenus, LaunchDesktop and Dialog pages, and guide 11 (“状态与文案”). Today’s behaviour is given per item.

## Decision

Each item is signed or rejected on its own; an unsigned or rejected item changes nothing and the accepted rule for its subject stays, including where another signed item’s wording touches the same subject.

### About

- **0046-D1 — About is a plain settings page in four groups (R23).** About becomes a top bar (back, title) over four `ListRow` groups: Info, Settings, About, Credits. The 64 dp hero logo and the developer/designer card pager are removed; credits are two rows. Today: logo hero, Info and About sections, a card pager, then the switches at the bottom (`AboutScreenShell`). The “follow photo” switch leaves under ADR-0027’s amendment, not here.
- **0046-D2 — One privacy row (R23).** The two privacy rows (Chinese, English) become one that opens the policy matching the UI language.
- **0046-D3 — The version row is display-only (R23).** Version shows the number and is not tappable; the update-log row opens the releases page. Today the version row opens the releases page too.
- **0046-D4 — About leaves the touch editor (R24).** The editor top bar on phones, tablets and foldables (and the short-window rail proposed in ADR-0026’s amendment) has no About button; About stays in the Launch top bar. Today `EditorTopBar` has it on every platform.
  _Open point:_ the settings on About (show watermark bounds, in-app gallery, wallpaper colours) are then reachable from the editor only by leaving it, and leaving the editor asks to discard the session. Sign knowing that, or keep an entry inside the editor.
- **0046-D5 — Desktop About moves to the application menu (R24).** The Desktop editor toolbar drops About; it appears as “About EasyWatermark” in the macOS application menu and as Help › About on Windows and Linux; Launch keeps its About button. Today the menu bar has only an English “File” menu.
  _Open point:_ the macOS application menu is not part of Compose’s `MenuBar`; the item needs the AWT about handler, and the menu’s title follows the packaged app name (a dev run shows the JVM’s).

### Editor controls

- **0046-D6 — No alpha channel in the colour picker (R27).** The custom colour picker has hue, saturation/value and hex only; transparency comes only from Opacity. Today both the shared `CustomColorPicker` and Android’s skydoves dialog (`ColorOption`, `attachAlphaSlideBar(true)`) set colour alpha, which the pipeline multiplies with Opacity.
  _Open point:_ saved colours with alpha below 255 need a one-time rule: fold that alpha into Opacity (exports look the same), keep it as hidden state (no control can change it), or reset to opaque (existing exports change). Pick one when signing.
- **0046-D7 — Style options are shown as glyphs (R28).** Fill and Stroke read “Aa Fill” and “Aa Stroke”, each “Aa” drawn in that style; the four typeface options (Normal, Bold, Italic, Bold Italic) show only an “Aa” drawn in that face, with their names kept for screen readers and tooltips. Today all six are text labels. The row calls the four “weights”; two of them are italic styles.
- **0046-D8 — Templates apply without a confirmation (R29).** Tapping a template replaces the watermark text at once; the “Use this template?” dialog is removed. This item is the single vote on that confirmation. Inside the phone input state (0043-D9) a pick replaces only the draft, and Cancel restores the previous text. Where 0043-D7 is not signed, the existing template list keeps its current commit path, with the confirmation if this item is rejected and without it if signed.
  _Open point:_ in the inspector’s inline list nothing restores the replaced text, which is lost unless it was itself a template.

### Desktop

- **0046-D9 — ⌘O always adds images (R30).** “Open…” (replace the batch) leaves the File menu; ⌘O (Ctrl+O) means Add images everywhere (on Launch it opens the file dialog and enters the editor); Export stays ⌘S and Save As stays ⌘⇧S. Today the menu shows Open… ⌘O and Add images… ⌘⇧O, while the window key handler already treats ⌘O as add in the editor; this item ends that conflict. Replacing the whole batch then means going back to Launch.

### Dialogs and buttons

- **0046-D10 — Cancel before confirm everywhere (R31).** Confirmations put Cancel first and the confirming action last on all three platforms, Windows included. Today’s `EwmConfirmDialog` (Material `AlertDialog`) already does this; the item makes it a rule for the new Dialog and confirmation Popover.
- **0046-D11 — Buttons have three sizes by role (R32).** Large is a view’s commit position (Launch “pick images”, the bottom of a Sheet, Dialog or inspector, the gallery’s Done); medium is a text button in a bar and other bottoms, as tall as that bar’s icon buttons; small sits inside rows. Density changes only the height (pointer adds a shorter large); corner radius follows height. Depends on ADR-0042 (Button component).
- **0046-D12 — No shortcuts inside buttons (R32).** Keyboard shortcuts appear only in the menu bar and in tooltips, never in a button label. No button shows one today; this is a rule.
- **0046-D13 — No ellipsis on buttons (R32).** Button labels never end in “…”; the ellipsis is kept for Desktop menu items that open a dialog. Today’s “Choose folder…” in the Desktop export panel loses it.
- **0046-D14 — Export always shows its icon (R32).** Every Export button carries the export icon; the phone top-bar Export shows an expanded state while the export panel is open.
- **0046-D15 — Add template is an icon button (R32).** The “+ Add” text button beside the template list title becomes a + icon button named “Add template” in its tooltip and for screen readers. Today it is a `TextButton` labelled “Add”.
- **0046-D16 — Two copy changes (R32).** “更多…” (use the system picker) becomes “改用系统选择”, and the Desktop post-export action is “在文件夹中查看”. Neither string is shown by today’s UI: `pick_via_system` is unused, and the Desktop action reuses the mobile gallery label `dialog_open_in_gallery`.

## What does not change

- What the About rows open, the switches’ effects, and the platforms that show each switch.
- Template storage, editing and the delete confirmation; colour presets and hex input; the Desktop drop import and export flows.
- Non-default locales stay Weblate’s: new or changed English strings are dual-written to `app/src/main/res/values/`, other languages are not hand-edited.

## Consequences

- **Code:** `AboutScreenShell` (and its host wiring in `MainActivity`, `IosProductRootHost`, `IosSharedComposeHost`, `DesktopWindow`), `EditorTopBar`, `CustomColorPicker` and `:app` `ColorOption` (the skydoves `colorpicker` dependency can go), `TextPaintStyleOption`, `TextTypefaceOption`, `TemplateListSheet`, `DesktopWindow` menu and key handling, the Button component.
- **Tests and maps:** `L1ProductUiTest` About cases and the template-use confirm (`TEMPLATE_USE_CONFIRM_BUTTON_TAG`, also in `PickerFlowUITests.swift` and `docs/testing/agent-device/scripts/editor-to-template-sheet@android.json`); `ComposeResourcesCatalogTest` (`pick_via_system`); testmap edges `editor-to-about` and the About switch edges in `docs/testmap/map.yaml`.
- **User-visible:** a shorter About; fewer dialogs; Desktop shortcuts that match their menu; consistent button sizes and labels.

## Considered options (rejected)

| Option | Why not |
| --- | --- |
| Follow each platform’s dialog button order | Guide 09 keeps one behaviour on all platforms; Windows users meet the same order in the app’s own dialogs |
| Keep the template confirmation, add undo later | The phone typing state already restores on Cancel; a confirmation on every tap taxes the common case |
| Keep alpha in the picker and drop Opacity | Opacity is the one transparency control the inspector and the tools show |
