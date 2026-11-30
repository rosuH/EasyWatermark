package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Tile group (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([TileToolPanel]) so the five-group inspector stays usable until the tile worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: 重复 / 单个 in `HeaderTrailing`, then the horizontal and vertical gap sliders.
 */
object TileInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(TileToolPanel) { Rows(context) }
    }
}
