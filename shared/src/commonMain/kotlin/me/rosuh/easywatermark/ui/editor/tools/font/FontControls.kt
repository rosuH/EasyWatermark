package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_font_fill_stroke
import me.rosuh.easywatermark.shared.generated.resources.editor_font_weight
import me.rosuh.easywatermark.shared.generated.resources.font_system_default
import me.rosuh.easywatermark.shared.generated.resources.text_paint_fill
import me.rosuh.easywatermark.shared.generated.resources.text_paint_stroke
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_normal
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.derived
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.toTypefaceSet
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// The Font tool's controls, shared by the dock panel (FontToolPanel) and the inspector group
// (FontInspectorGroup): the same writes, tags and disabled weights in both.

/** The font row trigger's text: "System default" for the default font, else the host's display name. */
@Composable
internal fun fontTriggerName(context: EditorToolPanelContext): String {
    val defaultName = stringResource(Res.string.font_system_default)
    val chosen = context.derived { if (waterMark.fontRef is WatermarkFontRef.Default) "" else fontPanel.currentDisplayName }
    return chosen.ifBlank { defaultName }
}

/** The current font's own family for the trigger (null while it is not loaded). */
@Composable
internal fun fontTriggerFamily(context: EditorToolPanelContext): FontFamily? =
    context.derived { fontPanel.sampleFamilies[waterMark.fontRef.fingerprint()] }

/**
 * "Aa Fill / Aa Stroke" (SegmentedControl "字形加文字"): both bold, one solid, one hollow. Writes
 * `TextStyle` only when it changes. Tags: the old `editorPaintStyle` around `editorPanel-font-paint`
 * with `-paint-fill` / `-paint-stroke`.
 */
@Composable
internal fun FontPaintControl(context: EditorToolPanelContext, modifier: Modifier = Modifier) {
    val textStyle = context.derived { waterMark.textStyle }
    Box(modifier.testTag(FontTags.PaintStyle)) {
        EwmSegmentedControl(
            items = listOf(
                EwmSegment(TextPaintStyle.Fill, stringResource(Res.string.text_paint_fill), glyph = EwmSegmentGlyph(bold = true)),
                EwmSegment(TextPaintStyle.Stroke, stringResource(Res.string.text_paint_stroke), glyph = EwmSegmentGlyph(outline = true)),
            ),
            selected = textStyle,
            onSelect = { if (it != context.waterMark.textStyle) context.events.onConfigChange(WatermarkConfigChange.TextStyle(it)) },
            contentDescription = stringResource(Res.string.editor_font_fill_stroke),
            modifier = Modifier.fillMaxWidth().testTag(EditorTestTags.panelControl(EditorTool.Font, "paint")),
            itemTestTag = { EditorTestTags.panelControl(EditorTool.Font, if (it == TextPaintStyle.Stroke) "paint-stroke" else "paint-fill") },
        )
    }
}

/**
 * The four weights as glyph-only segments (ADR-0046-D7). A weight the current font lacks is
 * disabled, as the old chips were; a change clears the stage's "style was reset" notice (guide 07).
 * Tags: `editorPanel-font-weight` with `-weight-normal` / `-bold` / `-italic` / `-boldItalic`.
 */
@Composable
internal fun FontWeightControl(context: EditorToolPanelContext, modifier: Modifier = Modifier) {
    val typeface = context.derived { waterMark.textTypeface }
    val supported = context.derived { fontPanel.supportedStyles }.toTypefaceSet()
    EwmSegmentedControl(
        items = FontWeights.map { (weight, glyph) ->
            EwmSegment(weight, stringResource(fontWeightLabel(weight)), glyph = glyph, showLabel = false, enabled = weight in supported)
        },
        selected = typeface,
        onSelect = {
            context.stageNotices.clear()
            if (it != context.waterMark.textTypeface) context.events.onConfigChange(WatermarkConfigChange.Typeface(it))
        },
        contentDescription = stringResource(Res.string.editor_font_weight),
        modifier = modifier.testTag(EditorTestTags.panelControl(EditorTool.Font, "weight")),
        itemTestTag = { EditorTestTags.panelControl(EditorTool.Font, "weight-${fontWeightKey(it)}") },
    )
}

/** The weights in segment order with their glyphs. */
internal val FontWeights: List<Pair<TextTypeface, EwmSegmentGlyph>> = listOf(
    TextTypeface.Normal to EwmSegmentGlyph(),
    TextTypeface.Bold to EwmSegmentGlyph(bold = true),
    TextTypeface.Italic to EwmSegmentGlyph(italic = true),
    TextTypeface.BoldItalic to EwmSegmentGlyph(bold = true, italic = true),
)

/** The weight's name (the segment's accessible name, and the reset notice's). */
internal fun fontWeightLabel(typeface: TextTypeface): StringResource = when (typeface) {
    TextTypeface.Normal -> Res.string.text_typeface_normal
    TextTypeface.Bold -> Res.string.text_typeface_bold
    TextTypeface.Italic -> Res.string.text_typeface_italic
    TextTypeface.BoldItalic -> Res.string.text_typeface_bold_italic
}

private fun fontWeightKey(typeface: TextTypeface) = when (typeface) {
    TextTypeface.Normal -> "normal"
    TextTypeface.Bold -> "bold"
    TextTypeface.Italic -> "italic"
    TextTypeface.BoldItalic -> "boldItalic"
}
