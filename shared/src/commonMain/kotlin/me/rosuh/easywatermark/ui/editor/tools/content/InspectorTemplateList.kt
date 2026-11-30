package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.time.Clock
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_button_add_template
import me.rosuh.easywatermark.shared.generated.resources.dialog_delete_template_title
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_template_add
import me.rosuh.easywatermark.shared.generated.resources.editor_template_delete
import me.rosuh.easywatermark.shared.generated.resources.editor_template_edit
import me.rosuh.easywatermark.shared.generated.resources.editor_template_list_empty
import me.rosuh.easywatermark.shared.generated.resources.editor_template_text_placeholder
import me.rosuh.easywatermark.shared.generated.resources.editor_template_use
import me.rosuh.easywatermark.shared.generated.resources.preview_selection_done
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.shared.generated.resources.tips_cancel_dialog
import me.rosuh.easywatermark.shared.generated.resources.tips_use_this_template
import me.rosuh.easywatermark.ui.compose.TEMPLATE_ADD_BUTTON_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_DELETE_CONFIRM_BUTTON_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_EDIT_CONFIRM_BUTTON_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_LIST_SHEET_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_USE_CONFIRM_BUTTON_TAG
import me.rosuh.easywatermark.ui.compose.templateDeleteButtonTag
import me.rosuh.easywatermark.ui.compose.templateEditButtonTag
import me.rosuh.easywatermark.ui.compose.templateRowTag
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorList
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSubhead
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowEditor
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.theme.EwmDensity
import org.jetbrains.compose.resources.stringResource

/** Which template the inline editor edits: [template] null is a new one, placed first in the list. */
@Stable
internal class TemplateEdit(val template: Template?) {
    var draft by mutableStateOf(TextFieldValue())
}

/**
 * The inline list's UI state for one composition of the group: the open editor, the template
 * waiting for a use or delete confirmation (and whether that delete came from the menu, which
 * anchors its Popover to the row instead of the delete button), and the context menu.
 */
@Stable
internal class InspectorTemplatesState {
    var editing by mutableStateOf<TemplateEdit?>(null)
        private set
    var confirmUse by mutableStateOf<Template?>(null)
    var confirmDelete by mutableStateOf<Template?>(null)
        private set
    var deleteFromMenu by mutableStateOf(false)
        private set
    var menuFor by mutableStateOf<Template?>(null)
    var menuAt by mutableStateOf(Offset.Zero)

    /** Open the editor on [template] (null: a new template) with [text], all of it selected so typing replaces it. */
    fun startEdit(template: Template?, text: String) {
        editing = TemplateEdit(template).also { it.draft = TextFieldValue(text, TextRange(0, text.length)) }
    }

    fun cancelEdit() {
        editing = null
    }

    fun askDelete(template: Template, fromMenu: Boolean) {
        deleteFromMenu = fromMenu
        confirmDelete = template
    }

    fun dismissDelete() {
        confirmDelete = null
    }
}

/**
 * 模板列表 inline in the Content group (EditorDesktop, TemplateRow, ADR-0026-A7): the subhead with
 * its + (IconButton, 添加模板), then the TemplateRows in an `EwmInspectorList` (five rows show, the
 * rest scroll inside). Two lines per row, then "…" (the row's own pointer Tooltip has the full text
 * when it is cut); edit and
 * delete always shown on Touch, on hover or focus on Pointer; a right click (Pointer) or long press
 * (Touch) opens 编辑 · 删除 as a Menu.
 *
 * - A row replaces the watermark text after a confirmation (lead's ruling on ADR-0046-D8): a Popover
 *   anchored to the row on Pointer, the Dialog on Touch; a template equal to the text asks nothing.
 * - Edit and + edit in place (TemplateRow "编辑", "添加"): the row becomes `EwmTemplateRowEditor`
 *   (+ puts it first, pre-filled with the watermark text); 完成 saves (disabled while blank),
 *   取消, Esc or system Back restore. Nothing goes through the typing state here.
 * - Delete confirms: a Popover anchored to the delete button (to the row from the menu) on
 *   Pointer, the Dialog 「删除这个模板？」 on Touch.
 */
@Composable
internal fun InspectorTemplateList(context: EditorToolPanelContext) {
    val state = remember { InspectorTemplatesState() }
    val templates = context.templates
    val pointer = context.density == EwmDensity.Pointer
    val listScroll = rememberScrollState()
    val editing = state.editing

    // Esc (the shell's) and system Back leave the editor first.
    context.dock.BackLayer(enabled = editing != null) { state.cancelEdit() }
    // A template deleted elsewhere takes its open editor and confirmations with it.
    LaunchedEffect(templates) {
        val ids = templates.mapTo(HashSet()) { it.id }
        state.editing?.template?.let { if (it.id !in ids) state.cancelEdit() }
        state.confirmUse?.let { if (it.id !in ids) state.confirmUse = null }
        state.confirmDelete?.let { if (it.id !in ids) state.dismissDelete() }
    }
    // A new template's editor stands first: bring it into the list's view.
    LaunchedEffect(editing) {
        if (editing != null && editing.template == null) listScroll.scrollTo(0)
    }

    fun add() = state.startEdit(null, context.waterMark.text)

    EwmInspectorSubhead(
        stringResource(Res.string.dialog_title_template_title),
        action = {
            // The old sheet's add button tag stays on the box that holds the +.
            Box(Modifier.testTag(TEMPLATE_ADD_BUTTON_TAG)) {
                EwmInspectorDefaults.SubheadButton(
                    EwmIcons.Plus,
                    stringResource(Res.string.editor_template_add),
                    onClick = ::add,
                    modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateAdd")),
                )
            }
        },
    )

    if (templates.isEmpty() && editing == null) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EwmEmptyState(
                stringResource(Res.string.editor_template_list_empty),
                // EmptyState: a Text button, since the subhead already holds the same +.
                action = {
                    EwmButton(
                        stringResource(Res.string.dialog_button_add_template),
                        onClick = ::add,
                        modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateEmptyAdd")),
                        variant = EwmButtonVariant.Text,
                        size = EwmButtonSize.Sm,
                    )
                },
            )
        }
    } else {
        EwmInspectorList(Modifier.testTag(TEMPLATE_LIST_SHEET_TAG), scrollState = listScroll) {
            if (editing != null && editing.template == null) {
                key("new") { TemplateEditorRow(context, state, editing) }
            }
            templates.forEach { template ->
                key(template.id) {
                    if (editing?.template?.id == template.id) {
                        TemplateEditorRow(context, state, editing)
                    } else {
                        TemplateListRow(context, state, template, pointer)
                    }
                }
            }
            // With the rows it acts on: the list stacks without gaps, so the open menu's popup host
            // node adds no row gap to the group (closed, the kit's menu adds no node at all).
            TemplateRowMenu(
                template = state.menuFor,
                at = state.menuAt,
                onDismiss = { state.menuFor = null },
                onEdit = { state.startEdit(it, it.content.orEmpty()) },
                onDelete = { state.askDelete(it, fromMenu = true) },
            )
        }
    }

    if (!pointer) {
        UseTemplateDialog(state.confirmUse, onDismiss = { state.confirmUse = null }, onUse = context::useTemplate)
        DeleteTemplateDialog(state.confirmDelete, onDismiss = state::dismissDelete, onDelete = context.events.onDeleteTemplate)
    }
}

/**
 * Applies [template]. The group's text field takes its text at once: edits the field sent and the
 * host has not shown yet do not win over the template (the host's text alone cannot tell them apart).
 */
private fun EditorToolPanelContext.useTemplate(template: Template) {
    template.content?.let { inspector?.replaceWatermarkText(it) }
    events.onUseTemplate(template)
}

/** One saved template; on Pointer it also holds its two confirmation Popovers so they follow the row. */
@Composable
private fun TemplateListRow(context: EditorToolPanelContext, state: InspectorTemplatesState, template: Template, pointer: Boolean) {
    val text = template.content.orEmpty()
    val id = template.id
    Box(Modifier.fillMaxWidth()) {
        // The row shows its own full-text Tooltip on Pointer when it cuts the text, and owns its long press.
        EwmTemplateRow(
            text = text,
            onApply = {
                // A template equal to the watermark text has nothing to replace: no question, no write.
                if (template.content != context.waterMark.text) state.confirmUse = template
            },
            modifier = Modifier.fillMaxWidth().testTag(templateRowTag(id)),
            onContextMenu = { at ->
                state.menuAt = at
                state.menuFor = template
            },
            actions = {
                EwmTemplateRowDefaults.EditButton(
                    stringResource(Res.string.editor_template_edit),
                    onClick = { state.startEdit(template, text) },
                    modifier = Modifier.testTag(templateEditButtonTag(id)),
                )
                // The delete button's own box: its confirmation Popover anchors to it.
                Box {
                    EwmTemplateRowDefaults.DeleteButton(
                        stringResource(Res.string.editor_template_delete),
                        onClick = { state.askDelete(template, fromMenu = false) },
                        modifier = Modifier.testTag(templateDeleteButtonTag(id)),
                    )
                    if (pointer) {
                        DeleteConfirmPopover(
                            expanded = state.confirmDelete?.id == id && !state.deleteFromMenu,
                            state = state,
                            template = template,
                            onDelete = context.events.onDeleteTemplate,
                        )
                    }
                }
            },
        )
        if (pointer) {
            UseConfirmPopover(
                expanded = state.confirmUse?.id == id,
                onDismiss = { state.confirmUse = null },
                onUse = { context.useTemplate(template) },
            )
            DeleteConfirmPopover(
                expanded = state.confirmDelete?.id == id && state.deleteFromMenu,
                state = state,
                template = template,
                onDelete = context.events.onDeleteTemplate,
            )
        }
    }
}

/** The row in edit (TemplateRow `data-editing`): the multi-line field, then 取消 · 完成 at the end. */
@Composable
private fun TemplateEditorRow(context: EditorToolPanelContext, state: InspectorTemplatesState, edit: TemplateEdit) {
    val focus = remember { FocusRequester() }
    val placeholder = stringResource(Res.string.editor_template_text_placeholder)
    val canSave = edit.draft.text.isNotBlank()
    fun save() {
        if (edit.draft.text.isBlank()) return
        val text = edit.draft.text
        val template = edit.template
        when {
            template == null -> context.events.onAddTemplate(text)
            // As the typing state's Done does: an edit stamps the modification time; unchanged text writes nothing.
            text != template.content -> context.events.onUpdateTemplate(template.copy(content = text, lastModifiedDate = Clock.System.now()))
        }
        state.cancelEdit()
    }
    EwmTemplateRowEditor(
        field = {
            EwmTextField(
                value = edit.draft,
                onValueChange = { edit.draft = it },
                contentDescription = placeholder,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(TEMPLATE_EDIT_FIELD_TAG),
                placeholder = placeholder,
                maxLines = 3,
            )
        },
        actions = {
            EwmTemplateRowDefaults.CancelButton(
                stringResource(Res.string.tips_cancel_dialog),
                onClick = state::cancelEdit,
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateEditCancel")),
            )
            EwmTemplateRowDefaults.DoneButton(
                stringResource(Res.string.preview_selection_done),
                onClick = ::save,
                // The old template editor's save tag.
                modifier = Modifier.testTag(TEMPLATE_EDIT_CONFIRM_BUTTON_TAG),
                enabled = canSave,
            )
        },
        modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "templateEditor")),
    )
    LaunchedEffect(edit) { runCatching { focus.requestFocus() } }
}

/**
 * The pointer confirmation before a row replaces the text (lead's ruling on ADR-0046-D8). Applying
 * is not destructive: the verb is a Primary button, as on the touch Dialog ([UseTemplateDialog]).
 */
@Composable
private fun UseConfirmPopover(expanded: Boolean, onDismiss: () -> Unit, onUse: () -> Unit) {
    EwmConfirmPopover(
        expanded = expanded,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.tips_use_this_template),
        confirmText = stringResource(Res.string.editor_template_use),
        onConfirm = {
            onUse()
            onDismiss()
        },
        dismissText = stringResource(Res.string.tips_cancel_dialog),
        confirmVariant = EwmButtonVariant.Primary,
        // The old sheet's tag, which L1, the iOS UI tests and agent scripts press.
        confirmTestTag = TEMPLATE_USE_CONFIRM_BUTTON_TAG,
    )
}

/** TemplateRow "删除" on Pointer: 「删除这个模板？」 beside what asked, 取消 first, Danger 删除 last. */
@Composable
private fun DeleteConfirmPopover(expanded: Boolean, state: InspectorTemplatesState, template: Template, onDelete: (Template) -> Unit) {
    EwmConfirmPopover(
        expanded = expanded,
        onDismissRequest = state::dismissDelete,
        title = stringResource(Res.string.dialog_delete_template_title),
        confirmText = stringResource(Res.string.template_delete),
        onConfirm = {
            onDelete(template)
            state.dismissDelete()
        },
        dismissText = stringResource(Res.string.tips_cancel_dialog),
        confirmTestTag = TEMPLATE_DELETE_CONFIRM_BUTTON_TAG,
    )
}
