@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The modal layers enter with motion at each level (guide 05, ADR-0044-D2/D4): the Sheet (export on
 * phones) rises from the bottom edge and the Dialog grows from 0.97 while fading under Full; under
 * Reduced both only fade, in place; under Off they stand at rest, opaque, from their first frame.
 *
 * Regression (owner, iPhone: 「导出弹窗进入时依然没有动画」): Compose Multiplatform 1.12 on iOS sets the
 * composition's `MotionDurationScale` to 0 while Reduce Motion is on, which ends every Compose
 * transition on its first frame, so the Reduced fade the host asks for never showed. The
 * [IosReduceMotion] runs below put the same zero scale in the test's effect context.
 */
class EwmModalEnterMotionUiTest {

    /** What CMP 1.12's iOS container puts in the composition's coroutine context under Reduce Motion. */
    private object IosReduceMotion : MotionDurationScale {
        override val scaleFactor: Float = 0f
    }

    private val window = DpSize(480.dp, 800.dp)

    /** One frame of the opening: where the panel is and the colour of a fixed point inside its resting place. */
    private class Frame(val bounds: Rect?, val ink: Color)

    private class Opening(val rest: Rect, val restInk: Color, val before: Color, val frames: List<Frame>)

    private fun opening(
        motion: MotionPolicy,
        platform: CoroutineContext,
        frames: Int = 30,
        layer: @Composable (open: Boolean) -> Unit,
    ): Opening {
        var result: Opening? = null
        runSkikoComposeUiTest(Size(window.width.value, window.height.value), Density(1f), effectContext = platform) {
            var open by mutableStateOf(false)
            setContent {
                KitTestHost(KitTheme.DarkTouch, window, motion) {
                    Box(Modifier.fillMaxSize().background(Color.White))
                    layer(open)
                }
            }
            // Where the panel rests and how that place looks with it there, then without it.
            runOnIdle { open = true }
            waitForIdle()
            val rest = panelBounds() ?: error("the panel never showed")
            // Inside the panel, clear of its rounded corners, text and buttons: its own fill.
            val probeX = rest.left + 6f
            val probeY = rest.bottom - 6f
            val restInk = inkAt(probeX, probeY)
            runOnIdle { open = false }
            waitForIdle()
            val before = inkAt(probeX, probeY)

            mainClock.autoAdvance = false
            runOnUiThread { open = true }
            val seen = List(frames) {
                mainClock.advanceTimeByFrame()
                Frame(panelBounds(), inkAt(probeX, probeY))
            }
            mainClock.autoAdvance = true
            waitForIdle()
            result = Opening(rest, restInk, before, seen)
        }
        return result!!
    }

    private fun ComposeUiTest.panelBounds(): Rect? =
        onAllNodesWithTag(Panel, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    private fun ComposeUiTest.inkAt(x: Float, y: Float): Color =
        onAllNodes(isRoot()).onFirst().captureToImage().toPixelMap()[x.toInt(), y.toInt()]

    @Composable
    private fun Sheet(open: Boolean) {
        EwmSheet(visible = open, onDismissRequest = {}, title = "Export", modifier = Modifier.testTag(Panel)) {
            EwmText("Format")
        }
    }

    @Composable
    private fun Dialog(open: Boolean) {
        EwmDialog(
            visible = open,
            onDismissRequest = {},
            title = "Delete this template?",
            confirmButton = { TestButton("Delete") },
            dismissButton = { TestButton("Cancel") },
            modifier = Modifier.testTag(Panel),
        )
    }

    // region Full: travel or scale, not placed on the first frame, settled after the duration

    @Test
    fun sheet_full_risesFromTheBottomEdge() {
        val o = opening(MotionPolicy.Full, EmptyCoroutineContext) { Sheet(it) }
        o.assertMovesInThenRests()
        // It comes from below its resting place.
        assertTrue(o.frames.mapNotNull { it.bounds }.first().top > o.rest.top + 1f, "the sheet did not start below its place")
    }

    @Test
    fun dialog_full_growsIntoPlace() {
        val o = opening(MotionPolicy.Full, EmptyCoroutineContext) { Dialog(it) }
        o.assertMovesInThenRests()
        o.assertFadesIn()
    }

    // endregion

    // region Reduced: in place, but a fade, also with iOS's zero duration scale

    @Test
    fun sheet_reduced_fadesInPlace() {
        listOf<CoroutineContext>(EmptyCoroutineContext, IosReduceMotion).forEach { platform ->
            val o = opening(MotionPolicy.Reduced, platform) { Sheet(it) }
            withLabel(if (platform === IosReduceMotion) "iOS Reduce Motion scale 0" else "platform scale 1") {
                o.assertNeverMoves()
                o.assertFadesIn()
            }
        }
    }

    @Test
    fun dialog_reduced_fadesInPlace() {
        listOf<CoroutineContext>(EmptyCoroutineContext, IosReduceMotion).forEach { platform ->
            val o = opening(MotionPolicy.Reduced, platform) { Dialog(it) }
            withLabel(if (platform === IosReduceMotion) "iOS Reduce Motion scale 0" else "platform scale 1") {
                o.assertNeverMoves()
                o.assertFadesIn()
            }
        }
    }

    // endregion

    // region Off: a cut

    @Test
    fun sheetAndDialog_off_standAtRestFromTheirFirstFrame() {
        listOf<@Composable (Boolean) -> Unit>({ Sheet(it) }, { Dialog(it) }).forEach { layer ->
            val o = opening(MotionPolicy.Off, EmptyCoroutineContext, frames = 6) { layer(it) }
            o.assertNeverMoves()
            // A cut: the layer is either not drawn yet or drawn at rest and opaque, never in between.
            o.frames.forEachIndexed { i, f ->
                assertTrue(f.ink.near(o.before) || f.ink.near(o.restInk), "frame ${i + 1} is between the backdrop and the panel: ${f.ink}")
            }
            // The window composes on frame 1, the content joins at its target on the next, drawn on the third.
            val opaque = o.frames.indexOfFirst { it.ink.near(o.restInk) }
            assertTrue(opaque in 0..2, "the layer took ${opaque + 1} frames to show")
        }
    }

    // endregion

    private fun withLabel(label: String, block: () -> Unit) {
        try {
            block()
        } catch (e: AssertionError) {
            throw AssertionError("$label: ${e.message}", e)
        }
    }

    private fun Opening.assertMovesInThenRests() {
        val placed = frames.mapNotNull { it.bounds }
        assertTrue(placed.isNotEmpty(), "the panel never showed")
        assertTrue(!placed.first().near(rest), "the panel was already in place on its first frame: ${placed.first()}")
        assertTrue(placed.any { !it.near(rest) && it.top != placed.first().top }, "no frame between the start and the resting place")
        assertTrue(placed.last().near(rest), "the panel did not settle: ${placed.last()} vs $rest")
    }

    private fun Opening.assertNeverMoves() {
        frames.forEachIndexed { i, f ->
            f.bounds?.let { assertTrue(it.near(rest), "frame ${i + 1} moved or scaled the panel: $it vs $rest") }
        }
    }

    private fun Opening.assertFadesIn() {
        assertTrue(!restInk.near(before), "the probe cannot tell the panel from what is under it")
        val first = frames.first { it.bounds != null }
        assertTrue(!first.ink.near(restInk), "the panel was opaque on its first frame")
        assertTrue(
            frames.any { !it.ink.near(before) && !it.ink.near(restInk) },
            "no frame between the backdrop (${before}) and the panel (${restInk}): ${frames.map { it.ink }}",
        )
        assertTrue(frames.last().ink.near(restInk), "the panel did not end opaque: ${frames.last().ink} vs $restInk")
    }

    private fun Rect.near(other: Rect): Boolean =
        abs(left - other.left) <= 0.5f && abs(top - other.top) <= 0.5f &&
            abs(right - other.right) <= 0.5f && abs(bottom - other.bottom) <= 0.5f

    private fun Color.near(other: Color): Boolean =
        abs(red - other.red) <= Tolerance && abs(green - other.green) <= Tolerance && abs(blue - other.blue) <= Tolerance

    private companion object {
        const val Panel = "modal-panel"
        const val Tolerance = 2f / 255f
    }
}
