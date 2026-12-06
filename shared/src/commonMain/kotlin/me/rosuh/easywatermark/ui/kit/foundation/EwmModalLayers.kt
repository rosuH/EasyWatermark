package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The kit's modal layers open under a [LocalEwmModalLayers] provider: a shown Popover, Menu or
 * confirmation Popover ([EwmAnchoredPopup] with a dismiss), and a Dialog or Sheet for as long as its
 * window is composed. Tooltips never count. A screen reads [any] to tell its host that the keyboard
 * belongs to a layer now, so window-level shortcuts (which see a key before the focused layer does)
 * leave it alone.
 */
@Stable
class EwmModalLayers {
    /** How many layers are open now. */
    var open: Int by mutableIntStateOf(0)
        private set

    /** Whether any layer is open. */
    val any: Boolean get() = open > 0

    internal fun add() {
        open++
    }

    internal fun remove() {
        open--
    }
}

/** Where the kit's modal layers register; null (the default) counts them nowhere. */
val LocalEwmModalLayers = staticCompositionLocalOf<EwmModalLayers?> { null }

/** Counts this layer in [LocalEwmModalLayers] while composed and [active]. */
@Composable
internal fun EwmModalLayerMark(active: Boolean) {
    if (!active) return
    val layers = LocalEwmModalLayers.current ?: return
    DisposableEffect(layers) {
        layers.add()
        onDispose { layers.remove() }
    }
}
