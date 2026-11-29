package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_font
import me.rosuh.easywatermark.shared.generated.resources.font_panel_title
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderRow
import org.jetbrains.compose.resources.stringResource

/**
 * Font panel: the font row (opens the font list), Fill / Stroke, the four weights.
 * Owner: worker 4B. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object FontToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        EditorToolPlaceholderRow(
            stringResource(Res.string.editor_tool_font),
            stringResource(Res.string.font_panel_title) to { context.dock.expand(EditorDockList.Fonts) },
        )
    }
}
