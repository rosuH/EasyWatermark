package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.adjust.rememberInspectorSliderColumn
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow

/**
 * The inspector's Tile group (EditorDesktop "检查器的五组", Inspector "方式在标题行末端",
 * SegmentedControl, Slider, ValueField): Repeat / Single at the end of the title row, still shown
 * and usable while the group is folded, then the horizontal and vertical gaps, one
 * `EwmInspectorRow` each. The same controls as the dock panel ([TileModeControl],
 * [TileGapSliderControl]: same changes, ranges and tags); the gap sliders stay enabled in Single
 * (lead's ruling on ADR-0043-D4, through [EditorToolPanelContext.gapSlidersEnabled]).
 *
 * The label column is the inspector's, shared with the Adjust group.
 *
 * Controls: `editorPanel-tile-mode` (segments `-mode-repeat`, `-mode-single`) inside a box tagged
 * `editorControl-TileMode` (one tag per node), `-horizontal`, `-vertical` on rows tagged
 * `editorControl-Horizon`, `editorControl-Vertical`.
 */
object TileInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun RowScope.HeaderTrailing(context: EditorToolPanelContext) {
        Box(Modifier.testTag(TileModeRowTag)) {
            TileModeControl(context, Modifier, fill = false)
        }
    }

    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val column = rememberInspectorSliderColumn()
        TileGapSlider.entries.forEach { slider ->
            EwmInspectorRow(Modifier.testTag(slider.rowTag)) {
                TileGapSliderControl(slider, context, column)
            }
        }
    }
}
