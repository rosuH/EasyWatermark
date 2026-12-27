package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.drawOverlayTiles
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.withPreviewRepeatTile
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where the export and the preview put REPEAT cells, above all cells larger than the photo. */
class WatermarkLargeCellTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    /** Exported without a visible watermark when the grid always started at the photo's corner. */
    private val reported = WaterMark.default.copy(
        text = "Only for someone to apply something\nNot vaild for other use",
        textSize = 50f, degree = 180f, hGap = 248, vGap = 248,
    )

    // Whole pixels at a quarter of each side.
    private val photos = listOf(
        IntSize(40, 40), IntSize(300, 300), IntSize(600, 152), IntSize(152, 600), IntSize(404, 304), IntSize(304, 404),
    )

    private fun canvas(target: ImageBitmap, block: DrawScope.() -> Unit) = CanvasDrawScope().draw(
        Density(1f), LayoutDirection.Ltr, Canvas(target), Size(target.width.toFloat(), target.height.toFloat()), block,
    )

    private fun transparent(size: IntSize) = ImageBitmap(size.width, size.height, ImageBitmapConfig.Argb8888)

    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }

    private val icon = transparent(IntSize(240, 144)).also { out ->
        canvas(out) {
            drawRect(Color.Red, Offset(0f, 0f), Size(120f, 144f))
            drawRect(Color.Blue.copy(alpha = .4f), Offset(120f, 24f), Size(108f, 72f))
        }
    }

    private fun cell(photo: IntSize, wm: WaterMark, icon: ImageBitmap = this.icon) =
        CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, icon)

    /** The watermark alone: the photo is transparent. */
    private fun exported(photo: IntSize, wm: WaterMark, icon: ImageBitmap = this.icon): IntArray {
        val target = transparent(photo)
        CommonWatermarkPipeline.composeInto(target, wm, env, icon)
        return pixels(target)
    }

    private fun previewed(photo: IntSize, wm: WaterMark, icon: ImageBitmap = this.icon): IntArray {
        val overlay = overlayCellFrom(cell(photo, wm, icon), wm, 0f, 0f, photo.width).withPreviewRepeatTile()
        return pixels(transparent(photo).also { canvas(it) { drawOverlayTiles(overlay, photo.width.toFloat(), photo.height.toFloat()) } })
    }

    /** The placement before cells larger than the photo were centred, kept as the reference for all others. */
    private fun placedFromTheCorner(photo: IntSize, wm: WaterMark): IntArray {
        val cell = cell(photo, wm)
        val w = cell.logicalWidth
        val h = cell.logicalHeight
        check(cell.isExactPitch())
        val phaseX = ((wm.repeatOffsetX * photo.width.toFloat()) % w + w) % w
        val phaseY = ((wm.repeatOffsetY * photo.height.toFloat()) % h + h) % h
        val target = transparent(photo)
        canvas(target) {
            var y = if (phaseY == 0f) 0f else phaseY - h
            while (y < photo.height) {
                var x = if (phaseX == 0f) 0f else phaseX - w
                while (x < photo.width) {
                    drawImage(cell.bitmap, Offset(x, y), alpha = wm.alpha / 255f)
                    x += w
                }
                y += h
            }
        }
        return pixels(target)
    }

    /** Left, top, right and bottom of the visible pixels as fractions of the photo. */
    private fun inkBounds(photo: IntSize, pixels: IntArray): List<Float> {
        val ink = pixels.indices.filter { pixels[it] ushr 24 > 40 }
        val xs = ink.map { it % photo.width }
        val ys = ink.map { it / photo.width }
        return listOf(
            xs.min() / photo.width.toFloat(), ys.min() / photo.height.toFloat(),
            xs.max() / photo.width.toFloat(), ys.max() / photo.height.toFloat(),
        )
    }

    /**
     * How many visible pixels of [mark] have none of [other] within [by] of the photo on both axes. Those
     * nearer than that to an edge do not count: the other one can have lost them behind it, even the tips
     * of a whole line of text.
     */
    private fun apart(photo: IntSize, mark: IntArray, otherPhoto: IntSize, other: IntArray, by: Float): Int {
        fun near(at: Float, size: Int) = ((at - by) * size).toInt().coerceAtLeast(0)..((at + by) * size).toInt().coerceAtMost(size - 1)
        return mark.indices.count { i ->
            val x = (i % photo.width + .5f) / photo.width
            val y = (i / photo.width + .5f) / photo.height
            mark[i] ushr 24 > 40 && minOf(x, 1f - x, y, 1f - y) > by &&
                near(y, otherPhoto.height).none { row -> near(x, otherPhoto.width).any { other[row * otherPhoto.width + it] ushr 24 > 40 } }
        }
    }

    private fun IntArray.visible() = count { it ushr 24 > 40 }

    private fun frameIcon(side: Int, border: Int) = transparent(IntSize(side, side)).also { out ->
        canvas(out) { drawRect(Color.Red, Offset(border / 2f, border / 2f), Size(side - border.toFloat(), side - border.toFloat()), style = Stroke(border.toFloat())) }
    }

    private fun ringIcon(side: Int, border: Int) = transparent(IntSize(side, side)).also { out ->
        canvas(out) { drawCircle(Color.Red, (side - border) / 2f, style = Stroke(border.toFloat())) }
    }

    private fun forEachMark(sizes: List<Float>, gaps: List<Int>, check: (IntSize, WaterMark) -> Unit) {
        val marks = listOf(
            reported,
            WaterMark.default,
            WaterMark.default.copy(markMode = WatermarkMode.Image),
        )
        for (photo in photos) for (mark in marks) for (size in sizes) for (gap in gaps) {
            for (degree in listOf(0f, 33f, 90f, 180f, 315f)) {
                check(photo, mark.copy(textSize = size, degree = degree, hGap = gap, vGap = gap))
            }
        }
    }

    @Test
    fun theReportedText_showsOnThePhoto() {
        for (photo in photos) assertTrue(exported(photo, reported).any { it != 0 }, "$photo")
    }

    @Test
    fun aStickerWithTheReportedGaps_showsOnThePhoto() {
        val sticker = reported.copy(markMode = WatermarkMode.Image)
        for (photo in photos) assertTrue(exported(photo, sticker).any { it != 0 }, "$photo")
    }

    /** No gap at all: the text lies on the rising diagonal of a cell twice as large as the photo. */
    @Test
    fun longSlantedText_showsOnThePhoto() {
        val photo = IntSize(300, 300)
        // Long enough for narrow fonts too.
        val slanted = WaterMark.default.copy(text = "Only for someone to apply something, not valid for any other use or by another person", textSize = 100f, degree = 315f, hGap = 0, vGap = 0)
        assertTrue(cell(photo, slanted).logicalWidth > 2 * photo.width)
        assertTrue(exported(photo, slanted).any { it != 0 })
    }

    @Test
    fun someOfTheMark_isAlwaysInThePhoto() {
        val random = Random(3)
        forEachMark(sizes = listOf(14f, 50f, 100f), gaps = listOf(0, 100, 248, 496)) { photo, wm ->
            assertTrue(exported(photo, wm).any { it != 0 }, "$photo $wm")
            val moved = wm.copy(repeatOffsetX = random.nextFloat() * 6f - 3f, repeatOffsetY = random.nextFloat() * 6f - 3f)
            assertTrue(exported(photo, moved).any { it != 0 }, "$photo $moved")
        }
    }

    @Test
    fun cellsThatFit_keepEveryPixel() {
        val random = Random(5)
        var compared = 0
        forEachMark(sizes = listOf(3f, 14f, 30f), gaps = listOf(0, 60, 200)) { photo, wm ->
            val cell = cell(photo, wm)
            if (cell.logicalWidth > photo.width || cell.logicalHeight > photo.height) return@forEachMark
            compared++
            // The stitched tile of the preview can be larger than the photo.
            for ((x, y) in listOf(0f to 0f, .25f to -.75f)) {
                val whole = wm.copy(repeatOffsetX = x, repeatOffsetY = y)
                val expected = placedFromTheCorner(photo, whole)
                assertTrue(expected.contentEquals(exported(photo, whole)), "export $photo $whole")
                assertTrue(expected.contentEquals(previewed(photo, whole)), "preview $photo $whole")
            }
            val between = wm.copy(repeatOffsetX = random.nextFloat() * 6f - 3f, repeatOffsetY = random.nextFloat() * 6f - 3f)
            assertTrue(placedFromTheCorner(photo, between).contentEquals(exported(photo, between)), "export $photo $between")
        }
        assertTrue(compared > 100, "only $compared cells fit")
    }

    @Test
    fun previewAndExport_putLargeCellsInTheSamePlace() {
        var compared = 0
        forEachMark(sizes = listOf(14f, 50f), gaps = listOf(0, 248, 496)) { photo, wm ->
            val cell = cell(photo, wm)
            if (cell.logicalWidth <= photo.width && cell.logicalHeight <= photo.height) return@forEachMark
            compared++
            for ((x, y) in listOf(0f to 0f, .25f to -.25f, .75f to .5f)) {
                val moved = wm.copy(repeatOffsetX = x, repeatOffsetY = y)
                assertTrue(exported(photo, moved).contentEquals(previewed(photo, moved)), "$photo $moved")
            }
        }
        assertTrue(compared > 100, "only $compared large cells")
    }

    @Test
    fun aSmallerPreview_showsTheMarkWhereTheExportHasIt() {
        val small = IntSize(400, 200)
        val full = IntSize(1600, 800)
        for ((x, y) in listOf(0f to 0f, .3f to -.4f, -.5f to .5f)) {
            val wm = reported.copy(vGap = 496, repeatOffsetX = x, repeatOffsetY = y)
            assertTrue(cell(small, wm).logicalHeight > small.height)
            val shown = previewed(small, wm)
            val saved = exported(full, wm)
            assertTrue(shown.visible() > 100, "offset $x/$y: ${shown.visible()}")
            // 2.4 rows of the preview, where the lines, the cell and the drawn edge are each rounded to a pixel.
            assertEquals(0, apart(small, shown, full, saved, .012f), "offset $x/$y: only in the preview")
            assertEquals(0, apart(full, saved, small, shown, .012f), "offset $x/$y: only in the export")
        }
    }

    /** Centred, only the empty middle of these would lie on the photo. */
    @Test
    fun aStickerWithAnEmptyMiddle_showsOnThePhoto() {
        val photo = IntSize(540, 540)
        for (icon in listOf(frameIcon(500, 25), ringIcon(500, 25), frameIcon(1100, 55))) {
            for (size in listOf(20f, 25f, 30f, 40f, 100f)) for (degree in listOf(0f, 45f, 315f)) for ((x, y) in listOf(0f to 0f, .5f to -.5f, .2f to 0f)) {
                val wm = WaterMark.default.copy(
                    markMode = WatermarkMode.Image, textSize = textSizeForIconScale(size / 14f, photo.width, icon),
                    degree = degree, hGap = 0, vGap = 0, repeatOffsetX = x, repeatOffsetY = y,
                )
                val shown = exported(photo, wm, icon)
                assertTrue(shown.visible() > 1000, "${icon.width} $wm: ${shown.visible()}")
                assertTrue(shown.contentEquals(previewed(photo, wm, icon)), "${icon.width} $wm")
            }
        }
    }

    /** Two rules of 3 px, in rows that a coarse scan of the sticker passes over. */
    @Test
    fun aStickerWithOnlyThinLines_showsOnThePhoto() {
        val icon = transparent(IntSize(1024, 1024)).also { out ->
            canvas(out) { for (y in listOf(161f, 857f)) drawRect(Color.Red, Offset(0f, y), Size(1024f, 3f)) }
        }
        val photo = IntSize(700, 400)
        val wm = WaterMark.default.copy(
            markMode = WatermarkMode.Image, textSize = textSizeForIconScale(1f, photo.width, icon), degree = 0f, hGap = 0, vGap = 0,
        )
        assertTrue(exported(photo, wm, icon).visible() >= 3 * photo.width)
    }

    @Test
    fun textWithBlankMiddleLines_showsOnAWidePhoto() {
        for ((text, photo) in listOf(
            "Line one\n\nLine three" to IntSize(3000, 300),
            "Line one\n\nLine three" to IntSize(1200, 100),
            "Name\n\n\n2026" to IntSize(4000, 1000),
            "A\n\nB" to IntSize(1600, 100),
        )) for (size in listOf(50f, 100f)) for (y in listOf(0f, .5f, -.5f)) {
            val wm = WaterMark.default.copy(text = text, textSize = size, degree = 0f, hGap = 0, vGap = 0, repeatOffsetY = y)
            val shown = exported(photo, wm).visible()
            assertTrue(shown > 100, "$photo $wm: $shown")
        }
    }

    /** With its centre in a corner, a slanted line has all but some specks outside the photo. */
    @Test
    fun inEveryCorner_aCharacterOfTheTextShows() {
        for (text in listOf("For bank use only", "SAMPLE - SAMPLE", "Sample   -   Copy", "Do not")) {
            for (photo in listOf(IntSize(1000, 1000), IntSize(1000, 750), IntSize(1000, 3000))) for (size in listOf(30f, 50f, 100f)) {
                for (degree in listOf(0f, 45f, 135f, 315f)) for (x in listOf(-.5f, .5f)) for (y in listOf(-.5f, .5f)) {
                    val wm = WaterMark.default.copy(text = text, textSize = size, degree = degree, hGap = 500, vGap = 500, repeatOffsetX = x, repeatOffsetY = y)
                    val shown = exported(photo, wm).visible()
                    // A hyphen is the smallest of these characters.
                    assertTrue(shown > size * size * .02f, "$photo $wm: $shown")
                }
            }
        }
    }

    /** An offset that small cells left behind; the preview and the export round their cells apart. */
    @Test
    fun aWiderGap_doesNotThrowTheMarkToTheOtherEdge() {
        val small = IntSize(1440, 1080)
        val full = IntSize(4000, 3000)
        for (gap in 355..370) {
            val wm = WaterMark.default.copy(text = "For bank use only", textSize = 30f, degree = 0f, hGap = gap, vGap = 0, repeatOffsetX = .58f)
            val shown = inkBounds(small, previewed(small, wm))
            val saved = inkBounds(full, exported(full, wm))
            assertEquals(0f, shown[0], .02f, "gap $gap")
            assertEquals(saved[0], shown[0], .01f, "gap $gap")
            assertEquals(saved[2], shown[2], .01f, "gap $gap")
        }
    }
}
