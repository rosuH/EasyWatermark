package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * The label column every slider of one panel shares (Slider page: "a panel whose widest label is
 * longer than the column sets `--ewm-slider-column` on itself so the tracks still line up"; German
 * "Horizontal", English "Opacity" at a large font scale). Returns null while every label fits the
 * slider's own column, so [me.rosuh.easywatermark.ui.kit.inputs.EwmSlider] keeps its default;
 * otherwise the widest label's width, for every row's `labelWidth`. Used by the Adjust and Tile panels.
 */
@Composable
internal fun rememberPanelSliderColumn(labels: List<String>): Dp? {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    // The label style EwmSlider draws its label in (Touch `label`, Pointer `label-sm`).
    val style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, pointer, density, measurer) {
        val widestPx = labels.maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
        val widest = with(density) { ceil(widestPx.toFloat()).toDp() }
        widest.takeIf { it > sliderLabelColumn(pointer) }
    }
}

/**
 * EwmSlider's own label column (Slider page "私有几何", `--ewm-slider-label`: 64 Touch, 56 Pointer).
 * The kit keeps it private; mirrored here only to decide whether a panel needs a wider shared one.
 * Spec gap reported: the kit should expose it (`EwmSliderDefaults.labelColumn(density)`).
 */
private fun sliderLabelColumn(pointer: Boolean): Dp = if (pointer) 56.dp else 64.dp
