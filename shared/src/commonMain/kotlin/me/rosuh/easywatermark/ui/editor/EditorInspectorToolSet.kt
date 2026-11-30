package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Immutable
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.adjust.AdjustInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.color.ColorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.content.ContentTextInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.font.FontInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.sticker.ContentStickerInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.tile.TileInspectorGroup

/**
 * Which implementation draws each group of the five-group inspector. [Default] names the objects in
 * `ui/editor/tools/<tool>/`; tests pass their own set. The tabbed inspector of short windows does
 * not use it: it shows the dock panels of [EditorPhoneToolSet].
 */
@Immutable
class EditorInspectorToolSet(
    /** Content, text mode: the rows under the shell's title row (Text / Sticker at its end). */
    val contentText: EditorInspectorGroup,
    /** Content, sticker mode: the rows under the shell's title row. */
    val contentSticker: EditorInspectorGroup,
    val font: EditorInspectorGroup,
    val color: EditorInspectorGroup,
    val adjust: EditorInspectorGroup,
    val tile: EditorInspectorGroup,
) {
    /** [tool]'s group in [mode] (Content's body follows the watermark mode). */
    fun group(tool: EditorTool, mode: WatermarkMode): EditorInspectorGroup = when (tool) {
        EditorTool.Content -> if (mode == WatermarkMode.Image) contentSticker else contentText
        EditorTool.Font -> font
        EditorTool.Color -> color
        EditorTool.Adjust -> adjust
        EditorTool.Tile -> tile
    }

    companion object {
        val Default = EditorInspectorToolSet(
            contentText = ContentTextInspectorGroup,
            contentSticker = ContentStickerInspectorGroup,
            font = FontInspectorGroup,
            color = ColorInspectorGroup,
            adjust = AdjustInspectorGroup,
            tile = TileInspectorGroup,
        )
    }
}
