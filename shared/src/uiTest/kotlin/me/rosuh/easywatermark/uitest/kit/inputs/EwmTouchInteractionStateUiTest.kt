package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.foundation.SelectionHoldMs
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * The editor's "Aa Fill / Aa Stroke" on the owner's iPhone: after a touch, the unselected Stroke
 * kept a filled block and `ink` label (its pressed / hovered look). No kit control may keep a
 * hovered or pressed look once the finger is up; hover is for pointers only.
 *
 * The desktop harness does not reproduce the phone's left-over state from plain taps (its touch
 * input always ends what it starts: [touchTaps_leaveTheUnselectedSegmentAtRest] passes with or
 * without the fix). So the left-overs are put into the segment's source directly, the state the
 * phone was in, and the tests check the kit clears them when the touch ends: these fail without
 * the foundation's interaction guard.
 */
@OptIn(ExperimentalTestApi::class)
class EwmTouchInteractionStateUiTest {
    private val colors = EwmDarkColors

    /** What [source] reports now, read the way the kit's readers read it. */
    private class SourceState {
        val hovers = mutableListOf<HoverInteraction.Enter>()
        val presses = mutableListOf<PressInteraction.Press>()
        fun take(i: Interaction) {
            when (i) {
                is HoverInteraction.Enter -> hovers += i
                is HoverInteraction.Exit -> hovers -= i.enter
                is PressInteraction.Press -> presses += i
                is PressInteraction.Release -> presses -= i.press
                is PressInteraction.Cancel -> presses -= i.press
            }
        }
    }

    private class Paint {
        val sources = List(2) { MutableInteractionSource() }
        val states = List(2) { SourceState() }
        var selected by mutableIntStateOf(0)
    }

    /** Fill (0) selected, Stroke (1) not; [follow] false: a tap does not change the choice (the segment stays unselected). */
    private fun runPaint(theme: KitTheme, follow: Boolean, block: ComposeUiTest.(Paint) -> Unit) {
        val paint = Paint()
        runKitTest(theme = theme, motion = MotionPolicy.Off, content = {
            paint.sources.forEachIndexed { i, s -> LaunchedEffect(s) { s.interactions.collect { paint.states[i].take(it) } } }
            Box(Modifier.width(320.dp)) { PaintControl(paint, follow) }
        }) {
            waitForIdle()
            block(paint)
        }
    }

    @Composable
    private fun PaintControl(paint: Paint, follow: Boolean) {
        EwmSegmentedControl(
            listOf(
                EwmSegment(0, "Fill", glyph = EwmSegmentGlyph(bold = true)),
                EwmSegment(1, "Stroke", glyph = EwmSegmentGlyph(outline = true)),
            ),
            paint.selected,
            { if (follow) paint.selected = it },
            "paint",
            Modifier.fillMaxWidth(),
            itemTestTag = { "segment-$it" },
            interactionSources = paint.sources,
        )
    }

    /** The segment's block at its leading edge, clear of the glyph and label. */
    private fun ComposeUiTest.block(index: Int): Color {
        waitForIdle()
        val map = onNodeWithTag("segment-$index").captureToImage().toPixelMap()
        return map[10, map.height / 2]
    }

    private fun ComposeUiTest.assertStrokeAtRest(paint: Paint, after: String) {
        // A tap on an unselected segment keeps its ground while the selection it made is on its way
        // (SelectionHoldMs); here the host never takes it, so wait that out first.
        mainClock.advanceTimeBy(SelectionHoldMs + 100)
        assertEquals(colors.field, block(1), "$after: Stroke shows a block (the track should show through)")
        assertTrue(paint.states[1].hovers.isEmpty(), "$after: Stroke's source still reports hover")
        assertTrue(paint.states[1].presses.isEmpty(), "$after: Stroke's source still reports a press")
    }

    /** The phone's sequence with the desktop's touch input: passes before and after the fix. */
    @Test
    fun touchTaps_leaveTheUnselectedSegmentAtRest() = runPaint(KitTheme.DarkTouch, follow = true) { paint ->
        onNodeWithTag("segment-1").performTouchInput { click() }
        waitForIdle()
        assertEquals(1, paint.selected)
        onNodeWithTag("segment-0").performTouchInput { click() }
        waitForIdle()
        assertEquals(0, paint.selected)
        assertStrokeAtRest(paint, "tap Stroke, tap Fill")
    }

    /** A hover the source still reports (its Exit never came) ends when a finger touches the control. */
    @Test
    fun leftOverHover_endsWhenAFingerTouches() = runPaint(KitTheme.DarkTouch, follow = false) { paint ->
        runOnIdle { check(paint.sources[1].tryEmit(HoverInteraction.Enter())) }
        assertEquals(colors.hover, block(1), "Stroke shows the hover ground")
        onNodeWithTag("segment-1").performTouchInput { click() }
        assertStrokeAtRest(paint, "touch after a hover")
    }

    /** A press the gesture left open (its Release never came) is closed once the finger is up. */
    @Test
    fun leftOverPress_isClosedWhenTheFingerLifts() = runPaint(KitTheme.DarkTouch, follow = false) { paint ->
        onNodeWithTag("segment-1").performTouchInput { down(center) }
        runOnIdle { check(paint.sources[1].tryEmit(PressInteraction.Press(Offset.Zero))) }
        assertEquals(colors.pressed, block(1), "held: Stroke shows the pressed ground")
        onNodeWithTag("segment-1").performTouchInput { up() }
        assertStrokeAtRest(paint, "finger up")
    }

    /** Mouse: hover and pressed feedback still show, and a click keeps the hover. */
    @Test
    fun mouse_hoverAndPress_stillShow() = runPaint(KitTheme.DarkPointer, follow = false) { paint ->
        val stroke = onNodeWithTag("segment-1")
        stroke.performMouseInput { moveTo(center) }
        assertEquals(colors.hover, block(1), "hovered")
        stroke.performMouseInput { press() }
        assertEquals(colors.pressed, block(1), "pressed")
        stroke.performMouseInput { release() }
        // The click's pressed ground waits for the selection (SelectionHoldMs); the host never takes it.
        mainClock.advanceTimeBy(SelectionHoldMs + 100)
        assertEquals(colors.hover, block(1), "released, still hovered")
        assertTrue(paint.states[1].presses.isEmpty())
        assertEquals(1, paint.states[1].hovers.size)
        stroke.performMouseInput { moveTo(Offset(-40f, -40f)) }
        assertEquals(colors.field, block(1), "the mouse left")
    }
}
