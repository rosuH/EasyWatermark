package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.LocalEwmColors

/**
 * The keyboard focus ring (guide 03 "线与边框", guide 10 "焦点"): `focus` colour, `focus-width`
 * 2, `focus-offset` 2 outside the control, following [shape]'s corners; it appears and disappears
 * at once (no animation). Drawn only for keyboard focus, the Compose counterpart of CSS
 * `:focus-visible`: while the platform's input mode is [InputMode.Keyboard] (Tab or arrow
 * navigation switches to it, a mouse button switches back), and not once a pointer has pressed
 * the control since it took focus. The second rule covers touch on skiko (iOS): a touch has no
 * button, so Compose leaves the input mode at Keyboard after a hardware-keyboard Tab.
 *
 * Reads focus from [interactionSource] (pass the one given to `clickable` / `selectable` /
 * `toggleable` / `BasicTextField`), so it can sit anywhere in the chain: put it on the box the
 * user sees, after its size, so the ring follows the visible control rather than an enlarged hit
 * area. [shape] should be the control's own shape.
 *
 * - [inset]: draw the ring inside the edge instead (`.ewm-focus-inset`), for items in a clipping
 *   container (menu items, scrolling rows, grids, the filmstrip).
 * - [showOnPointerFocus]: true for text inputs, whose ring also shows when a tap or click
 *   focuses them (the browser rule the spec's reference follows for text fields).
 */
fun Modifier.ewmFocusRing(
    interactionSource: InteractionSource,
    shape: RoundedCornerShape,
    inset: Boolean = false,
    showOnPointerFocus: Boolean = false,
): Modifier = this then EwmFocusRingElement(interactionSource, shape, inset, showOnPointerFocus)

private data class EwmFocusRingElement(
    val interactionSource: InteractionSource,
    val shape: RoundedCornerShape,
    val inset: Boolean,
    val showOnPointerFocus: Boolean,
) : ModifierNodeElement<EwmFocusRingNode>() {
    override fun create() = EwmFocusRingNode(interactionSource, shape, inset, showOnPointerFocus)

    override fun update(node: EwmFocusRingNode) {
        node.update(interactionSource, shape, inset, showOnPointerFocus)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ewmFocusRing"
        properties["inset"] = inset
        properties["showOnPointerFocus"] = showOnPointerFocus
    }
}

private class EwmFocusRingNode(
    private var interactionSource: InteractionSource,
    private var shape: RoundedCornerShape,
    private var inset: Boolean,
    private var showOnPointerFocus: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode, PointerInputModifierNode {
    private var focusCount = 0
    private var collecting: Job? = null

    /** A pointer pressed this control since it took focus: that focus is not a keyboard one. */
    private var pointerPressed = false

    override fun onAttach() = collect()

    override fun onDetach() {
        focusCount = 0
        pointerPressed = false
    }

    // Observes presses on the visible box without consuming them. Set on the down; kept while
    // focused (the focus a tap gives arrives after its down); cleared when focus leaves, or on the
    // up of a press that did not focus the control.
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial) return
        when (pointerEvent.type) {
            PointerEventType.Press -> if (!pointerPressed && pointerEvent.changes.any { it.changedToDown() }) {
                pointerPressed = true
                invalidateDraw()
            }
            PointerEventType.Release -> if (focusCount == 0) pointerPressed = false
        }
    }

    override fun onCancelPointerInput() = Unit

    fun update(source: InteractionSource, shape: RoundedCornerShape, inset: Boolean, showOnPointerFocus: Boolean) {
        this.shape = shape
        this.inset = inset
        this.showOnPointerFocus = showOnPointerFocus
        if (source != interactionSource) {
            interactionSource = source
            focusCount = 0
            collect()
        }
        invalidateDraw()
    }

    private fun collect() {
        collecting?.cancel()
        val source = interactionSource
        collecting = coroutineScope.launch {
            val focuses = mutableListOf<FocusInteraction.Focus>()
            source.interactions.collect {
                when (it) {
                    is FocusInteraction.Focus -> focuses += it
                    is FocusInteraction.Unfocus -> focuses -= it.focus
                    else -> return@collect
                }
                focusCount = focuses.size
                if (focusCount == 0) pointerPressed = false
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (focusCount == 0) return
        // Read in draw: a change of input mode only redraws.
        val keyboard = currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard
        val forced = interactionSource is EwmPreviewInteractionSource
        if (!forced && !showOnPointerFocus && (!keyboard || pointerPressed)) return
        val color = currentValueOf(LocalEwmColors).focus
        drawPath(ringPath(size, layoutDirection, this), color, style = Stroke(EwmSize.Default.focusWidth.toPx()))
    }

    private fun ringPath(size: Size, direction: LayoutDirection, density: Density): Path {
        val width = with(density) { EwmSize.Default.focusWidth.toPx() }
        val offset = with(density) { EwmSize.Default.focusOffset.toPx() }
        // Stroke centre line: outside, `offset` beyond the edge plus half the stroke; inset, half
        // the stroke inside the edge. Corner radii grow or shrink by the same amount, as a CSS
        // outline does; a square corner stays square.
        val grow = if (inset) -width / 2f else offset + width / 2f
        val ltr = direction == LayoutDirection.Ltr
        val tl = (if (ltr) shape.topStart else shape.topEnd).toPx(size, density)
        val tr = (if (ltr) shape.topEnd else shape.topStart).toPx(size, density)
        val br = (if (ltr) shape.bottomEnd else shape.bottomStart).toPx(size, density)
        val bl = (if (ltr) shape.bottomStart else shape.bottomEnd).toPx(size, density)
        val w = size.width + 2 * grow
        val h = size.height + 2 * grow
        val max = minOf(w, h) / 2f
        fun r(base: Float) = if (base <= 0f) CornerRadius.Zero else CornerRadius((base + grow).coerceIn(0f, max))
        return Path().apply {
            addRoundRect(
                RoundRect(
                    left = -grow, top = -grow, right = size.width + grow, bottom = size.height + grow,
                    topLeftCornerRadius = r(tl), topRightCornerRadius = r(tr),
                    bottomRightCornerRadius = r(br), bottomLeftCornerRadius = r(bl),
                ),
            )
        }
    }
}
