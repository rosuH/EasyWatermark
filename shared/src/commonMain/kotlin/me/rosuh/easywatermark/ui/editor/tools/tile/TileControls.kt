package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tile_gap_horizontal
import me.rosuh.easywatermark.shared.generated.resources.editor_tile_gap_vertical
import me.rosuh.easywatermark.shared.generated.resources.tile_mode_title_decal
import me.rosuh.easywatermark.shared.generated.resources.tile_mode_title_repeat
import me.rosuh.easywatermark.shared.generated.resources.title_horizon_layout
import me.rosuh.easywatermark.shared.generated.resources.title_tile_mode
import me.rosuh.easywatermark.shared.generated.resources.title_vertical_layout
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.derived
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import org.jetbrains.compose.resources.stringResource

// The Tile tool's controls, shared by the dock panel ([TileToolPanel]) and the inspector group
// ([TileInspectorGroup]) so both write the same changes with the same ranges and tags.

/** The old editor's tag the Repeat / Single control's place keeps (a testmap trigger). */
internal const val TileModeRowTag = "editorControl-TileMode"

/**
 * Repeat / Single (`editorPanel-tile-mode`, segments `-mode-repeat`, `-mode-single`): writes
 * `TileMode(REPEAT | CLAMP)`, the old chips' two values; a stored MIRROR / DECAL shows no segment
 * selected, as before. [fill] true in the dock's row, false at the end of the inspector group's
 * title row (Inspector page "方式在标题行末端").
 */
@Composable
internal fun TileModeControl(context: EditorToolPanelContext, modifier: Modifier, fill: Boolean) {
    val tileMode = context.derived { waterMark.tileMode }
    val modeTag = EditorTestTags.panelControl(EditorTool.Tile, "mode")
    val segments = listOf(
        EwmSegment(WatermarkTileMode.REPEAT, stringResource(Res.string.tile_mode_title_repeat)),
        EwmSegment(WatermarkTileMode.CLAMP, stringResource(Res.string.tile_mode_title_decal)),
    )
    EwmSegmentedControl(
        items = segments,
        selected = tileMode,
        onSelect = { if (it != context.waterMark.tileMode) context.events.onConfigChange(WatermarkConfigChange.TileMode(it)) },
        contentDescription = stringResource(Res.string.title_tile_mode),
        modifier = modifier.testTag(modeTag),
        fill = fill,
        itemTestTag = { "$modeTag-${if (it == WatermarkTileMode.REPEAT) "repeat" else "single"}" },
    )
}

/**
 * The gap sliders, in order. [controlName] names the control (`editorPanel-tile-<name>`); [rowTag]
 * is the old editor's tag that the row around it keeps.
 */
internal enum class TileGapSlider(val controlName: String, val rowTag: String) {
    Horizontal("horizontal", "editorControl-Horizon"),
    Vertical("vertical", "editorControl-Vertical"),
}

/** The slider's name (Slider page "真实用途"). */
@Composable
internal fun TileGapSlider.label(): String = stringResource(
    when (this) {
        TileGapSlider.Horizontal -> Res.string.title_horizon_layout
        TileGapSlider.Vertical -> Res.string.title_vertical_layout
    },
)

/**
 * One gap slider filling its row (`weight(1f)`): `HorizontalGap` / `VerticalGap` as whole numbers
 * 0–500 (`WatermarkConfigRules.MAX_*_GAP`, the old `roundToInt()` at emission), every frame while
 * dragging. It takes input per [EditorToolPanelContext.gapSlidersEnabled]: the lead ruled that
 * ADR-0043-D4 (disable them in Single) is not implemented until signed, so they stay enabled in
 * Single today and keep their value either way.
 *
 * Read out on its own, "Horizontal" does not say what it sets: the accessible name is the full one.
 *
 * Key positions: none beyond the drag's own start. The default gap (`WaterMark.default`, 0) is the
 * range's start, which clamps anyway.
 */
@Composable
internal fun RowScope.TileGapSliderControl(slider: TileGapSlider, context: EditorToolPanelContext, labelWidth: Dp?) {
    val onChange = context.events.onConfigChange
    val modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Tile, slider.controlName))
    when (slider) {
        TileGapSlider.Horizontal -> EwmSlider(
            label = slider.label(),
            value = context.derived { waterMark.hGap }.toFloat(),
            onValueChange = { onChange(WatermarkConfigChange.HorizontalGap(it.roundToInt())) },
            modifier = modifier,
            valueRange = 0f..WatermarkConfigRules.MAX_HORIZONTAL_GAP.toFloat(),
            step = 1f,
            enabled = context.gapSlidersEnabled,
            labelWidth = labelWidth,
            contentDescription = stringResource(Res.string.editor_tile_gap_horizontal),
        )
        TileGapSlider.Vertical -> EwmSlider(
            label = slider.label(),
            value = context.derived { waterMark.vGap }.toFloat(),
            onValueChange = { onChange(WatermarkConfigChange.VerticalGap(it.roundToInt())) },
            modifier = modifier,
            valueRange = 0f..WatermarkConfigRules.MAX_VERTICAL_GAP.toFloat(),
            step = 1f,
            enabled = context.gapSlidersEnabled,
            labelWidth = labelWidth,
            contentDescription = stringResource(Res.string.editor_tile_gap_vertical),
        )
    }
}
