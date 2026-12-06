package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_font_selected
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_font_unavailable
import me.rosuh.easywatermark.shared.generated.resources.font_candidate_loading
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmBusyGlyph
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectClick
import me.rosuh.easywatermark.ui.kit.foundation.ewmSingleLine
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * FontRow (design system v21): one font in the font list. Its [name] in the interface face (`caption`,
 * `ink-2`; `accent-text` when selected), then [sample] (the current watermark text, line breaks turned
 * into spaces) set in [sampleFamily] itself (null while it loads: the default family), one line each,
 * ellipsis at the end. Glyphs the font lacks fall back per character to the system font.
 *
 * Selected: `selected` fill, accent name and an `accent-text` check (hover and press then change
 * nothing). [loading]: the turning `busy` glyph where the check goes (read "Loading font…"); the host
 * marks it selected only once it has loaded. Not [available] (an imported file gone): name and sample
 * `ink-3`, no fill, not choosable, read "Unavailable". The trailing mark's box is always kept.
 *
 * A radio button in the host's list (`Modifier.selectableGroup()` on the list; arrows, Home / End and
 * skipping unavailable rows are the list's). Focus ring inside the row (the list clips).
 *
 * Height (FontRow "变体与尺寸"): each line is exactly its type token's line height (`caption` 16,
 * then `body-sm` 20 on Pointer, `body` 22 on Touch) whatever the sample font's own metrics, plus
 * `space-4` (Pointer) or `space-8` (Touch) above and below: 44 and 54 at the default font scale.
 */
@Composable
fun EwmFontRow(
    name: String,
    sample: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sampleFamily: FontFamily? = null,
    selected: Boolean = false,
    loading: Boolean = false,
    available: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val shape = RoundedCornerShape(density.radius)
    // The row's ground (pressed, then selected) is one continuous colour through a tap.
    val indication = rememberEwmSelectableIndication(shape, selected && available, if (available) EwmStateLayer.Neutral else EwmStateLayer.None)
    val nameColor = when {
        !available -> colors.ink3
        selected -> colors.accentText
        else -> colors.ink2
    }
    val state = when {
        !available -> stringResource(Res.string.ewm_content_font_unavailable)
        loading -> stringResource(Res.string.font_candidate_loading)
        selected -> stringResource(Res.string.cd_font_selected)
        else -> null
    }
    // Fixed line boxes: a font with tall metrics (or a script the interface face lacks) never
    // stretches or squeezes the row, and the glyphs sit centred in their line.
    val nameStyle = EwmTheme.type.caption.copy(lineHeightStyle = FontRowLineStyle)
    val sampleStyle = (if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body)
        .copy(lineHeightStyle = FontRowLineStyle)
        .let { if (sampleFamily != null) it.merge(TextStyle(fontFamily = sampleFamily)) else it }
    val localDensity = LocalDensity.current
    val nameLine = with(localDensity) { nameStyle.lineHeight.toDp() }
    val sampleLine = with(localDensity) { sampleStyle.lineHeight.toDp() }
    Row(
        modifier
            .fillMaxWidth()
            // A loading row is the pick on its way: tapping it again does not tick.
            .selectable(selected, source, indication = null, enabled = available, role = Role.RadioButton, onClick = ewmSelectClick(selected || loading, onClick = onClick))
            .ewmInteractionGuard(source)
            .semantics { if (state != null) stateDescription = state }
            .heightIn(min = density.row)
            .ewmFocusRing(source, shape, inset = true)
            .indication(source, indication)
            .padding(
                horizontal = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12,
                vertical = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space12 else EwmTheme.space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            EwmText(
                name,
                Modifier.fillMaxWidth().height(nameLine),
                style = nameStyle,
                color = nameColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
            EwmText(
                ewmSingleLine(sample),
                Modifier.fillMaxWidth().height(sampleLine),
                style = sampleStyle,
                color = if (available) colors.ink else colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
        FontRowMark(density) {
            when {
                loading -> EwmBusyGlyph(density.iconInline, tint = colors.ink2)
                selected && available -> EwmIcon(EwmIcons.Check, density.iconInline, contentDescription = null, tint = colors.accentText)
            }
        }
    }
}

/**
 * The font tool's entry row (`--trigger`): the current font's [name] set in [family], on `field`, with
 * `caret-right` (touch: the dock expands or the inspector drills in) or `caret-down` (pointer: a Popover
 * opens below it, at least as wide). [expanded] while that list is open: `selected` ground and an
 * `accent-text` caret. [contentDescription] is the action and the font ("选择水印字体：宋体-简").
 */
@Composable
fun EwmFontRowTrigger(
    name: String,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    family: FontFamily? = null,
    expanded: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val shape = RoundedCornerShape(density.radius)
    // The `selected` ground while the list is open, handed over from the press without a dip.
    val indication = rememberEwmSelectableIndication(shape, expanded, holdOnRelease = false)
    val caret by animateEwmColorAsState(if (expanded) colors.accentText else colors.ink2)
    val style = (if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body)
        .let { if (family != null) it.merge(TextStyle(fontFamily = family)) else it }
    Row(
        modifier
            .fillMaxWidth()
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            // 40 high on Touch, a 48 target: it sits in the dock's 48 row (as EwmTextFieldDisplay).
            .ewmMinimumTarget()
            .semantics { this.contentDescription = contentDescription }
            .heightIn(min = if (pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch)
            .ewmFocusRing(source, shape)
            .background(colors.field, shape)
            .indication(source, indication)
            .padding(
                horizontal = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12,
                vertical = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space12 else EwmTheme.space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmText(name, Modifier.weight(1f), style = style, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
        FontRowMark(density) {
            EwmIcon(if (pointer) EwmIcons.CaretDown else EwmIcons.CaretRight, density.iconInline, contentDescription = null, tint = caret)
        }
    }
}


/** One line box per text line, the glyphs centred in it, no trimming (FontRow heights). */
private val FontRowLineStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

@Composable
private fun FontRowMark(density: EwmDensity, content: @Composable () -> Unit) {
    Box(Modifier.size(density.iconInline), contentAlignment = Alignment.Center) { content() }
}
