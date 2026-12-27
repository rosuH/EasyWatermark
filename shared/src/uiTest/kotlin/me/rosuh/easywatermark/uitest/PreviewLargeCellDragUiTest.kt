package me.rosuh.easywatermark.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.ui.theme.AppTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Dragging a REPEAT mark whose cell is larger than the photo. All places are fractions of the photo. */
@OptIn(ExperimentalTestApi::class)
class PreviewLargeCellDragUiTest {

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap = ImageBitmap(width, height).also { out ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
    }

    private val surface = "previewGestureSurface"

    private fun ComposeUiTest.tap(x: Float, y: Float) {
        onNodeWithTag(surface).performTouchInput { click(Offset(width * x, height * y)) }
    }

    /** Presses at [from] and moves to [to], without lifting the finger. */
    private fun ComposeUiTest.drag(from: Offset, to: Offset) {
        onNodeWithTag(surface).performTouchInput {
            down(Offset(width * from.x, height * from.y))
            moveTo(Offset(width * to.x, height * to.y))
        }
    }

    /** Middle of the red pixels on the screen; at an edge only the part in the photo counts. */
    private fun ComposeUiTest.shownAt(): Offset {
        waitForIdle()
        val map = onNodeWithTag(surface).captureToImage().toPixelMap()
        val red = (0 until map.width * map.height).filter {
            val c = map[it % map.width, it / map.width]
            c.red > .8f && c.green < .2f && c.blue < .2f
        }
        assertTrue(red.isNotEmpty(), "a mark must show")
        val xs = red.map { it % map.width }
        val ys = red.map { it / map.width }
        return Offset((xs.min() + xs.max() + 1) / 2f / map.width, (ys.min() + ys.max() + 1) / 2f / map.height)
    }

    private fun assertAt(expected: Offset, actual: Offset, what: String) =
        assertTrue(abs(expected.x - actual.x) < .02f && abs(expected.y - actual.y) < .02f, "$what: expected $expected, was $actual")

    @Test
    fun followsTheFinger_stopsAtTheEdge_andStartsAgainAtOnce() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        // As a wide gap leaves it: the cell holds only its content, in the middle of a larger pitch.
        val cell = RasteredWatermarkCell(bitmap(60, 30, Color.Red), logicalWidth = 1000, logicalHeight = 700, drawWidth = 60, drawHeight = 30)
        var config by mutableStateOf(WaterMark.default)
        val changes = mutableListOf<WatermarkConfigChange.Transform>()
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {
                    val value = it as WatermarkConfigChange.Transform
                    changes += value
                    config = config.copy(repeatOffsetX = value.repeatOffsetX!!, repeatOffsetY = value.repeatOffsetY!!)
                }, {})) {
                    LiveOverlayPreview(OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, config, 0f, 0f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> error("REPEAT never commits a Session offset") },
                        renderGestureCellRaster = { cell })
                }
            }
        }
        assertAt(Offset(.5f, .5f), shownAt(), "before any drag")
        tap(.2f, .2f)
        onNodeWithTag("previewViewTarget").assertExists()
        tap(.5f, .5f)
        onNodeWithTag("previewWatermarkTarget").assertExists()

        drag(Offset(.5f, .5f), Offset(.7f, .3f))
        assertAt(Offset(.7f, .3f), shownAt(), "under the finger")
        // On past the right edge: its centre stays there, so its left half (.9 to 1) shows.
        onNodeWithTag(surface).performTouchInput { moveTo(Offset(width * 1.6f, height * .3f)) }
        assertAt(Offset(.95f, .3f), shownAt(), "at the edge")
        onNodeWithTag(surface).performTouchInput { up() }
        waitUntil { changes.size == 1 }
        assertAt(Offset(.95f, .3f), shownAt(), "after the release")
        runOnIdle {
            assertEquals(.5f, changes.single().repeatOffsetX!!, .001f)
            assertEquals(-.2f, changes.single().repeatOffsetY!!, .001f)
        }

        drag(Offset(.9f, .3f), Offset(.6f, .3f))
        assertAt(Offset(.7f, .3f), shownAt(), "back from the edge")
        onNodeWithTag(surface).performTouchInput { up() }
        waitUntil { changes.size == 2 }
        assertAt(Offset(.7f, .3f), shownAt(), "after the second release")
        runOnIdle { assertEquals(.2f, changes.last().repeatOffsetX!!, .001f) }

        // The mark is hit where it shows now, and not where it was.
        tap(.5f, .5f)
        onNodeWithTag("previewViewTarget").assertExists()
        tap(.7f, .3f)
        onNodeWithTag("previewWatermarkTarget").assertExists()
    }

    /** An offset of an earlier, smaller cell can lie far outside: the drag starts from the mark that shows. */
    @Test
    fun aDragFromAStaleOffset_startsWhereTheMarkShows() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = RasteredWatermarkCell(bitmap(60, 30, Color.Red), logicalWidth = 1000, logicalHeight = 700, drawWidth = 60, drawHeight = 30)
        var config by mutableStateOf(WaterMark.default.copy(repeatOffsetX = -1.1f, repeatOffsetY = 0f))
        val changes = mutableListOf<WatermarkConfigChange.Transform>()
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {
                    val value = it as WatermarkConfigChange.Transform
                    changes += value
                    config = config.copy(repeatOffsetX = value.repeatOffsetX!!, repeatOffsetY = value.repeatOffsetY!!)
                }, {})) {
                    LiveOverlayPreview(OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, config, 0f, 0f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> error("REPEAT never commits a Session offset") },
                        renderGestureCellRaster = { cell })
                }
            }
        }
        // A photo width further on, where a cell as large as the photo would show it.
        assertAt(Offset(.4f, .5f), shownAt(), "before the drag")
        tap(.4f, .5f)
        onNodeWithTag("previewWatermarkTarget").assertExists()
        drag(Offset(.4f, .5f), Offset(.3f, .5f))
        assertAt(Offset(.3f, .5f), shownAt(), "under the finger")
        onNodeWithTag(surface).performTouchInput { up() }
        waitUntil { changes.size == 1 }
        runOnIdle { assertEquals(-.2f, changes.single().repeatOffsetX!!, .001f) }
    }

    /** The cell is little larger than the photo: marks show at both edges, and either can be pulled in. */
    @Test
    fun theMarkAtTheOtherEdge_canBeDraggedIn() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = RasteredWatermarkCell(bitmap(240, 30, Color.Red), logicalWidth = 330, logicalHeight = 700, drawWidth = 240, drawHeight = 30)
        var config by mutableStateOf(WaterMark.default.copy(repeatOffsetX = .5f, repeatOffsetY = 0f))
        val changes = mutableListOf<WatermarkConfigChange.Transform>()
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {
                    val value = it as WatermarkConfigChange.Transform
                    changes += value
                    config = config.copy(repeatOffsetX = value.repeatOffsetX!!, repeatOffsetY = value.repeatOffsetY!!)
                }, {})) {
                    LiveOverlayPreview(OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, config, 0f, 0f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> error("REPEAT never commits a Session offset") },
                        renderGestureCellRaster = { cell })
                }
            }
        }
        tap(.1f, .5f)
        onNodeWithTag("previewWatermarkTarget").assertExists()
        onNodeWithTag(surface).performTouchInput {
            down(Offset(width * .1f, height * .5f))
            for (step in 1..5) moveTo(Offset(width * (.1f + step * .1f), height * .5f))
        }
        // Its centre was 30 px outside the left edge and is now 120 px inside.
        assertAt(Offset(.4f, .5f), shownAt(), "under the finger")
        onNodeWithTag(surface).performTouchInput { up() }
        waitUntil { changes.size == 1 }
        assertAt(Offset(.4f, .5f), shownAt(), "after the release")
        runOnIdle { assertEquals(-.1f, changes.single().repeatOffsetX!!, .003f) }
    }

    /** The pitch grows past the photo between two fingers: the held mark stays where it was. */
    @Test
    fun aPinchPastThePhoto_keepsTheHeldMarkInPlace() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val mark = bitmap(60, 30, Color.Red)
        val fitting = RasteredWatermarkCell(mark, logicalWidth = 200, logicalHeight = 200, drawWidth = 60, drawHeight = 30)
        val large = RasteredWatermarkCell(mark, logicalWidth = 1000, logicalHeight = 700, drawWidth = 60, drawHeight = 30)
        val start = WaterMark.default
        var config by mutableStateOf(start)
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {
                    val value = it as WatermarkConfigChange.Transform
                    config = config.copy(
                        textSize = value.size, degree = value.degree,
                        repeatOffsetX = value.repeatOffsetX!!, repeatOffsetY = value.repeatOffsetY!!,
                    )
                }, {})) {
                    val shown = if (config == start) fitting else large
                    LiveOverlayPreview(OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(shown, config, 0f, 0f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> error("REPEAT never commits a Session offset") },
                        renderGestureCellRaster = { large })
                }
            }
        }
        tap(1 / 3f, 1 / 3f)
        onNodeWithTag("previewWatermarkTarget").assertExists()
        onNodeWithTag(surface).performTouchInput {
            down(0, Offset(width * .4f, height * .5f))
            down(1, Offset(width * .6f, height * .5f))
            updatePointerTo(0, Offset(width * .2f, height * .5f))
            updatePointerTo(1, Offset(width * .8f, height * .5f))
            move()
        }
        assertAt(Offset(1 / 3f, 1 / 3f), shownAt(), "between the fingers")
        onNodeWithTag(surface).performTouchInput { up(0); up(1) }
        waitUntil { config != start }
        assertAt(Offset(1 / 3f, 1 / 3f), shownAt(), "after the release")
    }
}
