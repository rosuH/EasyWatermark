package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_text
import me.rosuh.easywatermark.ui.compose.TEXT_CONTENT_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * The inspector's Content group, text mode (EditorDesktop, EditorDesktopInspector, EditorTablet,
 * TextField, TemplateRow; ADR-0026-A7, ADR-0040-A5). Under the shell's title row (Text / Sticker at
 * its end): the watermark text as a multi-line field (one line, growing to three, then it scrolls
 * inside; Return is a line break), then 模板列表 with its + and the saved templates inline
 * ([InspectorTemplateList]: at most five rows show, then it scrolls).
 *
 * The field is not the typing state: it edits the watermark text in place and sends `Text` on every
 * change, so the photo follows each keystroke and leaving the field needs no commit (TextField
 * "指针（检查器）"); it is the focus target of the second tap on the selected text watermark
 * ([me.rosuh.easywatermark.ui.editor.tools.EditorInspectorActions.textFieldFocus]).
 */
object ContentTextInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        InspectorWatermarkTextField(context)
        InspectorTemplateList(context)
    }

    /** Templates are always the group's own rows; the shell never keeps the dock expanded into them. */
    override fun listPresentation(list: EditorDockList, density: EwmDensity): EditorInspectorListPresentation =
        if (list == EditorDockList.Templates) EditorInspectorListPresentation.Inline else EditorInspectorListPresentation.Page
}

@Composable
private fun InspectorWatermarkTextField(context: EditorToolPanelContext) {
    val hostText = context.waterMark.text
    val state = remember { InspectorTextFieldState(hostText) }
    LaunchedEffect(hostText) { state.hostChanged(hostText) }
    // A template applied or the stage's remove target: the field takes the text before the host shows it.
    context.inspector?.WatermarkTextReplacements(state::replace)
    val events by rememberUpdatedState(context.events)
    val name = stringResource(Res.string.editor_watermark_text)
    val focus = context.inspector?.textFieldFocus
    // The dock panel's control name on the wrapper; the old inline inspector field's tag on the field.
    Box(Modifier.fillMaxWidth().testTag(EditorTestTags.panelControl(EditorTool.Content, "text"))) {
        EwmTextField(
            value = state.field,
            onValueChange = { next -> if (state.edit(next)) events.onConfigChange(WatermarkConfigChange.Text(next.text)) },
            contentDescription = name,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .testTag(TEXT_CONTENT_EDIT_FIELD_TAG),
            placeholder = name,
            maxLines = 3,
        )
    }
}

/**
 * The field's own text and caret against the host's text, which arrives a moment after each change
 * is sent. The host's echo of a sent change never moves the caret or drops keys typed since; any
 * other change of the host's text replaces the field's text with the caret at its end.
 *
 * The host conflates: it may never show a text this field sent (A, AB, A shows A throughout), so a
 * sent text can stay unacknowledged here. Another control replacing the text (a template applied,
 * the stage's remove target) therefore says so through [replace] instead of relying on the host's
 * text: the field takes the new text at once and forgets its pending edits, and until the host
 * shows the replacement, echoes of the edits sent before it are not news.
 */
@Stable
internal class InspectorTextFieldState(initial: String) {
    var field by mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
        private set

    /** Texts sent to the host and not yet seen back, oldest first. */
    private val inFlight = ArrayDeque<String>()

    /** The host's text as last seen. */
    private var host = initial

    /** A text another control set and the host has not shown yet. */
    private var replacing: String? = null

    /** Another control is replacing the watermark text with [text] (it sends it next). */
    fun replace(text: String) {
        field = TextFieldValue(text, TextRange(text.length))
        inFlight.clear()
        replacing = text.takeIf { it != host }
    }

    /** The user changed the field; true when the text changed (send it). */
    fun edit(next: TextFieldValue): Boolean {
        val changed = next.text != field.text
        field = next
        if (changed) inFlight.addLast(next.text)
        return changed
    }

    /** The host's text is now [text]. */
    fun hostChanged(text: String) {
        host = text
        if (text == field.text) {
            inFlight.clear()
            replacing = null
            return
        }
        // Edits typed after a replacement are only sent after it: seeing one, the host has passed it.
        val echo = inFlight.indexOf(text)
        if (echo >= 0) {
            repeat(echo + 1) { inFlight.removeFirst() }
            replacing = null
            return
        }
        // An echo of an edit sent before the replacement: the replacement is still on its way.
        if (replacing != null) return
        inFlight.clear()
        field = TextFieldValue(text, TextRange(text.length))
    }
}
