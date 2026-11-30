package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_delete_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_template_use
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.shared.generated.resources.template_edit
import me.rosuh.easywatermark.shared.generated.resources.tips_cancel_dialog
import me.rosuh.easywatermark.shared.generated.resources.tips_use_this_template
import me.rosuh.easywatermark.ui.compose.TEMPLATE_DELETE_CONFIRM_BUTTON_TAG
import me.rosuh.easywatermark.ui.compose.TEMPLATE_USE_CONFIRM_BUTTON_TAG
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuSeparator
import org.jetbrains.compose.resources.stringResource

/**
 * Picking a template outside the typing state asks first: the lead's ruling keeps today's
 * confirmation until ADR-0046-D8 is signed (the contract's `onUseTemplate` does not ask). Applying
 * is not destructive, so the verb is a Primary button. [template] null hides the dialog.
 */
@Composable
internal fun UseTemplateDialog(template: Template?, onDismiss: () -> Unit, onUse: (Template) -> Unit) {
    EwmDialog(
        visible = template != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.tips_use_this_template),
        confirmText = stringResource(Res.string.editor_template_use),
        onConfirm = {
            template?.let(onUse)
            onDismiss()
        },
        dismissText = stringResource(Res.string.tips_cancel_dialog),
        confirmVariant = EwmButtonVariant.Primary,
        // The old sheet's tag, which L1, the iOS UI tests and agent scripts press.
        confirmTestTag = TEMPLATE_USE_CONFIRM_BUTTON_TAG,
    )
}

/**
 * A template row's context menu (TemplateRow: right click on Pointer, long press on Touch): 编辑 ·
 * 删除, Delete last after a separator. [template] null hides it; [at] is the press in window
 * coordinates and outlives the menu so its exit can play.
 */
@Composable
internal fun TemplateRowMenu(
    template: Template?,
    at: Offset,
    onDismiss: () -> Unit,
    onEdit: (Template) -> Unit,
    onDelete: (Template) -> Unit,
) {
    EwmMenu(
        expanded = template != null,
        onDismissRequest = onDismiss,
        contentDescription = template?.content.orEmpty(),
        anchor = EwmMenuAnchor.AtWindow(at),
    ) {
        EwmMenuItem(stringResource(Res.string.template_edit), onClick = { template?.let(onEdit) })
        EwmMenuSeparator()
        EwmMenuItem(stringResource(Res.string.template_delete), onClick = { template?.let(onDelete) }, danger = true)
    }
}

/** EditorPhoneLists "删除": Dialog 「删除这个模板？」, Danger 「删除」, 「取消」 first. [template] null hides it. */
@Composable
internal fun DeleteTemplateDialog(template: Template?, onDismiss: () -> Unit, onDelete: (Template) -> Unit) {
    EwmDialog(
        visible = template != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.dialog_delete_template_title),
        confirmText = stringResource(Res.string.template_delete),
        onConfirm = {
            template?.let(onDelete)
            onDismiss()
        },
        dismissText = stringResource(Res.string.tips_cancel_dialog),
        confirmTestTag = TEMPLATE_DELETE_CONFIRM_BUTTON_TAG,
    )
}
