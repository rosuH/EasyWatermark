package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_button_add_template
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_template_add
import me.rosuh.easywatermark.shared.generated.resources.editor_template_delete
import me.rosuh.easywatermark.shared.generated.resources.editor_template_edit
import me.rosuh.easywatermark.shared.generated.resources.editor_template_list_close
import me.rosuh.easywatermark.shared.generated.resources.editor_template_list_empty
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowDefaults
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * One opening of the template list: the template waiting for a delete confirmation, and the
 * long-press menu's template and press point (the point outlives the menu so its exit can play).
 */
@Stable
class TemplateListState {
    var confirmDelete by mutableStateOf<Template?>(null)
    var menuFor by mutableStateOf<Template?>(null)
    var menuAt by mutableStateOf(Offset.Zero)
}

/**
 * The template list as the expanded dock (EditorPhoneLists, ADR-0043-D10): title 「模板列表」, a +
 * that types a new template pre-filled with the watermark text, TemplateRows (two lines, then
 * "…") with edit and delete always shown. A row replaces the watermark text at once (ADR-0046-D8)
 * and the list stays open; edit and + enter the typing state as EditTemplate /
 * AddTemplate and come back here (the dock's `returnTo`). Delete confirms with a Dialog. A long
 * press (Touch) or a right click (Pointer) on a row opens the same two commands as a Menu.
 */
object TemplateLibraryPanel : EditorDockLibraryPanel<TemplateListState> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext): TemplateListState = remember { TemplateListState() }

    @Composable
    override fun title(context: EditorToolPanelContext, state: TemplateListState): String =
        stringResource(Res.string.dialog_title_template_title)

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: TemplateListState): String =
        stringResource(Res.string.editor_template_list_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: TemplateListState): Boolean = false

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: TemplateListState) {
        // The old sheet's add button tag stays on the box that holds the +.
        Box(Modifier.testTag(TEMPLATE_ADD_BUTTON_TAG)) {
            EwmIconButton(
                EwmIcons.Plus,
                stringResource(Res.string.editor_template_add),
                onClick = { addTemplate(context) },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateAdd")),
            )
        }
    }

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: TemplateListState) {
        val templates = context.templates
        if (templates.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EwmEmptyState(
                    stringResource(Res.string.editor_template_list_empty),
                    icon = EwmIcons.TemplateList,
                    // EmptyState: a Text button, since the header already holds the same +.
                    action = {
                        EwmButton(
                            stringResource(Res.string.dialog_button_add_template),
                            onClick = { addTemplate(context) },
                            modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateEmptyAdd")),
                            variant = EwmButtonVariant.Text,
                            size = EwmButtonSize.Sm,
                        )
                    },
                )
            }
        } else {
            val editLabel = stringResource(Res.string.editor_template_edit)
            val deleteLabel = stringResource(Res.string.editor_template_delete)
            // Touch: the list runs over the body's gutters, so the rows' text starts under the title and
            // their buttons stand under the header's (whose row ends space-4 from the edge).
            val touch = context.density == EwmDensity.Touch
            val space = EwmTheme.space
            LazyColumn(
                Modifier
                    .then(if (touch) Modifier.outdent(start = space.space8, end = LocalEwmDensity.current.gutter) else Modifier)
                    .fillMaxSize()
                    .testTag(TEMPLATE_LIST_SHEET_TAG),
                contentPadding = PaddingValues(end = if (touch) space.space4 else 0.dp),
            ) {
                items(templates, key = { it.id }) { template ->
                    EwmTemplateRow(
                        text = template.content.orEmpty(),
                        onApply = { useTemplate(context, template) },
                        modifier = Modifier.fillMaxWidth().testTag(templateRowTag(template.id)),
                        onContextMenu = { at ->
                            state.menuAt = at
                            state.menuFor = template
                        },
                        actions = {
                            EwmTemplateRowDefaults.EditButton(
                                editLabel,
                                onClick = { editTemplate(context, template) },
                                modifier = Modifier.testTag(templateEditButtonTag(template.id)),
                            )
                            EwmTemplateRowDefaults.DeleteButton(
                                deleteLabel,
                                onClick = { state.confirmDelete = template },
                                modifier = Modifier.testTag(templateDeleteButtonTag(template.id)),
                            )
                        },
                        endPadding = if (touch) 0.dp else space.space2,
                    )
                }
            }
        }
        TemplateRowMenu(
            template = state.menuFor,
            at = state.menuAt,
            onDismiss = { state.menuFor = null },
            onEdit = { editTemplate(context, it) },
            onDelete = { state.confirmDelete = it },
        )
        DeleteTemplateDialog(state.confirmDelete, onDismiss = { state.confirmDelete = null }, onDelete = context.events.onDeleteTemplate)
    }
}

private fun addTemplate(context: EditorToolPanelContext) =
    context.dock.enterTyping(EditorTypingKind.AddTemplate, context.waterMark.text)

private fun editTemplate(context: EditorToolPanelContext, template: Template) =
    context.dock.enterTyping(EditorTypingKind.EditTemplate(template), template.content.orEmpty())

/** Widens the node by [start] and [end] past its parent's padding; the parent still sees the padded width. */
private fun Modifier.outdent(start: Dp, end: Dp): Modifier = layout { measurable, constraints ->
    val startPx = start.roundToPx()
    val extra = startPx + end.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    layout(placeable.width - extra, placeable.height) { placeable.placeRelative(-startPx, 0) }
}

/** A template equal to the watermark text has nothing to replace: no write. */
private fun useTemplate(context: EditorToolPanelContext, template: Template) {
    if (template.content != context.waterMark.text) context.events.onUseTemplate(template)
}
