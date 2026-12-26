package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_inputs_step_less
import me.rosuh.easywatermark.shared.generated.resources.ewm_inputs_step_more
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource

/** [Plain] for size, opacity, gaps and quality; [Ruler] only for the angle (a tick every 1/24 of the range, a long tick and a number every 1/8). */
enum class EwmSliderVariant { Plain, Ruler }

/**
 * One number on a range (Slider page): label, track, thumb and value in one row. Pressing
 * anywhere on the row-tall track jumps the thumb there and drags; values snap to [step] and arrive
 * every frame through [onValueChange]; [onValueChangeFinished] fires once on release, after each
 * key step, wheel notch and committed entry (write to storage and the undo point there). The
 * thumb and the value show what the slider sent until [value] catches up ([EwmSliderHold]), so a
 * caller that hands the value back late (after a store write or a repaint) never makes them lag.
 *
 * Touch: 48 row, the value as static text. Pointer: 32 row, an [EwmValueField] at the end, wheel
 * steps on the track, and dragging the label left or right steps every 4. Keyboard on the thumb:
 * arrows one step (⇧ ten), PageUp / PageDown ten, Home / End the ends; ← → swap in right-to-left,
 * where the minimum is on the right and the value text stays left to right.
 *
 * While a finger or pointer drags the thumb, a small ring stays on the track where the value was
 * when the drag began (not for a plain tap, keys or programmatic changes), and the drag is pulled
 * onto that value and onto each of [snapPoints] within [EwmSliderSnapRadius] of track: the value
 * lands exactly there and [EwmHapticEvent.Snap] plays once per entry (owner, 2026-12-05: "bar
 * 拖动时展示旧的数值位置，增加关键位置的吸附效果"). A point only pulls once the drag has been
 * [EwmSliderSnapArm] away from it, so the thumb follows the finger from the first frame
 * ([EwmSliderDragSnap]). A tap within reach of a key position lands there, silently, never on the
 * value before it. Keys, label drags, wheel notches and accessibility stay exact. Pass a setting's
 * key positions (its default, the angle's quarters), not its ends.
 *
 * Screen readers: on a long range one swipe moves several steps ([ewmAccessibilitySteps]) and two
 * custom actions move a single one.
 *
 * [unit] follows the number ("°", "%"; null for none), never the label. Opacity is shown 0–100: convert the
 * stored byte before passing it. [labelWidth]: a panel whose widest label is longer than the
 * column gives every row the same width so the tracks still line up. [contentDescription]: the
 * accessible name when the short [label] only makes sense beside its neighbours ("Horizontal").
 */
@Composable
fun EwmSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    step: Float? = 1f,
    snapPoints: List<Float> = emptyList(),
    unit: String? = null,
    variant: EwmSliderVariant = EwmSliderVariant.Plain,
    enabled: Boolean = true,
    labelWidth: Dp? = null,
    contentDescription: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val g = if (pointer) SliderGeometry.Pointer else SliderGeometry.Touch
    val colors = EwmTheme.colors
    val sp = EwmTheme.space
    val row = density.row
    val scale = if (pointer) sp.space12 else sp.space8
    val ruler = variant == EwmSliderVariant.Ruler
    val controlHeight = if (ruler) row + scale else row
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    // The callbacks below reach handlers that outlive this composition (and the Compose compiler
    // may memoize a function reference without its captures), so they read step and range here.
    val currentStep by rememberUpdatedState(step)
    val currentRange by rememberUpdatedState(valueRange)
    var dragging by remember { mutableStateOf(false) }
    // The thumb, the readout and the next step follow what the slider sent, not the caller's
    // value, until that comes back (see EwmSliderHold).
    val hold = remember { EwmSliderHold() }
    val callerOnGrid = ewmSnapValue(value, valueRange, step)
    val holdOver = hold.isOver(callerOnGrid, dragging)
    SideEffect { if (holdOver) hold.drop() }
    val shown = if (holdOver) value else hold.held ?: value
    // The last value sent: several steps can land before the caller's new value comes back (key
    // repeat, a fast label drag), so steps count from here rather than from the stale [value].
    val latest = remember { floatArrayOf(shown) }
    SideEffect { latest[0] = shown }
    val currentCallerOnGrid by rememberUpdatedState(callerOnGrid)
    fun emit(next: Float) {
        if (next != latest[0]) {
            latest[0] = next
            hold.send(next, currentCallerOnGrid)
            change(next)
        }
    }
    // A caller that settles on another value (clamps, rejects) gets its own value back shortly
    // after the gesture, whatever the trail says.
    LaunchedEffect(hold.held, dragging) {
        if (hold.held != null && !dragging) {
            delay(EwmSliderHoldTimeoutMs)
            hold.drop()
        }
    }
    fun stepBy(units: Int) {
        emit(ewmStepValue(latest[0], currentRange, currentStep, units))
        finished?.invoke()
    }
    val valueText = ewmFormatValue(shown, step) + unit.orEmpty()
    val name = contentDescription ?: label

    Row(
        modifier.heightIn(min = controlHeight),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) sp.space8 else sp.space12),
        verticalAlignment = if (ruler) Alignment.Top else Alignment.CenterVertically,
    ) {
        SliderLabel(
            label = label,
            width = labelWidth ?: g.labelColumn,
            enabled = enabled,
            draggable = pointer,
            rtl = rtl,
            onStep = { units -> emit(ewmStepValue(latest[0], currentRange, currentStep, units)) },
            onStepsDone = { finished?.invoke() },
        )
        SliderControl(
            name = name,
            value = shown,
            valueText = valueText,
            range = valueRange,
            step = step,
            snapPoints = snapPoints,
            ruler = ruler,
            g = g,
            height = controlHeight,
            row = row,
            enabled = enabled,
            dragging = dragging,
            rtl = rtl,
            pointer = pointer,
            source = source,
            onDragging = { dragging = it },
            onDragValue = ::emit,
            onFinished = { finished?.invoke() },
            onStep = ::stepBy,
            modifier = Modifier.weight(1f),
        )
        if (pointer) {
            // The field is 28 high in the 32 row: centred on the row's first line, also in the ruler.
            Box(Modifier.height(row), contentAlignment = Alignment.Center) {
                EwmValueField(
                    value = shown,
                    onCommit = { v ->
                        emit(v)
                        finished?.invoke()
                    },
                    contentDescription = name,
                    valueRange = valueRange,
                    step = step,
                    unit = unit?.ifEmpty { null },
                    enabled = enabled,
                    highlighted = dragging,
                )
            }
        } else {
            val ink = animateEwmColorAsState(
                when {
                    !enabled -> colors.ink3
                    dragging -> colors.accentText
                    else -> colors.ink
                },
                EwmTheme.motion.durQuick,
            ).value
            // "315°" reads left to right inside a mirrored row.
            val valueStyle = EwmTheme.type.value.merge(TextStyle(textDirection = TextDirection.Ltr))
            Box(
                Modifier.width(rememberTouchValueColumn(valueStyle)).height(row).clearAndSetSemantics {},
                contentAlignment = Alignment.CenterEnd,
            ) {
                EwmText(
                    valueText,
                    style = valueStyle,
                    color = ink,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * The Touch value column: the spec's 48, or four digits of [style] ("100%", "315°") and `space-4` of
 * air before them once a large font scale makes those wider. Always the same four digits, not the row's own value, so the tracks of
 * a panel stay aligned and still while a value changes.
 */
@Composable
private fun rememberTouchValueColumn(style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val air = EwmTheme.space.space4
    return remember(style, density, measurer, air) {
        val digits = measurer.measure("0000", style, softWrap = false, maxLines = 1).size.width
        maxOf(SliderGeometry.Touch.valueColumn, with(density) { digits.toDp() } + air)
    }
}

/** What callers of [EwmSlider] may read about its fixed geometry. */
object EwmSliderDefaults {
    /**
     * The slider's own label column (Slider page "私有几何", `--ewm-slider-label`: 64 Touch, 56
     * Pointer). A panel whose widest label is longer passes that width as every row's `labelWidth`
     * so the tracks still line up.
     */
    fun labelColumn(density: EwmDensity): Dp =
        if (density == EwmDensity.Pointer) SliderGeometry.Pointer.labelColumn else SliderGeometry.Touch.labelColumn
}

/**
 * Slider page "私有几何": geometry only this component has, fixed by the spec (`--ewm-slider-*`),
 * not design tokens. Touch, then Pointer.
 */
private class SliderGeometry(
    val track: Dp,
    val thumb: Dp,
    val thumbDrag: Dp,
    val ring: Dp,
    val halo: Dp,
    val labelColumn: Dp,
    val valueColumn: Dp,
    val tick: Dp,
    val tickMajor: Dp,
    /** Pointer: one label-drag step per this distance ("每 4 px 一步"). */
    val labelDragStep: Dp,
    /**
     * The drag-origin ring (owner, 2026-12-05; not on the Slider page): half the resting thumb,
     * so it reads as a quiet mark that the dragged thumb covers when it comes back.
     */
    val origin: Dp,
    val originStroke: Dp,
) {
    companion object {
        val Touch = SliderGeometry(2.dp, 16.dp, 24.dp, 3.dp, 8.dp, 64.dp, 48.dp, 4.dp, 8.dp, 4.dp, 8.dp, 1.5.dp)
        val Pointer = SliderGeometry(2.dp, 12.dp, 16.dp, 2.dp, 6.dp, 56.dp, 48.dp, 3.dp, 6.dp, 4.dp, 6.dp, 1.5.dp)
    }
}

/**
 * How far along the track (each side) a drag is pulled onto a key position (see [EwmSlider]): a
 * track distance, not a value delta, so 0–360 and 1–100 feel the same. 4, not the first 6: on a
 * phone's ~230 track 6 held ±2.6 units of 1–100 and ±9° of the angle, so 12–16 around size 14 and
 * most of each quarter could not be reached by a drag (owner, 2026-12-06: "很卡"); 4 still catches
 * a finger aiming at the point.
 */
internal val EwmSliderSnapRadius = 4.dp

/**
 * How far along the track a drag must have been from a key position, or from the value it started
 * from, before coming back catches it (see [EwmSliderDragSnap]), at the least. A touch drag uses
 * the platform's touch slop plus [EwmSliderSnapRadius] when that is wider, so the correction right
 * after a touch claims the drag, next to where the finger went down, is never pulled back to the
 * start or to a key the slider rested on.
 */
internal val EwmSliderSnapArm = 12.dp

/**
 * What an [EwmSlider] shows while its caller's value trails the values it sends (owner,
 * 2026-12-06: Size / Angle sweeps "掉帧" on iPhone). A host may write the config and repaint the
 * preview before the new value comes back (iOS: one store write and one overlay paint at a time,
 * newest wins), so a thumb bound to the caller's value moves in jumps at that pace, however
 * smooth the finger. [held] is the value last sent; the thumb, the readout and the next step show
 * it in place of the caller's value. It is kept for the whole drag, then dropped once the caller's
 * value (on the slider's value grid) comes back to it, or turns to a value this hold never had
 * (someone else changed it: an undo, a template), or after [EwmSliderHoldTimeoutMs] (a caller
 * that clamps or rejects the value).
 */
internal class EwmSliderHold {
    var held: Float? by mutableStateOf(null)
        private set

    /** The caller's value when the hold began, and every value sent since: the echoes to wait out. */
    private val trail = HashSet<Float>()

    /** [sent] is now shown; [callerOnGrid] is the caller's value (on the grid) right now. */
    fun send(sent: Float, callerOnGrid: Float) {
        if (held == null) {
            trail.clear()
            trail += callerOnGrid
        }
        trail += sent
        held = sent
    }

    /** True when a hold should give way to the caller's [callerOnGrid] (never during a drag). */
    fun isOver(callerOnGrid: Float, dragging: Boolean): Boolean {
        val h = held ?: return false
        return !dragging && (callerOnGrid == h || callerOnGrid !in trail)
    }

    fun drop() {
        held = null
        trail.clear()
    }
}

/** See [EwmSliderHold]: well past a slow host's write and paint, short of a noticeable stale value. */
internal const val EwmSliderHoldTimeoutMs = 1_000L

/** Test tag of the drag-origin ring [EwmSlider] shows while a drag has moved the value. */
internal const val EwmSliderOriginTag = "ewm-slider-origin"

@Composable
private fun SliderLabel(
    label: String,
    width: Dp,
    enabled: Boolean,
    draggable: Boolean,
    rtl: Boolean,
    onStep: (Int) -> Unit,
    onStepsDone: () -> Unit,
) {
    val colors = EwmTheme.colors
    val stepPx = with(LocalDensity.current) { SliderGeometry.Pointer.labelDragStep.toPx() }
    var accumulated by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta ->
        accumulated += if (rtl) -delta else delta
        while (accumulated >= stepPx) {
            onStep(1); accumulated -= stepPx
        }
        while (accumulated <= -stepPx) {
            onStep(-1); accumulated += stepPx
        }
    }
    Box(
        Modifier
            .width(width)
            .heightIn(min = LocalEwmDensity.current.row)
            // The control carries the name; the label text is not read twice.
            .clearAndSetSemantics {}
            .then(
                if (draggable) {
                    Modifier.draggable(
                        dragState,
                        Orientation.Horizontal,
                        enabled = enabled,
                        onDragStarted = { accumulated = 0f },
                        onDragStopped = { onStepsDone() },
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        EwmText(
            label,
            style = if (draggable) EwmTheme.type.labelSm else EwmTheme.type.label,
            color = if (enabled) colors.ink2 else colors.ink3,
        )
    }
}

@Composable
private fun SliderControl(
    name: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    step: Float?,
    snapPoints: List<Float>,
    ruler: Boolean,
    g: SliderGeometry,
    height: Dp,
    row: Dp,
    enabled: Boolean,
    dragging: Boolean,
    rtl: Boolean,
    pointer: Boolean,
    source: MutableInteractionSource,
    onDragging: (Boolean) -> Unit,
    onDragValue: (Float) -> Unit,
    onFinished: () -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier,
) {
    val colors = EwmTheme.colors
    val sp = EwmTheme.space
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(0f) }
    // The pointer handlers outlive a composition: they read everything that can change through
    // these, never a captured parameter (a new step or range must reach the wheel and the drag).
    val currentRange by rememberUpdatedState(range)
    val currentStep by rememberUpdatedState(step)
    val currentRtl by rememberUpdatedState(rtl)
    val currentValue by rememberUpdatedState(value)
    val dragValue by rememberUpdatedState(onDragValue)
    val finish by rememberUpdatedState(onFinished)
    val setDragging by rememberUpdatedState(onDragging)
    val stepByUnits by rememberUpdatedState(onStep)
    val currentSnapPoints by rememberUpdatedState(snapPoints)
    val currentHaptics by rememberUpdatedState(currentEwmHaptics())
    // The drag-origin ring: shown while a drag that has travelled lasts, at the value it began from
    // (kept after the drag so the ring fades out where it was).
    var originActive by remember { mutableStateOf(false) }
    var originValue by remember { mutableFloatStateOf(value) }
    // The raw value under x (from the left edge), before any snapping; right-to-left puts the
    // minimum on the right.
    fun rawAtX(x: Float): Float {
        val r = currentRange
        val rangeSpan = (r.endInclusive - r.start).takeIf { it > 0f } ?: 1f
        val fromMin = if (currentRtl) widthPx - x else x
        val f = if (widthPx > 0f) (fromMin / widthPx).coerceIn(0f, 1f) else 0f
        return r.start + f * rangeSpan
    }
    // [EwmSliderSnapRadius] of track as a value distance on the current range.
    fun snapRadius(radiusPx: Float): Float {
        val r = currentRange
        val rangeSpan = abs(r.endInclusive - r.start)
        return if (widthPx > 0f) radiusPx / widthPx * rangeSpan else 0f
    }
    val hovered by source.collectIsHoveredAsState()

    val trackColor = if (enabled) colors.lineStrong else colors.ink3
    val fillColor = if (enabled) colors.ink else colors.ink3
    val tickColor = colors.rulerTick
    val markStyle = EwmTheme.type.valueSm.merge(TextStyle(color = if (enabled) colors.ink2 else colors.ink3))
    val measurer = rememberTextMeasurer()
    val marks = remember(ruler, range, markStyle, measurer) {
        if (!ruler) emptyList() else (0..8).map { i ->
            measurer.measure(ewmFormatValue(range.start + span * i / 8f, 1f), markStyle)
        }
    }
    val markGap = sp.space8
    val trackTopGap = sp.space4

    val policy = LocalMotionPolicy.current
    val thumbTarget = if (dragging && enabled) g.thumbDrag else g.thumb
    val thumbSize by animateDpAsState(
        thumbTarget,
        if (motionAllowsTravel(policy)) ewmTween(EwmTheme.motion.durFast) else snap(),
        label = "ewm-slider-thumb",
    )
    val thumbInk = animateEwmColorAsState(
        when {
            !enabled -> colors.ink3
            dragging -> colors.accent
            else -> colors.ink
        },
    ).value
    val ringColor = colors.surface
    val haloColor = colors.hover
    val showHalo = hovered && enabled && pointer
    val stepMore = stringResource(Res.string.ewm_inputs_step_more)
    val stepLess = stringResource(Res.string.ewm_inputs_step_less)

    Box(
        modifier
            .height(height)
            .widthIn(min = LocalEwmDensity.current.target)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics {
                contentDescription = name
                stateDescription = valueText
                progressBarRangeInfo =
                    ProgressBarRangeInfo(value.coerceIn(range.start, range.endInclusive), range, ewmAccessibilitySteps(range, step))
                if (enabled) {
                    setProgress { target ->
                        onDragValue(ewmSnapValue(target, range, step)); onFinished(); true
                    }
                    if (ewmAccessibilitySwipeIsCoarse(range, step)) {
                        customActions = listOf(
                            CustomAccessibilityAction(stepMore) { onStep(1); true },
                            CustomAccessibilityAction(stepLess) { onStep(-1); true },
                        )
                    }
                } else {
                    disabled()
                }
            }
            .hoverable(source, enabled)
            .focusable(enabled, source)
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val big = 10
                val units = when (event.key) {
                    Key.DirectionRight -> if (rtl) -1 else 1
                    Key.DirectionLeft -> if (rtl) 1 else -1
                    Key.DirectionUp -> 1
                    Key.DirectionDown -> -1
                    Key.PageUp -> big
                    Key.PageDown -> -big
                    Key.MoveHome -> {
                        onDragValue(range.start); onFinished(); return@onKeyEvent true
                    }
                    Key.MoveEnd -> {
                        onDragValue(range.endInclusive); onFinished(); return@onKeyEvent true
                    }
                    else -> return@onKeyEvent false
                }
                val arrows = event.key == Key.DirectionRight || event.key == Key.DirectionLeft ||
                    event.key == Key.DirectionUp || event.key == Key.DirectionDown
                onStep(if (arrows && event.isShiftPressed) units * big else units)
                true
            }
            .then(
                if (pointer) {
                    Modifier.pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type != PointerEventType.Scroll) continue
                                val delta = event.changes.firstOrNull()?.scrollDelta ?: continue
                                // Wheel up (negative y) or right raises the value; one notch, one step.
                                val units = when {
                                    delta.y < 0f -> 1
                                    delta.y > 0f -> -1
                                    delta.x > 0f -> 1
                                    delta.x < 0f -> -1
                                    else -> 0
                                }
                                if (units != 0) {
                                    stepByUnits(units)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                },
            )
            .pointerInput(enabled, pointer) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val startValue = currentValue
                    val radiusPx = EwmSliderSnapRadius.toPx()
                    val armPx = if (pointer) {
                        EwmSliderSnapArm.toPx()
                    } else {
                        maxOf(EwmSliderSnapArm.toPx(), viewConfiguration.touchSlop + radiusPx)
                    }
                    // A tap (and a pointer press) lands on a caller's key position within reach,
                    // silently; never back on the value it started from.
                    fun tapTo(x: Float) {
                        dragValue(ewmDragValue(rawAtX(x), currentRange, currentStep, currentSnapPoints, snapRadius(radiusPx)))
                    }
                    // A drag catches only points it has been away from (see EwmSliderDragSnap), so
                    // it is never held where it began. The press arms it and catches nothing.
                    val snap = EwmSliderDragSnap(currentSnapPoints, startValue)
                    fun dragTo(x: Float, haptic: Boolean): Float =
                        snap.moveTo(rawAtX(x), currentRange, currentStep, snapRadius(radiusPx), snapRadius(armPx)).also {
                            if (haptic && snap.entered) currentHaptics.perform(EwmHapticEvent.Snap)
                        }
                    dragTo(down.position.x, haptic = false)
                    val first: PointerInputChange
                    if (pointer) {
                        // Pointer: the press itself jumps the thumb there and starts the drag.
                        down.consume()
                        first = down
                    } else {
                        // Touch: nothing changes until the intent is known. A release within the
                        // touch slop is a tap (the thumb jumps there); a horizontal move past it
                        // claims the drag; a vertical one belongs to the scrolling panel around us.
                        val slop = viewConfiguration.touchSlop
                        var claimed: PointerInputChange? = null
                        while (claimed == null) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                ?: return@awaitEachGesture
                            if (change.isConsumed) return@awaitEachGesture
                            if (change.changedToUp()) {
                                change.consume()
                                tapTo(change.position.x)
                                finish()
                                return@awaitEachGesture
                            }
                            val moved = change.position - down.position
                            if (abs(moved.y) > slop && abs(moved.y) >= abs(moved.x)) return@awaitEachGesture
                            if (abs(moved.x) > slop) {
                                change.consume()
                                claimed = change
                            }
                        }
                        first = claimed
                    }
                    // From here the drag is ours. Finishing commits; a cancelled gesture (the system
                    // took the pointer, the handler was reset) puts the value back and commits nothing.
                    var completed = false
                    // Touch claimed the drag by moving past the slop; a pointer press has not
                    // moved yet (a click that only jumps the thumb shows no origin ring).
                    var travelled = !pointer
                    setDragging(true)
                    try {
                        originValue = startValue
                        originActive = travelled
                        // The first frame follows the finger: a touch claim is a drag frame (a
                        // point it lands on is not an entry: no haptic), a pointer press a tap.
                        if (pointer) tapTo(first.position.x) else dragValue(dragTo(first.position.x, haptic = false))
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                // A real release arrives unconsumed; a cancel arrives as a release
                                // someone already consumed (foundation's horizontalDrag would call
                                // that a normal end, hence this loop).
                                completed = !change.isConsumed
                                break
                            }
                            if (change.isConsumed) break
                            change.consume()
                            if (!travelled && change.position != down.position) {
                                travelled = true
                                originActive = true
                            }
                            dragValue(dragTo(change.position.x, haptic = true))
                        }
                    } finally {
                        originActive = false
                        setDragging(false)
                        if (completed) finish() else dragValue(startValue)
                    }
                }
            }
            .drawBehind {
                val w = size.width
                val y = row.toPx() / 2f
                val track = g.track.toPx()
                val pos = if (rtl) w * (1f - fraction) else w * fraction
                val corner = CornerRadius(track / 2f)
                drawRoundRect(trackColor, Offset(0f, y - track / 2f), Size(w, track), corner)
                val fillLeft = if (rtl) pos else 0f
                val fillWidth = if (rtl) w - pos else pos
                if (fillWidth > 0f) drawRoundRect(fillColor, Offset(fillLeft, y - track / 2f), Size(fillWidth, track), corner)
                if (ruler) {
                    val tickTop = y + trackTopGap.toPx() + track
                    val hair = EwmHairlineWidth.toPx() // ruler ticks: `repeating-linear-gradient … 0 1px`
                    for (i in 0..24) {
                        val f = i / 24f
                        val x = (if (rtl) w * (1f - f) else w * f).coerceIn(0f, w - hair)
                        val len = if (i % 3 == 0) g.tickMajor.toPx() else g.tick.toPx()
                        drawRect(tickColor, Offset(x, tickTop), Size(hair, len))
                    }
                    // Nine numbers when each fits with space-8 beside it, else every other (0, 90, 180, 270,
                    // 360); at a large font scale those would run together too: the ends and the middle.
                    val widest = marks.maxOfOrNull { it.size.width } ?: 0
                    val every = when {
                        w / 8f >= widest + markGap.toPx() -> 1
                        w / 4f >= widest + markGap.toPx() / 2f -> 2
                        else -> 4
                    }
                    val markTop = tickTop + g.tickMajor.toPx()
                    marks.forEachIndexed { i, layout ->
                        if (i % every != 0) return@forEachIndexed
                        val f = i / 8f
                        val x = if (rtl) w * (1f - f) else w * f
                        drawText(layout, topLeft = Offset(x - layout.size.width / 2f, markTop))
                    }
                }
            },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        // The drag-origin ring, under the thumb: the track's own neutral ink around a surface hole.
        val originShown = originActive && enabled && originValue != value
        val originAlpha by animateFloatAsState(
            if (originShown) 1f else 0f,
            if (motionAllowsTravel(policy)) ewmTween(EwmTheme.motion.durFast) else snap(),
            label = "ewm-slider-origin",
        )
        if (originShown || originAlpha > 0f) {
            val originFraction = ((originValue - range.start) / span).coerceIn(0f, 1f)
            Box(
                Modifier
                    .absoluteOffset {
                        val s = g.origin.roundToPx()
                        val pos = if (rtl) widthPx * (1f - originFraction) else widthPx * originFraction
                        IntOffset((pos - s / 2f).roundToInt(), (row.toPx() / 2f - s / 2f).roundToInt())
                    }
                    .size(g.origin)
                    .testTag(EwmSliderOriginTag)
                    .graphicsLayer { alpha = originAlpha }
                    .drawBehind {
                        val stroke = g.originStroke.toPx()
                        val r = size.minDimension / 2f
                        drawCircle(ringColor, r)
                        drawCircle(trackColor, r - stroke / 2f, style = Stroke(stroke))
                    },
            )
        }
        // The thumb: its own box so the keyboard focus ring can circle it.
        val shape = RoundedCornerShape(EwmTheme.radius.radiusFull)
        Box(
            Modifier
                .absoluteOffset {
                    val s = thumbSize.roundToPx()
                    val pos = if (rtl) widthPx * (1f - fraction) else widthPx * fraction
                    IntOffset((pos - s / 2f).roundToInt(), (row.toPx() / 2f - s / 2f).roundToInt())
                }
                .size(thumbSize)
                .ewmFocusRing(source, shape)
                .drawBehind {
                    val r = size.minDimension / 2f
                    if (showHalo) drawCircle(haloColor, r + g.halo.toPx())
                    drawCircle(ringColor, r + g.ring.toPx())
                    drawCircle(thumbInk, r)
                },
        )
    }
}
