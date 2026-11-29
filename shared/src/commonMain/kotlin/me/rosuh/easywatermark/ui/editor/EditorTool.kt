package me.rosuh.easywatermark.ui.editor

import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_adjust
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_color
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_content
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_font
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_tile
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcons
import org.jetbrains.compose.resources.StringResource

/**
 * The phone editor's five tools (ADR-0043-D1, guide 07 "五个工具"), in tab order. The inspector
 * still builds from the three-list `EditorOptionCatalog` until phase 5.
 *
 * [key] is the stable lower-case name used in test tags (`editorTool-<key>`, `editorPanel-<key>`)
 * and must never change once scripts use it.
 */
enum class EditorTool(val key: String) {
    Content("content"),
    Font("font"),
    Color("color"),
    Adjust("adjust"),
    Tile("tile"),
}

/**
 * The lists that do not fit a 160 panel and grow the dock upward instead (ADR-0043-D6, guide 07
 * "展开态"). [owner] is the tool whose panel opens it.
 */
enum class EditorDockList(val key: String, val owner: EditorTool) {
    /** The sticker library, from the one-line sticker strip's "All" (Content, sticker mode). */
    Stickers("stickers", EditorTool.Content),

    /** The font list, from the Font panel's font row. */
    Fonts("fonts", EditorTool.Font),

    /** The template list, from the Content panel's template-list button (text mode). */
    Templates("templates", EditorTool.Content),
}

/** Name, glyph and visibility of each [EditorTool]: the one place the phone path reads them. */
object EditorToolCatalog {
    /** Tab order (guide 07): Content · Font · Color · Adjust · Tile. */
    val order: List<EditorTool> = EditorTool.entries

    /**
     * Sticker mode hides Font and Color, never greys them out (ADR-0043-D5); the remaining three
     * keep their width and sit centred (ToolTabs does that).
     */
    fun isVisible(tool: EditorTool, mode: WatermarkMode): Boolean = when (tool) {
        EditorTool.Font, EditorTool.Color -> mode == WatermarkMode.Text
        EditorTool.Content, EditorTool.Adjust, EditorTool.Tile -> true
    }

    fun visibleTools(mode: WatermarkMode): List<EditorTool> = order.filter { isVisible(it, mode) }

    /** Whether [list] can stay open in [mode]: the font and template lists are text-only, the library sticker-only. */
    fun isAvailable(list: EditorDockList, mode: WatermarkMode): Boolean = when (list) {
        EditorDockList.Stickers -> mode == WatermarkMode.Image
        EditorDockList.Fonts, EditorDockList.Templates -> mode == WatermarkMode.Text
    }

    fun label(tool: EditorTool): StringResource = when (tool) {
        EditorTool.Content -> Res.string.editor_tool_content
        EditorTool.Font -> Res.string.editor_tool_font
        EditorTool.Color -> Res.string.editor_tool_color
        EditorTool.Adjust -> Res.string.editor_tool_adjust
        EditorTool.Tile -> Res.string.editor_tool_tile
    }

    /** Content's glyph follows the watermark mode (ToolTabs: `content-text` / `content-sticker`). */
    fun icon(tool: EditorTool, mode: WatermarkMode): EwmGlyph = when (tool) {
        EditorTool.Content -> if (mode == WatermarkMode.Image) EwmIcons.ContentSticker else EwmIcons.ContentText
        EditorTool.Font -> EwmIcons.Font
        EditorTool.Color -> EwmIcons.Color
        EditorTool.Adjust -> EwmIcons.Adjust
        EditorTool.Tile -> EwmIcons.Tile
    }
}
