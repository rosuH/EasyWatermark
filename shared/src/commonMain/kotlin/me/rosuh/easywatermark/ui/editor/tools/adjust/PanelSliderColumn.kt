package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil
import me.rosuh.easywatermark.ui.editor.tools.tile.TileGapSlider
import me.rosuh.easywatermark.ui.editor.tools.tile.label
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderDefaults
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * The label column every slider of one panel shares (Slider page: "a panel whose widest label is
 * longer than the column sets `--ewm-slider-column` on itself so the tracks still line up"; German
 * "Horizontal", English "Opacity" at a large font scale). Returns null while every label fits the
 * slider's own column, so [me.rosuh.easywatermark.ui.kit.inputs.EwmSlider] keeps its default;
 * otherwise [sliderLabelColumn] of the widest label, for every row's `labelWidth`. Used by the
 * Adjust and Tile panels.
 */
@Composable
internal fun rememberPanelSliderColumn(labels: List<String>): Dp? {
    val ewmDensity = LocalEwmDensity.current
    val column = sliderLabelColumn(rememberWidestSliderLabel(labels), ewmDensity)
    return column.takeIf { it > EwmSliderDefaults.labelColumn(ewmDensity) }
}

/**
 * The five-group inspector's slider label column, shared by the Adjust and Tile groups: the
 * inspector's label column `inspector-label` 64 (Inspector page: "Slider 自己的标签和 `__label` 都是
 * `inspector-label` 64 宽，所有滑轨与控件从同一处开始"), or [sliderLabelColumn] of the widest of
 * the five slider labels when that is wider, so every track in the inspector still starts at one
 * line across both groups.
 */
@Composable
internal fun rememberInspectorSliderColumn(): Dp {
    val labels = AdjustSlider.entries.map { it.label() } + TileGapSlider.entries.map { it.label() }
    return maxOf(EwmTheme.size.inspectorLabel, sliderLabelColumn(rememberWidestSliderLabel(labels), LocalEwmDensity.current))
}

/**
 * A label column that holds [widestLabel] with the Slider page's column gap after it (`space-12`
 * Touch, `space-8` Pointer), as the default column does (64 = four CJK `label` characters and
 * `space-12`; 56 = four `label-sm` ones and `space-8`): the row's own gap then still separates the
 * text from the thumb, which overhangs the track's start by half its width at the minimum value.
 */
internal fun sliderLabelColumn(widestLabel: Dp, density: EwmDensity): Dp =
    widestLabel + if (density == EwmDensity.Pointer) EwmTheme.space.space8 else EwmTheme.space.space12

/** The widest of [labels] as EwmSlider draws them (Touch `label`, Pointer `label-sm`), one line. */
@Composable
private fun rememberWidestSliderLabel(labels: List<String>): Dp {
    val ewmDensity = LocalEwmDensity.current
    val style = if (ewmDensity == EwmDensity.Pointer) EwmTheme.type.labelSm else EwmTheme.type.label
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, density, measurer) {
        val widestPx = labels.maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
        with(density) { ceil(widestPx.toFloat()).toDp() }
    }
}
