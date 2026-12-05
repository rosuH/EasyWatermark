package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.Clock
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents

/**
 * Done and Cancel of the typing state, and the text the photo shows meanwhile (ADR-0043-D7), for
 * both shells: the phone dock's typing bar and the inspector's typing page. `EditorScreen` holds
 * one above the shell branch, so a window that changes shell mid-way keeps a commit that is still
 * landing.
 *
 * The photo follows the draft while the watermark text is typed. After Done it keeps the committed
 * text only until the host's text equals it (then the host draws it anyway), so the photo never
 * flashes the old text while the host persists. If the host's text moves to anything else first
 * (another write won), the override goes too. Done's write itself is not droppable: every host
 * applies `Text` outside the conflated slider queue.
 */
@Stable
internal class EditorTypingCommit {
    private var doneText by mutableStateOf<DoneText?>(null)

    /** Drops the after-Done override once the host's text has caught up or moved on. Call once per shell composition. */
    @Composable
    fun Track(waterMark: WaterMark) {
        LaunchedEffect(waterMark.text) {
            val done = doneText ?: return@LaunchedEffect
            if (waterMark.text == done.committed || waterMark.text != done.before) doneText = null
        }
    }

    /** The text the photo shows instead of the host's, or null: the draft while typing the watermark, then the committed text until it lands. */
    fun previewDraft(dock: EditorDockController, waterMark: WaterMark): String? {
        val typingWatermark = dock.state.typing?.takeIf { it.kind == EditorTypingKind.EditWatermark }
        return typingWatermark?.draft
            ?: doneText?.takeIf { waterMark.text == it.before && waterMark.text != it.committed }?.committed
    }

    /** Done: writes the session (watermark text, edited template or new template). Returns false when there was nothing committable. */
    fun commit(dock: EditorDockController, waterMark: WaterMark, events: EditorToolEvents): Boolean {
        val session = dock.commitTyping() ?: return false
        when (val kind = session.kind) {
            EditorTypingKind.EditWatermark -> {
                if (session.draft != waterMark.text) doneText = DoneText(before = waterMark.text, committed = session.draft)
                events.onConfigChange(WatermarkConfigChange.Text(session.draft))
            }
            // As the old template sheet did: the edit stamps the modification time.
            is EditorTypingKind.EditTemplate -> events.onUpdateTemplate(
                kind.template.copy(content = session.draft, lastModifiedDate = Clock.System.now()),
            )
            EditorTypingKind.AddTemplate -> events.onAddTemplate(session.draft)
        }
        return true
    }

    /** Cancel: nothing is written; the dock returns to where typing came from. */
    fun cancel(dock: EditorDockController) {
        dock.dispatch(EditorDockEvent.CancelTyping)
    }

    /** Done's commit of the watermark text: the host's text when Done was pressed, and the text committed. */
    private data class DoneText(val before: String, val committed: String)
}
