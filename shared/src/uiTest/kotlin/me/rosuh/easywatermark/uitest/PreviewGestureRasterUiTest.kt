package me.rosuh.easywatermark.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.test.ExperimentalTestApi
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
import me.rosuh.easywatermark.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Not local to the test: a local composable has no recompose scope of its own. */
@Composable
private fun InteractionReader(onRead: (PreviewInteraction?) -> Unit) {
    val interaction = LocalPreviewInteraction.current
    SideEffect { onRead(interaction) }
}

@OptIn(ExperimentalTestApi::class)
class PreviewGestureRasterUiTest {

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap = ImageBitmap(width, height).also { out ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
    }

    @Test
    fun repeatDrag_movesTheShownCell_withoutRasteringIt() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 30, Color.Red)
        var config by mutableStateOf(WaterMark.default)
        val changes = mutableListOf<WatermarkConfigChange.Transform>()
        var renders = 0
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
                        renderGestureCell = { renders++; cell })
                }
            }
        }
        onNodeWithTag("previewGestureSurface").performTouchInput { click(Offset(width * .5f, height * .45f)) }
        onNodeWithTag("previewGestureSurface").performTouchInput {
            down(Offset(width * .5f, height * .45f))
            moveTo(Offset(width * .6f, height * .55f))
            moveTo(Offset(width * .7f, height * .55f))
            up()
        }
        waitUntil { changes.size == 1 }
        runOnIdle {
            assertEquals(0, renders, "size and angle did not change")
            assertEquals(.2f, changes.single().repeatOffsetX!!, .02f)
        }
        // A second drag starts from the committed offset, again on the shown cell.
        onNodeWithTag("previewGestureSurface").performTouchInput {
            down(Offset(width * .5f, height * .45f))
            moveTo(Offset(width * .4f, height * .45f))
            up()
        }
        waitUntil { changes.size == 2 }
        runOnIdle { assertEquals(0, renders) }
    }

    @Test
    fun repeatPinch_stillRastersTheNewSize() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 30, Color.Red)
        val rendered = mutableListOf<WaterMark>()
        val config = WaterMark.default
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {}, {})) {
                    LiveOverlayPreview(OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, config, 0f, 0f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> }, renderGestureCell = { rendered += it; cell })
                }
            }
        }
        onNodeWithTag("previewGestureSurface").performTouchInput { click(Offset(width * .5f, height * .45f)) }
        onNodeWithTag("previewGestureSurface").performTouchInput {
            down(0, Offset(width * .4f, height * .5f))
            down(1, Offset(width * .6f, height * .5f))
            moveTo(0, Offset(width * .2f, height * .5f))
            moveTo(1, Offset(width * .8f, height * .5f))
            up(0); up(1)
        }
        waitUntil { rendered.isNotEmpty() }
        runOnIdle { assertTrue(rendered.last().textSize > config.textSize) }
    }

    @Test
    fun aNewInteraction_recomposesOnlyItsReaders() = runComposeUiTest {
        var config by mutableStateOf(WaterMark.default)
        var shell = 0
        var seen: WaterMark? = null
        val content: @Composable () -> Unit = {
            SideEffect { shell++ }
            InteractionReader { seen = it?.config }
        }
        setContent {
            // Two values, as both editor shells provide them.
            CompositionLocalProvider(
                LocalPreviewInteraction provides PreviewInteraction("photo", config, {}, {}),
                LocalEditorPreviewTextDraft provides null,
                content = content,
            )
        }
        runOnIdle { assertEquals(1, shell) }
        runOnIdle { config = config.copy(textSize = 20f) }
        runOnIdle {
            assertEquals(20f, seen?.textSize)
            assertEquals(1, shell, "the editor under the provider must not recompose per tick")
        }
    }
}
