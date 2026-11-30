package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

// Pieces shared by the overlays: the inert and Esc handling of modal layers. Popover and Menu
// size themselves against the bounds their popup reports (no probe node in the caller's layout).
// The long press and the context trigger live in the foundation (EwmContextTrigger.kt).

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
