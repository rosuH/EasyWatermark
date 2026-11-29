package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.round

// Pieces shared by the overlays: the anchor's window bounds that Popover and Menu size
// themselves against, and the inert and Esc handling of modal layers. The long press and the
// context trigger live in the foundation (EwmContextTrigger.kt).

/**
 * Window bounds of the layout this is placed in, which is also the anchor a `Popup` placed there
 * uses. Compose [Probe] as a sibling of the popup; read [bounds] (null until first placed).
 */
internal class EwmAnchorBounds {
    var bounds: IntRect? by mutableStateOf(null)
        private set

    @Composable
    fun Probe() {
        Spacer(
            Modifier.onGloballyPositioned { c ->
                val parent = c.parentLayoutCoordinates ?: return@onGloballyPositioned
                val rect = IntRect(parent.positionInWindow().round(), parent.size)
                if (rect != bounds) bounds = rect
            },
        )
    }
}

@Composable
internal fun rememberEwmAnchorBounds(): EwmAnchorBounds = remember { EwmAnchorBounds() }

/**
 * A modal layer that is leaving ([inert] true while its exit plays): it keeps drawing but takes no
 * pointer input, no keys and exposes no semantics actions, so a second tap on a destructive
 * confirm or an Esc during the exit cannot act again. (The anchored popups get the same from
 * [me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup].)
 */
internal fun Modifier.ewmInertWhile(inert: Boolean): Modifier = this
    .then(if (inert) Modifier.clearAndSetSemantics {} else Modifier)
    .onPreviewKeyEvent { inert }
    .pointerInput(inert) {
        if (!inert) return@pointerInput
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/**
 * Esc in the bubbling phase: only an Esc that no focused child used (a search field clearing its
 * query) closes the layer. Consumes both halves of an Esc it acts on.
 */
internal fun Modifier.ewmOnUnhandledEscape(onEscape: () -> Unit): Modifier = onKeyEvent { event ->
    if (event.key != Key.Escape) return@onKeyEvent false
    if (event.type == KeyEventType.KeyDown) onEscape()
    true
}
