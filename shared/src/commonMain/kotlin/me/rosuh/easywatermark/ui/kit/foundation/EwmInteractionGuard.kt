package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/**
 * Guide 05 "按下、悬停、焦点": hover is a pointer state (mouse, trackpad, a hovering stylus) and
 * press lasts only while something holds the control. This keeps [interactionSource] to that for
 * every reader of it (the [EwmIndication] ground, [ewmInteractionColor], `collectIsHoveredAsState`,
 * `collectIsPressedAsState`), whatever the platform's gesture code leaves behind:
 *
 * - a finger on the control ends any hover the source still reports (a touch is never a hover);
 * - once every pointer that pressed the control is up or cancelled, any press the source still
 *   reports after the gesture modifier has had its turn is cancelled. Its own Release lands first,
 *   so a healthy gesture emits nothing here; this only closes a press that would otherwise stay
 *   painted.
 *
 * It ends them by emitting the matching [HoverInteraction.Exit] / [PressInteraction.Cancel] into
 * the source (a [MutableInteractionSource]); it never consumes a pointer change. A keyboard press
 * (Enter, Space) involves no pointer: it is only ended if still held when a pointer gesture on the
 * same control ends.
 *
 * Every kit control puts it right after its gesture modifier (`clickable`, `selectable`,
 * `toggleable`, …), before [ewmMinimumTarget], so it watches the whole hit area with the source the
 * gesture writes to: [EwmIndication] cannot do this itself, since Compose hands an indication a
 * filtered, read-only view of the source.
 */
fun Modifier.ewmInteractionGuard(interactionSource: InteractionSource): Modifier =
    this then EwmInteractionGuardElement(interactionSource)

private data class EwmInteractionGuardElement(
    val interactionSource: InteractionSource,
) : ModifierNodeElement<EwmInteractionGuardNode>() {
    override fun create() = EwmInteractionGuardNode(interactionSource)

    override fun update(node: EwmInteractionGuardNode) {
        node.update(interactionSource)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ewmInteractionGuard"
    }
}

internal class EwmInteractionGuardNode(
    private var interactionSource: InteractionSource,
) : Modifier.Node(), PointerInputModifierNode {
    // What the source reports right now, as every other reader of it sees it.
    private val hovers = mutableListOf<HoverInteraction.Enter>()
    private val presses = mutableListOf<PressInteraction.Press>()
    private var collecting: Job? = null
    private var settling: Job? = null

    /** A pointer is down on this control. */
    private var gesture = false

    override fun onAttach() = collect()

    override fun onDetach() {
        hovers.clear()
        presses.clear()
        gesture = false
        collecting = null
        settling = null
    }

    fun update(source: InteractionSource) {
        if (source == interactionSource) return
        interactionSource = source
        hovers.clear()
        presses.clear()
        if (isAttached) collect()
    }

    private fun collect() {
        collecting?.cancel()
        val source = interactionSource
        collecting = coroutineScope.launch {
            source.interactions.collect { interaction: Interaction ->
                when (interaction) {
                    is HoverInteraction.Enter -> hovers += interaction
                    is HoverInteraction.Exit -> hovers -= interaction.enter
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                }
            }
        }
    }

    // Final pass: the gesture modifier has handled the event (and launched its own Release).
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Final) return
        val changes = pointerEvent.changes
        if (changes.any { it.type == PointerType.Touch }) endHovers()
        if (changes.any { it.pressed }) {
            gesture = true
            settling?.cancel()
            settling = null
        } else if (gesture) {
            gestureEnded()
        }
    }

    override fun onCancelPointerInput() {
        if (gesture) gestureEnded()
    }

    private fun gestureEnded() {
        gesture = false
        settling?.cancel()
        settling = coroutineScope.launch {
            // Let the gesture modifier's Release (launched for the same event, so queued ahead of
            // this) reach the source and this node's collector before deciding what is left over.
            // A press it ends anyway is ended twice, which every reader ignores.
            repeat(SettleTurns) { yield() }
            if (!gesture) endPresses()
        }
    }

    private fun endHovers() {
        val source = repairable() ?: return
        if (hovers.isEmpty()) return
        val open = hovers.toList()
        hovers.clear()
        open.forEach { source.tryEmit(HoverInteraction.Exit(it)) }
    }

    private fun endPresses() {
        val source = repairable() ?: return
        if (presses.isEmpty()) return
        val open = presses.toList()
        presses.clear()
        open.forEach { source.tryEmit(PressInteraction.Cancel(it)) }
    }

    /** The catalog's preview sources hold their states on purpose; only real sources are repaired. */
    private fun repairable(): MutableInteractionSource? =
        (interactionSource as? MutableInteractionSource)?.takeUnless { it is EwmPreviewInteractionSource }
}

/** Dispatcher turns the guard waits after a gesture ends: the gesture's Release, then the collector. */
private const val SettleTurns = 4
