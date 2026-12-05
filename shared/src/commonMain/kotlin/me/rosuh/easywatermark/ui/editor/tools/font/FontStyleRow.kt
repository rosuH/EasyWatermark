package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.max
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.text_paint_fill
import me.rosuh.easywatermark.shared.generated.resources.text_paint_stroke
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * The inspector's second Font row (bundle `ewm-workspace__pair`, Inspector page "字体"): "Aa Fill /
 * Aa Stroke" beside the four weights when both fit at their natural width (`space-8` apart, the room
 * left over shared equally, as `flex: 1 1 auto`), else each on its own full-width line (`space-4`
 * apart), as in the touch inspector-s and in long languages.
 *
 * A segmented control fills what it is given (equal shares, labels stepping down, then stacking),
 * so it has no natural width to measure; this reads it from the same parts the control draws:
 * per segment the side padding, the "Aa" glyph, the gap and the label (paint) or at least a target
 * (weights), plus the track's inset on both sides and between neighbouring segments.
 */
@Composable
internal fun FontStyleRow(
    paint: @Composable (Modifier) -> Unit,
    weight: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val space = EwmTheme.space
    val type = EwmTheme.type
    val labels = listOf(stringResource(Res.string.text_paint_fill), stringResource(Res.string.text_paint_stroke))
    val measurer = rememberTextMeasurer()
    val local = LocalDensity.current
    val natural = remember(labels, pointer, local, type, space) {
        val labelStyle = if (pointer) type.labelSm else type.label
        val glyphStyle = (if (pointer) type.actionSm else type.action).copy(fontStyle = FontStyle.Italic)
        val glyph = with(local) { measurer.measure(GlyphSample, glyphStyle).size.width.toDp() }
        val label = labels.maxOf { with(local) { measurer.measure(it, labelStyle, softWrap = false, maxLines = 1).size.width.toDp() } }
        val gap = if (pointer) space.space4 else space.space8
        val pad = space.space8 * 2
        val inset = space.space2 * 2
        val between = space.space2
        val paintWidth = (pad + glyph + gap + label) * PaintCount + inset + between * (PaintCount - 1)
        val weightWidth = max(density.target, pad + glyph) * WeightCount + inset + between * (WeightCount - 1)
        paintWidth to weightWidth
    }
    StyleRowLayout(natural.first, natural.second, space.space8, space.space4, modifier.heightIn(min = density.row)) {
        paint(Modifier)
        weight(Modifier)
    }
}

@Composable
private fun StyleRowLayout(
    paintWidth: Dp,
    weightWidth: Dp,
    gap: Dp,
    lineGap: Dp,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val (paint, weight) = measurables
        val max = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val a = paintWidth.roundToPx()
        val b = weightWidth.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (constraints.hasBoundedWidth && a + gapPx + b <= max) {
            val extra = max - a - gapPx - b
            val first = paint.measure(Constraints.fixedWidth(a + extra / 2).copy(maxHeight = loose.maxHeight))
            val second = weight.measure(Constraints.fixedWidth(max - gapPx - first.width).copy(maxHeight = loose.maxHeight))
            val height = maxOf(first.height, second.height, constraints.minHeight)
            layout(max, height) {
                first.placeRelative(0, (height - first.height) / 2)
                second.placeRelative(first.width + gapPx, (height - second.height) / 2)
            }
        } else {
            val width = if (constraints.hasBoundedWidth) max else maxOf(a, b)
            val line = Constraints.fixedWidth(width).copy(maxHeight = loose.maxHeight)
            val first = paint.measure(line)
            val second = weight.measure(line)
            val lineGapPx = lineGap.roundToPx()
            val height = maxOf(first.height + lineGapPx + second.height, constraints.minHeight)
            layout(width, height) {
                first.placeRelative(0, 0)
                second.placeRelative(0, first.height + lineGapPx)
            }
        }
    }
}

/** The "Aa" specimen the segments draw (a type sample, not copy). */
private const val GlyphSample = "Aa"
private const val PaintCount = 2
private const val WeightCount = 4
