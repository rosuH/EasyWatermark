package me.rosuh.easywatermark.ui.editor.tools.tile

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_tile
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderRow
import org.jetbrains.compose.resources.stringResource

/**
 * Tile panel: Repeat / Single, horizontal gap, vertical gap (enabled per
 * [EditorToolPanelContext.gapSlidersEnabled]).
 * Owner: worker 4C. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object TileToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        EditorToolPlaceholderRow(stringResource(Res.string.editor_tool_tile))
    }
}
