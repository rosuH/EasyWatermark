package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_templates_group
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_text
import me.rosuh.easywatermark.ui.compose.TEXT_CONTENT_ROW_TAG
import me.rosuh.easywatermark.ui.compose.TEXT_CONTENT_TEMPLATE_ICON_TAG
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextFieldDisplay
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * Content panel, text mode, rows 2–3 under the shell's Text / Sticker row (EditorPhone, ADR-0043-D7,
 * D8): the watermark text shown on one line (the first line, "…" when cut or more lines follow) that
 * opens the typing state, beside the filled template-list button that grows the dock into the
 * template list; then the saved templates as chips, scrolling sideways to the window edges, the one
 * equal to the watermark text selected.
 *
 * A chip asks before it replaces the text ([UseTemplateDialog], lead's ruling on 0046-D8). With no
 * template saved the chip row offers 「添加」 instead of standing empty: it types a new template
 * pre-filled with the watermark text, as the list's + does.
 */
object ContentTextToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        TextRow(context)
        TemplateChipsRow(context)
    }
}

@Composable
private fun TextRow(context: EditorToolPanelContext) {
    val text = context.waterMark.text
    val name = stringResource(Res.string.editor_watermark_text)
    EwmDockRow {
        // The old phone summary row's tag stays on the box that holds the display.
        Box(Modifier.weight(1f).testTag(TEXT_CONTENT_ROW_TAG)) {
            EwmTextFieldDisplay(
                value = text,
                onClick = { context.dock.enterTyping(EditorTypingKind.EditWatermark, text) },
                contentDescription = name,
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "text")),
                placeholder = name,
            )
        }
        Box(Modifier.testTag(TEXT_CONTENT_TEMPLATE_ICON_TAG)) {
            EwmIconButton(
                EwmIcons.TemplateList,
                stringResource(Res.string.dialog_title_template_title),
                onClick = { context.dock.expand(EditorDockList.Templates) },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateList")),
                variant = EwmIconButtonVariant.Filled,
            )
        }
    }
}

@Composable
private fun TemplateChipsRow(context: EditorToolPanelContext) {
    val templates = context.templates
    val text = context.waterMark.text
    val gutter = LocalEwmDensity.current.gutter
    var confirm by remember { mutableStateOf<Template?>(null) }
    EwmDockRow {
        EwmChoiceChips(
            items = templates.map { EwmChoiceChip(it.id, it.content.orEmpty()) },
            selected = templates.firstOrNull { it.content == text }?.id,
            onSelect = { id ->
                // The chosen chip is the text already: nothing to replace, nothing to ask.
                templates.firstOrNull { it.id == id }?.takeIf { it.content != text }?.let { confirm = it }
            },
            contentDescription = stringResource(Res.string.editor_templates_group),
            modifier = Modifier
                .weight(1f)
                .bleedGutter(gutter)
                .testTag(EditorTestTags.panelControl(EditorTool.Content, "templates")),
            onAdd = if (templates.isEmpty()) {
                { context.dock.enterTyping(EditorTypingKind.AddTemplate, text) }
            } else {
                null
            },
            // ChoiceChips "通到窗口边": the first chip stays on the gutter, the rest run to the edge.
            contentPadding = PaddingValues(start = gutter),
            itemTestTag = { EditorTestTags.panelControl(EditorTool.Content, "template-$it") },
            // A pick asks first: arrows only move focus, Enter / Space pick (one dialog, not one per key).
            selectOnFocus = false,
        )
    }
    UseTemplateDialog(confirm, onDismiss = { confirm = null }, onUse = context.events.onUseTemplate)
}

/** Widens the row by the panel's side gutter on both sides (the dock panel pads its rows by it). */
private fun Modifier.bleedGutter(gutter: Dp): Modifier = layout { measurable, constraints ->
    val g = if (constraints.hasBoundedWidth) gutter.roundToPx() else 0
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + 2 * g, maxWidth = constraints.maxWidth + 2 * g),
    )
    layout((placeable.width - 2 * g).coerceAtLeast(0), placeable.height) { placeable.place(-g, 0) }
}
