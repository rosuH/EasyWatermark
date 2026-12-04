package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.modifier.ModifierLocalMap
import androidx.compose.ui.modifier.ModifierLocalModifierNode
import androidx.compose.ui.modifier.modifierLocalMapOf
import androidx.compose.ui.modifier.modifierLocalOf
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
 * `Modifier.clickable(source, indication = null) { … }.ewmInteractionGuard(source).ewmMinimumTarget()
 *   .size(visible).ewmFocusRing(source, shape).background(ground, shape).indication(source, rememberEwmIndication(shape))`.
 * Before the gesture modifier it would only reserve layout space: the hit area would stay small
 * for a mouse (the platform's own touch expansion covers fingers only).
 *
 * On its own it grows the layout too. Where the page says the hit area "does not affect layout"
 * (the CSS `::after` of Button, IconButton, Switch, Checkbox, the Hint's close), add
 * [ewmTargetOverhang] in front of the gesture modifier.
 */
fun Modifier.ewmMinimumTarget(): Modifier = this then EwmMinimumTargetElement

/**
 * The hit area of [ewmMinimumTarget] without its layout: the control takes only its visible size
 * in its parent, while the grown box hangs over its surroundings (centred, so equally on both
 * sides) and still takes the presses there. Put it BEFORE the gesture modifier, with
 * [ewmMinimumTarget] right after the gesture:
 * `Modifier.ewmTargetOverhang().clickable(…).ewmMinimumTarget().size(visible)…`.
 *
 * Compose hit-tests children outside their parent's bounds unless something clips (a `clip`, a
 * clipping `graphicsLayer`, a scrolling container's edge), so this works on every platform; the
 * part that hangs into a clipped region is not hittable there. Neighbours placed later win where
 * hit areas overlap, as with CSS `::after`. Without an [ewmMinimumTarget] below it this does nothing.
 */
fun Modifier.ewmTargetOverhang(): Modifier = this then EwmTargetOverhangElement

/** How far the visible box sits inside the grown target, reported by [ewmMinimumTarget] for [ewmTargetOverhang]. */
private val TargetInsetX = VerticalAlignmentLine(::minOf)
private val TargetInsetY = HorizontalAlignmentLine(::minOf)

/**
 * True between an [ewmTargetOverhang] and its [ewmMinimumTarget]: the target then reports the
 * visible size as its intrinsic size (a bar that measures intrinsics to decide what gives way must
 * see the 40 box, not the 48 target). The target resets it for its own content.
 */
private val TargetOverhangs = modifierLocalOf { false }

private data object EwmMinimumTargetElement : ModifierNodeElement<EwmMinimumTargetNode>() {
    override fun create() = EwmMinimumTargetNode()
    override fun update(node: EwmMinimumTargetNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "ewmMinimumTarget"
    }
}

private class EwmMinimumTargetNode :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode,
    ModifierLocalModifierNode {
    override val providedValues: ModifierLocalMap = modifierLocalMapOf(TargetOverhangs to false)

    private fun IntrinsicMeasureScope.grown(content: Int): Int =
        if (TargetOverhangs.current) content else maxOf(content, currentValueOf(LocalEwmDensity).target.roundToPx())

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        grown(measurable.minIntrinsicWidth(height))

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        grown(measurable.maxIntrinsicWidth(height))

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        grown(measurable.minIntrinsicHeight(width))

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        grown(measurable.maxIntrinsicHeight(width))

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val target = currentValueOf(LocalEwmDensity).target.roundToPx()
        // The parent's constraints pass through unchanged, so a control told to fill still fills.
        val placeable = measurable.measure(constraints)
        val width = maxOf(placeable.width, target).coerceAtMost(constraints.maxWidth)
        val height = maxOf(placeable.height, target).coerceAtMost(constraints.maxHeight)
        val x = (width - placeable.width) / 2
        val y = (height - placeable.height) / 2
        return layout(width, height, mapOf(TargetInsetX to x.coerceAtLeast(0), TargetInsetY to y.coerceAtLeast(0))) {
            placeable.place(x, y)
        }
    }
}

private data object EwmTargetOverhangElement : ModifierNodeElement<EwmTargetOverhangNode>() {
    override fun create() = EwmTargetOverhangNode()
    override fun update(node: EwmTargetOverhangNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "ewmTargetOverhang"
    }
}

private class EwmTargetOverhangNode :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode,
    ModifierLocalModifierNode {
    override val providedValues: ModifierLocalMap = modifierLocalMapOf(TargetOverhangs to true)

    // Intrinsics are the visible size: the target below reports its content's (see TargetOverhangs).
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        measurable.minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        measurable.maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        measurable.minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        measurable.maxIntrinsicHeight(width)

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val target = currentValueOf(LocalEwmDensity).target.roundToPx()
        // Room for the target even where the parent is tighter: the extra hangs outside, unreported.
        val inner = constraints.copy(
            maxWidth = if (constraints.hasBoundedWidth) maxOf(constraints.maxWidth, target) else Constraints.Infinity,
            maxHeight = if (constraints.hasBoundedHeight) maxOf(constraints.maxHeight, target) else Constraints.Infinity,
        )
        val placeable = measurable.measure(inner)
        val insetX = placeable[TargetInsetX].takeIf { it != AlignmentLine.Unspecified } ?: 0
        val insetY = placeable[TargetInsetY].takeIf { it != AlignmentLine.Unspecified } ?: 0
        val width = (placeable.width - insetX * 2).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (placeable.height - insetY * 2).coerceIn(constraints.minHeight, constraints.maxHeight)
        // Report no inset upwards: an outer overhang must not take this one's growth for its own.
        return layout(width, height, mapOf(TargetInsetX to 0, TargetInsetY to 0)) {
            placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2)
        }
    }
}
