package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_button_add_template
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectClick
import me.rosuh.easywatermark.ui.kit.foundation.ewmRowPositions
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectableColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmSingleLine
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** One chip: [text] is user content (a template), shortened by the component's rule. */
@Immutable
class EwmChoiceChip<K>(val key: K, val text: String)

/** [Scroll]: one line that scrolls sideways with an end fade. [Wrap]: every chip visible on as many lines as needed. */
enum class EwmChoiceChipsLayout { Scroll, Wrap }

/**
 * A row of short choices, one chosen at a time (ChoiceChips page): the saved templates under the
 * watermark text. Tapping a chip chooses it at once, no confirmation. [selected] null means no
 * chip matches the current text. [contentDescription] is the group's accessible name (「模板」).
 *
 * Template text is shortened here (user content only): line breaks become spaces, one line, an
 * end ellipsis at 240 wide (more as the font scale grows); the full text is the chip's accessible name. [onAdd] adds a trailing
 * 「添加」 action (a button, its own Tab stop, never shortened).
 *
 * [contentPadding]: for the dock panel's edge-to-edge row pass `PaddingValues(start = gutter)` and
 * let the row run to the window edges. [itemTestTag] tags each chip; [interactionSources] (one per
 * item) are for the catalog's static states.
 *
 * [selectOnFocus] false: arrows (and Home / End) move focus only and Enter or Space chooses the
 * focused chip, for a host whose choice is not free (the phone's template chips confirm before they
 * replace the text, so choosing on every arrow would open a dialog per key press).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <K> EwmChoiceChips(
    items: List<EwmChoiceChip<K>>,
    selected: K?,
    onSelect: (K) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    layout: EwmChoiceChipsLayout = EwmChoiceChipsLayout.Scroll,
    onAdd: (() -> Unit)? = null,
    addLabel: String = stringResource(Res.string.dialog_button_add_template),
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    itemTestTag: ((K) -> String)? = null,
    interactionSources: List<MutableInteractionSource>? = null,
    selectOnFocus: Boolean = true,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val sp = EwmTheme.space
    val chipHeight = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlSmTouch
    val count = items.size
    val selectedIndex = items.indexOfFirst { it.key == selected }
    val positions = remember(count) { ewmRowPositions(count) }
    val roving = rememberEwmRovingFocus(count, ewmRovingAnchor(selectedIndex, count) { !enabled })
    val sources = interactionSources ?: remember(count) { List(count) { MutableInteractionSource() } }
    val scrolls = layout == EwmChoiceChipsLayout.Scroll

    val chips: @Composable () -> Unit = {
        items.forEachIndexed { index, item ->
            Chip(
                text = item.text,
                selected = index == selectedIndex,
                enabled = enabled,
                height = chipHeight,
                insetRing = scrolls,
                source = sources[index],
                modifier = Modifier
                    .then(if (itemTestTag != null) Modifier.testTag(itemTestTag(item.key)) else Modifier)
                    .ewmRovingItem(
                        roving,
                        index,
                        positions,
                        skip = { !enabled },
                        onMove = { if (selectOnFocus) onSelect(items[it].key) },
                        // Enter / Space choose the focused chip; taken on key down, so the chip's own
                        // click (on key up) does not choose it a second time.
                        onKey = if (selectOnFocus) {
                            null
                        } else {
                            { event -> if (enabled && chooseKey(event)) { onSelect(item.key); true } else false }
                        },
                    ),
                // selectOnFocus false: the host asks before it takes the chip, so the tap does not tick.
                onClick = ewmSelectClick(index == selectedIndex, haptic = selectOnFocus) { onSelect(item.key) },
            )
        }
        if (onAdd != null) AddChip(addLabel, enabled, chipHeight, insetRing = scrolls, onClick = onAdd)
    }

    val group = Modifier.semantics { this.contentDescription = contentDescription }.selectableGroup()
    if (scrolls) {
        val scroll = rememberScrollState()
        val fade = sp.space24
        Row(
            modifier
                .then(group)
                // Offscreen so the fade can mask what the row drew (DstIn) without touching what is behind.
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    if (scroll.maxValue > 0) {
                        val w = fade.toPx()
                        val endIsRight = layoutDirection == LayoutDirection.Ltr
                        val left = if (endIsRight) size.width - w else 0f
                        val brush = Brush.horizontalGradient(
                            colors = if (endIsRight) listOf(Color.Black, Color.Transparent) else listOf(Color.Transparent, Color.Black),
                            startX = left,
                            endX = left + w,
                        )
                        drawRect(brush, Offset(left, 0f), Size(w, size.height), blendMode = BlendMode.DstIn)
                    }
                }
                .horizontalScroll(scroll)
                .padding(contentPadding)
                // The end padding lets the last chip scroll clear of the fade.
                .padding(end = fade),
            horizontalArrangement = Arrangement.spacedBy(sp.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) { chips() }
    } else {
        // Lines as far apart as the targets need (16 touch, 8 pointer); each chip's layout box is
        // already its full target, so only the part above that remains.
        val lineGap = maxOf(sp.space8, density.target - chipHeight)
        val layoutSlack = maxOf(density.target, chipHeight) - chipHeight
        FlowRow(
            modifier.then(group).padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(sp.space8),
            verticalArrangement = Arrangement.spacedBy((lineGap - layoutSlack).coerceAtLeast(0.dp)),
        ) { chips() }
    }
}

private fun chooseKey(event: KeyEvent): Boolean =
    event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar || event.key == Key.DirectionCenter

/**
 * ChoiceChips page: the widest chip at font scale 1, about 16 CJK characters of template. [Chip]
 * widens it with its text, so a larger font does not cut the template shorter. Private geometry, not a token.
 */
private val ChipMaxWidth = 240.dp

@Composable
private fun Chip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    height: Dp,
    insetRing: Boolean,
    source: MutableInteractionSource,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = EwmTheme.colors
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val shape = RoundedCornerShape(EwmTheme.radius.radiusSm)
    val style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label
    // The label's own growth, not 240.sp: Android's font scaling is not linear and leaves large sizes alone.
    val textGrowth = with(LocalDensity.current) { style.fontSize.toDp() / style.fontSize.value.dp }
    // The ground (pressed, then selected) and the label are each one continuous colour through a tap.
    val ink = ewmSelectableColor(
        source,
        selected,
        rest = colors.ink2,
        active = colors.ink,
        selectedColor = colors.accentText,
        enabled = enabled,
        disabledColor = colors.ink3,
    )
    val indication = rememberEwmSelectableIndication(shape, selected && enabled, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None)
    Row(
        modifier
            .semantics { contentDescription = text }
            .selectable(selected, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget()
            .height(height)
            .widthIn(max = ChipMaxWidth * textGrowth.coerceAtLeast(1f))
            .ewmFocusRing(source, shape, inset = insetRing)
            .background(colors.field, shape)
            .indication(source, indication)
            .padding(horizontal = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmText(
            ewmSingleLine(text),
            // A line taller than the chip (large font scales) overhangs it evenly, so the glyphs stay centred.
            Modifier.clearAndSetSemantics {}.wrapContentHeight(unbounded = true),
            style = style,
            color = ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 「添加」: an action, not a choice. No ground until hovered or pressed; the label is UI text and never shortens. */
@Composable
private fun AddChip(label: String, enabled: Boolean, height: Dp, insetRing: Boolean, onClick: () -> Unit) {
    val colors = EwmTheme.colors
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val sp = EwmTheme.space
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(EwmTheme.radius.radiusSm)
    val ink = animateEwmColorAsState(if (enabled) colors.ink else colors.ink3).value
    Row(
        Modifier
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget()
            .height(height)
            .ewmFocusRing(source, shape, inset = insetRing)
            .indication(source, rememberEwmIndication(shape, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None))
            .padding(
                start = if (pointer) sp.space4 else sp.space8,
                end = if (pointer) sp.space8 else sp.space12,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) sp.space4 else sp.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmIcon(EwmIcons.Plus, density.iconInline, contentDescription = null, tint = ink)
        EwmText(
            label,
            Modifier.wrapContentHeight(unbounded = true),
            style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label,
            color = ink,
            maxLines = 1,
            softWrap = false,
        )
    }
}
