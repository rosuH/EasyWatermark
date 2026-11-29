package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmColors
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

// Stage parts (design system v21, Stage page) built in phase 2: crop marks, the work band (foot lane)
// with the two view tools, the remove target, and the slot the low-resolution Hint sits in. The fitted
// photo, the live watermark layer, the selection chrome and the gestures are not here.

/**
 * Crop marks (guide 03 "裁切线"): hairline L-shapes just outside the four corners of a photo shown as
 * the work (editor stage, Launch drop area, cover). Each corner has two arms of `crop-mark-arm` 12 on
 * the extension of its edges, `crop-mark-gap` 4 from the corner, in `crop-mark`; never accent, never on
 * the photo, unchanged by selection, drag or drop. Put it on the photo's own box (it draws outside
 * that box, over nothing of it): keep at least `space-16` free around it and do not clip there. The
 * marks follow the box, so a zoomed photo carries them off the stage. They are not hit-testable.
 */
fun Modifier.ewmCropMarks(): Modifier = this then EwmCropMarksElement

private data object EwmCropMarksElement : ModifierNodeElement<EwmCropMarksNode>() {
    override fun create() = EwmCropMarksNode()
    override fun update(node: EwmCropMarksNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "ewmCropMarks"
    }
}

private class EwmCropMarksNode : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    override fun ContentDrawScope.draw() {
        drawContent()
        // Read in draw: a colour-set change only redraws.
        val color = currentValueOf(LocalEwmColors).cropMark
        val hair = EwmHairlineWidth.toPx()
        val arm = EwmSize.Default.cropMarkArm.toPx()
        val gap = EwmSize.Default.cropMarkGap.toPx()
        val w = size.width
        val h = size.height
        val across = Size(arm, hair)
        val down = Size(hair, arm)
        // On the top and bottom edge lines, beyond the left and right edges.
        drawRect(color, Offset(-gap - arm, 0f), across)
        drawRect(color, Offset(w + gap, 0f), across)
        drawRect(color, Offset(-gap - arm, h - hair), across)
        drawRect(color, Offset(w + gap, h - hair), across)
        // On the left and right edge lines, beyond the top and bottom edges.
        drawRect(color, Offset(0f, -gap - arm), down)
        drawRect(color, Offset(w - hair, -gap - arm), down)
        drawRect(color, Offset(0f, h + gap), down)
        drawRect(color, Offset(w - hair, h + gap), down)
    }
}

/** Stage geometry the host lays the stage out with (Stage page, "变体与尺寸"). */
object EwmStageMetrics {
    /** Space around the photo: `space-24` touch, `space-32` pointer; `space-16` in short windows (the least the crop marks need). */
    fun pad(density: EwmDensity, short: Boolean = false): Dp = when {
        short -> EwmSpace.Default.space16
        density == EwmDensity.Pointer -> EwmSpace.Default.space32
        else -> EwmSpace.Default.space24
    }

    /**
     * The work band under the photo on large windows: one control row plus `space-8` above and below
     * (touch `control-md-touch` 40 → 56, pointer `control-pointer` 32 → 48). Windows without a band to
     * spare (phones, tall 600–799, short) use [pad] here and put the tools in the slot outside the stage.
     */
    fun footHeight(density: EwmDensity): Dp =
        (if (density == EwmDensity.Pointer) EwmSize.Default.controlPointer else EwmSize.Default.controlMdTouch) + EwmSpace.Default.space8 * 2

    /** The short-window rail the foot becomes: one touch target plus `space-8` a side. */
    val railWidth: Dp get() = EwmSize.Default.targetTouch + EwmSpace.Default.space8 * 2
}

/** Where [EwmStageFoot] stands. */
enum class EwmStageFootLayout {
    /** The band under the photo (large windows), or the filmstrip's slot under the stage (phones): a centred row. */
    Lane,

    /** Short windows from 600 up: the start column of the stage's content box; tools stack, the remove label goes under its icon. */
    Rail,
}

/**
 * The stage's work band (`__foot`): [tools] (an [EwmStageTools]) or, while a single watermark is being
 * dragged ([dragging]), [remove] (an [EwmStageRemoveTarget]) in the same place, plus the [hint] slot for
 * the low-resolution `EwmHint(variant = Stage)` (and "字体不支持之前的样式"), beside them in the lane.
 * Nothing here sits on the photo. [Lane]: [EwmStageMetrics.footHeight] high, padded `pad` at the sides,
 * contents centred `space-8` apart; give it the stage's full width under the photo. [Rail]:
 * [EwmStageMetrics.railWidth] wide, the stage's own height.
 */
@Composable
fun EwmStageFoot(
    modifier: Modifier = Modifier,
    layout: EwmStageFootLayout = EwmStageFootLayout.Lane,
    dragging: Boolean = false,
    tools: @Composable () -> Unit = {},
    remove: @Composable () -> Unit = {},
    hint: (@Composable () -> Unit)? = null,
) {
    val density = LocalEwmDensity.current
    val gap = EwmTheme.space.space8
    when (layout) {
        EwmStageFootLayout.Lane -> Row(
            modifier
                .fillMaxWidth()
                .height(EwmStageMetrics.footHeight(density))
                .padding(horizontal = EwmStageMetrics.pad(density)),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dragging) remove() else tools()
            hint?.invoke()
        }
        EwmStageFootLayout.Rail -> Column(
            modifier.width(EwmStageMetrics.railWidth).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (dragging) remove() else tools()
            hint?.invoke()
        }
    }
}

/**
 * 重置视图 · 完成 (ADR-0040): two fixed slots, one density target each, `space-8` apart, so neither
 * moves when the other comes or goes. [reset] and [done] are filled `EwmIconButton`s
 * (`reset-view` "重置视图", `check` "完成"). A slot that is off ([showReset] only after zooming,
 * [showDone] only while a watermark is selected) keeps its place but is neither drawn, hit nor focused.
 * [vertical] stacks them (the short-window rail).
 */
@Composable
fun EwmStageTools(
    showReset: Boolean,
    showDone: Boolean,
    reset: @Composable () -> Unit,
    done: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    val gap = EwmTheme.space.space8
    if (vertical) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
            ToolSlot(showReset, reset)
            ToolSlot(showDone, done)
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            ToolSlot(showReset, reset)
            ToolSlot(showDone, done)
        }
    }
}

/**
 * [EwmStageTools] with its specified buttons: filled `EwmIconButton`s `reset-view` [resetLabel]
 * ("重置视图", [resetShortcut] `⌘0` / `Ctrl+0` in its Pointer tooltip) and `check` [doneLabel] ("完成").
 */
@Composable
fun EwmStageTools(
    showReset: Boolean,
    showDone: Boolean,
    onReset: () -> Unit,
    onDone: () -> Unit,
    resetLabel: String,
    doneLabel: String,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    resetShortcut: String? = null,
) {
    EwmStageTools(
        showReset = showReset,
        showDone = showDone,
        reset = { EwmIconButton(EwmIcons.ResetView, resetLabel, onReset, variant = EwmIconButtonVariant.Filled, shortcut = resetShortcut) },
        done = { EwmIconButton(EwmIcons.Check, doneLabel, onDone, variant = EwmIconButtonVariant.Filled) },
        modifier = modifier,
        vertical = vertical,
    )
}

/**
 * One tool slot: at least the density's target square. The tool is always measured, so the slot keeps
 * its size, but placed only when [shown] (`visibility: hidden`): unplaced, it is not drawn, hit-tested,
 * focused or read.
 */
@Composable
private fun ToolSlot(shown: Boolean, content: @Composable () -> Unit) {
    val target = LocalEwmDensity.current.target
    Layout(content, if (shown) Modifier else Modifier.clearAndSetSemantics {}) { measurables, constraints ->
        val min = target.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = maxOf(min, placeables.maxOfOrNull { it.width } ?: 0)
        val height = maxOf(min, placeables.maxOfOrNull { it.height } ?: 0)
        layout(width, height) {
            if (shown) placeables.forEach { it.place((width - it.width) / 2, (height - it.height) / 2) }
        }
    }
}

/**
 * 拖到这里移除: appears in the tools' place while a single watermark is dragged; [over] while the
 * watermark is over it (the host hit-tests the drag, gives the "进入移除区" haptic, and removes on
 * release): `selected` ground with icon and label in `danger`, changing over `dur-fast`. Touch: 40
 * high, `radius-md`, icon 20, `label`; pointer: 32, `radius-sm`, 16, `label-sm`. [stacked] puts the
 * label under the icon (the short-window rail). A drag target only: hidden from screen readers, which
 * remove through the watermark's own action.
 */
@Composable
fun EwmStageRemoveTarget(
    label: String,
    over: Boolean,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val ground by animateEwmColorAsState(if (over) colors.selected else colors.surface)
    val ink by animateEwmColorAsState(if (over) colors.danger else colors.ink2)
    val shape = RoundedCornerShape(if (pointer) EwmTheme.radius.radiusSm else EwmTheme.radius.radiusMd)
    val style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label
    val base = modifier
        .clearAndSetSemantics {}
        .heightIn(min = if (pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch)
        .background(ground, shape)
    if (stacked) {
        Column(
            base.padding(horizontal = EwmTheme.space.space4, vertical = EwmTheme.space.space8),
            verticalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EwmIcon(EwmIcons.Delete, density.iconInline, contentDescription = null, tint = ink)
            EwmText(label, style = style, color = ink, textAlign = TextAlign.Center)
        }
    } else {
        Row(
            base.padding(
                start = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12,
                end = if (pointer) EwmTheme.space.space12 else EwmTheme.space.space16,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EwmIcon(EwmIcons.Delete, density.iconInline, contentDescription = null, tint = ink)
            EwmText(label, style = style, color = ink)
        }
    }
}
