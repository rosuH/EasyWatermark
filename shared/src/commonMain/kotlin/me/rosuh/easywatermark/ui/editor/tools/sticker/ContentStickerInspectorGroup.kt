package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Content group, sticker mode (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([ContentStickerToolPanel]) so the five-group inspector stays usable until the sticker worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: the whole sticker library inline, four columns (EditorDesktopSticker; `listPresentation(Stickers) = Inline`), manage mode with its foot through `context.inspector.PinnedFoot`.
 */
object ContentStickerInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(ContentStickerToolPanel) { Rows(context) }
    }
}
