package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/**
 * Where the live preview reports a selected Single (CLAMP) watermark to the stage, and the one way
 * the stage may move it (ADR-0040-A3 arrow keys on Desktop, A4 screen-reader move actions). The
 * preview sets [single] and registers [nudge] and [frame]; it keeps its selection, gestures and
 * drafts to itself. A nudge is one offset commit through the same host callback a finished drag
 * uses (Session `applyOffset` and one non-draft overlay paint), never a draft.
 */
internal class StageSelectionSink {
    /** True while a Single watermark is selected and no gesture or draft is running. */
    var single: Boolean by mutableStateOf(false)

    /**
     * Moves the selected Single watermark by fractions of the photo's width ([dx]) and height
     * ([dy]), clamped like a drag; false when nothing is selected that may move. Set by the preview.
     */
    var nudge: ((dx: Float, dy: Float) -> Boolean)? by mutableStateOf(null)

    /** The selected watermark's bounds in the preview's gesture surface (the photo frame sink's `surface`), or null. */
    var frame: (() -> Rect?)? by mutableStateOf(null)

    /**
     * Restores the full view (zoom 1, no pan) as the stage's "Reset view" button does, keeping the
     * selection; false when there is nothing to reset or a gesture runs. Set by the preview; the
     * host's ⌘0 / Ctrl+0 reaches it through `EditorScreen(resetViewRequest)`.
     */
    var resetView: (() -> Boolean)? by mutableStateOf(null)

    /** The host's accelerator for [resetView] (`⌘0`, `Ctrl+0`), shown in the button's tooltip; set by the editor shell. */
    var resetViewShortcut: String? by mutableStateOf(null)
}

/**
 * The host key that removes the current photo from the batch (guide 07 "桌面": Delete, "焦点在输入框里时除外";
 * Backspace too, which is the key macOS labels delete): a bare press, no modifier, key down only.
 * Text inputs consume both keys themselves, so this only runs where the event bubbles up unused.
 */
internal fun isRemovePhotoKey(event: KeyEvent): Boolean =
    event.type == KeyEventType.KeyDown && isRemovePhotoKey(event.key, event.isCtrlPressed || event.isMetaPressed || event.isAltPressed || event.isShiftPressed)

/** [isRemovePhotoKey] on a bare key (pure, for tests). */
internal fun isRemovePhotoKey(key: Key, modified: Boolean): Boolean =
    !modified && (key == Key.Delete || key == Key.Backspace)

internal val LocalStageSelectionSink = staticCompositionLocalOf<StageSelectionSink?> { null }

/** One arrow step: 1% of the photo, ⇧ 10% (guide 07 "桌面", ADR-0040-A3). */
internal const val StageNudgeStep = 0.01f
internal const val StageNudgeShiftStep = 0.10f

/**
 * The move an arrow key press asks for, as fractions of the photo's width and height, or null for
 * any other key or a key release. Every press counts, auto-repeat included: one commit per step.
 */
internal fun stageNudgeFor(event: KeyEvent): Offset? {
    if (event.type != KeyEventType.KeyDown) return null
    return stageNudgeFor(event.key, event.isShiftPressed)
}

/** [stageNudgeFor] on a bare key (pure, for tests). */
internal fun stageNudgeFor(key: Key, shift: Boolean): Offset? {
    val step = if (shift) StageNudgeShiftStep else StageNudgeStep
    return when (key) {
        Key.DirectionLeft -> Offset(-step, 0f)
        Key.DirectionRight -> Offset(step, 0f)
        Key.DirectionUp -> Offset(0f, -step)
        Key.DirectionDown -> Offset(0f, step)
        else -> null
    }
}

/**
 * Where the next arrow step of the selected watermark starts. The preview shows a committed offset
 * a frame or more after the commit (the host's Session, then the overlay), so two presses inside one
 * frame would both start from the shown offset and move one step: until the shown offset catches up,
 * steps start from the last offset this sink committed. A shown offset that is none of those (a drag,
 * another photo [identity]) starts afresh from it.
 */
internal class StageNudgeOrigin {
    /** Offsets committed and not yet shown, oldest first. */
    private val sent = ArrayDeque<Offset>()

    /** What showed when the first of [sent] was committed. */
    private var shownBefore: Offset? = null
    private var identity: String? = null

    /** The offset the next step starts from, for the photo [identity] that shows [shown]. */
    fun start(identity: String, shown: Offset): Offset {
        if (identity != this.identity) {
            this.identity = identity
            sent.clear()
        }
        val seen = sent.indexOf(shown)
        if (seen >= 0) {
            repeat(seen + 1) { sent.removeFirst() }
            shownBefore = shown
        } else if (shown != shownBefore) {
            sent.clear()
        }
        return sent.lastOrNull() ?: shown
    }

    /** A step from [shown] committed [to]. */
    fun committed(shown: Offset, to: Offset) {
        if (sent.isEmpty()) shownBefore = shown
        sent.addLast(to)
    }
}
