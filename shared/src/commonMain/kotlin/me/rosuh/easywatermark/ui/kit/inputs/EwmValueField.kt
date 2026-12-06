package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_inputs_color_picker
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * A number you can read exactly and type (ValueField page): the end of a slider row on Pointer
 * density. Mono digits, [unit] (`°`, `%`) after the number. Enter or leaving the field commits;
 * the input is corrected to the nearest valid value in [valueRange] on [step] (never an error) and
 * [onCommit] gets it, then the text is selected for the next entry; the soft keyboard's Done
 * commits the same way and then leaves the field, so the keyboard closes. Esc restores the committed
 * text; ↑ ↓ step (⇧ ten steps) and commit at once.
 *
 * [contentDescription] is the accessible name, the same as the slider row's label. [highlighted]: the slider is being
 * dragged, the digits go `accent-text`. A new [value] from outside (the slider moved) replaces
 * the text unless the user has typed into it since the last commit; only typed text is committed
 * when focus leaves.
 */
@Composable
fun EwmValueField(
    value: Float,
    onCommit: (Float) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    step: Float? = 1f,
    unit: String? = null,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val current by rememberUpdatedState(value)
    CommitField(
        committedText = ewmFormatValue(value, step),
        correct = { text ->
            val corrected = ewmCorrectValueInput(text, current, valueRange, step)
            if (corrected != current) onCommit(corrected)
            ewmFormatValue(corrected, step)
        },
        stepBy = { text, units ->
            val base = ewmCorrectValueInput(text, current, valueRange, step)
            val next = ewmStepValue(base, valueRange, step, units)
            if (next != current) onCommit(next)
            ewmFormatValue(next, step)
        },
        contentDescription = contentDescription,
        modifier = modifier,
        digits = NumberDigits,
        textAlign = TextAlign.End,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        enabled = enabled,
        highlighted = highlighted,
        selectedGround = false,
        unit = unit,
        prefix = null,
        chip = null,
        interactionSource = interactionSource,
    )
}

/** What the colour chip at the start of an [EwmHexField] does. */
@Immutable
sealed interface EwmHexChip {
    /** No chip. */
    data object None : EwmHexChip

    /** The chip shows the colour and opens nothing (`span`). */
    data object Display : EwmHexChip

    /** The chip opens and closes the colour picker ([expanded]: the picker is open; the field takes the `selected` ground). */
    class Toggle(val expanded: Boolean, val onToggle: () -> Unit) : EwmHexChip
}

/**
 * The colour's hex value (ValueField `--hex`): `#` and six digits, upper case, read from the start,
 * with an optional colour [chip]. Input is corrected on commit: `#`, `0x` and spaces dropped, three
 * digits expanded (3a7 → 33AA77); anything else restores the committed colour (Done then keeps
 * the field focused, the text selected for another try). [color]'s alpha is
 * ignored (the picker has no alpha channel); [onCommit] receives an opaque colour. [chipTestTag]
 * tags the chip itself (the button that opens the picker), apart from [modifier]'s field.
 */
@Composable
fun EwmHexField(
    color: Color,
    onCommit: (Color) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    chip: EwmHexChip = EwmHexChip.None,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    chipTestTag: String? = null,
) {
    val rgb = color.toArgb() and 0xFFFFFF
    val currentRgb by rememberUpdatedState(rgb)
    CommitField(
        committedText = ewmFormatHex(rgb),
        correct = { text ->
            val parsed = ewmParseHexInput(text)
            if (parsed != null && parsed != currentRgb) onCommit(Color(0xFF000000.toInt() or parsed))
            parsed?.let(::ewmFormatHex)
        },
        stepBy = null,
        contentDescription = contentDescription,
        modifier = modifier,
        digits = HexDigits,
        textAlign = TextAlign.Start,
        keyboard = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        enabled = enabled,
        highlighted = false,
        selectedGround = chip is EwmHexChip.Toggle && chip.expanded,
        unit = null,
        prefix = "#",
        chip = if (chip == EwmHexChip.None) null else ChipSpec(Color(0xFF000000.toInt() or rgb), chip as? EwmHexChip.Toggle, chipTestTag),
        interactionSource = interactionSource,
    )
}

/** ValueField page "变体": the number box holds five digits ("360°", "100%", "500"); the hex box seven ("#" and six). */
private const val NumberDigits = 5
private const val HexDigits = 7


private class ChipSpec(val color: Color, val toggle: EwmHexChip.Toggle?, val testTag: String? = null)

/**
 * The shared box of both fields: the input is the ground (focus ring, hover), unit / prefix / chip
 * drawn on it, digits left to right even in a mirrored layout. [correct] commits a typed text and
 * returns the text to show, or null when the text is rejected (the committed text comes back);
 * [stepBy] (numbers only) steps by ±units and commits.
 */
@Composable
private fun CommitField(
    committedText: String,
    correct: (String) -> String?,
    stepBy: ((String, Int) -> String)?,
    contentDescription: String,
    modifier: Modifier,
    digits: Int,
    textAlign: TextAlign,
    keyboard: KeyboardOptions,
    enabled: Boolean,
    highlighted: Boolean,
    selectedGround: Boolean,
    unit: String?,
    prefix: String?,
    chip: ChipSpec?,
    interactionSource: MutableInteractionSource?,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val sp = EwmTheme.space
    val height = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlMdTouch
    val shape = RoundedCornerShape(if (pointer) EwmTheme.radius.radiusSm else EwmTheme.radius.radiusMd)
    val style = if (pointer) EwmTheme.type.valueSm else EwmTheme.type.value
    val chipSize = density.iconInline

    // Monospace digits: one "0" is one character cell ("ch" in the spec's widths).
    val measurer = rememberTextMeasurer()
    val localDensity = LocalDensity.current
    val ch: Dp = remember(style, localDensity) {
        with(localDensity) { measurer.measure("0", style).size.width.toDp() }
    }
    val lead = if (chip != null) chipSize + sp.space4 else 0.dp
    val padStart = sp.space8 + lead + (if (prefix != null) ch else 0.dp)
    val padEnd = sp.space8 + (if (unit != null) ch else 0.dp)
    val width = ch * digits + sp.space8 * 2 + lead

    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(TextFieldValue(committedText)) }
    // The user typed since the last commit (Enter, Done, Esc, a step). A clean draft follows the
    // parameter even while focused, so leaving the field never commits a value that went stale
    // while it sat there (the slider moved, a preset colour was chosen).
    var dirty by remember { mutableStateOf(false) }
    val shown = when {
        focused && dirty -> editing
        focused && editing.text != committedText -> TextFieldValue(committedText, TextRange(0, committedText.length))
        focused -> editing
        else -> TextFieldValue(committedText)
    }
    fun showSelected(text: String) {
        editing = TextFieldValue(text, TextRange(0, text.length))
        dirty = false
    }
    fun draftText(): String = if (dirty) editing.text else committedText

    val ground = when {
        selectedGround && enabled -> colors.selected
        else -> colors.field
    }
    val inkTarget = when {
        !enabled -> colors.ink3
        highlighted -> colors.accentText
        else -> colors.ink
    }
    val ink = animateEwmColorAsState(inkTarget, EwmTheme.motion.durQuick).value
    val subInk = if (enabled) colors.ink2 else colors.ink3
    // Hover only (text fields have no pressed ground).
    val hoverOnly = remember(shape, colors, enabled) {
        EwmIndication(shape, if (enabled) colors.hover else Color.Unspecified, Color.Unspecified)
    }
    val textStyle = style.merge(TextStyle(color = ink, textAlign = textAlign, textDirection = TextDirection.Ltr))

    // Numbers and hex read left to right inside a mirrored layout; the box's place in the row still
    // mirrors, and the caller's modifier keeps the surrounding direction.
    Box(modifier) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
            LocalTextSelectionColors provides TextSelectionColors(colors.accentText, colors.textSelection),
        ) {
            Box(
                Modifier
                    .width(width)
                    .height(height)
                    .hoverable(source, enabled)
                    .ewmFocusRing(source, shape, showOnPointerFocus = pointer)
                    .background(animateEwmColorAsState(ground).value, shape)
                    .indication(source, hoverOnly),
            ) {
                BasicTextField(
                    value = shown,
                    onValueChange = { next ->
                        // A selection or caret change alone is not an edit.
                        if (next.text != shown.text) dirty = true
                        editing = next
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { this.contentDescription = contentDescription }
                        .onFocusChanged { state ->
                            if (state.isFocused && !focused) {
                                focused = true
                                showSelected(committedText)
                            } else if (!state.isFocused && focused) {
                                focused = false
                                if (dirty) correct(editing.text)
                                dirty = false
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.Escape -> {
                                    showSelected(committedText); true
                                }
                                Key.Enter, Key.NumPadEnter -> {
                                    showSelected(correct(draftText()) ?: committedText); true
                                }
                                Key.DirectionUp, Key.DirectionDown -> {
                                    val step = stepBy ?: return@onPreviewKeyEvent false
                                    val sign = if (event.key == Key.DirectionUp) 1 else -1
                                    showSelected(step(draftText(), sign * (if (event.isShiftPressed) 10 else 1)))
                                    true
                                }
                                else -> false
                            }
                        },
                    enabled = enabled,
                    textStyle = textStyle,
                    singleLine = true,
                    keyboardOptions = keyboard,
                    // The soft keyboard's Done (hardware Enter is handled above and keeps focus for
                    // the next entry): commit, then let go of focus so the keyboard closes. A
                    // rejected value keeps focus with the committed text selected, as Enter does.
                    keyboardActions = KeyboardActions(onDone = {
                        val accepted = correct(draftText())
                        showSelected(accepted ?: committedText)
                        if (accepted != null) focusManager.clearFocus()
                    }),
                    interactionSource = source,
                    cursorBrush = SolidColor(colors.accentText),
                    // Padding inside the decoration, so a click anywhere on the box focuses the input.
                    decorationBox = { inner ->
                        Box(
                            Modifier.fillMaxSize().padding(start = padStart, end = padEnd),
                            contentAlignment = if (textAlign == TextAlign.End) Alignment.CenterEnd else Alignment.CenterStart,
                        ) { inner() }
                    },
                )
                if (unit != null) {
                    EwmText(
                        unit,
                        Modifier.align(Alignment.CenterEnd).padding(end = sp.space8).clearAndSetSemantics {},
                        style = style,
                        color = subInk,
                    )
                }
                if (prefix != null) {
                    EwmText(
                        prefix,
                        Modifier.align(Alignment.CenterStart).padding(start = sp.space8 + lead).clearAndSetSemantics {},
                        style = style,
                        color = subInk,
                    )
                }
                if (chip != null) {
                    Chip(chip, chipSize, enabled, Modifier.align(Alignment.CenterStart))
                }
            }
        }
    }
}

/** The colour chip at the field's start: `radius-xs`, 1 px `swatch-edge`; as a button a full target. */
@Composable
private fun Chip(chip: ChipSpec, size: Dp, enabled: Boolean, modifier: Modifier) {
    val sp = EwmTheme.space
    val edge = EwmTheme.colors.swatchEdge
    val shape = RoundedCornerShape(EwmTheme.radius.radiusXs)
    val toggle = chip.toggle
    val tag = if (chip.testTag != null) Modifier.testTag(chip.testTag) else Modifier
    val swatch = Modifier
        .size(size)
        .alpha(if (enabled) 1f else EwmTheme.opacity.opacityDisabled)
        .background(chip.color, shape)
        .drawEdge(edge, EwmTheme.radius.radiusXs)
    if (toggle == null) {
        Box(modifier.then(tag).padding(start = sp.space8).then(swatch))
        return
    }
    val source = remember { MutableInteractionSource() }
    val label = stringResource(Res.string.ewm_inputs_color_picker)
    val target = maxOf(LocalEwmDensity.current.target, size)
    Box(
        modifier
            // Centre the target on the chip; the field's own box limits it on the start side.
            .offset(x = sp.space8 - (target - size) / 2)
            .then(tag)
            .semantics {
                contentDescription = label
                if (toggle.expanded) collapse { toggle.onToggle(); true } else expand { toggle.onToggle(); true }
            }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = toggle.onToggle)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget(),
        contentAlignment = Alignment.Center,
    ) {
        Box(swatch.ewmFocusRing(source, shape))
    }
}

/** The 1 px edge drawn inside the chip after its fill, so it shows on any colour. */
private fun Modifier.drawEdge(color: Color, radius: Dp): Modifier = drawBehind {
    val w = EwmHairlineWidth.toPx()
    val half = w / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(half, half),
        size = Size(size.width - w, size.height - w),
        cornerRadius = CornerRadius((radius.toPx() - half).coerceAtLeast(0f)),
        style = Stroke(w),
    )
}
