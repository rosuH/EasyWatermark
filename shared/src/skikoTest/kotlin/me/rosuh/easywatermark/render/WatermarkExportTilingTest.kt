package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [CommonWatermarkPipeline.compose] and [CommonWatermarkPipeline.composeInto] against the plain
 * export: a new frame, the photo copied into it, one draw per cell. Every pixel must be equal.
 */
class WatermarkExportTilingTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    private fun canvas(target: ImageBitmap, block: DrawScope.() -> Unit) = CanvasDrawScope().draw(
        Density(1f), LayoutDirection.Ltr, Canvas(target), Size(target.width.toFloat(), target.height.toFloat()), block,
    )

    /** Opaque, with different neighbours everywhere, so that a shifted or blended pixel shows. */
    private fun photo(width: Int, height: Int): ImageBitmap =
        ImageBitmap(width, height, ImageBitmapConfig.Argb8888).also { out ->
            canvas(out) {
                drawRect(Color(0xFF406080))
                var i = 0
                for (y in 0 until height step 7) for (x in 0 until width step 11) {
                    i = (i * 1103515245 + 12345) and 0x7fffffff
                    drawRect(Color(0xFF000000.toInt() or (i shr 7)), Offset(x.toFloat(), y.toFloat()), Size(9f, 6f))
                }
            }
        }

    private fun icon(scale: Int = 1): ImageBitmap = ImageBitmap(40 * scale, 24 * scale, ImageBitmapConfig.Argb8888).also { out ->
        val s = scale.toFloat()
        canvas(out) {
            drawRect(Color.Red, Offset(0f, 0f), Size(20f * s, 24f * s))
            drawRect(Color.Blue.copy(alpha = .4f), Offset(20f * s, 4f * s), Size(18f * s, 12f * s))
        }
    }

    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }

    private fun plainExport(background: ImageBitmap, wm: WaterMark, icon: ImageBitmap?, x: Float, y: Float): ImageBitmap {
        val cell = CommonWatermarkPipeline.composeCellRaster(background.width, wm, env, icon)
        val repeat = wm.tileMode == WatermarkTileMode.REPEAT
        val out = ImageBitmap(background.width, background.height, ImageBitmapConfig.Argb8888)
        canvas(out) {
            drawImage(background)
            drawWatermarkTiles(
                cell = cell.bitmap,
                tileMode = wm.tileMode,
                destWidth = background.width.toFloat(),
                destHeight = background.height.toFloat(),
                offsetX = if (repeat) wm.repeatOffsetX else x,
                offsetY = if (repeat) wm.repeatOffsetY else y,
                alpha = wm.alpha / 255f,
                tileWidth = cell.logicalWidth,
                tileHeight = cell.logicalHeight,
                drawWidth = cell.drawWidth,
                drawHeight = cell.drawHeight,
            )
        }
        return out
    }

    private fun assertSameExport(name: String, wm: WaterMark, width: Int = 1600, height: Int = 1000, icon: ImageBitmap? = null) {
        val background = photo(width, height)
        val expected = pixels(plainExport(background, wm, icon, .3f, .6f))
        assertFalse(expected.contentEquals(pixels(background)), "$name: the watermark must show")
        val composed = pixels(CommonWatermarkPipeline.compose(background, wm, env, icon, .3f, .6f))
        assertEquals(0, expected.indices.count { expected[it] != composed[it] }, "$name: compose")
        assertTrue(CommonWatermarkPipeline.canComposeInto(background))
        CommonWatermarkPipeline.composeInto(background, wm, env, icon, .3f, .6f)
        val inPlace = pixels(background)
        assertEquals(0, expected.indices.count { expected[it] != inPlace[it] }, "$name: composeInto")
    }

    @Test
    fun text_repeatAndClamp_sizesAndAlpha() {
        for (mode in listOf(WatermarkTileMode.REPEAT, WatermarkTileMode.CLAMP)) {
            for (size in listOf(1f, 14f, 60f)) for (alpha in listOf(255, 128, 37)) {
                assertSameExport("$mode size $size alpha $alpha", WaterMark.default.copy(tileMode = mode, textSize = size, alpha = alpha))
            }
        }
    }

    @Test
    fun text_gapsAndAngles() {
        for ((hGap, vGap) in listOf(0 to 80, 150 to 0, 300 to 500)) for (size in listOf(1f, 2f, 14f)) {
            assertSameExport("gap $hGap/$vGap size $size", WaterMark.default.copy(textSize = size, hGap = hGap, vGap = vGap))
        }
        for (degree in listOf(0f, 33f, 90f)) {
            assertSameExport("degree $degree", WaterMark.default.copy(textSize = 1f, degree = degree, alpha = 200))
        }
    }

    @Test
    fun repeatOffset_wholeAndFractionalPhase() {
        // 1600 × 1000: .25 / .5 land on whole pixels, the others between two.
        for ((x, y) in listOf(.25f to .5f, -.25f to -.125f, .1003f to .2507f, .25f to .3333f)) {
            for (size in listOf(1f, 3f, 14f)) for (alpha in listOf(255, 90)) {
                assertSameExport(
                    "offset $x/$y size $size alpha $alpha",
                    WaterMark.default.copy(textSize = size, alpha = alpha, repeatOffsetX = x, repeatOffsetY = y),
                )
            }
        }
    }

    @Test
    fun translucentPhoto() {
        val wm = WaterMark.default.copy(textSize = 1f, alpha = 150)
        val background = photo(800, 600)
        canvas(background) { drawRect(Color.Black, Offset(100f, 80f), Size(400f, 300f), alpha = .35f, blendMode = BlendMode.DstOut) }
        val expected = pixels(plainExport(background, wm, null, 0f, 0f))
        assertTrue(expected.any { it ushr 24 in 1..254 })
        assertTrue(expected.contentEquals(pixels(CommonWatermarkPipeline.compose(background, wm, env))))
        CommonWatermarkPipeline.composeInto(background, wm, env)
        assertTrue(expected.contentEquals(pixels(background)))
    }

    @Test
    fun cropToInk_keepsEveryVisiblePixel() {
        val cell = ImageBitmap(90, 200, ImageBitmapConfig.Argb8888)
        canvas(cell) {
            drawRect(Color.Red.copy(alpha = .01f), Offset(7f, 63f), Size(1f, 1f))
            drawRect(Color.Blue, Offset(80f, 130f), Size(5f, 9f))
        }
        val ink = assertNotNull(cropToInk(cell))
        assertEquals(listOf(7, 63, 78, 76), listOf(ink.left, ink.top, ink.bitmap.width, ink.bitmap.height))
        val back = ImageBitmap(90, 200, ImageBitmapConfig.Argb8888)
        canvas(back) { drawImage(ink.bitmap, Offset(ink.left.toFloat(), ink.top.toFloat())) }
        assertTrue(pixels(cell).contentEquals(pixels(back)))
        assertNull(cropToInk(ImageBitmap(10, 10)))
    }

    @Test
    fun iconCell() {
        for (mode in listOf(WatermarkTileMode.REPEAT, WatermarkTileMode.CLAMP)) for (size in listOf(5f, 14f, 60f)) {
            assertSameExport(
                "icon $mode size $size",
                WaterMark.default.copy(markMode = WatermarkMode.Image, tileMode = mode, textSize = size, alpha = 180, repeatOffsetX = .25f),
                icon = icon(),
            )
        }
    }

    /** Above the memo's icon limit: the cell, its crop and its tile belong to one photo only. */
    @Test
    fun iconCell_largeSticker() {
        val sticker = icon(scale = 18)
        for (mode in listOf(WatermarkTileMode.REPEAT, WatermarkTileMode.CLAMP)) {
            val mark = WaterMark.default.copy(markMode = WatermarkMode.Image, tileMode = mode, alpha = 180, repeatOffsetX = .25f)
            for (size in listOf(1f, 5f, 14f)) for (gap in listOf(0, 150)) {
                val scaled = textSizeForIconScale(size / 14f, 1600, sticker)
                assertSameExport("large icon $mode size $size gap $gap", mark.copy(textSize = scaled, hGap = gap), icon = sticker)
            }
            // Drawn smaller than it is on the photo, which is large enough to show some of it.
            assertSameExport("large icon $mode, capped cell", mark.copy(textSize = textSizeForIconScale(40f / 14f, 2400, sticker), hGap = 0), 2400, 2000, sticker)
        }
    }

    @Test
    fun composeInto_rejectsAFrozenTarget_andLeavesItUntouched() {
        val target = photo(200, 100)
        val before = pixels(target)
        target.freezeForDraw()
        assertFalse(CommonWatermarkPipeline.canComposeInto(target))
        assertFailsWith<IllegalArgumentException> { CommonWatermarkPipeline.composeInto(target, WaterMark.default, env) }
        assertTrue(before.contentEquals(pixels(target)))
    }

    @Test
    fun composeInto_missingIcon_failsBeforeDrawing() {
        val target = photo(200, 100)
        val before = pixels(target)
        assertFailsWith<IllegalArgumentException> {
            CommonWatermarkPipeline.composeInto(target, WaterMark.default.copy(markMode = WatermarkMode.Image), env)
        }
        assertTrue(before.contentEquals(pixels(target)))
    }
}
