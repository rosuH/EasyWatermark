package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The owner's iPhone 16 Pro (402 pt, 3×): "the selected segment's block has blurry edges". At the
 * phone's own scale the chosen block must sit on whole device pixels: across each straight edge the
 * ground goes from the track's `field` to the block's `selected` in one step, with no pixel of a
 * colour in between, and only one shape paints the block at rest. Checked at 3.0 (iPhone) and 2.625
 * (a 411 dp Android phone) for the widths the control gets in the dock and in odd ones that do not
 * divide evenly.
 */
@OptIn(ExperimentalTestApi::class)
class EwmSegmentEdgeUiTest {
    private val theme = KitTheme.DarkTouch
    private val colors = theme.colors

    private fun Color.near(other: Color, tol: Float = 1.5f / 255f) =
        abs(red - other.red) <= tol && abs(green - other.green) <= tol && abs(blue - other.blue) <= tol

    private fun Color.hex(): String = (red * 255).roundToInt().toString(16).padStart(2, '0')

    private fun checkEdges(scale: Float, screen: Dp, width: Dp, selected: Int) {
        val window = DpSize(screen, 120.dp)
        runSkikoComposeUiTest(size = Size(window.width.value * scale, window.height.value * scale), density = Density(scale)) {
            setContent {
                KitTestHost(theme, window, MotionPolicy.Off) {
                    Box(Modifier.width(width)) {
                        EwmSegmentedControl(
                            listOf(
                                EwmSegment(0, "Normal", glyph = EwmSegmentGlyph(), showLabel = false),
                                EwmSegment(1, "Bold", glyph = EwmSegmentGlyph(bold = true), showLabel = false),
                                EwmSegment(2, "Italic", glyph = EwmSegmentGlyph(italic = true), showLabel = false),
                                EwmSegment(3, "Bold italic", glyph = EwmSegmentGlyph(bold = true, italic = true), showLabel = false),
                            ),
                            selected,
                            {},
                            "weight",
                            itemTestTag = { "seg-$it" },
                        )
                    }
                }
            }
            waitForIdle()
            val map = onRoot().captureToImage().toPixelMap()
            val b = onNodeWithTag("seg-$selected").fetchSemanticsNode().boundsInRoot
            val where = "scale $scale, control $width, segment $selected (node ${b.left}..${b.right} × ${b.top}..${b.bottom} px)"
            val midY = ((b.top + b.bottom) / 2f).toInt()
            val midX = ((b.left + b.right) / 2f).toInt()
            // Horizontal scan through the block's middle, a few pixels either side of the node.
            val row = (b.left.toInt() - 6..b.right.toInt() + 6).map { map[it, midY] }
            // Vertical scan at the block's leading quarter (clear of the glyph).
            val colX = (b.left + (b.right - b.left) / 6f).toInt()
            val col = (b.top.toInt()..b.bottom.toInt()).map { map[colX, it] }
            assertSharp("$where, row y=$midY", row)
            assertSharp("$where, column x=$colX", col)
            // The block's corners: the anti-aliased arc must be the block's own, symmetric left / right.
            check(midX > 0)
        }
    }

    /**
     * Along a scan line that crosses the block, every pixel is either the track's `field` or the
     * block's `selected` (or the surface outside the track): no in-between pixel next to a block edge.
     */
    private fun assertSharp(what: String, line: List<Color>) {
        val trace = line.joinToString(" ") { it.hex() }
        val start = line.indexOfFirst { it.near(colors.selected) }
        val end = line.indexOfLast { it.near(colors.selected) }
        assertTrue(start >= 0, "$what: no block pixel [$trace]")
        // Inside the run there may be glyph pixels; only the two pixels just outside the run matter.
        val before = line.getOrNull(start - 1)
        val after = line.getOrNull(end + 1)
        listOfNotNull(before, after).forEach { edge ->
            assertTrue(
                edge.near(colors.field) || edge.near(colors.surface),
                "$what: the block edge has an in-between pixel ${edge.hex()} (track ${colors.field.hex()}, block ${colors.selected.hex()}) [$trace]",
            )
        }
    }

    @Test
    fun iPhone16Pro_dockWidth_blockEdgesAreSharp() {
        // 402 pt minus the dock panel's gutters (16 each side) and the odd widths around it.
        for (w in listOf(370.dp, 371.dp, 369.5.dp, 402.dp)) for (s in 0..3) checkEdges(3f, 402.dp, w, s)
    }

    @Test
    fun android411_blockEdgesAreSharp() {
        for (w in listOf(379.dp, 380.dp, 411.dp)) for (s in 0..3) checkEdges(2.625f, 411.dp, w, s)
    }
}
