package me.rosuh.easywatermark.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy

/**
 * Over the remove target the dragged watermark shrinks to 0.72 and fades to 0.45 (`PreviewGestures`).
 * The shrink is scale (guide 05, ADR-0044-D2): under Reduced the watermark keeps its size on every
 * frame and only fades; under Full it still shrinks over `dur-panel`.
 *
 * The watermark is drawn on the stage, not a node, so the test reads its top edge from the stage's
 * image: the first row, above the remove target (which draws over it), with a red-tinted pixel. A
 * red cell on a white photo keeps that edge sharp at any opacity, so the fade does not move it.
 */
@OptIn(ExperimentalTestApi::class)
class PreviewTrashMotionUiTest {
    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
        return bitmap
    }

    private class Armed(val unarmedTop: Int, val moveY: Float, val frames: List<Int>, val settled: Int)

    /**
     * Drags a 200 × 120 CLAMP watermark (centred on the photo) past the touch slop, then, with the clock paused,
     * onto the remove target; records the watermark's top edge on each of [count] frames, then settled.
     */
    private fun armUnder(policy: MotionPolicy, count: Int = 16): Armed {
        var result: Armed? = null
        runComposeUiTest {
            val photo = bitmap(300, 300, Color.White)
            val cell = bitmap(200, 120, Color.Red)
            val config = WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, degree = 0f)
            // Top-left fractions that centre the cell on the photo: (300 - 200) / 2, (300 - 120) / 2.
            val overlay = overlayCellFrom(cell, config, 50f / 300f, 90f / 300f, 300)
            setContent {
                AppTheme {
                    ProvideMotionPolicy(policy) {
                        CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {}, {}, onClear = {})) {
                            LiveOverlayPreview(
                                OverlayPreviewChrome.LiveLayers,
                                photo,
                                overlay,
                                null,
                                modifier = Modifier.size(width = 300.dp, height = 348.dp),
                                onOffsetCommit = { _, _ -> },
                                renderGestureCell = { cell },
                            )
                        }
                    }
                }
            }
            val surface = onNodeWithTag("previewGestureSurface")
            val surfaceBounds = surface.fetchSemanticsNode().boundsInRoot
            val start = Offset(surfaceBounds.width / 2f, surfaceBounds.height / 2f)
            val nudge = start + Offset(0f, 40f)
            surface.performTouchInput { down(start); moveTo(nudge) }
            waitForIdle()
            val zone = onNodeWithTag("previewDragTrashZone").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val zoneTop = (zone.top - surfaceBounds.top).toInt()
            val trash = zone.center - surfaceBounds.topLeft
            val unarmedTop = topEdge(zoneTop)

            mainClock.autoAdvance = false
            val frames = mutableListOf<Int>()
            try {
                surface.performTouchInput { moveTo(trash) }
                repeat(count) {
                    mainClock.advanceTimeByFrame()
                    frames += topEdge(zoneTop)
                }
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            onNodeWithTag("previewDragTrashArmed").assertIsDisplayed()
            result = Armed(unarmedTop, trash.y - nudge.y, frames, topEdge(zoneTop))
            surface.performTouchInput { up() }
        }
        return result!!
    }

    /** The first stage row above [limit] with a red-tinted pixel: the watermark's top edge. */
    private fun ComposeUiTest.topEdge(limit: Int): Int {
        val map = onNodeWithTag("previewGestureSurface").captureToImage().toPixelMap()
        for (y in 0 until minOf(limit, map.height)) {
            for (x in 0 until map.width) {
                val c = map[x, y]
                if (c.red - c.green > 0.2f && c.red - c.blue > 0.2f) return y
            }
        }
        error("no watermark above the remove target")
    }

    @Test
    fun trashShrink_underReducedMotion_keepsTheWatermarksSizeOnEveryFrame() {
        val armed = armUnder(MotionPolicy.Reduced)
        // Full size over the target: the top edge only follows the finger.
        val expected = armed.unarmedTop + armed.moveY
        assertTrue(abs(armed.settled - expected) <= 1f, "the watermark shrank: top ${armed.settled}, full size at $expected")
        armed.frames.forEachIndexed { i, top ->
            assertTrue(top == armed.settled, "top edge $top on frame ${i + 1}, rests at ${armed.settled}")
        }
    }

    @Test
    fun trashShrink_underFullMotion_shrinksOverFrames() {
        val armed = armUnder(MotionPolicy.Full)
        val fullSize = armed.unarmedTop + armed.moveY
        // 0.72 about the centre lowers the top edge of a 120-high cell by about 17.
        assertTrue(armed.settled - fullSize > 12f, "the watermark did not shrink: top ${armed.settled}, full size at $fullSize")
        assertTrue(
            armed.frames.any { abs(it - fullSize) > 1f && it != armed.settled },
            "no frame between full size and the shrunk size: ${armed.frames}",
        )
    }
}
