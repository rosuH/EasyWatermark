package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.ui.unit.dp

/**
 * Geometry the component pages fix as private to their component ("私有几何" / `--ewm-*` custom
 * properties in `bundle.css`), not as tokens. Kept in one place so the lead can see every number the
 * content components draw that is not in `tokens.json`; each is reported as a token gap.
 */
internal object ContentGeometry {
    /** Selection bars (ColorSwatches, StickerTile, Filmstrip): `block-size: 2px`. */
    val BarThickness = 2.dp

    /** ColorPicker knob ring (`border: 2px solid canvas-ui`). */
    val KnobRing = 2.dp

    /** ColorPicker knob diameter: touch 20, pointer 14 (`--ewm-color-picker-knob`). */
    val KnobTouch = 20.dp
    val KnobPointer = 14.dp

    /** ColorPicker field height in the inspector layout: touch 160, pointer 144 (`--ewm-color-picker-field`). */
    val PickerFieldTouch = 160.dp
    val PickerFieldPointer = 144.dp

    /** StickerTile: the art's inset as a share of the cell width (`--ewm-sticker-tile-inset: 14%`). */
    const val StickerArtInset = 0.14f

    /*
     * StickerGrid single row (the phone's content panel; sticker-row redesign, direction 2 "rail +
     * wells + +N", owner's pick 2026-12-05): a rail of 无 over 导入, then square wells of stickers
     * filling the rest, the last one "+N" (全部). No labels drawn, so no locale can break the row.
     */

    /** The rail's width: one touch target (`target-touch`), holding 无 over 导入. */
    val StickerRailWidth = 48.dp

    /** Between the rail and the first well (`space-12`). */
    val StickerRailGap = 12.dp

    /** Between the rail's two buttons (`space-4`); each is half the well's edge less half of this. */
    val StickerRailButtonGap = 4.dp

    /** Between two wells (`space-8`): the least gap the row counts with. */
    val StickerWellGap = 8.dp

    /** The narrowest a well may be when the row works out how many fit (no token). */
    val StickerWellMin = 56.dp

    /** The widest a well may grow: the 96 double row keeps 12 above and below it (no token). */
    val StickerWellMax = 72.dp

    /** A well's art inset on every side (no token). */
    val StickerWellArtInset = 6.dp

    /** From a well's bottom edge to the applied bar under it (no token). */
    val StickerWellBarGap = 6.dp

    /** StickerGrid library: always four columns (`--ewm-sticker-grid-cols`). */
    const val StickerColumns = 4

    /** TemplateRow: lines of template text before the ellipsis (`--ewm-template-row-lines`). */
    const val TemplateLines = 2
}
