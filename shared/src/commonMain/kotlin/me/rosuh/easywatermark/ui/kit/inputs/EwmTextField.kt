package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.kit.foundation.EwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Text the user types (TextField page): the watermark text and template text. Multi-line by
 * default: starts one line high, grows with the text to [maxLines] (3), then scrolls inside; Enter
 * is a new line and long words break anywhere. [singleLine] keeps one line that scrolls sideways.
 * [onValueChange] fires on every key (live preview); committing and cancelling belong to the
 * surrounding 完成 / 取消. [contentDescription] is the accessible name (no visible label: the layout says what it is).
 *
 * The box is the input: `field` ground, hover `hover`, the focus ring follows its corners. Keyboard
 * focus always shows the ring; on Pointer density a click shows it too; touch focus shows the caret only.
 */
@Composable
fun EwmTextField(
    value: String,
    onValueChange: (String) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = false,
    maxLines: Int = 3,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    interactionSource: MutableInteractionSource? = null,
) {
    TextFieldFrame(contentDescription, modifier, value.isEmpty(), placeholder, enabled, interactionSource) { fieldModifier, style, source, cursor, decoration ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            textStyle = style,
            singleLine = singleLine,
            minLines = 1,
            maxLines = if (singleLine) 1 else maxLines.coerceAtLeast(1),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = source,
            cursorBrush = cursor,
            decorationBox = decoration,
        )
    }
}

/**
 * [EwmTextField] over a [TextFieldValue], for a caller that owns the selection and the IME
 * composition: the typing state opens with the caret after the existing text
 * (`TextFieldValue(text, TextRange(text.length))`) and keeps the composing region while the
 * keyboard composes. Hand back every value [onValueChange] gives, selection and composition
 * included; the look and behaviour are the String overload's.
 */
@Composable
fun EwmTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = false,
    maxLines: Int = 3,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    interactionSource: MutableInteractionSource? = null,
) {
    TextFieldFrame(contentDescription, modifier, value.text.isEmpty(), placeholder, enabled, interactionSource) { fieldModifier, style, source, cursor, decoration ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            textStyle = style,
            singleLine = singleLine,
            minLines = 1,
            maxLines = if (singleLine) 1 else maxLines.coerceAtLeast(1),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = source,
            cursorBrush = cursor,
            decorationBox = decoration,
        )
    }
}

/** What both [EwmTextField] overloads share: the box, its states and the placeholder; [field] draws the BasicTextField. */
@Composable
private fun TextFieldFrame(
    contentDescription: String,
    modifier: Modifier,
    empty: Boolean,
    placeholder: String?,
    enabled: Boolean,
    interactionSource: MutableInteractionSource?,
    field: @Composable (
        modifier: Modifier,
        style: TextStyle,
        source: MutableInteractionSource,
        cursor: SolidColor,
        decoration: @Composable (inner: @Composable () -> Unit) -> Unit,
    ) -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val m = textFieldMetrics()
    val shape = RoundedCornerShape(m.radius)
    val ink = animateEwmColorAsState(if (enabled) colors.ink else colors.ink3).value
    val hoverOnly = remember(shape, colors, enabled) {
        EwmIndication(shape, if (enabled) colors.hover else Color.Unspecified, Color.Unspecified)
    }
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(colors.accentText, colors.textSelection)) {
        field(
            modifier
                .semantics { this.contentDescription = contentDescription }
                // Spec: `inline-size: 100%`; the caller's modifier (a weight in a row) sets the width.
                .fillMaxWidth()
                .heightIn(min = m.minHeight)
                .hoverable(source, enabled)
                .ewmFocusRing(source, shape, showOnPointerFocus = m.pointer)
                .background(colors.field, shape)
                .indication(source, hoverOnly),
            m.style.merge(TextStyle(color = ink)),
            source,
            SolidColor(colors.accentText),
        ) { inner ->
            Box(
                Modifier.padding(horizontal = m.padH, vertical = m.padV),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (empty && placeholder != null) {
                    EwmText(
                        placeholder,
                        Modifier.clearAndSetSemantics {},
                        style = m.style,
                        color = if (enabled) colors.ink2 else colors.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            }
        }
    }
}

/**
 * The text in a dock panel (TextField "单行显示"): the first line in one line, with an ellipsis
 * when it is cut or more lines follow; always one field high, so the panel keeps its height. Not
 * edited here: [onClick] opens the typing state. Reads the whole text to a screen reader.
 */
@Composable
fun EwmTextFieldDisplay(
    value: String,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val m = textFieldMetrics()
    val shape = RoundedCornerShape(m.radius)
    val firstLine = value.lineSequence().firstOrNull().orEmpty()
    val more = value.contains('\n')
    Box(
        modifier
            .semantics { this.contentDescription = if (value.isEmpty()) contentDescription else "$contentDescription, $value" }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            // 40 high, a 48 target: it sits in the dock's 48 row.
            .ewmMinimumTarget()
            .fillMaxWidth()
            .height(m.minHeight)
            .ewmFocusRing(source, shape)
            .background(colors.field, shape)
            // A button, not the field itself: it answers the press as its neighbours do.
            .indication(source, rememberEwmIndication(shape, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None))
            .padding(horizontal = m.padH),
        contentAlignment = Alignment.CenterStart,
    ) {
        val empty = value.isEmpty()
        EwmText(
            when {
                empty -> placeholder.orEmpty()
                more -> "$firstLine…"
                else -> firstLine
            },
            // A line taller than the field (large font scales) overhangs it evenly, so the glyphs stay centred.
            Modifier.clearAndSetSemantics {}.wrapContentHeight(unbounded = true),
            style = m.style,
            color = when {
                !enabled -> colors.ink3
                empty -> colors.ink2
                else -> colors.ink
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal class TextFieldMetrics(
    val pointer: Boolean,
    val minHeight: Dp,
    val radius: Dp,
    val padH: Dp,
    val padV: Dp,
    val style: TextStyle,
)

/** TextField page "尺寸": one line sits in the middle of the minimum height; more lines push the box taller. */
@Composable
internal fun textFieldMetrics(): TextFieldMetrics {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val minHeight = if (pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch
    val style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    return TextFieldMetrics(
        pointer = pointer,
        minHeight = minHeight,
        radius = if (pointer) EwmTheme.radius.radiusSm else EwmTheme.radius.radiusMd,
        padH = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12,
        padV = ((minHeight - line) / 2).coerceAtLeast(0.dp),
        style = style,
    )
}
