package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation

/**
 * What the inspector keeps for the editor session (design system Inspector "折叠状态在本次会话内保留";
 * ADR-0026 amendment: one session, never persisted): the folded groups, and whether the export
 * page holds the inspector. `EditorScreen` holds it above the shell branch, so a window that goes
 * from the phone dock to the inspector and back keeps both; the folded groups also survive an
 * Activity recreation (saved-instance state), the export page does not.
 */
@Stable
class EditorInspectorMemory internal constructor(folded: Collection<EditorTool>) {
    private val foldedTools = mutableStateListOf<EditorTool>().apply { addAll(folded) }

    /** The groups folded now, in tool order. */
    val folded: List<EditorTool> get() = EditorTool.entries.filter { it in foldedTools }

    /** Whether [tool]'s group is unfolded (where groups can fold at all). */
    fun isExpanded(tool: EditorTool): Boolean = tool !in foldedTools

    fun setExpanded(tool: EditorTool, expanded: Boolean) {
        if (expanded) foldedTools.remove(tool) else if (tool !in foldedTools) foldedTools.add(tool)
    }

    /** True while the export page holds the inspector (ADR-0026-A6). Only with an export page from the host. */
    var exportOpen: Boolean by mutableStateOf(false)

    // ADR-0041-A7: the reveal of the applied sticker's row, one-shot (plain fields: read only as the
    // sticker group enters composition). Not saved: after a recreation the scroll position is gone too.
    private var stickerRevealPending = false
    private var firstShowingNoted = false

    /**
     * The five-group inspector's first showing in this editor session: a library that opens with it
     * (sticker mode, the Content group shown unfolded: [contentShown], which at `bp-wide` holds even
     * for a saved fold) reveals its applied row once.
     */
    internal fun noteFirstShowing(stickerMode: Boolean, contentShown: Boolean) {
        if (firstShowingNoted) return
        firstShowingNoted = true
        stickerRevealPending = stickerMode && contentShown
    }

    /**
     * The user switched Content to Sticker with the group shown unfolded ([contentShown], the
     * effective state, not the saved fold): the library reveals its applied row once.
     */
    internal fun requestStickerReveal(contentShown: Boolean) {
        firstShowingNoted = true
        stickerRevealPending = contentShown
    }

    /** Folding the Content group (or switching back to text) drops a reveal nobody took. */
    internal fun dropStickerReveal() {
        stickerRevealPending = false
    }

    /** Takes the pending reveal: true once. */
    internal fun takeStickerReveal(): Boolean = stickerRevealPending.also { stickerRevealPending = false }
}

/** An inspector memory for this composition, its folded groups kept in saved-instance state. */
@Composable
fun rememberEditorInspectorMemory(): EditorInspectorMemory =
    rememberSaveable(saver = EditorInspectorMemorySaver) { EditorInspectorMemory(emptyList()) }

internal val EditorInspectorMemorySaver: Saver<EditorInspectorMemory, Any> = Saver(
    save = { memory -> ArrayList(memory.folded.map { it.key }) },
    restore = { saved ->
        val keys = (saved as? List<*>)?.filterIsInstance<String>().orEmpty()
        EditorInspectorMemory(EditorTool.entries.filter { it.key in keys })
    },
)

/** A level over the inspector's groups or tabs (Inspector `data-state="page"`). */
@Immutable
sealed interface EditorInspectorPageKey {
    /** Stable lower-case name for test tags (`editorInspectorPage-<key>`). */
    val key: String

    /** An expanded list shown as a page: the dock's library panel for [list] (drill-in). */
    data class Library(val list: EditorDockList) : EditorInspectorPageKey {
        override val key: String get() = list.key
    }

    /** The typing state: the input field, the templates under it, ‹ = Cancel, Done in the foot. */
    data object Typing : EditorInspectorPageKey {
        override val key: String = "typing"
    }

    /** Export takes the inspector over (ADR-0026-A6): the page frame; its content is the host's. */
    data object Export : EditorInspectorPageKey {
        override val key: String = "export"
    }
}

/**
 * The page the inspector shows for the dock's [state] (pure). Typing first; then the export page
 * while [exportOpen]; then an expanded list: on the tabbed inspector ([tabbed]) always as a page,
 * on the five-group inspector only where its owner group says [EditorInspectorListPresentation.Page]
 * ([presentation]; Inline and Popover lists are the group's own).
 */
internal fun editorInspectorPage(
    state: EditorDockState,
    tabbed: Boolean,
    exportOpen: Boolean,
    presentation: (EditorDockList) -> EditorInspectorListPresentation,
): EditorInspectorPageKey? {
    if (state.typing != null) return EditorInspectorPageKey.Typing
    if (exportOpen) return EditorInspectorPageKey.Export
    val list = state.expandedList ?: return null
    return if (tabbed || presentation(list) == EditorInspectorListPresentation.Page) EditorInspectorPageKey.Library(list) else null
}

/** Where one group sits in the inspector's scrolling column, in pixels from the column's top. */
@Immutable
internal data class InspectorGroupSpan(val top: Int, val bottom: Int)

/**
 * The tool whose group counts as "in view" after the inspector settles (EditorFold: "合上时，检查器
 * 滚到的那一组成为手机上的当前工具"): [current] while any of its group shows in the viewport
 * `[scroll, scroll + viewport)`, else the topmost group that shows. Pure.
 */
internal fun inspectorToolInView(
    spans: Map<EditorTool, InspectorGroupSpan>,
    order: List<EditorTool>,
    scroll: Int,
    viewport: Int,
    current: EditorTool,
): EditorTool {
    if (viewport <= 0 || spans.isEmpty()) return current
    val end = scroll + viewport
    fun shows(tool: EditorTool) = spans[tool]?.let { it.bottom > scroll && it.top < end } == true
    if (shows(current)) return current
    return order.firstOrNull { shows(it) } ?: current
}

/**
 * Insets the host gives the editor for a window title bar the content runs under (macOS
 * full-window content): [top] keeps the rail layout below it; the phone shell's top bar and the
 * five-group layout's toolbar merge into the title bar instead and start after [toolbarStart]
 * (the traffic lights, EditorDesktop `--ewm-top-bar-inset` 76), [toolbarTop] below the window's
 * top, so the bar's row meets the lights' row. [None] elsewhere.
 */
@Immutable
data class EditorTitleBarInsets(val top: Dp, val toolbarStart: Dp, val toolbarTop: Dp = 0.dp) {
    companion object {
        val None = EditorTitleBarInsets(0.dp, 0.dp)
    }
}

/**
 * Shortcut display text for the editor's Pointer tooltips and menu hints (`⌘⇧O`, `Ctrl+S`); null
 * shows none. [resetView]: the stage's Reset view tooltip (`⌘0`, `Ctrl+0`); [removePhoto]: the
 * filmstrip menu's Remove hint (EditorDesktopMenus: `Delete`).
 */
@Immutable
data class EditorShortcutLabels(
    val addImages: String?,
    val export: String?,
    val resetView: String? = null,
    val removePhoto: String? = null,
) {
    companion object {
        val None = EditorShortcutLabels(null, null)
    }
}

/**
 * The export page of ADR-0026-A6, from the host (phase 6 writes the content): while the host gives
 * one, the toolbar's Export (and the tabbed inspector's) toggles the page instead of calling
 * `onShowSaveDialog`. [running]: an export runs — ‹ is disabled and does nothing, Esc calls
 * [onCancelExport]; system Back does nothing either (ADR-0026-A6 open point 1, conservative).
 * Without one, Export calls `onShowSaveDialog` and the host's old export presentation opens.
 *
 * [open] / [onOpenChange] (phase 6): the host holds whether the page is open (its export state, so
 * the page survives a change of shell and the host's own commands, Desktop ⌘S, can toggle it); the
 * shell asks through [onOpenChange] and shows the page while [open]. Null [open]: the shell keeps it.
 */
@Stable
class EditorInspectorExportPage(
    val title: String,
    val running: Boolean,
    val onCancelExport: () -> Unit,
    val footer: (@Composable ColumnScope.() -> Unit)? = null,
    val open: Boolean? = null,
    val onOpenChange: ((Boolean) -> Unit)? = null,
    val content: @Composable ColumnScope.() -> Unit,
)
