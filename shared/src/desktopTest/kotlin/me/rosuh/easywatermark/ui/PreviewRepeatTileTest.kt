package me.rosuh.easywatermark.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.desktopTextRasterEnv
import me.rosuh.easywatermark.render.drawWatermarkTiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [withPreviewRepeatTile]: fewer preview draws, the same pixels as one draw per cell. */
class PreviewRepeatTileTest {

    private val env = desktopTextRasterEnv()
    private val photoW = 1440
    private val photoH = 1920

    private fun overlayFor(wm: WaterMark, ox: Float = 0.5f, oy: Float = 0.5f): OverlayCell =
        overlayCellFrom(CommonWatermarkPipeline.composeCellRaster(photoW, wm, env), wm, ox, oy, photoW)

    private fun drawPhotoSpace(block: DrawScope.() -> Unit): IntArray {
        val out = ImageBitmap(photoW, photoH, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(photoW.toFloat(), photoH.toFloat()), block)
        return IntArray(photoW * photoH).also { out.readPixels(it) }
    }

    @Test
    fun smallRepeatCell_stitchesWholeCells_andPaintsTheSamePixelsAsTheCellLoop() {
        for ((size, degree) in listOf(1f to 315f, 3f to 0f, 6f to 90f, 8f to 45f)) {
            // REPEAT places by the config's repeat offset (a whole-pixel phase here).
            val wm = WaterMark.default.copy(textSize = size, degree = degree, repeatOffsetX = 0.25f, repeatOffsetY = 0.5f)
            val loop = overlayFor(wm)
            val stitched = loop.withPreviewRepeatTile()
            val tile = assertNotNull(stitched.previewRepeatTile, "size $size: a small cell gets a tile")
            assertSame(loop.cell, tile.source)
            assertEquals(0, tile.bitmap.width % loop.logicalWidth, "whole cells across")
            assertEquals(0, tile.bitmap.height % loop.logicalHeight, "whole cells down")
            assertTrue(tile.bitmap.width >= 256 && tile.bitmap.height >= 256 && tile.bitmap.width <= 512 && tile.bitmap.height <= 512)

            val expected = drawPhotoSpace {
                drawWatermarkTiles(
                    cell = loop.cell, tileMode = loop.tileMode, destWidth = photoW.toFloat(), destHeight = photoH.toFloat(),
                    offsetX = loop.offsetX, offsetY = loop.offsetY, alpha = loop.alpha,
                    tileWidth = loop.logicalWidth, tileHeight = loop.logicalHeight,
                )
            }
            val actual = drawPhotoSpace { drawOverlayTiles(stitched, photoW.toFloat(), photoH.toFloat()) }
            val differing = expected.indices.count { expected[it] != actual[it] }
            assertEquals(0, differing, "size $size degree $degree: stitched tiles must paint the cell loop's pixels")
        }
    }

    @Test
    fun largeClampOrSwappedCell_keepsTheCellLoop() {
        val large = overlayFor(WaterMark.default.copy(textSize = 100f))
        assertNull(large.withPreviewRepeatTile().previewRepeatTile, "a large cell draws alone")
        val default = overlayFor(WaterMark.default)
        assertNull(default.withPreviewRepeatTile().previewRepeatTile, "the default size takes few cells: no tile")

        val clamp = overlayFor(WaterMark.default.copy(textSize = 2f, tileMode = WatermarkTileMode.CLAMP))
        assertNull(clamp.withPreviewRepeatTile().previewRepeatTile, "CLAMP draws one cell")

        // A gesture draft swaps the cell on a copy: the stale tile must not be drawn for it.
        val small = overlayFor(WaterMark.default.copy(textSize = 2f)).withPreviewRepeatTile()
        val other = overlayFor(WaterMark.default.copy(textSize = 3f))
        val swapped = small.copy(cell = other.cell, logicalWidth = other.logicalWidth, logicalHeight = other.logicalHeight,
            drawWidth = other.drawWidth, drawHeight = other.drawHeight)
        val expected = drawPhotoSpace {
            drawWatermarkTiles(
                cell = other.cell, tileMode = other.tileMode, destWidth = photoW.toFloat(), destHeight = photoH.toFloat(),
                offsetX = swapped.offsetX, offsetY = swapped.offsetY, alpha = swapped.alpha,
                tileWidth = other.logicalWidth, tileHeight = other.logicalHeight,
            )
        }
        val actual = drawPhotoSpace { drawOverlayTiles(swapped, photoW.toFloat(), photoH.toFloat()) }
        assertTrue(expected.contentEquals(actual), "a swapped cell draws itself, not the old tile")
    }
}
