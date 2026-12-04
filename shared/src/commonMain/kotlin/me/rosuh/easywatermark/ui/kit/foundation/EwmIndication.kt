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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
 *
 * A control with a selected state gives it the selection too ([rememberEwmSelectableIndication]):
 * it then also paints [selectedColor] while [selected] holds, over the hover and press grounds,
 * fading over `dur-quick`. One node owns the whole ground, so a tap hands the pressed ground to the
 * selected one without going back towards rest: while the selected ground comes in, the press and
 * hover under it stay as they are, and a press released on an unselected control stays painted
 * until the selection it made arrives (at most [SelectionHoldMs]; the editor's choices go through
 * the session first). A selected control does not change on hover or press.
 */
@Stable
class EwmIndication(
    private val shape: Shape,
    private val hover: Color,
    private val pressed: Color,
    private val selectedColor: Color = Color.Unspecified,
    private val selected: State<Boolean>? = null,
    private val holdOnRelease: Boolean = true,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        EwmIndicationNode(interactionSource, shape, hover, pressed, selectedColor, selected, holdOnRelease)

    override fun equals(other: Any?): Boolean = other is EwmIndication &&
        other.shape == shape && other.hover == hover && other.pressed == pressed &&
        other.selectedColor == selectedColor && other.selected === selected && other.holdOnRelease == holdOnRelease

    override fun hashCode(): Int =
        ((((shape.hashCode() * 31 + hover.hashCode()) * 31 + pressed.hashCode()) * 31 + selectedColor.hashCode()) * 31 +
            (selected?.hashCode() ?: 0)) * 31 + holdOnRelease.hashCode()
}

/** [EwmIndication] with the colours of [layer] in the current colour set. */
@Composable
fun rememberEwmIndication(shape: Shape, layer: EwmStateLayer = EwmStateLayer.Neutral): EwmIndication {
    val colors = EwmTheme.colors
    return remember(shape, layer, colors) {
        EwmIndication(shape, layer.hoverColor(colors), layer.pressedColor(colors))
    }
}

/**
 * [EwmIndication] for a control that can be selected (segments, tool tabs, chips, swatches, list
 * rows, tiles, cells): the hover and press grounds of [layer] and, while [selected], the
 * [selectedColor] ground (`selected` by default), all painted by one node. Use it in place of a
 * separate `background(selected ground)`: `….background(restGround, shape)
 * .indication(source, rememberEwmSelectableIndication(shape, selected))`. [layer] is
 * [EwmStateLayer.None] only when the control cannot be used (disabled); a selected control already
 * ignores hover and press.
 *
 * The factory stays the same object while [selected] changes, so the node (and the ground it is
 * fading) survives the change: a new node would start from no ground at all.
 *
 * [holdOnRelease] false: a click is not expected to select the control (an IconButton that only
 * shows `selected` while its menu is open), so a released press lets go at once.
 */
@Composable
fun rememberEwmSelectableIndication(
    shape: Shape,
    selected: Boolean,
    layer: EwmStateLayer = EwmStateLayer.Neutral,
    selectedColor: Color = EwmTheme.colors.selected,
    holdOnRelease: Boolean = true,
): EwmIndication {
    val colors = EwmTheme.colors
    val state = rememberUpdatedState(selected)
    return remember(shape, layer, colors, selectedColor, state, holdOnRelease) {
        EwmIndication(shape, layer.hoverColor(colors), layer.pressedColor(colors), selectedColor, state, holdOnRelease)
    }
}

/**
 * How long a press released on an unselected control keeps its ground while the selection it made
 * is on its way (the editor's choices go through the session and DataStore before the control hears
 * of them). A tap the host does not take lets go after this. Not a motion token: a wait, not an
 * animation, and no motion policy shortens it.
 */
internal const val SelectionHoldMs = 400L

private class EwmIndicationNode(
    private val interactionSource: InteractionSource,
    private val shape: Shape,
    private val hover: Color,
    private val pressed: Color,
    private val selectedColor: Color,
    private val selected: State<Boolean>?,
    private val holdOnRelease: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val hoverAlpha = Fade()
    private val pressAlpha = Fade()
    private val selectedAlpha = Fade()
    private var outline: Outline? = null
    private var outlineSize = Size.Unspecified
    private var outlineDirection: LayoutDirection? = null

    private val selectable: Boolean get() = selected != null && selectedColor.isSpecified
    private val hovers = mutableListOf<HoverInteraction.Enter>()
    private val presses = mutableListOf<PressInteraction.Press>()

    /** A released press kept painted until its selection arrives (see [SelectionHoldMs]). */
    private var holding: Job? = null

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
        fun reset() = snapTo(0f)

        fun snapTo(value: Float) {
            job?.cancel()
            job = null
            alpha = Animatable(value)
            target = value
        }

        /** Stays where it is now. */
        fun freeze() {
            job?.cancel()
            job = null
            target = alpha.value
        }

        /** At [value] with nothing left to animate. */
        fun settledAt(value: Float): Boolean = target == value && alpha.value == value && !alpha.isRunning
    }

    override fun onAttach() {
        if (selectable && selected!!.value) selectedAlpha.snapTo(1f)
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction: Interaction ->
                when (interaction) {
                    is HoverInteraction.Enter -> hovers += interaction
                    is HoverInteraction.Exit -> hovers -= interaction.enter
                    is PressInteraction.Press -> {
                        presses += interaction
                        endHold()
                    }
                    is PressInteraction.Release -> {
                        presses -= interaction.press
                        // A click: the selection it made may already be here, or on its way.
                        if (selectable && presses.isEmpty()) {
                            if (selected!!.value) onSelected(true) else if (holdOnRelease) hold()
                        }
                    }
                    is PressInteraction.Cancel -> presses -= interaction.press
                    else -> return@collect
                }
                update()
            }
        }
        if (selectable) {
            coroutineScope.launch { snapshotFlow { selected!!.value }.collect { onSelected(it) } }
        }
    }

    override fun onDetach() {
        hoverAlpha.reset()
        pressAlpha.reset()
        selectedAlpha.reset()
        hovers.clear()
        presses.clear()
        holding = null
    }

    private val hoverWanted: Float get() = if (hovers.isEmpty()) 0f else 1f
    private val pressWanted: Float get() = if (presses.isEmpty() && holding == null) 0f else 1f

    private fun hold() {
        holding?.cancel()
        holding = coroutineScope.launch {
            delay(SelectionHoldMs)
            holding = null
            update()
        }
    }

    private fun endHold() {
        holding?.cancel()
        holding = null
    }

    private fun onSelected(on: Boolean) {
        if (on) endHold()
        val target = if (on) 1f else 0f
        if (selectedAlpha.target != target) {
            // The selected ground comes in over the hover and press grounds as they are now: none
            // of them fades out underneath it (which would show the rest ground through it).
            if (on) {
                hoverAlpha.freeze()
                pressAlpha.freeze()
            }
            fadeTo(selectedAlpha, target, EwmMotion.Default.durQuick) { update() }
        }
        update()
    }

    /** Brings hover and press to what the source reports, unless the selected ground holds them. */
    private fun update() {
        if (selectedAlpha.target == 1f) {
            // Selected: hover and press change nothing. Once the selected ground covers them
            // completely they catch up, unseen, so a later deselection shows the right state.
            if (selectedAlpha.settledAt(1f)) {
                if (!hoverAlpha.settledAt(hoverWanted)) hoverAlpha.snapTo(hoverWanted)
                if (!pressAlpha.settledAt(pressWanted)) pressAlpha.snapTo(pressWanted)
                invalidateDraw()
            }
            return
        }
        fadeTo(hoverAlpha, hoverWanted, EwmMotion.Default.durFast)
        fadeTo(pressAlpha, pressWanted, EwmMotion.Default.durFast)
    }

    private fun fadeTo(fade: Fade, target: Float, durationMs: Int, onEnd: (() -> Unit)? = null) {
        if (fade.target == target) return
        fade.target = target
        fade.job?.cancel()
        val spec = ewmTween<Float>(
            currentValueOf(LocalMotionPolicy),
            durationMs,
            EwmMotion.Default.easeStandard,
        )
        val alpha = fade.alpha
        fade.job = coroutineScope.launch {
            alpha.animateTo(target, spec) { invalidateDraw() }
            invalidateDraw()
            onEnd?.invoke()
        }
    }

    override fun ContentDrawScope.draw() {
        val h = if (hover.isSpecified) hoverAlpha.alpha.value else 0f
        val p = if (pressed.isSpecified) pressAlpha.alpha.value else 0f
        val s = if (selectedColor.isSpecified) selectedAlpha.alpha.value else 0f
        if (h > 0f || p > 0f || s > 0f) {
            if (outline == null || outlineSize != size || outlineDirection != layoutDirection) {
                outline = shape.createOutline(size, layoutDirection, this)
                outlineSize = size
                outlineDirection = layoutDirection
            }
            val o = outline!!
            if (h > 0f) drawOutline(o, hover, alpha = h)
            if (p > 0f) drawOutline(o, pressed, alpha = p)
            if (s > 0f) drawOutline(o, selectedColor, alpha = s)
        }
        drawContent()
    }
}

/**
 * [target] animated over [durationMs] (a duration token, default `dur-fast`) with `ease-standard`,
 * through the motion policy. Guide 05 "从不动画": a colour-set change (dark ↔ light, the Android
 * wallpaper accent) is not an interaction, so it snaps instead of animating.
 *
 * A change to or from a fully transparent colour fades only the alpha of the other end. Compose
 * interpolates colour and alpha apart, so `Color.Transparent` (transparent black) at one end would
 * pass through a translucent dark grey, darker than whatever lies under it: a selected ground
 * fading in or out over a lighter track would dip below the track and come back up (a flash).
 */
@Composable
fun animateEwmColorAsState(target: Color, durationMs: Int = EwmTheme.motion.durFast): State<Color> {
    val colorSet = EwmTheme.colors
    val animatable = remember(colorSet) { Animatable(target) }
    val spec = ewmTween<Color>(durationMs)
    LaunchedEffect(animatable, target) {
        val from = animatable.value
        when {
            target.alpha == 0f && from.alpha > 0f -> {
                animatable.animateTo(from.copy(alpha = 0f), spec)
                animatable.snapTo(target)
            }
            from.alpha == 0f && target.alpha > 0f -> {
                animatable.snapTo(target.copy(alpha = 0f))
                animatable.animateTo(target, spec)
            }
            else -> animatable.animateTo(target, spec)
        }
    }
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

/**
 * The ink (label, glyph) of a control painted by [rememberEwmSelectableIndication], as one
 * animated colour so a switch never jumps or dips: [selectedColor] while [selected]; [active] while
 * hovered or pressed, and after a release on an unselected control until its selection arrives (the
 * ground's [SelectionHoldMs] hold), so the ink does not go back to [rest] between the press and the
 * selection; [rest] otherwise; [disabledColor] when not [enabled]. Selection changes take
 * `dur-quick`, hover and press `dur-fast`. [holdOnRelease] as for [rememberEwmSelectableIndication].
 */
@Composable
fun ewmSelectableColor(
    interactionSource: InteractionSource,
    selected: Boolean,
    rest: Color,
    active: Color,
    selectedColor: Color,
    enabled: Boolean = true,
    disabledColor: Color = rest,
    holdOnRelease: Boolean = true,
): Color {
    val state = remember(interactionSource) { SelectableInteractions() }
    val isSelected = rememberUpdatedState(selected)
    val hold = rememberUpdatedState(holdOnRelease)
    LaunchedEffect(state, interactionSource) { state.follow(interactionSource, isSelected, hold) }
    LaunchedEffect(state, selected) { if (selected) state.endHold() }
    val motion = EwmTheme.motion
    val target = when {
        !enabled -> disabledColor
        selected -> selectedColor
        state.pressed || state.holding || state.hovered -> active
        else -> rest
    }
    return animateEwmColorAsState(target, if (selected || !enabled) motion.durQuick else motion.durFast).value
}

/** Hover, press and the post-release hold of one source, from one collector (so they agree on every frame). */
@Stable
private class SelectableInteractions {
    var hovered by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    var holding by mutableStateOf(false)
    private var hold: Job? = null

    fun endHold() {
        hold?.cancel()
        hold = null
        holding = false
    }

    suspend fun follow(source: InteractionSource, selected: State<Boolean>, holdOnRelease: State<Boolean>) = coroutineScope {
        val hovers = mutableListOf<HoverInteraction.Enter>()
        val presses = mutableListOf<PressInteraction.Press>()
        source.interactions.collect { interaction: Interaction ->
            when (interaction) {
                is HoverInteraction.Enter -> hovers += interaction
                is HoverInteraction.Exit -> hovers -= interaction.enter
                is PressInteraction.Press -> {
                    presses += interaction
                    endHold()
                }
                is PressInteraction.Release -> {
                    presses -= interaction.press
                    if (presses.isEmpty() && !selected.value && holdOnRelease.value) {
                        endHold()
                        holding = true
                        hold = launch {
                            delay(SelectionHoldMs)
                            holding = false
                        }
                    }
                }
                is PressInteraction.Cancel -> presses -= interaction.press
                else -> return@collect
            }
            hovered = hovers.isNotEmpty()
            pressed = presses.isNotEmpty()
        }
    }
}
