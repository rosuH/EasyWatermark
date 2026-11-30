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
}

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
