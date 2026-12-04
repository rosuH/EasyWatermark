package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmTargetOverhang
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * One of several independent choices, or 「全选」 over a set (Checkbox page): [ToggleableState.Off]
 * a `line-strong` edge; [ToggleableState.On] `accent` with the `on-accent` check;
 * [ToggleableState.Indeterminate] (some selected; 「全选」 only) `accent` with the minus. The box is
 * the inline icon plus `space-4` (24 / 20), target 48 / 28.
 *
 * [onClick] null: the checkbox only shows the state and its row holds the `triStateToggleable`.
 * Otherwise it toggles itself (`Role.Checkbox`). What a click means (mixed → all, all → none) is the
 * caller's: it receives the click and passes the next [state]. Name it through [modifier]
 * (`contentDescription`) or its row: 「全选」 / 「取消全选」.
 */
@Composable
fun EwmCheckbox(
    state: ToggleableState,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val glyph = LocalEwmDensity.current.iconInline
    val size = glyph + EwmTheme.space.space4
    val shape = RoundedCornerShape(EwmTheme.radius.radiusXs)
    val marked = state != ToggleableState.Off

    val ground = animateEwmColorAsState(
        when {
            marked && enabled -> colors.accent
            marked -> colors.ink3
            else -> Color.Transparent
        },
    ).value
    val edge = animateEwmColorAsState(
        when {
            marked -> Color.Transparent
            enabled -> colors.lineStrong
            else -> colors.ink3
        },
    ).value
    val ink = if (enabled) colors.onAccent else colors.surface
    val layer = when {
        !enabled -> EwmStateLayer.None
        marked -> EwmStateLayer.Accent
        else -> EwmStateLayer.Neutral
    }
    val checkAlpha by animateFloatAsState(if (state == ToggleableState.On) 1f else 0f, ewmTween(EwmTheme.motion.durFast), label = "ewm-check")
    val minusAlpha by animateFloatAsState(if (state == ToggleableState.Indeterminate) 1f else 0f, ewmTween(EwmTheme.motion.durFast), label = "ewm-minus")

    Box(
        modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .ewmTargetOverhang()
                        .triStateToggleable(state, source, indication = null, enabled = enabled, role = Role.Checkbox, onClick = onClick)
                        .ewmInteractionGuard(source)
                        .ewmMinimumTarget()
                } else {
                    Modifier
                },
            )
            .size(size)
            .ewmFocusRing(source, shape)
            .background(ground, shape)
            .indication(source, rememberEwmIndication(shape, layer))
            .drawBehind { insetEdge(edge, EdgeWidth.toPx(), EwmTheme.radius.radiusXs.toPx()) },
        contentAlignment = Alignment.Center,
    ) {
        // Both glyphs are always there, stacked; the state shows one (fades over dur-fast).
        EwmIcon(EwmIcons.Check, glyph, contentDescription = null, tint = ink, modifier = Modifier.alpha(checkAlpha))
        EwmIcon(EwmIcons.Minus, glyph, contentDescription = null, tint = ink, modifier = Modifier.alpha(minusAlpha))
    }
}

/**
 * The selection mark drawn on content (Checkbox `--mark`): round, a `canvas-ui` ring with
 * `canvas-halo` either side so it reads on any picture; [checked] fills `accent` with the
 * `on-accent` check. Not a target and not focusable: the tile it sits in holds the checkable
 * semantics. Place it in the tile's top end corner, `space-4` (stickers) or `space-8` (photos) in.
 */
@Composable
fun EwmSelectionMark(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = EwmTheme.colors
    val glyph = LocalEwmDensity.current.iconInline
    val size = glyph + EwmTheme.space.space4
    val ground = animateEwmColorAsState(if (checked) colors.accent else Color.Transparent).value
    val checkAlpha by animateFloatAsState(if (checked) 1f else 0f, ewmTween(EwmTheme.motion.durFast), label = "ewm-mark")
    val ring = colors.canvasUi
    val halo = colors.canvasHalo
    Box(
        modifier
            .size(size)
            .drawBehind {
                val r = this.size.minDimension / 2f
                val e = EdgeWidth.toPx()
                val h = HaloWidth.toPx()
                // Outer halo, 1 outside the edge.
                drawCircle(halo, r + h / 2f, style = Stroke(h))
                drawCircle(ground, r)
                // The ring, 2 inside the edge; unchecked adds a halo line just inside it.
                drawCircle(ring, r - e / 2f, style = Stroke(e))
                if (!checked) drawCircle(halo, r - e - h / 2f, style = Stroke(h))
            },
        contentAlignment = Alignment.Center,
    ) {
        EwmIcon(EwmIcons.Check, glyph, contentDescription = null, tint = colors.onAccent, modifier = Modifier.alpha(checkAlpha))
    }
}

/** An edge drawn inside the box (CSS `inset box-shadow`), following its corner radius. */
private fun DrawScope.insetEdge(color: Color, width: Float, radius: Float) {
    if (color.alpha == 0f) return
    val half = width / 2f
    drawRoundRect(
        color,
        Offset(half, half),
        Size(size.width - width, size.height - width),
        CornerRadius((radius - half).coerceAtLeast(0f)),
        style = Stroke(width),
    )
}

// Checkbox page: the 2 px edge and ring, and the mark's 1 px halo lines. Spec geometry, not tokens.
private val EdgeWidth = 2.dp
private val HaloWidth = 1.dp
