package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.editor.tools.EditorDockActions

/**
 * The phone dock's state holder: [state] plus [dispatch] over the pure [reduce], and the stack of
 * back layers panels add ([BackLayer]). Not a ViewModel: it lives in composition
 * ([rememberEditorDockController]), above the layout branch so a window class change keeps it.
 */
@Stable
class EditorDockController internal constructor(initial: EditorDockState) : EditorDockActions {
    var state: EditorDockState by mutableStateOf(initial)
        private set

    private val backLayers = mutableStateListOf<BackLayerEntry>()

    fun dispatch(event: EditorDockEvent) {
        state = state.reduce(event)
    }

    /**
     * The state as it is once the window and mark-mode facts are applied: the shell draws this in
     * the same frame a fact changes, and commits it with [syncFacts] after composition.
     */
    fun viewState(float: Boolean, markMode: WatermarkMode): EditorDockState = state.withFacts(float, markMode)

    /** Commits the window class and the watermark mode (see [viewState]). */
    fun syncFacts(float: Boolean, markMode: WatermarkMode) {
        val next = state.withFacts(float, markMode)
        if (next != state) state = next
    }

    private fun EditorDockState.withFacts(float: Boolean, markMode: WatermarkMode): EditorDockState {
        var s = this
        if (s.float != float) s = s.reduce(EditorDockEvent.WindowChanged(float))
        if (s.markMode != markMode) s = s.reduce(EditorDockEvent.MarkModeChanged(markMode))
        return s
    }

    /** Whether Back / Esc has something here to close; otherwise the host's own Back (exit confirm) runs. */
    val canGoBack: Boolean get() = backLayers.any { it.enabled } || state.consumesBack

    /** System Back or Esc: the latest enabled back layer first, then the dock. Returns whether anything consumed it. */
    fun goBack(): Boolean {
        backLayers.lastOrNull { it.enabled }?.let { it.onBack(); return true }
        if (!state.consumesBack) return false
        dispatch(EditorDockEvent.Back)
        return true
    }

    /** Done: returns the session to commit (the caller writes it), or null when there is nothing committable. */
    fun commitTyping(): EditorTypingSession? {
        val session = state.typing?.takeIf { it.canCommit } ?: return null
        dispatch(EditorDockEvent.CommitTyping)
        return session
    }

    fun selectTool(tool: EditorTool) = dispatch(EditorDockEvent.SelectTool(tool))

    override val tool: EditorTool get() = state.tool
    override val expandedList: EditorDockList? get() = state.expandedList
    override val typing: EditorTypingSession? get() = state.typing
    override val typingTemplatesOpen: Boolean get() = (state.mode as? EditorDockMode.Typing)?.templatesOpen == true

    override fun expand(list: EditorDockList) = dispatch(EditorDockEvent.Expand(list))
    override fun collapse() = dispatch(EditorDockEvent.Collapse)
    override fun enterTyping(kind: EditorTypingKind, text: String) = dispatch(EditorDockEvent.EnterTyping(kind, text))
    override fun editDraft(text: String) = dispatch(EditorDockEvent.EditDraft(text))
    override fun pickTemplateWhileTyping(text: String) = dispatch(EditorDockEvent.PickTemplateWhileTyping(text))
    override fun showTypingKeyboard() = dispatch(EditorDockEvent.ShowTypingKeyboard)

    @Composable
    override fun BackLayer(enabled: Boolean, onBack: () -> Unit) {
        val currentOnBack by rememberUpdatedState(onBack)
        val entry = remember { BackLayerEntry { currentOnBack() } }
        // After composition: the shell read canGoBack earlier in this pass.
        SideEffect { entry.enabled = enabled }
        DisposableEffect(entry) {
            backLayers.add(entry)
            onDispose { backLayers.remove(entry) }
        }
    }

    private class BackLayerEntry(val onBack: () -> Unit) {
        var enabled: Boolean by mutableStateOf(false)
    }
}

/** A dock controller for this composition; [initial] only seeds the first composition. */
@Composable
fun rememberEditorDockController(initial: EditorDockState = EditorDockState()): EditorDockController =
    remember { EditorDockController(initial) }
