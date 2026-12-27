package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What an export draws for one photo is native memory that the garbage collector does not see: it must
 * be gone with the photo, and nothing that somebody else still draws may go with it.
 */
class WatermarkExportReleaseTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
    private val made = mutableListOf<ImageBitmap>()

    /** Too large for the memo, so every photo draws its own cell. */
    private val sticker = picture(600, 450)
    private val mark = WaterMark.default.copy(markMode = WatermarkMode.Image, textSize = size(1f), hGap = 0, vGap = 0, degree = 315f)

    /** The text size for a sticker at [scale] times its own pixels. */
    private fun size(scale: Float) = textSizeForIconScale(scale, 1600, sticker)

    /** Every way a sticker cell is made and drawn, with the number of bitmaps that takes. */
    private val largeStickerExports = mapOf(
        "sticker at its own size" to (mark to 1),
        "one decal" to (mark.copy(tileMode = WatermarkTileMode.CLAMP) to 1),
        "scaled sticker" to (mark.copy(textSize = size(.5f)) to 2),
        "cropped cell" to (mark.copy(textSize = size(.5f), hGap = 150) to 3),
        "stitched tile, in one pass and in two" to (mark.copy(textSize = size(1f / 14)) to 7),
        "wide gaps" to (mark.copy(textSize = size(13f / 14), hGap = 300, vGap = 300) to 2),
        "cell above the size limit" to (mark.copy(textSize = size(60f / 14)) to 2),
    )

    @BeforeTest
    fun watch() {
        CommonWatermarkPipeline.clearCellMemo()
        drawnBitmapForTests = { made += it }
    }

    @AfterTest
    fun unwatch() {
        drawnBitmapForTests = null
        CommonWatermarkPipeline.clearCellMemo()
    }

    private fun picture(width: Int, height: Int) = ImageBitmap(width, height, ImageBitmapConfig.Argb8888).also {
        it.drawInto {
            drawRect(Color.Red, Offset.Zero, Size(width / 2f, height.toFloat()))
            drawRect(Color.Blue.copy(alpha = .4f), Offset(width / 2f, height / 4f), Size(width / 3f, height / 2f))
        }
    }

    private fun photo() = ImageBitmap(1600, 1200, ImageBitmapConfig.Argb8888).also { it.drawInto { drawRect(Color.Gray) } }

    private fun drawnPixels(bitmap: ImageBitmap): IntArray {
        // Skia would end the process instead of the test.
        assertFalse(bitmap.isReleased(), "released, but still in use")
        val out = ImageBitmap(bitmap.width, bitmap.height, ImageBitmapConfig.Argb8888)
        out.drawInto { drawImage(bitmap) }
        return IntArray(out.width * out.height).also { out.readPixels(it) }
    }

    private fun assertAllReleased(name: String) {
        assertEquals(emptyList(), made.filterNot { it.isReleased() }.map { "${it.width}x${it.height}" }, "$name: left behind")
    }

    @Test
    fun composeInto_largeSticker_leavesNothingBehind() {
        val stickerPixels = drawnPixels(sticker)
        for ((name, export) in largeStickerExports) {
            val (config, bitmaps) = export
            made.clear()
            CommonWatermarkPipeline.composeInto(photo(), config, env, sticker)
            assertEquals(bitmaps, made.size, "$name: bitmaps made")
            assertAllReleased(name)
            assertTrue(stickerPixels.contentEquals(drawnPixels(sticker)), "$name: the sticker")
        }
    }

    @Test
    fun compose_largeSticker_leavesOnlyTheResult() {
        for ((name, export) in largeStickerExports) {
            made.clear()
            val background = photo()
            val result = CommonWatermarkPipeline.compose(background, export.first, env, sticker)
            assertTrue(made.removeAll { it === result }, name)
            assertAllReleased(name)
            val inPlace = photo().also { CommonWatermarkPipeline.composeInto(it, export.first, env, sticker) }
            assertTrue(drawnPixels(inPlace).contentEquals(drawnPixels(result)), "$name: same pixels")
            assertFalse(drawnPixels(background).contentEquals(drawnPixels(result)), "$name: the watermark shows")
        }
    }

    /** The first bitmap cannot be drawn, then the second, and so on. */
    @Test
    fun aFailedExport_leavesNothingBehind() {
        class NoMemory : RuntimeException()
        for ((name, export) in largeStickerExports) {
            val (config, bitmaps) = export
            for (failing in 0..bitmaps) for (inPlace in listOf(true, false)) {
                // compose makes one more: the copy of the photo.
                if (inPlace && failing == bitmaps) continue
                made.clear()
                drawnBitmapForTests = {
                    made += it
                    if (made.size > failing) throw NoMemory()
                }
                assertFailsWith<NoMemory>(name) {
                    if (inPlace) {
                        CommonWatermarkPipeline.composeInto(photo(), config, env, sticker)
                    } else {
                        CommonWatermarkPipeline.compose(photo(), config, env, sticker)
                    }
                }
                assertEquals(failing + 1, made.size, name)
                assertAllReleased("$name, bitmap $failing fails, in place $inPlace")
            }
        }
        assertFalse(sticker.isReleased())
    }

    /** A sticker many times larger than it is drawn is reduced in steps, and each is freed by the next. */
    @Test
    fun aStickerReducedInSteps_keepsTwoOfThemAtMost() {
        val sizes = mutableListOf<IntSize>()
        drawnBitmapForTests = { next ->
            // [next] is not drawn yet, so the one it is made from is still needed.
            val alive = made.filterNot { it.isReleased() }
            assertTrue(alive.size <= 1 && alive.all { it === made.last() }, "${alive.size} kept for ${next.width}x${next.height}")
            made += next
            sizes += IntSize(next.width, next.height)
        }
        val cell = CommonWatermarkPipeline.composeIconCellRaster(1600, mark.copy(textSize = size(1f / 14)), sticker)
        assertEquals(listOf(300, 150, 84, 42), sizes.dropLast(1).map { it.width })
        assertEquals(listOf(cell.bitmap), made.filterNot { it.isReleased() })
        assertFalse(sticker.isReleased())
    }

    @Test
    fun theStepsOfAReduction_skipNoPixelAndStaySmall() {
        val limit = 4L * WatermarkCellComposer.MAX_CELL_RASTER_EDGE_PX * WatermarkCellComposer.MAX_CELL_RASTER_EDGE_PX
        for (from in listOf(IntSize(4096, 4096), IntSize(4001, 2999), IntSize(1000, 1000), IntSize(4096, 7), IntSize(3, 900))) {
            for (percent in 1..100) {
                val to = IntSize((from.width * percent / 100).coerceAtLeast(1), (from.height * percent / 100).coerceAtLeast(1))
                var at = from
                var steps = 0
                while (at != to) {
                    val next = WatermarkCellComposer.iconScaleStep(at, to)
                    val case = "$from to $to: $at to $next"
                    assertTrue(at.width <= 2 * next.width && at.height <= 2 * next.height, case)
                    assertTrue(next.width in to.width..at.width && next.height in to.height..at.height, case)
                    val bytes = 4L * next.width * next.height
                    // Half of an odd edge is rounded up.
                    assertTrue(next == to || bytes <= limit || bytes <= (at.width + 1L) * (at.height + 1L), "$case: $bytes bytes")
                    at = next
                    assertTrue(++steps < 20, "$case: no end")
                }
            }
        }
        assertEquals(IntSize(512, 300), WatermarkCellComposer.iconScaleStep(IntSize(100, 100), IntSize(512, 300)), "enlarged at once")
    }

    @Test
    fun aStickerThatCannotBeDrawn_leavesNothingBehind() {
        val notSkia = object : ImageBitmap by sticker {}
        for ((name, export) in largeStickerExports) {
            made.clear()
            assertFailsWith<UnsupportedOperationException>(name) {
                CommonWatermarkPipeline.compose(photo(), export.first, env, notSkia)
            }
            assertTrue(made.isNotEmpty())
            assertAllReleased(name)
        }
    }

    /** The preview keeps its cell on screen while an export of the same sticker runs. */
    @Test
    fun aPreviewCellOfALargeSticker_survivesTheExport() {
        val config = mark.copy(textSize = 1f)
        val cell = CommonWatermarkPipeline.composeCellRaster(1600, config, env, sticker).bitmap
        assertEquals(listOf(cell), made.filterNot { it.isReleased() }, "only the cell itself is handed out")
        val tile = assertNotNull(CommonWatermarkPipeline.repeatTileFor(cell))
        val before = drawnPixels(cell) to drawnPixels(tile)
        CommonWatermarkPipeline.composeInto(photo(), config, env, sticker)
        assertTrue(before.first.contentEquals(drawnPixels(cell)))
        assertTrue(before.second.contentEquals(drawnPixels(tile)))
        assertEquals(setOf(cell, tile), made.filterNot { it.isReleased() }.toSet())
    }

    @Test
    fun memoisedCellTileAndCrop_surviveTheExport() {
        val text = WaterMark.default.copy(textSize = 1f, hGap = 0, vGap = 0)
        val icon = picture(200, 150)
        for ((name, config) in mapOf(
            "text tile" to text,
            "text crop" to text.copy(textSize = 4f, hGap = 200),
            "icon tile" to mark.copy(textSize = 2f),
            "icon crop" to mark.copy(textSize = 7f, hGap = 200),
        )) {
            made.clear()
            val cell = CommonWatermarkPipeline.composeCellRaster(1600, config, env, icon).bitmap
            val before = drawnPixels(cell)
            val first = photo().also { CommonWatermarkPipeline.composeInto(it, config, env, icon) }
            val derived = if (name.endsWith("tile")) {
                assertNotNull(CommonWatermarkPipeline.repeatTileOrNull(cell), name)
            } else {
                assertNotNull(CommonWatermarkPipeline.inkFor(cell) { error("$name: the crop is not kept") }).bitmap
            }
            assertTrue(before.contentEquals(drawnPixels(cell)), "$name: the cell")
            drawnPixels(derived)
            val drawn = made.size
            val second = photo().also { CommonWatermarkPipeline.composeInto(it, config, env, icon) }
            assertEquals(drawn, made.size, "$name: the second photo draws no new bitmap")
            assertTrue(drawnPixels(first).contentEquals(drawnPixels(second)), name)
            val kept = setOfNotNull(cell, derived, CommonWatermarkPipeline.repeatTileOrNull(cell))
            assertEquals(kept, made.filterNot { it.isReleased() }.toSet(), "$name: only those are left")
        }
    }

    /** Two exports crop one kept cell at the same time: the later one must take over the first crop. */
    @Test
    fun aSecondTileOrCropOfAKeptCell_neverReplacesTheFirst() {
        val memo = WatermarkCellMemo()
        val cell = picture(20, 20)
        memo.put("key", RasteredWatermarkCell(cell))
        val tile = picture(40, 40)
        assertSame(tile, memo.putRepeatTile(cell, tile))
        assertSame(tile, memo.putRepeatTile(cell, picture(40, 40)))
        val ink = CellInk(picture(10, 10), 0, 0)
        assertSame(ink, memo.putInk(cell, ink))
        assertSame(ink, memo.putInk(cell, CellInk(picture(10, 10), 0, 0)))
        val other = picture(20, 20)
        assertEquals(null, memo.putRepeatTile(other, tile))
        assertEquals(null, memo.putInk(other, ink))
    }
}
