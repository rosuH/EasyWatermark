package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmTargetOverhang
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Turns one setting on or off at once (Switch page). Off: `field` track with a `line-strong` edge
 * and a small `ink-2` knob at the start; on: `accent` track and a larger `on-accent` knob at the
 * end, so on reads by shape and place, not colour alone. The same drawn switch on all platforms.
 *
 * [onCheckedChange] null: the switch only shows the state, and the settings row that contains it
 * holds the `toggleable` (the whole row toggles). Otherwise it toggles itself (`Role.Switch`,
 * target 48 / 28). It has no text: name it through the row or a `contentDescription` on [modifier].
 *
 * The knob moves and grows over `dur-quick`, colours change over `dur-fast`. Under Reduced the knob
 * still moves (its place is the state), only shorter.
 */
@Composable
fun EwmSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val width = if (pointer) PointerWidth else TouchWidth
    val height = if (pointer) PointerHeight else EwmTheme.size.controlSmTouch
    val knobOff = if (pointer) PointerKnobOff else TouchKnobOff
    val knobOn = if (pointer) PointerKnobOn else TouchKnobOn
    val shape = RoundedCornerShape(EwmTheme.radius.radiusFull)

    // Knob centre: half a track height in from the start (off) or the end (on). Not travel-gated:
    // ewmTween only shortens it under Reduced and makes it instant under Off.
    val quick = ewmTween<Dp>(EwmTheme.motion.durQuick)
    val knobCenter by animateDpAsState(if (checked) width - height / 2 else height / 2, quick, label = "ewm-switch-knob")
    val knobSize by animateDpAsState(if (checked) knobOn else knobOff, quick, label = "ewm-switch-knob-size")

    val ground = animateEwmColorAsState(
        when {
            checked && enabled -> colors.accent
            checked -> colors.selected
            else -> colors.field
        },
    ).value
    val edge = animateEwmColorAsState(
        when {
            checked -> ground.copy(alpha = 0f)
            enabled -> colors.lineStrong
            else -> colors.ink3
        },
    ).value
    val knob = animateEwmColorAsState(
        when {
            !enabled -> colors.ink3
            checked -> colors.onAccent
            else -> colors.ink2
        },
    ).value
    val layer = when {
        !enabled -> EwmStateLayer.None
        checked -> EwmStateLayer.Accent
        else -> EwmStateLayer.Neutral
    }

    Box(
        modifier
            .then(
                if (onCheckedChange != null) {
                    Modifier
                        .ewmTargetOverhang()
                        .toggleable(checked, source, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                        .ewmInteractionGuard(source)
                        .ewmMinimumTarget()
                } else {
                    Modifier
                },
            )
            .size(width, height)
            .ewmFocusRing(source, shape)
            .background(ground, shape)
            .indication(source, rememberEwmIndication(shape, layer))
            .drawBehind {
                val e = EdgeWidth.toPx()
                if (edge.alpha > 0f) {
                    drawRoundRect(
                        edge,
                        Offset(e / 2f, e / 2f),
                        Size(size.width - e, size.height - e),
                        CornerRadius((size.height - e) / 2f),
                        style = Stroke(e),
                    )
                }
                val centre = knobCenter.toPx()
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - centre else centre
                drawCircle(knob, knobSize.toPx() / 2f, Offset(x, size.height / 2f))
            },
    )
}

// Switch page "私有几何": geometry only the switch has, fixed by the spec (`--ewm-switch-*`), not tokens.
private val TouchWidth = 52.dp
private val PointerWidth = 36.dp
private val PointerHeight = 20.dp
private val TouchKnobOff = 16.dp
private val TouchKnobOn = 24.dp
private val PointerKnobOff = 10.dp
private val PointerKnobOn = 14.dp
private val EdgeWidth = 2.dp
