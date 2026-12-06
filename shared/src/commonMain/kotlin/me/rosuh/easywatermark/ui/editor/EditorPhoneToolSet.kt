package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Immutable
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorTypingPanel
import me.rosuh.easywatermark.ui.editor.tools.adjust.AdjustToolPanel
import me.rosuh.easywatermark.ui.editor.tools.color.ColorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.content.ContentTextToolPanel
import me.rosuh.easywatermark.ui.editor.tools.content.ContentTypingPanel
import me.rosuh.easywatermark.ui.editor.tools.content.TemplateLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.font.FontLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.font.FontToolPanel
import me.rosuh.easywatermark.ui.editor.tools.sticker.ContentStickerToolPanel
import me.rosuh.easywatermark.ui.editor.tools.sticker.StickerLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.tile.TileToolPanel

/**
 * Which implementation draws each part of the phone dock. [Default] names the objects in
 * `ui/editor/tools/<tool>/`; tests pass their own set.
 */
@Immutable
class EditorPhoneToolSet(
    /** Content, text mode: rows 2–3 under the shell's Text / Sticker row. */
    val contentText: EditorToolPanel,
    /** Content, sticker mode: rows 2–3 under the shell's Text / Sticker row. */
    val contentSticker: EditorToolPanel,
    val font: EditorToolPanel,
    val color: EditorToolPanel,
    val adjust: EditorToolPanel,
    val tile: EditorToolPanel,
    val stickerLibrary: EditorDockLibraryPanel<*>,
    val fontLibrary: EditorDockLibraryPanel<*>,
    val templateLibrary: EditorDockLibraryPanel<*>,
    val typing: EditorTypingPanel,
) {
    fun library(list: EditorDockList): EditorDockLibraryPanel<*> = when (list) {
        EditorDockList.Stickers -> stickerLibrary
        EditorDockList.Fonts -> fontLibrary
        EditorDockList.Templates -> templateLibrary
    }

    companion object {
        val Default = EditorPhoneToolSet(
            contentText = ContentTextToolPanel,
            contentSticker = ContentStickerToolPanel,
            font = FontToolPanel,
            color = ColorToolPanel,
            adjust = AdjustToolPanel,
            tile = TileToolPanel,
            stickerLibrary = StickerLibraryPanel,
            fontLibrary = FontLibraryPanel,
            templateLibrary = TemplateLibraryPanel,
            typing = ContentTypingPanel,
        )
    }
}
