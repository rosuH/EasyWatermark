package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.theme.EwmColors
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy

/**
 * Which state colours replace a control's ground while it is hovered or pressed (guide 01,
 * guide 05 "按下、悬停、焦点"). State colours are opaque replacements, not tints laid over the ground.
 */
enum class EwmStateLayer {
    /** `field`, `surface` or transparent grounds (secondary, text and danger buttons, rows, chips): `hover`, `pressed`. */
    Neutral,

    /** `accent` grounds (primary button, checked switch and checkbox): `accent-hover`, `accent-pressed`. */
    Accent,

    /** Selected or expanded controls: hover and press do not change them. */
    None,
}

/** The hover and pressed grounds of [layer] in [colors]; [Color.Unspecified] means "no change". */
fun EwmStateLayer.hoverColor(colors: EwmColors): Color = when (this) {
    EwmStateLayer.Neutral -> colors.hover
    EwmStateLayer.Accent -> colors.accentHover
    EwmStateLayer.None -> Color.Unspecified
}

fun EwmStateLayer.pressedColor(colors: EwmColors): Color = when (this) {
    EwmStateLayer.Neutral -> colors.pressed
    EwmStateLayer.Accent -> colors.accentPressed
    EwmStateLayer.None -> Color.Unspecified
}

/**
 * ADR-0044-D12: the only press / hover feedback in the kit. While the interaction source reports
 * hover it paints [hover] in [shape], while pressed [pressed], each fading in and out over
 * `dur-fast` with `ease-standard` (instant under [me.rosuh.easywatermark.ui.theme.MotionPolicy.Off]).
 * No ripple, no scale, no travel. Hover only ever comes from a pointer. The gesture modifier that
 * feeds the source carries an [ewmInteractionGuard] right after it, so a touch never leaves the
 * hover or pressed ground behind (this node is given a filtered view of the source and cannot
 * correct it itself).
 *
 * It paints over whatever was drawn before it in the modifier chain and under everything after it,
 * so put the control's resting ground first: `Modifier.clickable(source, indication = null)
 * .ewmInteractionGuard(source) … .background(ground, shape).indication(source, rememberEwmIndication(shape))`.
 */
@Stable
class EwmIndication(
    private val shape: Shape,
    private val hover: Color,
    private val pressed: Color,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        EwmIndicationNode(interactionSource, shape, hover, pressed)

    override fun equals(other: Any?): Boolean = other is EwmIndication &&
        other.shape == shape && other.hover == hover && other.pressed == pressed

    override fun hashCode(): Int = (shape.hashCode() * 31 + hover.hashCode()) * 31 + pressed.hashCode()
}

/** [EwmIndication] with the colours of [layer] in the current colour set. */
@Composable
fun rememberEwmIndication(shape: Shape, layer: EwmStateLayer = EwmStateLayer.Neutral): EwmIndication {
    val colors = EwmTheme.colors
    return remember(shape, layer, colors) {
        EwmIndication(shape, layer.hoverColor(colors), layer.pressedColor(colors))
    }
}

private class EwmIndicationNode(
    private val interactionSource: InteractionSource,
    private val shape: Shape,
    private val hover: Color,
    private val pressed: Color,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val hoverAlpha = Fade()
    private val pressAlpha = Fade()
    private var outline: Outline? = null
    private var outlineSize = Size.Unspecified
    private var outlineDirection: LayoutDirection? = null

    /**
     * One layer's alpha. [target] is recorded synchronously: a quick tap delivers Press and
     * Release back to back, before a launched animation has started, and the Release must still
     * replace the Press (it must not be compared with the animatable's not-yet-updated target).
     */
    private class Fade {
        var alpha = Animatable(0f)
        var target = 0f
        var job: Job? = null

        /** Detached: the scope (and any running fade) is gone; start from rest when reattached. */
        fun reset() {
            alpha = Animatable(0f)
            target = 0f
            job = null
        }
    }

    override fun onAttach() {
        coroutineScope.launch {
            val hovers = mutableListOf<HoverInteraction.Enter>()
            val presses = mutableListOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction: Interaction ->
                when (interaction) {
                    is HoverInteraction.Enter -> hovers += interaction
                    is HoverInteraction.Exit -> hovers -= interaction.enter
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                    else -> return@collect
                }
                fadeTo(hoverAlpha, if (hovers.isEmpty()) 0f else 1f)
                fadeTo(pressAlpha, if (presses.isEmpty()) 0f else 1f)
            }
        }
    }

    override fun onDetach() {
        hoverAlpha.reset()
        pressAlpha.reset()
    }

    private fun fadeTo(fade: Fade, target: Float) {
        if (fade.target == target) return
        fade.target = target
        fade.job?.cancel()
        val spec = ewmTween<Float>(
            currentValueOf(LocalMotionPolicy),
            EwmMotion.Default.durFast,
            EwmMotion.Default.easeStandard,
        )
        val alpha = fade.alpha
        fade.job = coroutineScope.launch {
            alpha.animateTo(target, spec) { invalidateDraw() }
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val h = hoverAlpha.alpha.value
        val p = pressAlpha.alpha.value
        if ((h > 0f && hover.isSpecified) || (p > 0f && pressed.isSpecified)) {
            if (outline == null || outlineSize != size || outlineDirection != layoutDirection) {
                outline = shape.createOutline(size, layoutDirection, this)
                outlineSize = size
                outlineDirection = layoutDirection
            }
            val o = outline!!
            if (h > 0f && hover.isSpecified) drawOutline(o, hover, alpha = h)
            if (p > 0f && pressed.isSpecified) drawOutline(o, pressed, alpha = p)
        }
        drawContent()
    }
}

/**
 * [target] animated over [durationMs] (a duration token, default `dur-fast`) with `ease-standard`,
 * through the motion policy. Guide 05 "从不动画": a colour-set change (dark ↔ light, the Android
 * wallpaper accent) is not an interaction, so it snaps instead of animating.
 */
@Composable
fun animateEwmColorAsState(target: Color, durationMs: Int = EwmTheme.motion.durFast): State<Color> {
    val colorSet = EwmTheme.colors
    val animatable = remember(colorSet) { Animatable(target) }
    val spec = ewmTween<Color>(durationMs)
    LaunchedEffect(animatable, target) { animatable.animateTo(target, spec) }
    return animatable.asState()
}

/**
 * A colour that follows the interaction state, for what [EwmIndication] does not paint (the
 * IconButton glyph goes `ink-2` → `ink` on hover and press). [hovered] and [pressed] default to
 * the state before them; a disabled control shows [rest]. Animated as [animateEwmColorAsState].
 */
@Composable
fun ewmInteractionColor(
    interactionSource: InteractionSource,
    rest: Color,
    hovered: Color = rest,
    pressed: Color = hovered,
    enabled: Boolean = true,
): Color {
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val target = when {
        !enabled -> rest
        isPressed -> pressed
        isHovered -> hovered
        else -> rest
    }
    return animateEwmColorAsState(target).value
}
