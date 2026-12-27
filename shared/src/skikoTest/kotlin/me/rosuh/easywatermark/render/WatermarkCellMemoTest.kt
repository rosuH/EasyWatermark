package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.withPreviewRepeatTile
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WatermarkCellMemoTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
    private val text = WaterMark.default.copy(textSize = 2f)

    @BeforeTest
    fun clear() = CommonWatermarkPipeline.clearCellMemo()

    private fun cell(wm: WaterMark, width: Int = 1000, icon: ImageBitmap? = null, family: FontFamily? = null) =
        CommonWatermarkPipeline.composeCellRaster(width, wm, env, icon, family)

    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }

    private fun paint(bitmap: ImageBitmap, color: Color) =
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(bitmap.width.toFloat(), bitmap.height.toFloat())) {
            drawRect(color)
        }

    private fun icon(edge: Int = 32) = ImageBitmap(edge, edge).also { paint(it, Color.Red) }

    @Test
    fun drawOnlyChanges_reuseTheCellAndTheStitchedTile() {
        fun overlay(wm: WaterMark) = overlayCellFrom(cell(wm), wm, .5f, .5f, 1000).withPreviewRepeatTile()
        val first = overlay(text)
        val tile = assertNotNull(first.previewRepeatTile)
        for (wm in listOf(
            text.copy(alpha = 90),
            text.copy(repeatOffsetX = .3f, repeatOffsetY = .7f),
            text.copy(enableBounds = true),
        )) {
            val next = overlay(wm)
            assertSame(first.cell, next.cell)
            assertSame(tile.bitmap, assertNotNull(next.previewRepeatTile).bitmap)
        }
        val clamp = overlay(text.copy(tileMode = WatermarkTileMode.CLAMP))
        assertSame(first.cell, clamp.cell)
        assertNull(clamp.previewRepeatTile, "CLAMP draws one cell")
        assertEquals(first, overlay(text), "an unchanged tick gives an equal overlay")
        assertSame(first.cell, CommonWatermarkPipeline.composeTextCellRaster(1000, text, env).bitmap, "export shares the cell")
    }

    @Test
    fun everyInputThatChangesTextPixels_getsItsOwnCell() {
        val base = cell(text).bitmap
        val changes = mapOf(
            "text" to cell(text.copy(text = "other")),
            "size" to cell(text.copy(textSize = 2.1f)),
            "width" to cell(text, width = 1001),
            "color" to cell(text.copy(textColor = 0xFF102030.toInt())),
            "style" to cell(text.copy(textStyle = TextPaintStyle.Stroke)),
            "typeface" to cell(text.copy(textTypeface = TextTypeface.Bold)),
            "family" to cell(text, family = FontFamily.Monospace),
        )
        for ((name, changed) in changes) assertNotSame(base, changed.bitmap, name)
        for ((name, wm) in mapOf(
            "degree" to text.copy(degree = 10f), "hGap" to text.copy(hGap = 5), "vGap" to text.copy(vGap = 5),
        )) assertNotSame(cell(text).bitmap, cell(wm).bitmap, name)
        for ((name, other) in mapOf(
            "resolver" to env.copy(fontFamilyResolver = createFontFamilyResolver()),
            "density" to env.copy(density = Density(2f)),
            "direction" to env.copy(layoutDirection = LayoutDirection.Rtl),
        )) assertNotSame(cell(text).bitmap, CommonWatermarkPipeline.composeTextCellRaster(1000, text, other).bitmap, name)
    }

    @Test
    fun theKeyIsTheFontSizeInPixels_notThePhotoWidth() {
        assertSame(cell(text.copy(textSize = 4f), width = 500).bitmap, cell(text.copy(textSize = 2f), width = 1000).bitmap)
    }

    @Test
    fun aHitHasThePixelsOfAFreshRaster() {
        val wm = text.copy(textSize = 20f, hGap = 30, textColor = 0x80336699.toInt())
        cell(wm)
        val fresh = WatermarkCellComposer.composeTextCellRaster(
            env = env,
            content = WatermarkTextContent(wm.text, TextStyle(fontSize = 20.sp, drawStyle = wm.textStyle.toComposeDrawStyle()), Color(wm.textColor)),
            degree = wm.degree,
            hGapPercent = 30,
        )
        val hit = cell(wm)
        assertNotSame(fresh.bitmap, hit.bitmap)
        assertEquals(fresh.copy(bitmap = hit.bitmap), hit)
        assertTrue(pixels(fresh.bitmap).contentEquals(pixels(hit.bitmap)))
    }

    @Test
    fun iconCell_isKeyedByTheBitmapBehindTheWrapper_andItsContent() {
        val mark = text.copy(markMode = WatermarkMode.Image, textSize = 14f)
        val icon = icon()
        val first = cell(mark, icon = icon)
        assertSame(first, cell(mark, icon = icon.asSkiaBitmap().asComposeImageBitmap()), "hosts wrap the icon per call")
        assertSame(first, cell(mark.copy(text = "ignored", textColor = 1), icon = icon))
        assertNotSame(first.bitmap, cell(mark, width = 77, icon = icon).bitmap, "a sticker is sized by its photo")
        assertNotSame(first.bitmap, cell(mark, icon = icon()).bitmap, "another icon")
        assertNotSame(first.bitmap, cell(mark.copy(textSize = 15f), icon = icon).bitmap)
        assertNotSame(first.bitmap, cell(mark.copy(degree = 1f), icon = icon).bitmap)
        assertNotSame(first.bitmap, cell(mark.copy(hGap = 1), icon = icon).bitmap)
        val before = cell(mark, icon = icon).bitmap
        paint(icon, Color.Blue)
        icon.asSkiaBitmap().notifyPixelsChanged()
        assertNotSame(before, cell(mark, icon = icon).bitmap, "a repainted icon")
    }

    @Test
    fun aFullSizeExportIcon_isNotKept() {
        val mark = text.copy(markMode = WatermarkMode.Image, textSize = 1f)
        val big = icon(edge = 600)
        val first = cell(mark, icon = big)
        val second = cell(mark, icon = big)
        assertNotSame(first.bitmap, second.bitmap)
        assertTrue(pixels(first.bitmap).contentEquals(pixels(second.bitmap)))
    }

    @Test
    fun aReleasedCell_isRasteredAgain() {
        val first = cell(text)
        first.bitmap.asSkiaBitmap().close()
        val second = cell(text)
        assertNotSame(first.bitmap, second.bitmap)
        assertTrue(!second.bitmap.isReleased())
    }

    @Test
    fun cellsAndTiles_areFrozen() {
        val raster = cell(text)
        assertTrue(raster.bitmap.asSkiaBitmap().isImmutable)
        assertTrue(assertNotNull(CommonWatermarkPipeline.repeatTileOrNull(raster.bitmap)).asSkiaBitmap().isImmutable)
        assertTrue(cell(text.copy(markMode = WatermarkMode.Image), icon = icon()).bitmap.asSkiaBitmap().isImmutable)
    }

    @Test
    fun concurrentCallersOfOneKey_shareOneRaster() = runTest {
        val cells = withContext(Dispatchers.Default) {
            List(16) { async { cell(text.copy(text = "single flight")).bitmap } }.awaitAll()
        }
        for (bitmap in cells) assertSame(cells.first(), bitmap)
    }

    @Test
    fun theMemoIsBoundedByEntriesAndBytes_oldestFirst() {
        fun raster(edge: Int) = RasteredWatermarkCell(ImageBitmap(edge, edge))
        val memo = WatermarkCellMemo(maxEntries = 3, maxBytes = 4L * 100 * 100 * 2)
        for (key in 1..3) memo.put(key, raster(10))
        memo.get(1)
        memo.put(4, raster(10))
        assertNull(memo.get(2), "least recently used goes first")
        assertNotNull(memo.get(1))
        memo.put(5, raster(100))
        memo.put(6, raster(100))
        assertEquals(2, memo.sizeForTests(), "two 100 px cells fill the byte budget")
        memo.put(7, raster(500))
        assertEquals(1, memo.sizeForTests(), "the newest stays even when it is over the budget")
        assertNotNull(memo.get(7))
        val iconMemo = WatermarkCellMemo(maxEntries = 3, maxBytes = 1000)
        iconMemo.put(1, raster(10), iconBytes = 700)
        iconMemo.put(2, raster(10))
        assertNull(iconMemo.get(1), "the icon a key keeps alive counts")
        memo.clear()
        assertEquals(0, memo.sizeForTests())
    }
}
