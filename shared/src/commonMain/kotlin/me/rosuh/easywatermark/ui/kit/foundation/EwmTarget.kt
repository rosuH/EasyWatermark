package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Guide 10 "目标尺寸": the hit area is at least the density's `target` (48 touch, 28 pointer)
 * however small the visible control is. This box grows to the target in each dimension its
 * content is smaller in, with the content centred and drawn at its own size; constraints pass
 * through unchanged (a control told to fill still fills) and the parent's maximum still wins.
 *
 * Put it right AFTER the gesture modifier and before the visible size, so the gesture node (hit
 * area and semantics bounds) is the grown box while the ground, indication and focus ring follow
 * the visible box:
 * `Modifier.clickable(source, indication = null) { … }.ewmMinimumTarget().size(visible)
 *   .ewmFocusRing(source, shape).background(ground, shape).indication(source, rememberEwmIndication(shape))`.
 * Before the gesture modifier it would only reserve layout space: the hit area would stay small
 * for a mouse (the platform's own touch expansion covers fingers only).
 */
fun Modifier.ewmMinimumTarget(): Modifier = this then EwmMinimumTargetElement

private data object EwmMinimumTargetElement : ModifierNodeElement<EwmMinimumTargetNode>() {
    override fun create() = EwmMinimumTargetNode()
    override fun update(node: EwmMinimumTargetNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "ewmMinimumTarget"
    }
}

private class EwmMinimumTargetNode : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val target = currentValueOf(LocalEwmDensity).target.roundToPx()
        // The parent's constraints pass through unchanged, so a control told to fill still fills.
        val placeable = measurable.measure(constraints)
        val width = maxOf(placeable.width, target).coerceAtMost(constraints.maxWidth)
        val height = maxOf(placeable.height, target).coerceAtMost(constraints.maxHeight)
        return layout(width, height) {
            placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2)
        }
    }
}
