package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_sticker_close
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_grid_label
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderBody
import org.jetbrains.compose.resources.stringResource

/**
 * The sticker library as the expanded dock (4 columns, pencil → manage mode with a back layer,
 * pinned delete foot, reveal-on-open).
 * Owner: worker 4D. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object StickerLibraryPanel : EditorDockLibraryPanel<Unit> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext) = Unit

    @Composable
    override fun title(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.ewm_content_sticker_grid_label)

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: Unit): String = stringResource(Res.string.cd_sticker_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: Unit): Boolean = false

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: Unit) = Unit

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: Unit) {
        EditorToolPlaceholderBody(stringResource(Res.string.ewm_content_sticker_grid_label))
    }
}
