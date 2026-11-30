package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.adjust.rememberPanelSliderColumn
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow

/**
 * Tile (ADR-0043-D3, EditorPhoneTile): Repeat / Single, then the horizontal and vertical gaps. Text
 * and sticker mode alike. The controls and what they write are [TileModeControl] and
 * [TileGapSliderControl]'s, shared with the inspector's [TileInspectorGroup].
 *
 * Controls: `editorPanel-tile-mode` (segments `-mode-repeat`, `-mode-single`), `-horizontal`,
 * `-vertical`; their rows keep the old editor's `editorControl-TileMode`, `editorControl-Horizon`,
 * `editorControl-Vertical` (`editorControl-TileMode` is a testmap trigger).
 */
object TileToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val column = rememberPanelSliderColumn(TileGapSlider.entries.map { it.label() })
        EwmDockRow(Modifier.testTag(TileModeRowTag)) {
            TileModeControl(context, Modifier.weight(1f), fill = true)
        }
        TileGapSlider.entries.forEach { slider ->
            EwmDockRow(Modifier.testTag(slider.rowTag)) {
                TileGapSliderControl(slider, context, column)
            }
        }
    }
}
