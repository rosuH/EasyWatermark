package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_edit_watermark
import me.rosuh.easywatermark.ui.editor.EditorTypingSession
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorTypingPanel
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import org.jetbrains.compose.resources.stringResource

/**
 * The typing state's input field and the keyboard-area template list.
 * Owner: worker 4A. PLACEHOLDER (phase 4-0): a bare field so the shell's typing state can be
 * exercised; replace this file, keep the object name.
 */
object ContentTypingPanel : EditorTypingPanel {
    @Composable
    override fun Input(context: EditorToolPanelContext, session: EditorTypingSession) {
        val focus = remember { FocusRequester() }
        EwmTextField(
            value = session.draft,
            onValueChange = context.dock::editDraft,
            contentDescription = stringResource(Res.string.dialog_title_edit_watermark),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        val templatesOpen = context.dock.typingTemplatesOpen
        LaunchedEffect(templatesOpen) {
            if (!templatesOpen) runCatching { focus.requestFocus() }
        }
    }

    @Composable
    override fun ColumnScope.KeyboardTemplates(context: EditorToolPanelContext, session: EditorTypingSession) {
        context.templates.forEach { template ->
            val text = template.content.orEmpty()
            EwmTemplateRow(text, onApply = { context.dock.pickTemplateWhileTyping(text) })
        }
    }
}
