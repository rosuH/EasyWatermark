package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlin.math.roundToInt
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.tile_mode_title_decal
import me.rosuh.easywatermark.shared.generated.resources.tile_mode_title_repeat
import me.rosuh.easywatermark.shared.generated.resources.title_horizon_layout
import me.rosuh.easywatermark.shared.generated.resources.title_tile_mode
import me.rosuh.easywatermark.shared.generated.resources.title_vertical_layout
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.adjust.rememberPanelSliderColumn
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import org.jetbrains.compose.resources.stringResource

/**
 * Tile (ADR-0043-D3, EditorPhoneTile): Repeat / Single, then the horizontal and vertical gaps. Text
 * and sticker mode alike.
 *
 * Writes what the old Layout controls wrote: `TileMode(REPEAT | CLAMP)` (the old chips' two values;
 * a stored MIRROR / DECAL shows no segment selected, as before), and `HorizontalGap` /
 * `VerticalGap` as whole numbers 0–500 (`WatermarkConfigRules.MAX_*_GAP`, the old `roundToInt()` at
 * emission), every frame while dragging.
 *
 * The gap sliders take input per [EditorToolPanelContext.gapSlidersEnabled]: the lead ruled that
 * ADR-0043-D4 (disable them in Single) is not implemented until signed, so they stay enabled in
 * Single today and keep their value either way.
 *
 * Controls: `editorPanel-tile-mode` (segments `-mode-repeat`, `-mode-single`), `-horizontal`,
 * `-vertical`; their rows keep the old editor's `editorControl-TileMode`, `editorControl-Horizon`,
 * `editorControl-Vertical` (`editorControl-TileMode` is a testmap trigger).
 */
object TileToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val waterMark = context.waterMark
        val onChange = context.events.onConfigChange
        val horizontalLabel = stringResource(Res.string.title_horizon_layout)
        val verticalLabel = stringResource(Res.string.title_vertical_layout)
        val column = rememberPanelSliderColumn(listOf(horizontalLabel, verticalLabel))
        val modeTag = EditorTestTags.panelControl(EditorTool.Tile, "mode")
        val segments = listOf(
            EwmSegment(WatermarkTileMode.REPEAT, stringResource(Res.string.tile_mode_title_repeat)),
            EwmSegment(WatermarkTileMode.CLAMP, stringResource(Res.string.tile_mode_title_decal)),
        )

        EwmDockRow(Modifier.testTag("editorControl-TileMode")) {
            EwmSegmentedControl(
                items = segments,
                selected = waterMark.tileMode,
                onSelect = { if (it != waterMark.tileMode) onChange(WatermarkConfigChange.TileMode(it)) },
                contentDescription = stringResource(Res.string.title_tile_mode),
                modifier = Modifier.weight(1f).testTag(modeTag),
                itemTestTag = { "$modeTag-${if (it == WatermarkTileMode.REPEAT) "repeat" else "single"}" },
            )
        }
        EwmDockRow(Modifier.testTag("editorControl-Horizon")) {
            EwmSlider(
                label = horizontalLabel,
                value = waterMark.hGap.toFloat(),
                onValueChange = { onChange(WatermarkConfigChange.HorizontalGap(it.roundToInt())) },
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Tile, "horizontal")),
                valueRange = 0f..WatermarkConfigRules.MAX_HORIZONTAL_GAP.toFloat(),
                step = 1f,
                enabled = context.gapSlidersEnabled,
                labelWidth = column,
            )
        }
        EwmDockRow(Modifier.testTag("editorControl-Vertical")) {
            EwmSlider(
                label = verticalLabel,
                value = waterMark.vGap.toFloat(),
                onValueChange = { onChange(WatermarkConfigChange.VerticalGap(it.roundToInt())) },
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Tile, "vertical")),
                valueRange = 0f..WatermarkConfigRules.MAX_VERTICAL_GAP.toFloat(),
                step = 1f,
                enabled = context.gapSlidersEnabled,
                labelWidth = column,
            )
        }
    }
}
