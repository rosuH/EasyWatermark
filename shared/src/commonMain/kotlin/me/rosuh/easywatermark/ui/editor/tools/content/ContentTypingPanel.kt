package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_template_list_empty
import me.rosuh.easywatermark.shared.generated.resources.editor_template_text_placeholder
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_text
import me.rosuh.easywatermark.ui.compose.TEMPLATE_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.compose.TEXT_CONTENT_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.EditorTypingSession
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorTypingPanel
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import org.jetbrains.compose.resources.stringResource

/**
 * The typing state (EditorPhoneTyping, ADR-0043-D7, D9): the input bar's multi-line field (three
 * lines, then it scrolls inside; Return is a line break; Done and Cancel are the shell's top bar)
 * and the template list where the keyboard was.
 *
 * Every keystroke goes to the dock's draft; the shell shows the draft on the photo for the watermark
 * text (never for a template, whose photo does not follow). The field takes focus and the keyboard
 * when typing starts and whenever the keyboard-area list closes; a press on the field while the
 * list is open brings the keyboard back. A row of that list replaces the draft without asking
 * (inside typing nothing is written before Done) and returns to the keyboard; it has no edit or
 * delete here (the contract), unlike the expanded list.
 */
object ContentTypingPanel : EditorTypingPanel {
    @Composable
    override fun Input(context: EditorToolPanelContext, session: EditorTypingSession) {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val dock by rememberUpdatedState(context.dock)
        val templatesOpen = context.dock.typingTemplatesOpen
        val template = session.kind != EditorTypingKind.EditWatermark
        val name = stringResource(if (template) Res.string.editor_template_text_placeholder else Res.string.editor_watermark_text)
        // The field owns its caret and the keyboard's composing region; the dock owns the text. It
        // opens with the caret after the text (typing continues the watermark, it does not prepend),
        // and a draft replaced from outside (a template picked from the keyboard-area list, the
        // remove target) puts the caret at its end again.
        var field by remember { mutableStateOf(TextFieldValue(session.draft, TextRange(session.draft.length))) }
        val shown = if (field.text == session.draft) field else TextFieldValue(session.draft, TextRange(session.draft.length))
        EwmTextField(
            value = shown,
            onValueChange = { next ->
                // Against the live draft, not this composition's: two key events can land before a recomposition.
                val changed = next.text != dock.typing?.draft
                field = next
                if (changed) dock.editDraft(next.text)
            },
            contentDescription = name,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .then(
                    if (templatesOpen) {
                        // Observed, not consumed: the field still places the caret where it was pressed.
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                dock.showTypingKeyboard()
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                // The old sheets' field tags: the watermark text and the template editor are this one field now.
                .testTag(if (template) TEMPLATE_EDIT_FIELD_TAG else TEXT_CONTENT_EDIT_FIELD_TAG),
            placeholder = name,
            maxLines = 3,
        )
        LaunchedEffect(templatesOpen) {
            if (!templatesOpen) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
        }
    }

    @Composable
    override fun ColumnScope.KeyboardTemplates(context: EditorToolPanelContext, session: EditorTypingSession) {
        val templates = context.templates
        if (templates.isEmpty()) {
            EwmEmptyState(
                stringResource(Res.string.editor_template_list_empty),
                Modifier.align(Alignment.CenterHorizontally),
                icon = EwmIcons.TemplateList,
            )
            return
        }
        templates.forEach { template ->
            val text = template.content.orEmpty()
            EwmTemplateRow(
                text = text,
                onApply = { context.dock.pickTemplateWhileTyping(text) },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Content, "typingTemplate-${template.id}")),
            )
        }
    }
}
