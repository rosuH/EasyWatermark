package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_font_trigger
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import org.jetbrains.compose.resources.stringResource

/**
 * Font panel (EditorPhoneStyle "字体", guide 07): the current font as a FontRow trigger that grows
 * the dock into the font list, "Aa Fill / Aa Stroke", and the four weights as glyph-only segments
 * (ADR-0046-D7). Writes the same `TextStyle` / `Typeface` changes as the old Style option; a weight
 * the current font lacks is disabled, as the old chips were. The two segmented controls are shared
 * with the inspector's Font group ([FontPaintControl], [FontWeightControl]).
 *
 * Tags: `editorPanel-font-fontRow` (inside it the old `editorFontEntryRow`), `editorPanel-font-paint`
 * (inside the old `editorPaintStyle`) with `-paint-fill` / `-paint-stroke`, `editorPanel-font-weight`
 * with `-weight-normal` / `-bold` / `-italic` / `-boldItalic`.
 */
object FontToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val name = fontTriggerName(context)
        EwmDockRow {
            Box(Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Font, "fontRow"))) {
                EwmFontRowTrigger(
                    name = name,
                    onClick = { context.dock.expand(EditorDockList.Fonts) },
                    contentDescription = stringResource(Res.string.editor_font_trigger, name),
                    modifier = Modifier.testTag(FontTags.EntryRow),
                    family = fontTriggerFamily(context),
                    expanded = context.dock.expandedList == EditorDockList.Fonts,
                )
            }
        }
        EwmDockRow {
            FontPaintControl(context, Modifier.weight(1f))
        }
        EwmDockRow {
            FontWeightControl(context, Modifier.weight(1f))
        }
    }
}
