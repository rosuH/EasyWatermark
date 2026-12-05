package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import me.rosuh.easywatermark.ui.kit.foundation.EwmModalLayerMark

/**
 * The full-window modal layer under [EwmDialog] and [EwmSheet]: a platform `Dialog` that covers
 * the whole window (edge to edge) and adds nothing of its own (no platform dim or scrim, no
 * platform enter animation), so the scrim and the motion come from guide 05 in common code. It
 * keeps keyboard focus inside while it is shown.
 *
 * [onBack]: system back / Esc. Null: back is swallowed and does nothing (a locked Sheet, or a
 * layer whose exit is playing). A press
 * on the layer never dismisses it here; the content decides (Sheet scrim yes, Dialog scrim no).
 */
@Composable
internal fun EwmModalWindow(onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    val back = rememberUpdatedState(onBack)
    EwmModalLayerMark(true)
    EwmPlatformModalWindow(onBack) {
        // Esc is handled here as well as by the platform, in the bubbling phase: a child that
        // uses Esc keeps it, and an unused one never slips past a modal layer (a locked sheet or
        // a leaving layer swallows it).
        Box(Modifier.ewmOnUnhandledEscape { back.value?.invoke() }, propagateMinConstraints = true) { content() }
    }
}

/** The platform part of [EwmModalWindow]. */
@Composable
internal expect fun EwmPlatformModalWindow(onBack: (() -> Unit)?, content: @Composable () -> Unit)
