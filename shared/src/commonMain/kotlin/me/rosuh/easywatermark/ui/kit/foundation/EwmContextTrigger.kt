package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import me.rosuh.easywatermark.ui.theme.EwmMotion

// The two pointer gestures guide 08 gives row actions and names: a secondary (right) click on
// Pointer, a touch long press (`delay-long-press`) on Touch. Tooltip and the context trigger
// share the long press; the context trigger is the kit's one right-click handler.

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
 * Opens a context menu the way guide 08 asks for row actions: a secondary (right) click, and,
 * when [touchLongPress], a touch long press (`delay-long-press`, with the platform's long-press
 * haptic). [onOpen] gets the press position: in this element's own coordinates (pass it to an
 * `EwmMenu` placed in this element's layout as `EwmMenuAnchor.At(position)`), or with [inWindow]
 * in window coordinates (`EwmMenuAnchor.AtWindow(position)`, for a menu the host places elsewhere).
 * The right press is consumed before the element's own click sees it; after a long press the rest
 * of that press is consumed, so a click on the same element does not also run.
 *
 * [touchLongPress] false: the element owns its touch long press (a sticker tile enters manage
 * mode) and only the right click opens the menu. Keyboard and screen readers need another way to
 * the same commands (the row's own buttons, or a long-click accessibility action).
 */
fun Modifier.ewmContextMenuTrigger(
    enabled: Boolean = true,
    touchLongPress: Boolean = true,
    inWindow: Boolean = false,
    onOpen: (Offset) -> Unit,
): Modifier = this then EwmContextMenuTriggerElement(enabled, touchLongPress, inWindow, onOpen)

private data class EwmContextMenuTriggerElement(
    val enabled: Boolean,
    val touchLongPress: Boolean,
    val inWindow: Boolean,
    val onOpen: (Offset) -> Unit,
) : ModifierNodeElement<EwmContextMenuTriggerNode>() {
    override fun create() = EwmContextMenuTriggerNode(enabled, touchLongPress, inWindow, onOpen)

    override fun update(node: EwmContextMenuTriggerNode) {
        node.enabled = enabled
        node.touchLongPress = touchLongPress
        node.inWindow = inWindow
        node.onOpen = onOpen
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ewmContextMenuTrigger"
        properties["enabled"] = enabled
        properties["touchLongPress"] = touchLongPress
        properties["inWindow"] = inWindow
    }
}

private class EwmContextMenuTriggerNode(
    var enabled: Boolean,
    var touchLongPress: Boolean,
    var inWindow: Boolean,
    var onOpen: (Offset) -> Unit,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    private fun open(at: Offset) {
        val coordinates: LayoutCoordinates? = if (inWindow && isAttached) requireLayoutCoordinates() else null
        onOpen(coordinates?.localToWindow(at) ?: at)
    }

    init {
        delegate(
            SuspendingPointerInputModifierNode {
                awaitEachGesture {
                    val press = awaitPress()
                    if (!enabled) return@awaitEachGesture
                    val down = press.changes.first()
                    if (down.type == PointerType.Mouse && press.buttons.isSecondaryPressed) {
                        press.changes.forEach { it.consume() }
                        open(down.position)
                        return@awaitEachGesture
                    }
                    if (!touchLongPress) return@awaitEachGesture
                    val at = awaitTouchLongPress(down) ?: return@awaitEachGesture
                    currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.LongPress)
                    open(at)
                    consumeUntilUp()
                }
            },
        )
    }
}
