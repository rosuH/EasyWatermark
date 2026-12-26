package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_brightness_less
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_brightness_more
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_field
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_field_value
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_hue
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_hue_value
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_saturation_less
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_picker_saturation_more
import me.rosuh.easywatermark.shared.generated.resources.ewm_inputs_step_less
import me.rosuh.easywatermark.shared.generated.resources.ewm_inputs_step_more
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource

/** Where [EwmColorPicker] sits, which decides its arrangement (the ColorPicker page, "变体与尺寸"). */
enum class EwmColorPickerLayout {
    /**
     * The phone's colour panel (`--dock`): three `row` lines; the swatches (slot) at the start of the
     * first two beside the field, the hue strip and the hex value on the third, columns `space-8` apart.
     */
    Dock,

    /** The inspector's colour group, opened from the colour row: the field (160, pointer 144) over the hue strip. */
    Inspector,
}

/**
 * ColorPicker (design system v21): any watermark colour as #RRGGBB through a saturation × value
 * field and a hue strip. No alpha channel: opacity has its own slider. Live: pressing jumps the knob
 * under the finger and every move calls [onColorChange] (no confirm); [onColorChangeFinished] fires
 * once on release, where the host records the undo step and writes storage.
 *
 * [color] is treated as opaque. A grey keeps the hue the picker had (and black its saturation too),
 * so dragging through grey does not snap the hue strip. The field and strip are drawings of colour:
 * they never mirror, and their knobs (`canvas-ui` ring with `canvas-halo` either side) grow `space-4`
 * while dragged (`dur-fast`).
 *
 * Keyboard (each knob is a Tab stop): field ← → saturation, ↑ ↓ value, 1 % a step, ⇧ 10 %, Home / End
 * the saturation ends, PageUp / PageDown value 10 %; hue ← → 1°, ⇧ 10°. ← is always "less".
 *
 * Slots: [swatches] (Dock only: an `EwmColorSwatches`), [hex] (an `EwmHexField`:
 * Dock puts it at the end of the hue line; Inspector, when given, on its own line under the strip).
 */
@Composable
fun EwmColorPicker(
    color: Color,
    onColorChange: (Color) -> Unit,
    onColorChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    layout: EwmColorPickerLayout = EwmColorPickerLayout.Inspector,
    swatches: (@Composable () -> Unit)? = null,
    hex: (@Composable () -> Unit)? = null,
    fieldInteractionSource: MutableInteractionSource? = null,
    hueInteractionSource: MutableInteractionSource? = null,
) {
    val density = LocalEwmDensity.current
    // The last position the picker showed; outside changes (a preset, a typed hex) are reconciled
    // against it so a grey does not lose the hue.
    var anchor by remember { mutableStateOf(EwmHsv.of(color)) }
    val hsv = EwmHsv.reconcile(anchor, color)
    SideEffect { if (anchor != hsv) anchor = hsv }
    val currentOnChange by rememberUpdatedState(onColorChange)
    val update: (EwmHsv) -> Unit = { next ->
        anchor = next
        currentOnChange(next.toColor())
    }
    val gap = EwmTheme.space.space8
    when (layout) {
        EwmColorPickerLayout.Dock -> Column(modifier) {
            Row(Modifier.fillMaxWidth().height(density.row * 2), verticalAlignment = Alignment.CenterVertically) {
                if (swatches != null) {
                    Box(Modifier.padding(end = gap)) { swatches() }
                }
                PickerField(
                    hsv, update, onColorChangeFinished, fieldInteractionSource,
                    Modifier.weight(1f).fillMaxHeight().padding(vertical = EwmTheme.space.space4),
                )
            }
            Row(Modifier.fillMaxWidth().height(density.row), verticalAlignment = Alignment.CenterVertically) {
                HueStrip(hsv, update, onColorChangeFinished, hueInteractionSource, Modifier.weight(1f))
                if (hex != null) {
                    Box(Modifier.padding(start = gap)) { hex() }
                }
            }
        }
        EwmColorPickerLayout.Inspector -> Column(modifier) {
            val fieldHeight = if (density == EwmDensity.Pointer) ContentGeometry.PickerFieldPointer else ContentGeometry.PickerFieldTouch
            PickerField(hsv, update, onColorChangeFinished, fieldInteractionSource, Modifier.fillMaxWidth().height(fieldHeight))
            HueStrip(hsv, update, onColorChangeFinished, hueInteractionSource, Modifier.fillMaxWidth())
            if (hex != null) {
                Row(Modifier.fillMaxWidth().heightIn(min = density.row), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    hex()
                }
            }
        }
    }
}

/** Knob diameter for the density, and its size while dragged (`+ space-4`, `dur-fast`). */
@Composable
private fun knobSize(dragging: Boolean): Dp {
    val base = if (LocalEwmDensity.current == EwmDensity.Pointer) ContentGeometry.KnobPointer else ContentGeometry.KnobTouch
    val target = if (dragging) base + EwmTheme.space.space4 else base
    // A size change is travel: Reduced and Off snap (guide 05), as the slider thumb does.
    val travel = motionAllowsTravel(LocalMotionPolicy.current)
    val size by animateDpAsState(target, if (travel) ewmTween(EwmTheme.motion.durFast) else snap(), label = "ewm-picker-knob")
    return size
}

@Composable
private fun PickerField(
    hsv: EwmHsv,
    onChange: (EwmHsv) -> Unit,
    onFinished: () -> Unit,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val radius = LocalEwmDensity.current.radius
    val shape = RoundedCornerShape(radius)
    var dragging by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(hsv)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnFinished by rememberUpdatedState(onFinished)
    val hueColor = EwmHsv(hsv.hue, 1f, 1f).toColor()
    val label = stringResource(Res.string.ewm_content_picker_field)
    val moreSaturation = stringResource(Res.string.ewm_content_picker_saturation_more)
    val lessSaturation = stringResource(Res.string.ewm_content_picker_saturation_less)
    val moreBrightness = stringResource(Res.string.ewm_content_picker_brightness_more)
    val lessBrightness = stringResource(Res.string.ewm_content_picker_brightness_less)
    val state = stringResource(
        Res.string.ewm_content_picker_field_value,
        "${(hsv.saturation * 100).roundToInt()}%",
        "${(hsv.value * 100).roundToInt()}%",
    )
    BoxWithConstraints(
        modifier
            // The whole box takes a press, corners included (the position clamps).
            .pointerInput(Unit) {
                fun at(p: Offset) = latest.copy(
                    saturation = (p.x / size.width).coerceIn(0f, 1f),
                    value = 1f - (p.y / size.height).coerceIn(0f, 1f),
                )
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragging = true
                    currentOnChange(at(down.position))
                    down.consume()
                    drag(down.id) { change ->
                        currentOnChange(at(change.position))
                        if (change.positionChange() != Offset.Zero) change.consume()
                    }
                    dragging = false
                    currentOnFinished()
                }
            }
            // Rounded fills rather than a clip: the knob may stand half outside the field's edge.
            .drawBehind {
                val r = CornerRadius(radius.toPx())
                drawRoundRect(hueColor, cornerRadius = r)
                drawRoundRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))), cornerRadius = r)
                drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black)), cornerRadius = r)
            }
            .contentEdge(colors.swatchEdge, radius),
    ) {
        val knob = knobSize(dragging)
        val pxDensity = LocalDensity.current
        val x = with(pxDensity) { (maxWidth * hsv.saturation - knob / 2).roundToPx() }
        val y = with(pxDensity) { (maxHeight * (1f - hsv.value) - knob / 2).roundToPx() }
        PickerKnob(
            knob,
            source,
            // Physical placement: the field is a drawing of colour and does not mirror.
            Modifier
                .align(AbsoluteAlignment.TopLeft)
                .absoluteOffset { IntOffset(x, y) }
                .semantics {
                    contentDescription = label
                    stateDescription = state
                    // Screen readers without a keyboard adjust both axes through these, in the
                    // keyboard's large step (10 %), with the same change and commit as a drag.
                    fun step(next: (EwmHsv) -> EwmHsv): Boolean {
                        currentOnChange(next(latest))
                        currentOnFinished()
                        return true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(moreSaturation) { step { it.copy(saturation = (it.saturation + FieldA11yStep).coerceIn(0f, 1f)) } },
                        CustomAccessibilityAction(lessSaturation) { step { it.copy(saturation = (it.saturation - FieldA11yStep).coerceIn(0f, 1f)) } },
                        CustomAccessibilityAction(moreBrightness) { step { it.copy(value = (it.value + FieldA11yStep).coerceIn(0f, 1f)) } },
                        CustomAccessibilityAction(lessBrightness) { step { it.copy(value = (it.value - FieldA11yStep).coerceIn(0f, 1f)) } },
                    )
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val step = if (event.isShiftPressed) 0.1f else 0.01f
                    val h = latest
                    val next = when (event.key) {
                        Key.DirectionLeft -> h.copy(saturation = (h.saturation - step).coerceIn(0f, 1f))
                        Key.DirectionRight -> h.copy(saturation = (h.saturation + step).coerceIn(0f, 1f))
                        Key.DirectionUp -> h.copy(value = (h.value + step).coerceIn(0f, 1f))
                        Key.DirectionDown -> h.copy(value = (h.value - step).coerceIn(0f, 1f))
                        Key.MoveHome -> h.copy(saturation = 0f)
                        Key.MoveEnd -> h.copy(saturation = 1f)
                        Key.PageUp -> h.copy(value = (h.value + 0.1f).coerceIn(0f, 1f))
                        Key.PageDown -> h.copy(value = (h.value - 0.1f).coerceIn(0f, 1f))
                        else -> return@onKeyEvent false
                    }
                    currentOnChange(next)
                    currentOnFinished()
                    true
                },
        )
    }
}

@Composable
private fun HueStrip(
    hsv: EwmHsv,
    onChange: (EwmHsv) -> Unit,
    onFinished: () -> Unit,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val colors = EwmTheme.colors
    val thickness = if (density == EwmDensity.Pointer) EwmTheme.space.space8 else EwmTheme.space.space12
    val full = EwmTheme.radius.radiusFull
    var dragging by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(hsv)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnFinished by rememberUpdatedState(onFinished)
    val label = stringResource(Res.string.ewm_content_picker_hue)
    val stepMore = stringResource(Res.string.ewm_inputs_step_more)
    val stepLess = stringResource(Res.string.ewm_inputs_step_less)
    val degrees = hsv.hue.roundToInt().coerceIn(0, MaxHue)
    val state = stringResource(Res.string.ewm_content_picker_hue_value, degrees.toString())
    val hues = remember { List(HueStops) { EwmHsv(it * 60f, 1f, 1f).toColor() } + Color.Red }
    // The whole row is the hit area; the strip is centred in it.
    BoxWithConstraints(
        modifier
            .height(density.row)
            .pointerInput(Unit) {
                fun at(p: Offset) = latest.copy(hue = ((p.x / size.width).coerceIn(0f, 1f) * MaxHue))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragging = true
                    currentOnChange(at(down.position))
                    down.consume()
                    drag(down.id) { change ->
                        currentOnChange(at(change.position))
                        if (change.positionChange() != Offset.Zero) change.consume()
                    }
                    dragging = false
                    currentOnFinished()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(thickness)
                .clip(RoundedCornerShape(full))
                .drawBehind { drawRect(Brush.horizontalGradient(hues)) }
                .contentEdge(colors.swatchEdge, thickness / 2),
        )
        val knob = knobSize(dragging)
        val pxDensity = LocalDensity.current
        val x = with(pxDensity) { (maxWidth * (hsv.hue / MaxHue) - knob / 2).roundToPx() }
        val y = with(pxDensity) { ((maxHeight - knob) / 2).roundToPx() }
        PickerKnob(
            knob,
            source,
            Modifier
                .align(AbsoluteAlignment.TopLeft)
                .absoluteOffset { IntOffset(x, y) }
                .semantics {
                    contentDescription = label
                    stateDescription = state
                    progressBarRangeInfo = ProgressBarRangeInfo(latest.hue, 0f..MaxHue.toFloat(), HueA11ySteps)
                    setProgress { target ->
                        currentOnChange(latest.copy(hue = target.coerceIn(0f, MaxHue.toFloat())))
                        currentOnFinished()
                        true
                    }
                    // A swipe moves about 10°, so single degrees are custom actions, as on EwmSlider.
                    fun step(degrees: Float): Boolean {
                        currentOnChange(latest.copy(hue = (latest.hue + degrees).coerceIn(0f, MaxHue.toFloat())))
                        currentOnFinished()
                        return true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(stepMore) { step(1f) },
                        CustomAccessibilityAction(stepLess) { step(-1f) },
                    )
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val step = if (event.isShiftPressed) 10f else 1f
                    val h = latest
                    val next = when (event.key) {
                        Key.DirectionLeft, Key.DirectionDown -> h.copy(hue = (h.hue - step).coerceIn(0f, MaxHue.toFloat()))
                        Key.DirectionRight, Key.DirectionUp -> h.copy(hue = (h.hue + step).coerceIn(0f, MaxHue.toFloat()))
                        Key.MoveHome -> h.copy(hue = 0f)
                        Key.MoveEnd -> h.copy(hue = MaxHue.toFloat())
                        else -> return@onKeyEvent false
                    }
                    currentOnChange(next)
                    currentOnFinished()
                    true
                },
        )
    }
}

/** The field's screen-reader step: the keyboard's ⇧ step, 10 %. */
private const val FieldA11yStep = 0.1f

/**
 * About 10° a screen-reader swipe, the keyboard's ⇧ step. Never 0: VoiceOver divides the range by
 * this, and with 0 every swipe lands on an end of the strip, both of them red.
 */
private const val HueA11ySteps = 35

/** 359: the hue slider's top (`aria-valuemax`), so the strip's end never wraps back to red's 0. */
private const val MaxHue = 359

/** Red, yellow, green, cyan, blue, magenta: six stops, then red again (the strip's seven). */
private const val HueStops = 6

/**
 * A knob: `canvas-ui` 2 dp ring with a 1 dp `canvas-halo` inside and outside, the colour under it showing
 * through. It is the keyboard target, so it is focusable and carries the focus ring.
 */
@Composable
private fun PickerKnob(size: Dp, source: MutableInteractionSource, modifier: Modifier) {
    val colors = EwmTheme.colors
    val ui = colors.canvasUi
    val halo = colors.canvasHalo
    Box(
        modifier
            .size(size)
            .focusable(interactionSource = source)
            .ewmFocusRing(source, RoundedCornerShape(EwmTheme.radius.radiusFull))
            .drawBehind {
                val ring = ContentGeometry.KnobRing.toPx()
                val hair = EwmHairlineWidth.toPx()
                val outer = this.size.minDimension / 2f
                drawCircle(halo, radius = outer + hair / 2f, style = Stroke(hair))
                drawCircle(ui, radius = outer - ring / 2f, style = Stroke(ring))
                drawCircle(halo, radius = outer - ring - hair / 2f, style = Stroke(hair))
            },
    )
}
