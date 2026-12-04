package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Filters a list as you type (SearchField page: the font list). A leading magnifier; while there
 * is text a clear button at the end, which empties the field and keeps focus in it. Esc empties a
 * field that has text (consumed); on an empty field Esc goes to the surrounding layer (not
 * consumed). Enter only hides the soft keyboard: filtering never waits for it.
 *
 * [placeholder] is also the field's accessible name; [clearContentDescription] names the clear button.
 * [enabled] = false while the fonts are still loading. [clearTestTag] tags the clear button.
 */
@Composable
fun EwmSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    clearTestTag: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val sp = EwmTheme.space
    val height = if (pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch
    val shape = RoundedCornerShape(if (pointer) EwmTheme.radius.radiusSm else EwmTheme.radius.radiusMd)
    val style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body
    val icon = density.iconInline
    val padStart = if (pointer) sp.space8 else sp.space12
    val iconGap = if (pointer) sp.space4 else sp.space8
    // The clear button sits space-4 inside the field's end, as tall as the field allows (32 / 24).
    val clearSize = height - sp.space4 * 2
    val requester = focusRequester ?: remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val ink = animateEwmColorAsState(if (enabled) colors.ink else colors.ink3).value
    val hoverOnly = remember(shape, colors, enabled) {
        EwmIndication(shape, if (enabled) colors.hover else Color.Unspecified, Color.Unspecified)
    }

    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(colors.accentText, colors.textSelection)) {
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = modifier
                .semantics { contentDescription = placeholder }
                .focusRequester(requester)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && query.isNotEmpty()) {
                        onQueryChange("")
                        true
                    } else {
                        false
                    }
                }
                .height(height)
                .hoverable(source, enabled)
                .ewmFocusRing(source, shape, showOnPointerFocus = pointer)
                .background(colors.field, shape)
                .indication(source, hoverOnly),
            enabled = enabled,
            textStyle = style.merge(TextStyle(color = ink)),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            interactionSource = source,
            cursorBrush = SolidColor(colors.accentText),
            decorationBox = { inner ->
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    EwmIcon(
                        EwmIcons.Search,
                        icon,
                        contentDescription = null,
                        modifier = Modifier.padding(start = padStart, end = iconGap),
                        tint = if (enabled) colors.ink2 else colors.ink3,
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            EwmText(
                                placeholder,
                                Modifier.clearAndSetSemantics {},
                                style = style,
                                color = if (enabled) colors.ink2 else colors.ink3,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    // No text, no clear button; the room stays so the text does not reflow.
                    Box(Modifier.width(clearSize + sp.space4 * 2), contentAlignment = Alignment.Center) {
                        if (query.isNotEmpty()) {
                            ClearButton(
                                label = clearContentDescription,
                                size = clearSize,
                                icon = icon,
                                enabled = enabled,
                                modifier = if (clearTestTag != null) Modifier.testTag(clearTestTag) else Modifier,
                                onClick = {
                                    onQueryChange("")
                                    requester.requestFocus()
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun ClearButton(label: String, size: Dp, icon: Dp, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EwmTheme.colors
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(EwmTheme.radius.radiusXs)
    val ink = if (enabled) {
        ewmInteractionColor(source, rest = colors.ink2, hovered = colors.ink, pressed = colors.ink)
    } else {
        colors.ink3
    }
    Box(
        modifier
            .semantics { contentDescription = label }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget()
            .size(size)
            .ewmFocusRing(source, shape)
            .indication(source, rememberEwmIndication(shape, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None)),
        contentAlignment = Alignment.Center,
    ) {
        EwmIcon(EwmIcons.Close, icon, contentDescription = null, tint = ink)
    }
}
