package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_amber
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_black
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_custom
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_custom_value
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_cyan
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_green
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_pink
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_red
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_white
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatches_label
import me.rosuh.easywatermark.ui.kit.foundation.EwmGridPos
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectClick
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.theme.EwmColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Which cell of [EwmColorSwatches] holds the watermark colour. */
@Immutable
sealed interface EwmSwatch {
    /** One of the seven presets, by [index] in [EwmSwatchPresets] order (white, black, amber, red, pink, cyan, green). */
    data class Preset(val index: Int) : EwmSwatch

    /** The custom well: the user's own colour. */
    data object Custom : EwmSwatch
}

/** The seven preset tokens in the app's order (today's `DefaultTextColorPalette`); amber (2) is the default. */
object EwmSwatchPresets {
    const val Count = 7
    const val DefaultIndex = 2

    /** The `preset-*` token at [index] in [colors]. */
    fun color(colors: EwmColors, index: Int): Color = when (index) {
        0 -> colors.presetWhite
        1 -> colors.presetBlack
        2 -> colors.presetAmber
        3 -> colors.presetRed
        4 -> colors.presetPink
        5 -> colors.presetCyan
        else -> colors.presetGreen
    }

    internal val names: List<StringResource> = listOf(
        Res.string.ewm_content_swatch_white,
        Res.string.ewm_content_swatch_black,
        Res.string.ewm_content_swatch_amber,
        Res.string.ewm_content_swatch_red,
        Res.string.ewm_content_swatch_pink,
        Res.string.ewm_content_swatch_cyan,
        Res.string.ewm_content_swatch_green,
    )
}

/**
 * ColorSwatches (design system v21): the seven watermark presets plus the custom well, one choice.
 * Touch: two rows of four 48 targets, chip `swatch-touch` 32; the first column's chips stand on the
 * start edge and their targets reach over it. Pointer: one row of 28 targets
 * `space-4` apart, chip `swatch-pointer` 24. Selected = `selected` fill + 2 dp `accent-text` bar; never a
 * ring. The layout follows the density only, never the window.
 *
 * [selected] is null when the colour matches no cell. [customColor] is the last custom colour (null:
 * the well is all hue sweep). One Tab stop; arrows move by screen position and select, Home / End go
 * to the ends. Screen readers hear the colour names (and the custom value); the group is "Color".
 * [interactionSources] (one per cell, presets then the custom well) are for the catalog's static states.
 * [itemTestTag] tags each cell (tests, testmap triggers and the Maestro journeys in `e2e/flows/` name them).
 *
 * [includeCustom] false leaves the custom well out (the inspector's colour group, EditorDesktopColor
 * "这里没有自定义格": the hex value's chip is the custom colour there): seven cells, Touch rows of
 * four then three; [selected] [EwmSwatch.Custom] then selects nothing.
 */
@Composable
fun EwmColorSwatches(
    selected: EwmSwatch?,
    customColor: Color?,
    onSelect: (EwmSwatch) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSources: List<MutableInteractionSource>? = null,
    itemTestTag: ((EwmSwatch) -> String)? = null,
    includeCustom: Boolean = true,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val cellCount = EwmSwatchPresets.Count + if (includeCustom) 1 else 0
    val selectedIndex = when (selected) {
        is EwmSwatch.Preset -> selected.index.coerceIn(0, EwmSwatchPresets.Count - 1)
        EwmSwatch.Custom -> if (includeCustom) EwmSwatchPresets.Count else -1
        null -> -1
    }
    val columns = if (pointer) cellCount else ColumnsTouch
    val positions = remember(columns) { List(cellCount) { EwmGridPos(it / columns, it % columns) } }
    val roving = rememberEwmRovingFocus(cellCount, ewmRovingAnchor(selectedIndex, cellCount))
    val groupLabel = stringResource(Res.string.ewm_content_swatches_label)
    val customName = if (customColor != null) {
        stringResource(Res.string.ewm_content_swatch_custom_value, "#" + ewmHexOf(customColor))
    } else {
        stringResource(Res.string.ewm_content_swatch_custom)
    }
    val names = EwmSwatchPresets.names.map { stringResource(it) } + customName
    val colors = EwmTheme.colors

    @Composable
    fun cell(index: Int) {
        val swatch = if (index < EwmSwatchPresets.Count) EwmSwatch.Preset(index) else EwmSwatch.Custom
        EwmColorSwatch(
            fill = if (index < EwmSwatchPresets.Count) EwmSwatchFill.Solid(EwmSwatchPresets.color(colors, index)) else EwmSwatchFill.Custom(customColor),
            selected = index == selectedIndex,
            // An empty custom well has no colour to pick: no tick.
            onClick = ewmSelectClick(index == selectedIndex, haptic = swatch != EwmSwatch.Custom || customColor != null) { onSelect(swatch) },
            contentDescription = names[index],
            enabled = enabled,
            modifier = Modifier.then(if (itemTestTag != null) Modifier.testTag(itemTestTag(swatch)) else Modifier).ewmRovingItem(
                roving,
                index,
                positions,
                skip = { !enabled },
                onMove = { onSelect(if (it < EwmSwatchPresets.Count) EwmSwatch.Preset(it) else EwmSwatch.Custom) },
            ),
            interactionSource = interactionSources?.getOrNull(index),
        )
    }

    val group = modifier.selectableGroup().semantics { contentDescription = groupLabel }
    if (pointer) {
        Row(group, horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space4), verticalAlignment = Alignment.CenterVertically) {
            repeat(cellCount) { cell(it) }
        }
    } else {
        Column(group.startOutdent((density.target - EwmTheme.size.swatchTouch) / 2)) {
            repeat((cellCount + ColumnsTouch - 1) / ColumnsTouch) { row ->
                Row(Modifier.height(density.row), verticalAlignment = Alignment.CenterVertically) {
                    repeat(minOf(ColumnsTouch, cellCount - row * ColumnsTouch)) { col ->
                        Box(Modifier.width(density.target), contentAlignment = Alignment.Center) { cell(row * ColumnsTouch + col) }
                    }
                }
            }
        }
    }
}

private const val ColumnsTouch = 4

/** Places the content [inset] before the start edge and reports the width without it. */
private fun Modifier.startOutdent(inset: Dp): Modifier = layout { measurable, constraints ->
    val px = inset.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = px))
    layout(placeable.width - px, placeable.height) { placeable.placeRelative(-px, 0) }
}

/** What a swatch's chip shows. */
@Immutable
sealed interface EwmSwatchFill {
    /** A preset (or any fixed colour), edged with `swatch-edge`. */
    data class Solid(val color: Color) : EwmSwatchFill

    /** The custom well: the preset-hue sweep, with [color] inset by an eighth of the chip when there is one. */
    data class Custom(val color: Color?) : EwmSwatchFill
}

/**
 * One cell of [EwmColorSwatches], public for the catalog's state matrix and for hosts that lay the cells
 * out themselves. A radio button: `hover` / `pressed` grounds, `selected` + bar when [selected] (hover
 * and press then change nothing); disabled dims the chip to `opacity-disabled` and keeps the selection.
 */
@Composable
fun EwmColorSwatch(
    fill: EwmSwatchFill,
    selected: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val metrics = swatchMetrics(LocalEwmDensity.current)
    val colors = EwmTheme.colors
    val shape = RoundedCornerShape(metrics.cellRadius)
    // The cell's ground (pressed, then selected) is one continuous colour through a tap.
    val indication = rememberEwmSelectableIndication(shape, selected, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None)
    Box(
        modifier
            .selectable(selected, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .ewmInteractionGuard(source)
            .semantics { this.contentDescription = contentDescription }
            .ewmMinimumTarget()
            .size(metrics.cellWidth, metrics.cellHeight)
            .ewmFocusRing(source, shape)
            .indication(source, indication),
    ) {
        SwatchChip(
            fill,
            metrics.chip,
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = metrics.pad)
                .alpha(if (enabled) 1f else EwmTheme.opacity.opacityDisabled),
        )
        ContentSelectionBar(
            visible = selected,
            length = metrics.chip / 2,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = EwmTheme.space.space2),
        )
    }
}

private class SwatchMetrics(val chip: Dp, val pad: Dp, val cellRadius: Dp) {
    val cellWidth: Dp get() = chip + pad * 2
    // Chip, the gap under it, the 2 dp bar and its inset (bundle.css 28-color-swatches).
    val cellHeight: Dp get() = chip + pad * 2 + ContentGeometry.BarThickness + EwmTheme.space.space2
}

private fun swatchMetrics(density: EwmDensity): SwatchMetrics = if (density == EwmDensity.Pointer) {
    SwatchMetrics(EwmTheme.size.swatchPointer, EwmTheme.space.space2, EwmTheme.radius.radiusSm)
} else {
    SwatchMetrics(EwmTheme.size.swatchTouch, EwmTheme.space.space4, EwmTheme.radius.radiusMd)
}

@Composable
private fun SwatchChip(fill: EwmSwatchFill, chip: Dp, modifier: Modifier = Modifier) {
    val colors = EwmTheme.colors
    val radius = EwmTheme.radius.radiusXs
    val shape = RoundedCornerShape(radius)
    val edge = colors.swatchEdge
    val sweep = remember(colors) {
        Brush.sweepGradient(listOf(colors.presetRed, colors.presetAmber, colors.presetGreen, colors.presetCyan, colors.presetPink, colors.presetRed))
    }
    Box(
        modifier
            .size(chip)
            .clip(shape)
            .drawBehind {
                when (fill) {
                    is EwmSwatchFill.Solid -> drawRect(fill.color)
                    is EwmSwatchFill.Custom -> {
                        // The page's conic gradient starts an eighth of a turn past 12 o'clock; a sweep
                        // gradient starts at 3 o'clock, so turn it back 45 degrees. Content, so it never mirrors.
                        rotate(-45f) {
                            val d = size.width * 2f
                            drawRect(sweep, topLeft = Offset(center.x - d / 2f, center.y - d / 2f), size = Size(d, d))
                        }
                        val custom = fill.color
                        if (custom != null) {
                            val ring = size.width / 8f
                            val inner = Size(size.width - 2 * ring, size.height - 2 * ring)
                            val r = CornerRadius((radius.toPx() - ring).coerceAtLeast(0f))
                            drawRoundRect(custom, topLeft = Offset(ring, ring), size = inner, cornerRadius = r)
                            val hair = EwmHairlineWidth.toPx()
                            drawRoundRect(
                                edge,
                                topLeft = Offset(ring + hair / 2f, ring + hair / 2f),
                                size = Size(inner.width - hair, inner.height - hair),
                                cornerRadius = r,
                                style = Stroke(hair),
                            )
                        }
                    }
                }
            }
            .contentEdge(edge, radius),
    )
}
