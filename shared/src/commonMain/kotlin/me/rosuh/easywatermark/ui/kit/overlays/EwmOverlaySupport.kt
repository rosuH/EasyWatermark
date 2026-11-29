package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.round
import me.rosuh.easywatermark.ui.theme.EwmMotion

// Pieces shared by the overlays group: the touch long press that Tooltip and the context menu
// both answer, and the anchor's window bounds that Popover and Menu size themselves against.

/**
 * Waits in the [PointerEventPass.Initial] pass, before the content's own gestures, for a touch
 * press held `delay-long-press` without moving past the touch slop. Returns the press position
 * when that happens, null when the finger lifted or moved first. A mouse or stylus press is not a
 * long press (pointer devices hover and right-click instead).
 */
internal suspend fun AwaitPointerEventScope.awaitTouchLongPress(down: PointerInputChange): Offset? {
    if (down.type != PointerType.Touch) return null
    val slop = viewConfiguration.touchSlop
    // Null when the wait ran out with the finger still down and still: that is the long press.
    val ended = withTimeoutOrNull(EwmMotion.Default.delayLongPress.toLong()) {
        var over = false
        while (!over) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            over = change == null || !change.pressed || (change.position - down.position).getDistance() > slop
        }
        true
    }
    return if (ended == null) down.position else null
}

/**
 * After a long press has fired: consumes every change until the last finger lifts, so the
 * content's click (which sees a consumed release) does not run. Tooltip: "这次长按不执行按钮".
 */
internal suspend fun AwaitPointerEventScope.consumeUntilUp() {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
        if (event.changes.none { it.pressed }) return
    }
}

/** The next press of this gesture, skipping hover moves. */
internal suspend fun AwaitPointerEventScope.awaitPress(pass: PointerEventPass = PointerEventPass.Initial): PointerEvent {
    while (true) {
        val event = awaitPointerEvent(pass)
        if (event.type == PointerEventType.Press) return event
    }
}

/**
 * Opens a context [EwmMenu] the way guide 08 asks for row actions: a secondary (right) click on
 * Pointer, a touch long press (`delay-long-press`, with the platform's long-press haptic) on
 * Touch. [onOpen] gets the position in this element's own coordinates; pass it to the menu as
 * `EwmMenuAnchor.At(position)` with the menu placed in this element's layout. After a long press
 * the rest of that press is consumed, so a click on the same element does not also run.
 */
fun Modifier.ewmContextMenuTrigger(enabled: Boolean = true, onOpen: (Offset) -> Unit): Modifier =
    this then EwmContextMenuTriggerElement(enabled, onOpen)

private data class EwmContextMenuTriggerElement(
    val enabled: Boolean,
    val onOpen: (Offset) -> Unit,
) : ModifierNodeElement<EwmContextMenuTriggerNode>() {
    override fun create() = EwmContextMenuTriggerNode(enabled, onOpen)

    override fun update(node: EwmContextMenuTriggerNode) {
        node.enabled = enabled
        node.onOpen = onOpen
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ewmContextMenuTrigger"
        properties["enabled"] = enabled
    }
}

private class EwmContextMenuTriggerNode(
    var enabled: Boolean,
    var onOpen: (Offset) -> Unit,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    init {
        delegate(
            SuspendingPointerInputModifierNode {
                awaitEachGesture {
                    val press = awaitPress()
                    if (!enabled) return@awaitEachGesture
                    val down = press.changes.first()
                    if (down.type == PointerType.Mouse && press.buttons.isSecondaryPressed) {
                        press.changes.forEach { it.consume() }
                        onOpen(down.position)
                        return@awaitEachGesture
                    }
                    val at = awaitTouchLongPress(down) ?: return@awaitEachGesture
                    currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpen(at)
                    consumeUntilUp()
                }
            },
        )
    }
}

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
