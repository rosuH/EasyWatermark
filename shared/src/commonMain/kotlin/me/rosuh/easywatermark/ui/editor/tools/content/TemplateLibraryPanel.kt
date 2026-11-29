package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_template_list_close
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderBody
import org.jetbrains.compose.resources.stringResource

/**
 * The template list as the expanded dock (title "Template list", + to add, rows with edit and
 * delete; edit and add enter typing as EditTemplate / AddTemplate).
 * Owner: worker 4A. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object TemplateLibraryPanel : EditorDockLibraryPanel<Unit> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext) = Unit

    @Composable
    override fun title(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.dialog_title_template_title)

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.editor_template_list_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: Unit): Boolean = false

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: Unit) = Unit

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: Unit) {
        EditorToolPlaceholderBody(stringResource(Res.string.dialog_title_template_title))
    }
}
