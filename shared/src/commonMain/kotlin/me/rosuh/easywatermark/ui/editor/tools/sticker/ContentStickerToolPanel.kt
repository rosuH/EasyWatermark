package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_content
import me.rosuh.easywatermark.shared.generated.resources.sticker_all_open
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderRow
import org.jetbrains.compose.resources.stringResource

/**
 * Content panel, sticker mode, rows 2–3 (under the shell's Text / Sticker row): the one-line
 * sticker strip (`EwmStickerGrid(layout = Row)`, `EwmDockRowSpan.Double`) ending in "All".
 * Owner: worker 4D. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object ContentStickerToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        EditorToolPlaceholderRow(
            stringResource(Res.string.editor_tool_content),
            stringResource(Res.string.sticker_all_open) to { context.dock.expand(EditorDockList.Stickers) },
        )
    }
}
