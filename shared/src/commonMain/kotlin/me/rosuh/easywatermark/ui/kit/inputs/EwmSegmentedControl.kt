package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmRowPositions
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectClick
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectableColor
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltipPopup
import me.rosuh.easywatermark.ui.kit.overlays.ewmTooltipTrigger
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmTooltipState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.EwmType
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * A type sample drawn as a segment's content ("Aa"): weight, slant and outline show the style it
 * stands for (fill / stroke, the four weights). Named apart from [EwmGlyph], the icon type.
 */
@Immutable
data class EwmSegmentGlyph(val bold: Boolean = false, val italic: Boolean = false, val outline: Boolean = false)

/**
 * One segment. [label] is always the accessible name; it is drawn unless [showLabel] is false
 * (glyph-only segments: the four weights), and then on Pointer it shows as the segment's Tooltip. [icon] or [glyph] lead the label; [enabled] = false
 * disables just this segment (a weight the font does not have).
 */
@Immutable
class EwmSegment<K>(
    val key: K,
    val label: String,
    val icon: EwmGlyph? = null,
    val glyph: EwmSegmentGlyph? = null,
    val showLabel: Boolean = true,
    val enabled: Boolean = true,
)

/**
 * One choice out of 2–4 always-visible items (SegmentedControl page): a `field` track, the
 * chosen segment a `selected` block with `accent-text`; colours change over `dur-quick`, nothing
 * slides. [contentDescription] is the group's accessible name. Keyboard: one Tab stop, ← → choose, Home / End.
 *
 * Fills the width it is given, segments sharing it equally. Long labels never cut: each steps
 * down to 10 sp; when even that cannot fit side by side the whole group stacks, one segment per
 * row (`--stacked`). [fill] false (the way of working at the end of an inspector group's title
 * row, the page's "no `ewm-grow`"): each segment takes its own width, at least a target, and the
 * group never stacks. The component is a full target tall (48 on Touch) with the visible track
 * (`control-sm-touch` 32 on Touch, `control-sm-pointer` 28 on Pointer) centred in it, so every
 * segment's hit area is the full target without overlapping its neighbours. Side by side the
 * segments stand the track's inset (`space-2`) apart, as stacked ones do, so the chosen block never
 * touches its neighbour's pressed or hovered ground.
 *
 * [itemTestTag] tags each segment for tests; [interactionSources] (one per option) are for the
 * catalog's static hover / pressed / focused states.
 */
@Composable
fun <K> EwmSegmentedControl(
    items: List<EwmSegment<K>>,
    selected: K,
    onSelect: (K) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    enabled: Boolean = true,
    itemTestTag: ((K) -> String)? = null,
    interactionSources: List<MutableInteractionSource>? = null,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val sp = EwmTheme.space
    // ADR-0043-A1: the Touch track is `control-sm-touch` 32 (a 28 block inside it); the hit area stays the target.
    val trackHeight = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlSmTouch
    val inset = sp.space2
    val hitHeight = maxOf(density.target, trackHeight)
    val segmentShape = RoundedCornerShape(if (pointer) EwmTheme.radius.radiusXs else EwmTheme.radius.radiusSm)
    val labelStyle = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label
    val iconSize = density.iconInline
    val gap = if (pointer) sp.space4 else sp.space8
    val padH = sp.space8
    val count = items.size
    val selectedIndex = items.indexOfFirst { it.key == selected }
    val itemEnabled: (Int) -> Boolean = { enabled && items[it].enabled }
    // Stacked or not, ← → move through the segments (reading order).
    val positions = remember(count) { ewmRowPositions(count) }
    val roving = rememberEwmRovingFocus(count, ewmRovingAnchor(selectedIndex, count) { !itemEnabled(it) })
    val sources = interactionSources ?: remember(count) { List(count) { MutableInteractionSource() } }
    val type = EwmTheme.type
    val localDensity = LocalDensity.current
    val strokePx = with(localDensity) { GlyphStroke.toPx() }
    val glyphStyle: (EwmSegmentGlyph) -> TextStyle = { glyphStyle(type, it, pointer, strokePx) }
    val measurer = rememberTextMeasurer()
    val ground = EwmTheme.colors.field
    val trackRadiusPx = with(localDensity) { density.radius.toPx() }

    BoxWithConstraints(
        modifier.semantics {
            this.contentDescription = contentDescription
            if (!enabled) disabled()
        },
    ) {
        val bounded = fill && constraints.hasBoundedWidth
        // Side by side every segment gets an equal share of the track inside its inset and the
        // inset-wide gaps between segments; stack when a label at the smallest step still overflows its share.
        val stacked = remember(items, maxWidth, labelStyle, localDensity, bounded) {
            if (!bounded) return@remember false
            val share = (maxWidth - inset * 2 - inset * (count - 1)) / count
            items.any { option ->
                if (!option.showLabel) return@any false
                val leadPx = when {
                    option.icon != null -> with(localDensity) { (iconSize + gap).toPx() }
                    option.glyph != null -> measurer.measure(GlyphSample, glyphStyle(option.glyph)).size.width +
                        with(localDensity) { gap.toPx() }
                    else -> 0f
                }
                val roomPx = with(localDensity) { (share - padH * 2).toPx() } - leadPx
                val labelPx = measurer.measure(option.label, labelStyle.copy(fontSize = MinLabelSize), softWrap = false, maxLines = 1).size.width
                labelPx > roomPx
            }
        }
        // The visible track: centred in the full-target-tall row, or the whole column when stacked.
        val drawTrack = Modifier.drawBehind {
            // Side by side: one track height, centred in the full-target row. A label never grows
            // the row: it steps down to 10 sp, then the group stacks.
            val h = if (stacked) size.height else trackHeight.toPx()
            val top = (size.height - h) / 2f
            drawRoundRect(ground, Offset(0f, top), Size(size.width, h), CornerRadius(trackRadiusPx))
        }

        @Composable
        fun SegmentAt(index: Int, layout: Modifier, stackedRow: Boolean) {
            val option = items[index]
            Segment(
                option = option,
                selected = index == selectedIndex,
                enabled = itemEnabled(index),
                shape = segmentShape,
                labelStyle = labelStyle,
                glyphStyle = option.glyph?.let(glyphStyle),
                iconSize = iconSize,
                gap = gap,
                padH = if (stackedRow) (if (pointer) sp.space8 else sp.space12) else padH,
                // Side by side the block sits inside the track: hit area minus the track's slack and inset.
                blockInset = if (stackedRow) 0.dp else (hitHeight - trackHeight) / 2 + inset,
                stackedRow = stackedRow,
                tooltip = pointer && !option.showLabel,
                source = sources[index],
                modifier = layout
                    .then(if (itemTestTag != null) Modifier.testTag(itemTestTag(option.key)) else Modifier)
                    .ewmRovingItem(roving, index, positions, skip = { !itemEnabled(it) }, onMove = { onSelect(items[it].key) }),
                onClick = { onSelect(option.key) },
            )
        }

        if (stacked) {
            Column(
                Modifier.fillMaxWidth().then(drawTrack).padding(inset).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(inset),
            ) {
                // Each row a full target tall: the segment fills it minus the track inset.
                for (i in 0 until count) {
                    SegmentAt(i, Modifier.fillMaxWidth().heightIn(min = density.target - inset * 2), stackedRow = true)
                }
            }
        } else {
            Row(
                Modifier
                    .height(hitHeight)
                    .then(if (bounded) Modifier.fillMaxWidth() else Modifier)
                    .then(drawTrack)
                    .padding(horizontal = inset)
                    .selectableGroup(),
                // The track's inset between neighbours too: segments never touch.
                horizontalArrangement = Arrangement.spacedBy(inset),
            ) {
                for (i in 0 until count) {
                    val share = if (bounded) Modifier.weight(1f) else Modifier
                    SegmentAt(i, share.widthIn(min = density.target).fillMaxHeight(), stackedRow = false)
                }
            }
        }
    }
}

/** SegmentedControl page "长文案": labels step down to 10 sp before the group stacks. A spec value, not a token. */
private val MinLabelSize = 10.sp

/** The "Aa" sample of a glyph segment: a type specimen, not copy. */
private const val GlyphSample = "Aa"

/** Outline glyphs: the spec's 1 px stroke (`-webkit-text-stroke: 1px`, guide 12 `Stroke(width = 1.dp)`). */
private val GlyphStroke = 1.dp

@Composable
private fun Segment(
    option: EwmSegment<*>,
    selected: Boolean,
    enabled: Boolean,
    shape: RoundedCornerShape,
    labelStyle: TextStyle,
    glyphStyle: TextStyle?,
    iconSize: Dp,
    gap: Dp,
    padH: Dp,
    blockInset: Dp,
    stackedRow: Boolean,
    tooltip: Boolean,
    source: MutableInteractionSource,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = EwmTheme.colors
    // Disabled: labels ink-3; the chosen segment keeps its block and takes ink-2, so the setting stays
    // readable (ink-3 is under 3:1 on `selected`).
    // The block (pressed, then selected) and the label are each one continuous colour through a tap.
    val ink = ewmSelectableColor(
        source,
        selected,
        rest = colors.ink2,
        active = colors.ink,
        selectedColor = colors.accentText,
        enabled = enabled,
        disabledColor = if (selected) colors.ink2 else colors.ink3,
    )
    val indication = rememberEwmSelectableIndication(shape, selected, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None)
    // A glyph-only segment shows its name on Pointer (Tooltip page: icon-only controls are named there).
    val tip = if (tooltip) rememberEwmTooltipState(enabled) else null
    Box(
        modifier
            // A drawn label names the segment itself; a glyph-only segment is named by its label.
            .then(if (option.showLabel) Modifier else Modifier.semantics { contentDescription = option.label })
            .then(if (tip != null) Modifier.ewmTooltipTrigger(tip, enabled, touchLongPress = false) else Modifier)
            .selectable(selected, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = ewmSelectClick(selected, onClick = onClick))
            .ewmInteractionGuard(source)
            .padding(vertical = blockInset)
            .ewmFocusRing(source, shape)
            .indication(source, indication)
            .padding(horizontal = padH),
        contentAlignment = if (stackedRow) Alignment.CenterStart else Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            if (option.icon != null) {
                EwmIcon(option.icon, iconSize, contentDescription = null, tint = ink)
            } else if (glyphStyle != null) {
                // Decorative (`aria-hidden`): the label is the name.
                // At a large font scale its line is taller than the block: it overhangs evenly, the glyphs centred.
                EwmText(
                    GlyphSample,
                    Modifier.clearAndSetSemantics {}.wrapContentHeight(unbounded = true),
                    style = glyphStyle,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (option.showLabel) {
                if (stackedRow) {
                    EwmText(option.label, style = labelStyle, color = ink, textAlign = TextAlign.Start)
                } else {
                    // Steps the label down to 10 sp to fit its share; the group stacks before it would cut.
                    // The step-down also keeps it inside the block's height, so its line is the glyphs'
                    // own: a fixed line height would not shrink with the font.
                    EwmText(
                        option.label,
                        style = labelStyle.copy(lineHeight = TextUnit.Unspecified),
                        color = ink,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = MinLabelSize, maxFontSize = labelStyle.fontSize),
                    )
                }
            }
        }
        if (tip != null) EwmTooltipPopup(tip, option.label, null)
    }
}

/** Glyph weight comes from the type style: regular `body` / `body-sm`, bold `action` / `action-sm`; outline draws the bold one hollow. */
private fun glyphStyle(type: EwmType, glyph: EwmSegmentGlyph, pointer: Boolean, strokePx: Float): TextStyle {
    val bold = glyph.bold || glyph.outline
    val base = when {
        bold && pointer -> type.actionSm
        bold -> type.action
        pointer -> type.bodySm
        else -> type.body
    }
    return base.copy(
        fontStyle = if (glyph.italic) FontStyle.Italic else FontStyle.Normal,
        drawStyle = if (glyph.outline) Stroke(width = strokePx) else null,
    )
}
