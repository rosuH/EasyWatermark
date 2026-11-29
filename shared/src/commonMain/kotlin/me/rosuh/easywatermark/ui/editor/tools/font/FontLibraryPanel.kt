package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_font_close
import me.rosuh.easywatermark.shared.generated.resources.font_panel_title
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderBody
import org.jetbrains.compose.resources.stringResource

/**
 * The font list as the expanded dock: search, System / Imported, font rows, "Import from folder".
 * Owner: worker 4B. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object FontLibraryPanel : EditorDockLibraryPanel<Unit> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext) = Unit

    @Composable
    override fun title(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.font_panel_title)

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.cd_font_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: Unit): Boolean = false

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: Unit) = Unit

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: Unit) {
        EditorToolPlaceholderBody(stringResource(Res.string.font_panel_title))
    }
}
