package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Immutable
import me.rosuh.easywatermark.data.model.WatermarkMode
import kotlin.time.Instant
import me.rosuh.easywatermark.data.model.entity.Template

/** What the typing state edits (guide 07 "输入文字"; EditorPhoneLists for the template titles). */
@Immutable
sealed interface EditorTypingKind {
    /** The watermark text; titled "Edit watermark". Done writes `WatermarkConfigChange.Text`. */
    data object EditWatermark : EditorTypingKind

    /** An existing template; titled "Edit template"; the photo does not follow it. Done updates [template]. */
    data class EditTemplate(val template: Template) : EditorTypingKind

    /** A new template (the template list's +), pre-filled with the watermark text; titled "Edit template". */
    data object AddTemplate : EditorTypingKind
}

/**
 * One typing session. [original] is what Cancel and Back restore (nothing is written before Done,
 * so restoring means dropping [draft]); [draft] is the text in the input bar. [returnTo] is the dock
 * mode the session came from and goes back to on Done, Cancel or Back: Rest, or the template list
 * when a template is edited or added from it.
 */
@Immutable
data class EditorTypingSession(
    val kind: EditorTypingKind,
    val original: String,
    val draft: String = original,
    val returnTo: EditorDockMode = EditorDockMode.Rest,
) {
    /** Done is disabled while the text is empty (ADR-0043-D7). */
    val canCommit: Boolean get() = draft.isNotBlank()
}

/** The dock's three states (Dock page "状态"). */
@Immutable
sealed interface EditorDockMode {
    /** The current tool's fixed panel over the tool tabs. */
    data object Rest : EditorDockMode

    /** [list] grown upward in place of the panel; the filmstrip hides. */
    data class Expanded(val list: EditorDockList) : EditorDockMode

    /** Panel and tabs give way to the input bar on the keyboard; [templatesOpen]: the template list stands where the keyboard was. */
    data class Typing(val session: EditorTypingSession, val templatesOpen: Boolean = false) : EditorDockMode
}

/**
 * Everything the phone dock decides, as one immutable value; [reduce] is the whole state machine
 * (pure, unit-tested). [markMode] mirrors the watermark so hidden tools can be refused and left.
 * [float] is a window fact (compact and short: the panel floats over the stage, EditorPhoneShort);
 * [floatOpen] is whether the floating panel is up. [photoReady] is a fact too: whether a photo is
 * ready to show (with only Pending or Failed import slots the import strip is the one thing to see,
 * and no list may grow over it).
 */
@Immutable
data class EditorDockState(
    val tool: EditorTool = EditorTool.Content,
    val mode: EditorDockMode = EditorDockMode.Rest,
    val markMode: WatermarkMode = WatermarkMode.Text,
    val float: Boolean = false,
    val floatOpen: Boolean = false,
    val photoReady: Boolean = true,
) {
    val expandedList: EditorDockList? get() = (mode as? EditorDockMode.Expanded)?.list
    val typing: EditorTypingSession? get() = (mode as? EditorDockMode.Typing)?.session
    val visibleTools: List<EditorTool> get() = EditorToolCatalog.visibleTools(markMode)

    /** The filmstrip gives its height to the photo while the dock is expanded or typing (guide 07). */
    val filmstripVisible: Boolean get() = mode == EditorDockMode.Rest

    /** The dock draws as a floating panel only at rest: an expanded list or the input bar takes the dock's own place. */
    val drawsFloating: Boolean get() = float && mode == EditorDockMode.Rest

    /** The tab shown as selected: none while a floating panel is closed. */
    val selectedTab: EditorTool? get() = if (drawsFloating && !floatOpen) null else tool

    /** Whether Back / Esc has a dock layer to close (otherwise it falls through to the host: exit confirm). */
    val consumesBack: Boolean get() = mode != EditorDockMode.Rest || (drawsFloating && floatOpen)
}

/** What can happen to the dock. */
sealed interface EditorDockEvent {
    /** A tool tab was tapped (or chosen with the arrows). */
    data class SelectTool(val tool: EditorTool) : EditorDockEvent

    /** A panel asked for its list (template-list button, font row, the sticker strip's "All"). */
    data class Expand(val list: EditorDockList) : EditorDockEvent

    /** The expanded list's close button. */
    data object Collapse : EditorDockEvent

    /** The panel's text field, the second tap on a selected text watermark, or a template's edit / +. */
    data class EnterTyping(val kind: EditorTypingKind, val text: String) : EditorDockEvent

    /** Every change of the input bar's text. */
    data class EditDraft(val text: String) : EditorDockEvent

    /** The input bar's template-list toggle. */
    data object ToggleTypingTemplates : EditorDockEvent

    /** Back to the keyboard from the keyboard-area template list (tap on the field, or the toggle again). */
    data object ShowTypingKeyboard : EditorDockEvent

    /** A template picked from the keyboard-area list: replaces the draft and returns to the keyboard, no confirm. */
    data class PickTemplateWhileTyping(val text: String) : EditorDockEvent

    /** The typing bar's Cancel. */
    data object CancelTyping : EditorDockEvent

    /** The typing bar's Done (ignored while the draft is blank). The caller commits the session it read before. */
    data object CommitTyping : EditorDockEvent

    /** System Back or Esc, after any registered back layer (sticker manage mode) has had its turn. */
    data object Back : EditorDockEvent

    /** A press on the stage: closes a floating panel. */
    data object StageTapped : EditorDockEvent

    /** The watermark switched between text and sticker. */
    data class MarkModeChanged(val mode: WatermarkMode) : EditorDockEvent

    /** The editor no longer has a photo to show (the selection was removed and nothing is ready). */
    data object PhotoLost : EditorDockEvent

    /** The window changed class (resize, rotation, split screen): [float] = compact and short. */
    data class WindowChanged(val float: Boolean) : EditorDockEvent

    /** A photo became ready to show, or none is any more (only Pending / Failed import slots left). */
    data class PhotoReadyChanged(val ready: Boolean) : EditorDockEvent
}

/**
 * The dock state machine. Rules (guide 07, Dock, EditorPhoneShort, EditorPhoneLists; where they are
 * silent the choice is noted):
 * - Switching tools never changes the panel height (the dock's job); it collapses an expanded list
 *   and, in a float window, opens the panel. Tapping the current tool again closes a floating panel;
 *   in an expanded dock any tab (the current one too) collapses. Hidden tools are refused. Tabs are
 *   hidden while typing, so selection is ignored there.
 * - Expanding works from rest only and only with a photo ready (a list would hide the import strip
 *   of a first import that is still pending); the list belongs to its owner tool, which becomes current.
 *   A photo stopping being ready collapses the list.
 * - Typing returns to where it came from ([EditorTypingSession.returnTo]) on Done, Cancel and Back.
 * - Back closes the top layer: typing (= Cancel) → expanded list → floating panel. Watermark
 *   selection and the exit confirm are below the dock and not its business.
 * - Sticker mode leaves Font and Color for Content (ADR-0043-D5), closes a list that does not
 *   exist in the new mode, and cancels typing of the watermark text (template typing is mode-free).
 * - Losing the photo collapses a list and closes a floating panel (nothing left to compare it with),
 *   but keeps typing: the text is not tied to a photo. (Guide 07 is silent.)
 * - A window becoming float starts with the panel closed (only the tabs show); leaving float keeps
 *   the tool. Expanded and typing survive the change.
 */
fun EditorDockState.reduce(event: EditorDockEvent): EditorDockState = when (event) {
    is EditorDockEvent.SelectTool -> selectTool(event.tool)
    is EditorDockEvent.Expand -> when {
        mode != EditorDockMode.Rest -> this
        !photoReady -> this
        !EditorToolCatalog.isAvailable(event.list, markMode) -> this
        else -> copy(tool = event.list.owner, mode = EditorDockMode.Expanded(event.list), floatOpen = float || floatOpen)
    }
    EditorDockEvent.Collapse -> if (mode is EditorDockMode.Expanded) copy(mode = EditorDockMode.Rest) else this
    is EditorDockEvent.EnterTyping -> when (mode) {
        is EditorDockMode.Typing -> this
        else -> copy(
            mode = EditorDockMode.Typing(
                EditorTypingSession(
                    kind = event.kind,
                    original = event.text,
                    returnTo = if (mode is EditorDockMode.Expanded && event.kind != EditorTypingKind.EditWatermark) mode else EditorDockMode.Rest,
                ),
            ),
        )
    }
    is EditorDockEvent.EditDraft -> withTyping { copy(session = session.copy(draft = event.text)) }
    EditorDockEvent.ToggleTypingTemplates -> withTyping { copy(templatesOpen = !templatesOpen) }
    EditorDockEvent.ShowTypingKeyboard -> withTyping { copy(templatesOpen = false) }
    is EditorDockEvent.PickTemplateWhileTyping -> withTyping {
        copy(session = session.copy(draft = event.text), templatesOpen = false)
    }
    EditorDockEvent.CancelTyping -> leaveTyping()
    EditorDockEvent.CommitTyping -> if (typing?.canCommit == true) leaveTyping() else this
    EditorDockEvent.Back -> when {
        mode is EditorDockMode.Typing -> leaveTyping()
        mode is EditorDockMode.Expanded -> copy(mode = EditorDockMode.Rest)
        drawsFloating && floatOpen -> copy(floatOpen = false)
        else -> this
    }
    EditorDockEvent.StageTapped -> if (drawsFloating && floatOpen) copy(floatOpen = false) else this
    is EditorDockEvent.MarkModeChanged -> changeMarkMode(event.mode)
    EditorDockEvent.PhotoLost -> copy(
        mode = if (mode is EditorDockMode.Expanded) EditorDockMode.Rest else mode,
        floatOpen = false,
    )
    is EditorDockEvent.WindowChanged -> when {
        event.float == float -> this
        event.float -> copy(float = true, floatOpen = false)
        else -> copy(float = false, floatOpen = false)
    }
    is EditorDockEvent.PhotoReadyChanged -> when {
        event.ready == photoReady -> this
        event.ready -> copy(photoReady = true)
        else -> copy(photoReady = false, mode = if (mode is EditorDockMode.Expanded) EditorDockMode.Rest else mode)
    }
}

/**
 * [EditorDockState] as plain values for saved-instance state (Android Activity recreation: a theme
 * change while in the background, process death), so an unfinished typing session survives with
 * its draft and, for a template being edited, the template itself. Only primitives, strings and
 * lists, which every platform's saved state can hold. Never written to the Session or a repository.
 */
fun EditorDockState.toSaveable(): List<Any?> {
    val typing = mode as? EditorDockMode.Typing
    val session = typing?.session
    val template = (session?.kind as? EditorTypingKind.EditTemplate)?.template
    // An ArrayList: Android's saved state takes it as it is.
    return arrayListOf(
        SaveVersion,
        tool.key,
        mode.saveKind(),
        (mode as? EditorDockMode.Expanded)?.list?.key,
        when (session?.kind) {
            null -> null
            EditorTypingKind.EditWatermark -> "watermark"
            is EditorTypingKind.EditTemplate -> "template"
            EditorTypingKind.AddTemplate -> "addTemplate"
        },
        template?.id,
        template?.content,
        template?.creationDate?.toEpochMilliseconds(),
        template?.lastModifiedDate?.toEpochMilliseconds(),
        session?.original,
        session?.draft,
        session?.returnTo?.saveKind(),
        (session?.returnTo as? EditorDockMode.Expanded)?.list?.key,
        typing?.templatesOpen == true,
        markMode.name,
        float,
        floatOpen,
        photoReady,
    )
}

/** The state [toSaveable] wrote, or null when [saved] is not one (an older or broken entry: start fresh). */
fun editorDockStateFromSaveable(saved: List<Any?>): EditorDockState? = runCatching {
    if (saved.size != 18 || saved[0] != SaveVersion) return null
    fun list(key: Any?): EditorDockList? = EditorDockList.entries.firstOrNull { it.key == key }
    fun nonTyping(kind: Any?, listKey: Any?): EditorDockMode? = when (kind) {
        "rest" -> EditorDockMode.Rest
        "expanded" -> list(listKey)?.let { EditorDockMode.Expanded(it) }
        else -> null
    }
    val tool = EditorTool.entries.firstOrNull { it.key == saved[1] } ?: return null
    val mode = when (saved[2]) {
        "typing" -> {
            val kind = when (saved[4]) {
                "watermark" -> EditorTypingKind.EditWatermark
                "addTemplate" -> EditorTypingKind.AddTemplate
                "template" -> EditorTypingKind.EditTemplate(
                    Template(
                        id = saved[5] as Int,
                        content = saved[6] as String?,
                        creationDate = (saved[7] as Long?)?.let { Instant.fromEpochMilliseconds(it) },
                        lastModifiedDate = (saved[8] as Long?)?.let { Instant.fromEpochMilliseconds(it) },
                    ),
                )
                else -> return null
            }
            EditorDockMode.Typing(
                EditorTypingSession(
                    kind = kind,
                    original = saved[9] as String,
                    draft = saved[10] as String,
                    returnTo = nonTyping(saved[11], saved[12]) ?: return null,
                ),
                templatesOpen = saved[13] as Boolean,
            )
        }
        else -> nonTyping(saved[2], saved[3]) ?: return null
    }
    EditorDockState(
        tool = tool,
        mode = mode,
        markMode = WatermarkMode.entries.firstOrNull { it.name == saved[14] } ?: return null,
        float = saved[15] as Boolean,
        floatOpen = saved[16] as Boolean,
        photoReady = saved[17] as Boolean,
    )
}.getOrNull()

private const val SaveVersion = 1

private fun EditorDockMode.saveKind(): String = when (this) {
    EditorDockMode.Rest -> "rest"
    is EditorDockMode.Expanded -> "expanded"
    is EditorDockMode.Typing -> "typing"
}

private fun EditorDockState.selectTool(target: EditorTool): EditorDockState {
    if (!EditorToolCatalog.isVisible(target, markMode)) return this
    return when (mode) {
        is EditorDockMode.Typing -> this
        is EditorDockMode.Expanded -> copy(tool = target, mode = EditorDockMode.Rest, floatOpen = float || floatOpen)
        EditorDockMode.Rest -> when {
            !float -> copy(tool = target)
            target == tool && floatOpen -> copy(floatOpen = false)
            else -> copy(tool = target, floatOpen = true)
        }
    }
}

private fun EditorDockState.changeMarkMode(next: WatermarkMode): EditorDockState {
    if (next == markMode) return this
    val tool = if (EditorToolCatalog.isVisible(tool, next)) tool else EditorTool.Content
    val mode = when (val m = mode) {
        is EditorDockMode.Expanded -> if (EditorToolCatalog.isAvailable(m.list, next)) m else EditorDockMode.Rest
        is EditorDockMode.Typing -> if (m.session.kind == EditorTypingKind.EditWatermark && next != WatermarkMode.Text) m.session.returnTo else m
        EditorDockMode.Rest -> m
    }
    return copy(tool = tool, mode = mode, markMode = next)
}

private inline fun EditorDockState.withTyping(block: EditorDockMode.Typing.() -> EditorDockMode.Typing): EditorDockState {
    val typing = mode as? EditorDockMode.Typing ?: return this
    return copy(mode = typing.block())
}

private fun EditorDockState.leaveTyping(): EditorDockState {
    val typing = mode as? EditorDockMode.Typing ?: return this
    val back = typing.session.returnTo
    // The list typing came from may not exist any more (mode switched meanwhile).
    val target = if (back is EditorDockMode.Expanded && !EditorToolCatalog.isAvailable(back.list, markMode)) EditorDockMode.Rest else back
    return copy(mode = target)
}
