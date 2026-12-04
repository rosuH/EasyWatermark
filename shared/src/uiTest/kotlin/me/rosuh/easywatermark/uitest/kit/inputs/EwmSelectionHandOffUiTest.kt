package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabs
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchFill
import me.rosuh.easywatermark.ui.kit.foundation.SelectionHoldMs
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.theme.EwmColors
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * The owner's iPhone: "every segment and every tool tab flashes once when I switch to it". A tap on
 * an unselected option shows the `pressed` ground (an alias of `selected`) while the finger is down;
 * the option then becomes selected. The ground the user sees must go rest → pressed → selected
 * without ever going back towards rest on the way (no dip), and the option that loses the selection
 * must fade straight to rest (no dip below it either). Sampled on every frame, touch input, real
 * motion (`MotionPolicy.Full`), from touch-down to well after the selection settled.
 *
 * The selection is applied either at once (local state, the tool tabs) or a few frames later: the
 * editor's font weight and fill / stroke go through the session and DataStore before the control
 * hears about them, so the release of the press and the arrival of the selection are frames apart.
 */
@OptIn(ExperimentalTestApi::class)
class EwmSelectionHandOffUiTest {

    // region harness

    /** [count] frames, sampling every probe after each one. */
    private fun ComposeUiTest.sampleFrames(count: Int, probes: Map<String, IntOffset>, into: Map<String, MutableList<Color>>) {
        repeat(count) {
            mainClock.advanceTimeByFrame()
            sample(probes, into)
        }
    }

    private fun ComposeUiTest.sample(probes: Map<String, IntOffset>, into: Map<String, MutableList<Color>>) {
        val map = onRoot().captureToImage().toPixelMap()
        probes.forEach { (name, at) -> into.getValue(name) += map[at.x, at.y] }
    }

    /**
     * Touches [tag] for [holdFrames] frames, lifts, then samples [afterFrames] more frames. Returns the
     * colour at each probe (root pixels) on every frame, the first before the touch.
     */
    private fun ComposeUiTest.tapAndSample(
        tag: String,
        probes: Map<String, IntOffset>,
        holdFrames: Int = 4,
        afterFrames: Int = 30,
        mouse: Boolean = false,
    ): Map<String, List<Color>> {
        waitForIdle()
        val samples = probes.keys.associateWith { mutableListOf<Color>() }
        mainClock.autoAdvance = false
        try {
            sample(probes, samples)
            if (mouse) onNodeWithTag(tag).performMouseInput { press() } else onNodeWithTag(tag).performTouchInput { down(center) }
            sampleFrames(holdFrames, probes, samples)
            if (mouse) onNodeWithTag(tag).performMouseInput { release() } else onNodeWithTag(tag).performTouchInput { up() }
            sampleFrames(afterFrames, probes, samples)
        } finally {
            mainClock.autoAdvance = true
        }
        return samples
    }

    /** A point inside the block of [tag], [inset] px from its leading edge, half-way down: the block's own ground. */
    private fun ComposeUiTest.blockProbe(tag: String, blockColor: Color, reference: String = tag, inset: Int = 4): IntOffset {
        waitForIdle()
        val ref = onNodeWithTag(reference).fetchSemanticsNode().boundsInRoot
        val target = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val map = onRoot().captureToImage().toPixelMap()
        // The reference node shows its block now: find the block's extent from its exact colour.
        val box = map.extentOf(blockColor, ref.left.roundToInt(), ref.top.roundToInt(), ref.right.roundToInt(), ref.bottom.roundToInt())
        val dx = box.left + inset - ref.left.roundToInt()
        val dy = (box.top + box.bottom) / 2 - ref.top.roundToInt()
        return IntOffset(target.left.roundToInt() + dx, target.top.roundToInt() + dy)
    }

    private class Extent(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun PixelMap.extentOf(color: Color, l: Int, t: Int, r: Int, b: Int): Extent {
        var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = -1; var maxY = -1
        for (y in t until minOf(b, height)) for (x in l until minOf(r, width)) {
            if (this[x, y].near(color)) {
                minX = minOf(minX, x); maxX = maxOf(maxX, x); minY = minOf(minY, y); maxY = maxOf(maxY, y)
            }
        }
        check(maxX >= 0) { "no pixel of ${color.hex()} in the reference node" }
        return Extent(minX, minY, maxX, maxY)
    }

    private fun Color.near(other: Color, tol: Float = 1.5f / 255f) =
        abs(red - other.red) <= tol && abs(green - other.green) <= tol && abs(blue - other.blue) <= tol

    private fun Color.hex(): String = (red * 255).roundToInt().toString(16).padStart(2, '0')

    /**
     * The grey ground at a probe moves from [from] to [to] and only that way: every frame is between
     * the two and no further from [to] than the frame before (1/255 slack for rounding).
     */
    private fun assertStraight(what: String, seen: List<Color>, from: Color, to: Color) {
        val trace = seen.joinToString(" ") { it.hex() }
        val tol = 1.5f / 255f
        val lo = minOf(from.red, to.red) - tol
        val hi = maxOf(from.red, to.red) + tol
        assertTrue(seen.first().near(from), "$what: starts at ${seen.first().hex()}, expected ${from.hex()} [$trace]")
        assertTrue(seen.last().near(to), "$what: ends at ${seen.last().hex()}, expected ${to.hex()} [$trace]")
        seen.forEachIndexed { i, c ->
            assertTrue(c.red in lo..hi, "$what: frame $i at ${c.hex()} is outside ${from.hex()}..${to.hex()} [$trace]")
            if (i > 0) {
                val before = abs(seen[i - 1].red - to.red)
                val now = abs(c.red - to.red)
                assertTrue(now <= before + tol, "$what: frame $i goes back from ${seen[i - 1].hex()} to ${c.hex()} [$trace]")
            }
        }
    }

    // endregion

    private val theme = KitTheme.DarkTouch
    private val colors: EwmColors = theme.colors

    @Composable
    private fun Weights(selected: Int, onSelect: (Int) -> Unit) {
        EwmSegmentedControl(
            listOf(
                EwmSegment(0, "Normal", glyph = EwmSegmentGlyph(), showLabel = false),
                EwmSegment(1, "Bold", glyph = EwmSegmentGlyph(bold = true), showLabel = false),
                EwmSegment(2, "Italic", glyph = EwmSegmentGlyph(italic = true), showLabel = false),
                EwmSegment(3, "Bold italic", glyph = EwmSegmentGlyph(bold = true, italic = true), showLabel = false),
            ),
            selected,
            onSelect,
            "weight",
            Modifier.fillMaxWidth(),
            itemTestTag = { "seg-$it" },
        )
    }

    /** [lagMs] > 0: the selection reaches the control that long after the tap (the session / DataStore round trip). */
    private fun segmentTap(lagMs: Long, mouse: Boolean = false, kit: KitTheme = theme) {
        var selected by mutableStateOf(0)
        var requested by mutableStateOf<Int?>(null)
        runKitTest(theme = kit, motion = MotionPolicy.Full, content = {
            LaunchedEffect(requested) {
                val next = requested ?: return@LaunchedEffect
                if (lagMs > 0) delay(lagMs)
                selected = next
            }
            Box(Modifier.width(360.dp)) { Weights(selected) { requested = it } }
        }) {
            val c = kit.colors
            val probes = mapOf(
                "new" to blockProbe("seg-2", c.selected, reference = "seg-0"),
                "old" to blockProbe("seg-0", c.selected),
            )
            if (mouse) onNodeWithTag("seg-2").performMouseInput { moveTo(center) }
            val seen = tapAndSample("seg-2", probes, mouse = mouse)
            assertEquals(2, selected)
            val rest = if (mouse) c.hover else c.field
            assertStraight("segment that gains the selection (lag $lagMs ms)", seen.getValue("new"), rest, c.selected)
            assertStraight("segment that loses it (lag $lagMs ms)", seen.getValue("old"), c.selected, c.field)
        }
    }

    @Test
    fun segment_tap_selectedAtOnce_neverDips() = segmentTap(lagMs = 0)

    @Test
    fun segment_tap_selectionArrivesLater_neverDips() = segmentTap(lagMs = 64)

    @Test
    fun segment_click_withMouse_neverDips() = segmentTap(lagMs = 32, mouse = true, kit = KitTheme.DarkPointer)

    @Test
    fun toolTab_tap_neverDips() {
        val tabs = listOf(
            EwmToolTab("content", "Content", EwmIcons.ContentText),
            EwmToolTab("font", "Font", EwmIcons.Font),
            EwmToolTab("color", "Color", EwmIcons.Color),
            EwmToolTab("adjust", "Adjust", EwmIcons.Adjust),
            EwmToolTab("tile", "Tile", EwmIcons.Tile),
        )
        var selected by mutableStateOf("content")
        runKitTest(theme = theme, motion = MotionPolicy.Full, content = {
            Box(Modifier.width(402.dp)) { EwmToolTabs(tabs, selected, { selected = it }, itemTestTag = { "tab-$it" }) }
        }) {
            val probes = mapOf(
                "new" to blockProbe("tab-font", colors.selected, reference = "tab-content"),
                "old" to blockProbe("tab-content", colors.selected),
            )
            val seen = tapAndSample("tab-font", probes)
            assertEquals("font", selected)
            assertStraight("tab that gains the selection", seen.getValue("new"), colors.surface, colors.selected)
            assertStraight("tab that loses it", seen.getValue("old"), colors.selected, colors.surface)
        }
    }

    @Test
    fun choiceChip_tap_neverDips() {
        var selected by mutableStateOf(1)
        runKitTest(theme = theme, motion = MotionPolicy.Full, content = {
            Box(Modifier.width(402.dp)) {
                EwmChoiceChips(
                    listOf(EwmChoiceChip(1, "AAAA"), EwmChoiceChip(2, "AAAA")),
                    selected,
                    { selected = it },
                    "templates",
                    itemTestTag = { "chip-$it" },
                )
            }
        }) {
            val probes = mapOf(
                "new" to blockProbe("chip-2", colors.selected, reference = "chip-1"),
                "old" to blockProbe("chip-1", colors.selected),
            )
            val seen = tapAndSample("chip-2", probes)
            assertEquals(2, selected)
            assertStraight("chip that gains the selection", seen.getValue("new"), colors.field, colors.selected)
            assertStraight("chip that loses it", seen.getValue("old"), colors.selected, colors.field)
        }
    }

    @Test
    fun colorSwatch_tap_neverDips() {
        var selected by mutableStateOf(0)
        runKitTest(theme = theme, motion = MotionPolicy.Full, content = {
            Row {
                listOf(Color.Red, Color.Blue).forEachIndexed { i, c ->
                    EwmColorSwatch(EwmSwatchFill.Solid(c), selected == i, { selected = i }, "swatch $i", Modifier.testTag("sw-$i"))
                }
            }
        }) {
            val probes = mapOf(
                "new" to blockProbe("sw-1", colors.selected, reference = "sw-0", inset = 2),
                "old" to blockProbe("sw-0", colors.selected, inset = 2),
            )
            val seen = tapAndSample("sw-1", probes)
            assertEquals(1, selected)
            assertStraight("swatch that gains the selection", seen.getValue("new"), colors.surface, colors.selected)
            assertStraight("swatch that loses it", seen.getValue("old"), colors.selected, colors.surface)
        }
    }

    @Test
    fun fontRow_tap_selectionArrivesLater_neverDips() {
        var selected by mutableStateOf(0)
        var requested by mutableStateOf<Int?>(null)
        runKitTest(theme = theme, motion = MotionPolicy.Full, content = {
            // The host marks a font selected once it has loaded: some frames after the tap.
            LaunchedEffect(requested) {
                val next = requested ?: return@LaunchedEffect
                delay(48)
                selected = next
            }
            Column(Modifier.width(360.dp)) {
                for (i in 0..1) {
                    EwmFontRow("Font $i", "Aa", { requested = i }, Modifier.testTag("font-$i"), selected = selected == i)
                }
            }
        }) {
            val probes = mapOf(
                "new" to blockProbe("font-1", colors.selected, reference = "font-0"),
                "old" to blockProbe("font-0", colors.selected),
            )
            val seen = tapAndSample("font-1", probes)
            assertEquals(1, selected)
            assertStraight("font row that gains the selection", seen.getValue("new"), colors.surface, colors.selected)
            assertStraight("font row that loses it", seen.getValue("old"), colors.selected, colors.surface)
        }
    }

    /** A tap the host does not take (the selection never comes) still lets go of the pressed ground. */
    @Test
    fun segment_tapNotTaken_returnsToRest() {
        runKitTest(theme = theme, motion = MotionPolicy.Full, content = {
            Box(Modifier.width(360.dp)) { Weights(0) {} }
        }) {
            val probe = mapOf("tapped" to blockProbe("seg-2", colors.selected, reference = "seg-0"))
            onNodeWithTag("seg-2").performTouchInput { down(center); up() }
            // The released press waits a moment for a selection (the session round trip), then lets go.
            mainClock.advanceTimeBy(SelectionHoldMs + 400)
            waitForIdle()
            val map = onRoot().captureToImage().toPixelMap()
            val at = probe.getValue("tapped")
            assertTrue(map[at.x, at.y].near(colors.field), "an untaken tap left ${map[at.x, at.y].hex()} on the segment")
        }
    }
}
