package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.ui.unit.dp

/**
 * Geometry the component pages fix as private to their component ("私有几何" / `--ewm-*` custom
 * properties in `bundle.css`), not as tokens. Kept in one place so the lead can see every number the
 * content group draws that is not in `tokens.json`; each is reported as a token gap.
 */
internal object ContentGeometry {
    /** The 1 px hairlines the pages draw: `swatch-edge` content edges, crop marks, knob halos. */
    val Hairline = 1.dp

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

    /** StickerGrid single row: tile height (`--ewm-sticker-grid-row-h: 64px`). */
    val StickerRowHeight = 64.dp

    /** StickerGrid library: always four columns (`--ewm-sticker-grid-cols`). */
    const val StickerColumns = 4

    /** TemplateRow: lines of template text before the ellipsis (`--ewm-template-row-lines`). */
    const val TemplateLines = 2
}
