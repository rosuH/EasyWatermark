package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_font_fill_stroke
import me.rosuh.easywatermark.shared.generated.resources.editor_font_trigger
import me.rosuh.easywatermark.shared.generated.resources.editor_font_weight
import me.rosuh.easywatermark.shared.generated.resources.font_system_default
import me.rosuh.easywatermark.shared.generated.resources.text_paint_fill
import me.rosuh.easywatermark.shared.generated.resources.text_paint_stroke
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_normal
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.toTypefaceSet
import org.jetbrains.compose.resources.stringResource

/**
 * Font panel (EditorPhoneStyle "字体", guide 07): the current font as a FontRow trigger that grows
 * the dock into the font list, "Aa Fill / Aa Stroke", and the four weights as glyph-only segments
 * (ADR-0046-D7). Writes the same `TextStyle` / `Typeface` changes as the old Style option; a weight
 * the current font lacks is disabled, as the old chips were.
 *
 * Tags: `editorPanel-font-fontRow` (inside it the old `editorFontEntryRow`), `editorPanel-font-paint`
 * (inside the old `editorPaintStyle`) with `-paint-fill` / `-paint-stroke`, `editorPanel-font-weight`
 * with `-weight-normal` / `-bold` / `-italic` / `-boldItalic`.
 */
object FontToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val waterMark = context.waterMark
        val fontPanel = context.fontPanel
        val defaultName = stringResource(Res.string.font_system_default)
        val name = if (waterMark.fontRef is WatermarkFontRef.Default) defaultName else fontPanel.currentDisplayName.ifBlank { defaultName }
        EwmDockRow {
            Box(Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Font, "fontRow"))) {
                EwmFontRowTrigger(
                    name = name,
                    onClick = { context.dock.expand(EditorDockList.Fonts) },
                    contentDescription = stringResource(Res.string.editor_font_trigger, name),
                    modifier = Modifier.testTag(FontTags.EntryRow),
                    family = fontPanel.sampleFamilies[waterMark.fontRef.fingerprint()],
                    expanded = context.dock.expandedList == EditorDockList.Fonts,
                )
            }
        }
        EwmDockRow {
            Box(Modifier.weight(1f).testTag(FontTags.PaintStyle)) {
                EwmSegmentedControl(
                    items = listOf(
                        // Both bold, one solid, one hollow (SegmentedControl "字形加文字").
                        EwmSegment(TextPaintStyle.Fill, stringResource(Res.string.text_paint_fill), glyph = EwmSegmentGlyph(bold = true)),
                        EwmSegment(TextPaintStyle.Stroke, stringResource(Res.string.text_paint_stroke), glyph = EwmSegmentGlyph(outline = true)),
                    ),
                    selected = waterMark.textStyle,
                    onSelect = { if (it != waterMark.textStyle) context.events.onConfigChange(WatermarkConfigChange.TextStyle(it)) },
                    contentDescription = stringResource(Res.string.editor_font_fill_stroke),
                    modifier = Modifier.fillMaxWidth().testTag(EditorTestTags.panelControl(EditorTool.Font, "paint")),
                    itemTestTag = { EditorTestTags.panelControl(EditorTool.Font, if (it == TextPaintStyle.Stroke) "paint-stroke" else "paint-fill") },
                )
            }
        }
        val supported = fontPanel.supportedStyles.toTypefaceSet()
        EwmDockRow {
            EwmSegmentedControl(
                items = Weights.map { (typeface, glyph) ->
                    EwmSegment(typeface, stringResource(weightLabel(typeface)), glyph = glyph, showLabel = false, enabled = typeface in supported)
                },
                selected = waterMark.textTypeface,
                onSelect = {
                    // Guide 07: the "style was reset" notice goes when the weight changes again.
                    context.stageNotices.clear()
                    if (it != waterMark.textTypeface) context.events.onConfigChange(WatermarkConfigChange.Typeface(it))
                },
                contentDescription = stringResource(Res.string.editor_font_weight),
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Font, "weight")),
                itemTestTag = { EditorTestTags.panelControl(EditorTool.Font, "weight-${weightKey(it)}") },
            )
        }
    }

    private val Weights = listOf(
        TextTypeface.Normal to EwmSegmentGlyph(),
        TextTypeface.Bold to EwmSegmentGlyph(bold = true),
        TextTypeface.Italic to EwmSegmentGlyph(italic = true),
        TextTypeface.BoldItalic to EwmSegmentGlyph(bold = true, italic = true),
    )

    private fun weightLabel(typeface: TextTypeface) = when (typeface) {
        TextTypeface.Normal -> Res.string.text_typeface_normal
        TextTypeface.Bold -> Res.string.text_typeface_bold
        TextTypeface.Italic -> Res.string.text_typeface_italic
        TextTypeface.BoldItalic -> Res.string.text_typeface_bold_italic
    }

    private fun weightKey(typeface: TextTypeface) = when (typeface) {
        TextTypeface.Normal -> "normal"
        TextTypeface.Bold -> "bold"
        TextTypeface.Italic -> "italic"
        TextTypeface.BoldItalic -> "boldItalic"
    }
}
