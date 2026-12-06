package me.rosuh.easywatermark.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * Internal host injection for progressive picker slots. It deliberately has no Session-facing
 * `MediaRef` for Pending/Failed cells, so shared editor chrome cannot accidentally export one.
 */
internal data class EditorProgressiveSlotPresentation(
    val state: EditorMediaSlotState,
    val importInProgress: Boolean,
    val onSelectReady: (String) -> Unit,
    val onRetry: (String) -> Unit,
    val onRemove: (String) -> Unit,
    val onPrioritize: (String) -> Unit,
    /** Actual filmstrip cell long-edge pixels (from layout); drives 128/160/192 buckets. */
    val measuredCellPx: Int = 0,
    val onCellPxMeasured: (Int) -> Unit = {},
    /**
     * Host mono clock (ms) for computing Pending elapsed from [EditorMediaSlot.Pending.attemptStartedAtMs].
     * Tests inject a fixed clock; production uses the same clock that stamped the slot.
     */
    val nowMs: () -> Long = { 0L },
)

internal val LocalEditorProgressiveSlotPresentation =
    compositionLocalOf<EditorProgressiveSlotPresentation?> { null }
