package me.rosuh.easywatermark.uitest.kit.inputs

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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * Guide 05 / ADR-0044-D2: the knob's move and growth are travel and scale. Under Reduced the knob
 * is at its new place and size on the first frame after the state changes; under Full it moves.
 *
 * The knob is drawn, not a node, so the test reads it from the switch's image: on the middle row,
 * the run of pixels that stand out from the track's ground (half or more of the knob's contrast)
 * is the knob's diameter at its centre. A disabled switch keeps the knob one colour (`ink-3`) in
 * both states, so only the ground fades and the run is the geometry alone.
 */
@OptIn(ExperimentalTestApi::class)
class EwmSwitchMotionUiTest {

    @Test
    fun knob_underReducedMotion_isAtItsNewPlaceAndSizeFromTheFirstFrame() {
        var on by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Reduced, content = { EwmSwitch(on, null, Modifier.testTag("s"), enabled = false) }) {
            waitForIdle()
            val off = knob()
            val (frames, settled) = knobFramesWhile { on = true }
            assertNotEquals(off, settled, "the knob did not move to the on side")
            assertTrue(settled.last - settled.first > off.last - off.first, "the on knob is larger: $off -> $settled")
            frames.forEachIndexed { i, run -> assertTrue(run == settled, "knob at $run on frame ${i + 1}, rests at $settled") }
            val (back, rest) = knobFramesWhile { on = false }
            assertTrue(rest == off, "the knob did not return: $rest, was $off")
            back.forEachIndexed { i, run -> assertTrue(run == off, "knob at $run on frame ${i + 1} going off, rests at $off") }
        }
    }

    @Test
    fun knob_underFullMotion_movesThroughThePlacesBetween() {
        var on by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Full, content = { EwmSwitch(on, null, Modifier.testTag("s"), enabled = false) }) {
            waitForIdle()
            val off = knob()
            val (frames, settled) = knobFramesWhile { on = true }
            assertNotEquals(off, settled)
            assertTrue(frames.any { it != off && it != settled }, "the knob jumped: $frames")
        }
    }

    /** The knob's run on the switch's middle row now: first and last pixel x. */
    private fun ComposeUiTest.knob(): IntRange = knobRun(onNodeWithTag("s").captureToImage().toPixelMap())

    private fun ComposeUiTest.knobFramesWhile(count: Int = 12, change: () -> Unit): Pair<List<IntRange>, IntRange> {
        waitForIdle()
        mainClock.autoAdvance = false
        val frames = mutableListOf<IntRange>()
        try {
            runOnUiThread(change)
            repeat(count) {
                mainClock.advanceTimeByFrame()
                frames += knob()
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()
        return frames to knob()
    }

    private fun knobRun(map: PixelMap): IntRange {
        val y = map.height / 2
        // Skip the track's edge stroke at both ends.
        val xs = (map.width / 12) until (map.width - map.width / 12)
        // The ground from a row near the top, where the knob (at most 24 of the 28 height) is a short chord.
        val ground = xs.map { map[it, map.height / 5] }.groupingBy { it }.eachCount().maxBy { it.value }.key
        val contrast = xs.maxOf { distance(map[it, y], ground) }
        assertTrue(contrast > 0.05f, "no knob on the middle row")
        val inKnob = xs.filter { distance(map[it, y], ground) >= contrast / 2f }
        return inKnob.first()..inKnob.last()
    }

    private fun distance(a: Color, b: Color): Float = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
}
