package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsDecorativeLoop

/** Button appearance (Button page "外观"). One [Primary] per view; [TextAccent] is the confirming half of a 取消 / 完成 pair. */
enum class EwmButtonVariant { Primary, Secondary, Text, TextAccent, Danger }

/** Button tier, chosen by role, never by density: [Lg] the view's commit slot, [Md] in a bar, [Sm] inline in a row. */
enum class EwmButtonSize { Lg, Md, Sm }

/**
 * The kit's one text button (Button page). Height follows [size] × [LocalEwmDensity] (Lg 48 / 40,
 * Md 40 / 32, Sm 32 / 28), radius follows the height, icon size and gap follow the type style.
 * The label never shrinks or ellipsizes: it wraps and the button grows.
 *
 * - [icon]: optional leading glyph; 导出 always passes [EwmIcons.Export].
 * - [fill]: `--block`, stretch to the container's width.
 * - [loading]: keeps its colours and takes no clicks at once; after `delay-loading` the leading
 *   icon (or a new one before the text) becomes the turning `busy` glyph. Stays focusable.
 * - [expanded]: the panel this button opens is open (`selected` ground, `accent-text` label).
 *
 * No shortcut parameter: a shortcut shows in the Tooltip that wraps the button and in the menu bar.
 */
@Composable
fun EwmButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: EwmButtonVariant = EwmButtonVariant.Secondary,
    size: EwmButtonSize = EwmButtonSize.Md,
    fill: Boolean = false,
    icon: EwmGlyph? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    expanded: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val metrics = buttonMetrics(size, LocalEwmDensity.current)
    val shape = RoundedCornerShape(metrics.radius)
    val filled = variant != EwmButtonVariant.Text && variant != EwmButtonVariant.TextAccent

    val rest: Color
    val hover: Color
    val pressed: Color
    val ink: Color
    when {
        expanded -> {
            rest = colors.selected; hover = colors.selected; pressed = colors.pressed; ink = colors.accentText
        }
        variant == EwmButtonVariant.Primary -> {
            rest = colors.accent; hover = colors.accentHover; pressed = colors.accentPressed; ink = colors.onAccent
        }
        filled -> {
            rest = colors.field; hover = colors.hover; pressed = colors.pressed
            ink = if (variant == EwmButtonVariant.Danger) colors.danger else colors.ink
        }
        else -> {
            rest = Color.Transparent; hover = colors.hover; pressed = colors.pressed
            ink = if (variant == EwmButtonVariant.TextAccent) colors.accentText else colors.ink
        }
    }
    // Disabled: field ground (text buttons none), ink-3. Busy: its own colours, no hover or press.
    val ground = when {
        !enabled -> if (filled) colors.field else Color.Transparent
        else -> rest
    }
    val content = if (!enabled) colors.ink3 else ink
    val reacts = enabled && !loading
    val indication = remember(shape, hover, pressed, reacts) {
        if (reacts) EwmIndication(shape, hover, pressed) else EwmIndication(shape, Color.Unspecified, Color.Unspecified)
    }

    val showBusy = rememberDelayedBusy(loading)
    val leading: EwmGlyph? = if (showBusy) EwmIcons.Busy else icon
    val padStart = if (leading != null) metrics.padIcon else metrics.pad

    Row(
        modifier
            .then(if (loading) Modifier.semantics { disabled() } else Modifier)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button) {
                if (!loading) onClick()
            }
            .ewmMinimumTarget()
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = metrics.height)
            .then(if (filled) Modifier.widthIn(min = metrics.height * 2) else Modifier)
            .ewmFocusRing(source, shape)
            .background(animateEwmColorAsState(ground).value, shape)
            .indication(source, indication)
            .padding(PaddingValues(start = padStart, end = metrics.pad, top = metrics.padBlock, bottom = metrics.padBlock)),
        horizontalArrangement = Arrangement.spacedBy(metrics.gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val inkNow = animateEwmColorAsState(content).value
        CompositionLocalProvider(LocalEwmContentColor provides inkNow) {
            if (leading != null) {
                if (showBusy) EwmBusyGlyph(metrics.icon) else EwmIcon(leading, metrics.icon, contentDescription = null)
            }
            EwmText(text, style = metrics.style, textAlign = TextAlign.Center, softWrap = true)
        }
    }
}

/** Busy is shown only once [loading] has lasted `delay-loading` (guide 05 "加载"); a wait, so no policy shortens it. */
@Composable
internal fun rememberDelayedBusy(loading: Boolean): Boolean {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            delay(EwmTheme.motion.delayLoading.toLong())
            show = true
        } else {
            show = false
        }
    }
    return loading && show
}

/**
 * The `busy` glyph turning once per `dur-spin`, linear; under Reduced and Off it stands still
 * (guide 05: loops stop on a still frame). Private to the inputs group; the containers group's
 * Progress owns the standalone busy spinner, and the two should share one helper once both exist.
 */
@Composable
internal fun EwmBusyGlyph(size: Dp, modifier: Modifier = Modifier) {
    val policy = LocalMotionPolicy.current
    val angle = if (motionAllowsDecorativeLoop(policy)) {
        val transition = rememberInfiniteTransition(label = "ewm-busy")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                tween(EwmTheme.motion.durSpin, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "ewm-busy-angle",
        ).value
    } else {
        0f
    }
    EwmIcon(EwmIcons.Busy, size, contentDescription = null, modifier = modifier.rotate(angle))
}

private class ButtonMetrics(
    val height: Dp,
    val radius: Dp,
    val pad: Dp,
    val padIcon: Dp,
    val padBlock: Dp,
    val style: androidx.compose.ui.text.TextStyle,
    val icon: Dp,
    val gap: Dp,
)

/** Button page "三档" table, both densities. Icon and gap follow the type style, never the density. */
@Composable
private fun buttonMetrics(size: EwmButtonSize, density: EwmDensity): ButtonMetrics {
    val s = EwmTheme.size
    val sp = EwmTheme.space
    val r = EwmTheme.radius
    val t = EwmTheme.type
    val pointer = density == EwmDensity.Pointer
    val height: Dp
    val radius: Dp
    val pad: Dp
    val padIcon: Dp
    val action: Boolean
    when (size) {
        EwmButtonSize.Lg -> {
            height = if (pointer) s.controlLgPointer else s.controlTouch
            radius = if (pointer) r.radiusMd else r.radiusLg
            pad = sp.space20; padIcon = sp.space16; action = true
        }
        EwmButtonSize.Md -> {
            height = if (pointer) s.controlPointer else s.controlMdTouch
            radius = r.radiusMd
            pad = if (pointer) sp.space12 else sp.space16
            padIcon = if (pointer) sp.space8 else sp.space12
            action = !pointer
        }
        EwmButtonSize.Sm -> {
            height = if (pointer) s.controlSmPointer else s.controlSmTouch
            radius = if (pointer) r.radiusSm else r.radiusMd
            pad = if (pointer) sp.space8 else sp.space12
            padIcon = sp.space8
            action = false
        }
    }
    return ButtonMetrics(
        height = height,
        radius = radius,
        pad = pad,
        padIcon = padIcon,
        // Lg keeps space-8 above and below so a wrapped label still breathes; the others space-4.
        padBlock = if (size == EwmButtonSize.Lg) sp.space8 else sp.space4,
        style = if (action) t.action else t.actionSm,
        icon = if (action) s.iconInlineTouch else s.iconInlinePointer,
        gap = if (action) sp.space8 else sp.space4,
    )
}
