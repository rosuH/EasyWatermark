package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_edit_watermark
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_content
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderRow
import org.jetbrains.compose.resources.stringResource

/**
 * Content panel, text mode, rows 2–3 (under the shell's Text / Sticker row): the one-line text
 * display that opens typing plus the template-list button, then the template chips.
 * Owner: worker 4A. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object ContentTextToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        EditorToolPlaceholderRow(
            stringResource(Res.string.editor_tool_content),
            stringResource(Res.string.dialog_title_edit_watermark) to {
                context.dock.enterTyping(EditorTypingKind.EditWatermark, context.waterMark.text)
            },
            stringResource(Res.string.dialog_title_template_title) to { context.dock.expand(EditorDockList.Templates) },
        )
    }
}
