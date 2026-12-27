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
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Marks that are empty in the middle, with the spots of the real stickers and texts: from one tick of a
 * slider to the next they stay in place, although several of their sides are as near to the photo.
 */
open class WatermarkLargeCellSweepTest {

    /** Of the texts; null: the default font of the system. */
    protected open val fontFamily: FontFamily? = null

    private class Cell(val width: Int, val height: Int, val spots: MarkSpots?)

    /** The cell of one mark by photo width, size, angle and gap, without its pixels. */
    private class Mark(val name: String, val cell: (photoWidth: Int, size: Float, degree: Float, gap: Int) -> Cell)

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
    private val measurer = TextMeasurer(env.fontFamilyResolver, env.density, env.layoutDirection)

    private fun icon(width: Int, height: Int = width, draw: DrawScope.() -> Unit) =
        ImageBitmap(width, height, ImageBitmapConfig.Argb8888).also {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(it), Size(width.toFloat(), height.toFloat()), draw)
        }

    private fun ring(side: Int) = icon(side) { drawCircle(Color.Red, side * .475f, style = Stroke(side * .05f)) }

    private fun frame(width: Int, height: Int = width) = icon(width, height) {
        val line = width * .05f
        drawRect(Color.Red, Offset(line / 2, line / 2), Size(width - line, height - line), style = Stroke(line))
    }

    /** Sizes count from the sticker's own pixels on every photo: what matters here is how large the cell is. */
    private fun sticker(name: String, icon: ImageBitmap): Mark {
        val ink = iconInk(icon)
        val diagonal = WatermarkGeometry.diagonal(icon.height.toFloat(), icon.width.toFloat())
        return Mark(name) { _, size, degree, gap ->
            val scale = size / WatermarkCellComposer.ICON_SCALE_REFERENCE_TEXT_SIZE
            val cell = (WatermarkGeometry.horizontalGap(diagonal, gap) * scale).toInt()
            Cell(cell, cell, iconSpots(ink, (icon.width * scale).toInt().toFloat(), (icon.height * scale).toInt().toFloat(), degree))
        }
    }

    private fun text(text: String) = Mark(text) { photoWidth, size, degree, gap ->
        val style = TextStyle(fontFamily = fontFamily, fontSize = WatermarkGeometry.fontPx(size, photoWidth).sp, textAlign = TextAlign.Center)
        val layout = measurer.measure(text, style)
        val width = layout.size.width.toFloat()
        val height = layout.size.height.toFloat()
        Cell(
            WatermarkGeometry.horizontalGap(WatermarkGeometry.rotatedCellWidth(width, height, degree).toInt(), gap),
            WatermarkGeometry.verticalGap(WatermarkGeometry.rotatedCellHeight(width, height, degree).toInt(), gap),
            textSpots(layout, measurer, degree),
        )
    }

    private val stickers = listOf(sticker("ring", ring(256)), sticker("frame", frame(500)), sticker("wide frame", frame(300, 180)))
    private val texts = listOf(text("FOR BANK USE\n\nSAMPLE"), text("Name\n\n\n2026"))

    private val photos = listOf(IntSize(1000, 750), IntSize(750, 1000), IntSize(540, 540), IntSize(1000, 400))
    private val panoramas = listOf(IntSize(1600, 300), IntSize(4000, 200))
    private val offsets = listOf(Offset.Zero, Offset(.3f, -.2f))

    /** Half steps from 10 to 100, as the slider has them. */
    private val sizes = (20..200).map { it / 2f }

    /** The centre of the mark, 0 on an axis where the cell fits. */
    private fun center(photo: IntSize, cell: Cell, offset: Offset = Offset.Zero): Offset {
        val origin = repeatOrigin(photo.width.toFloat(), photo.height.toFloat(), cell.width, cell.height, offset.x, offset.y, cell.spots)
        val (wide, high) = cell.largerThan(photo)
        return Offset(if (wide) origin.x + cell.width / 2f else 0f, if (high) origin.y + cell.height / 2f else 0f)
    }

    private fun Cell.largerThan(photo: IntSize) = Pair(width > photo.width, height > photo.height)

    /** How far the outermost spot is from the centre. */
    private fun Cell.reach() = spots!!.at.toList().chunked(2).maxOf { (x, y) -> hypot(x, y) }

    /** Ticks at which the centre moves clearly further than the mark grows or, by [turn] degrees, turns. */
    private fun jumps(photo: IntSize, ticks: List<Float>, turn: Float = 0f, offset: Offset = Offset.Zero, cellAt: (Float) -> Cell): List<String> {
        val cells = ticks.map(cellAt)
        val short = min(photo.width, photo.height)
        return (1 until ticks.size).mapNotNull { i ->
            if (cells[i - 1].largerThan(photo) != cells[i].largerThan(photo)) return@mapNotNull null
            val moved = (center(photo, cells[i], offset) - center(photo, cells[i - 1], offset)).getDistance()
            val reach = cells[i].reach()
            val changed = abs(reach - cells[i - 1].reach()) + reach * turn * PI.toFloat() / 180f
            if (moved <= 1.5f * changed + .03f * short + 2f) null else "${ticks[i]}: ${moved.toInt()} px"
        }
    }

    @Test
    fun theCellsOfThisTest_areThoseOfThePipeline() {
        val icon = frame(300, 180)
        for (degree in listOf(0f, 30f, 315f)) for (gap in listOf(0, 60)) {
            val wm = WaterMark.default.copy(text = texts[0].name, textSize = 40f, degree = degree, hGap = gap, vGap = gap)
            for ((mode, mark) in listOf(WatermarkMode.Text to texts[0], WatermarkMode.Image to stickers[2])) {
                val size = if (mode == WatermarkMode.Image) textSizeForIconScale(40f / 14f, 1000, icon) else 40f
                val real = CommonWatermarkPipeline.composeCellRaster(1000, wm.copy(markMode = mode, textSize = size), env, icon, fontFamily)
                val here = mark.cell(1000, 40f, degree, gap)
                assertEquals(IntSize(real.logicalWidth, real.logicalHeight), IntSize(here.width, here.height), "$mode $degree $gap")
                assertEquals(real.spots, here.spots, "$mode $degree $gap")
            }
        }
    }

    /** Each of these jumped at every step, or at 66 of 360 angles. */
    @Test
    fun theReportedSweeps_doNotJump() {
        val frame = sticker("frame", frame(256))
        for ((mark, photo, degree) in listOf(
            Triple(frame, IntSize(1000, 750), 315f),
            Triple(stickers[1], IntSize(540, 540), 0f),
        )) {
            val ticks = if (mark === frame) (80..100).map { it.toFloat() } else (40..60).map { it / 2f }
            assertEquals(emptyList(), jumps(photo, ticks) { mark.cell(photo.width, it, degree, 0) }, mark.name)
        }
        val photo = IntSize(1000, 750)
        assertEquals(emptyList(), jumps(photo, (0..360).map { it.toFloat() }, turn = 1f) { stickers[0].cell(photo.width, 80f, it, 0) })
    }

    /** What is left are real changes: one side leaves the photo, and another one takes over. */
    @Test
    fun aGrowingMark_changesItsSideAtMostThreeTimes() {
        var sweeps = 0
        var all = 0
        for (mark in stickers + texts) for (photo in photos + panoramas) for (offset in offsets) for (degree in 0 until 360 step 15) {
            val jumps = jumps(photo, sizes, offset = offset) { mark.cell(photo.width, it, degree.toFloat(), 0) }
            val allowed = if (mark in texts) 2 else 3
            assertTrue(jumps.size <= allowed, "${mark.name} $photo $offset $degree: $jumps")
            if (mark in stickers) sweeps++
            all += jumps.size
        }
        assertTrue(all <= sweeps, "$all changes in $sweeps sweeps")
    }

    /** Except off the centre of a long and low photo, where the next mark can come nearer than a side. */
    @Test
    fun aWiderGap_doesNotMoveTheMark() {
        val gaps = (0..500 step 4).map { it.toFloat() }
        for (mark in stickers + texts) for (photo in photos + panoramas) for (offset in offsets) for (size in listOf(25f, 50f, 80f, 100f)) {
            for (degree in listOf(0f, 30f, 45f, 315f)) {
                val jumps = jumps(photo, gaps, offset = offset) { mark.cell(photo.width, size, degree, it.toInt()) }
                val allowed = if (photo in photos || offset == Offset.Zero) 0 else 4
                assertTrue(jumps.size <= allowed, "${mark.name} $photo $offset $size $degree: $jumps")
            }
        }
    }

    /** In a full turn the sides pass the photo one after the other, most often where it is long and low. */
    @Test
    fun aTurningMark_changesItsSideAFewTimes() {
        val angles = (0..360).map { it.toFloat() }
        for (mark in stickers + texts) for (photo in photos + panoramas) for (size in listOf(25f, 50f, 80f, 100f)) {
            val jumps = jumps(photo, angles, turn = 1f) { mark.cell(photo.width, size, it, 0) }
            val allowed = if (photo in panoramas) 28 else if (mark in texts) 2 else 12
            assertTrue(jumps.size <= allowed, "${mark.name} $photo $size: ${jumps.size} $jumps")
        }
    }

    /** The preview has a smaller photo, and its sticker is decoded smaller. */
    @Test
    fun aPreviewSizedCell_choosesThePlaceOfTheExport() {
        val previews = listOf(sticker("ring", ring(100)), sticker("frame", frame(200)), sticker("wide frame", frame(120, 72))) + texts
        val ratios = listOf(100f / 256, .4f, .4f, .36f, .36f)
        var compared = 0
        val apart = mutableListOf<String>()
        for ((i, mark) in (stickers + texts).withIndex()) for (photo in photos + panoramas) {
            val small = IntSize((photo.width * ratios[i]).toInt(), (photo.height * ratios[i]).toInt())
            for (offset in offsets) for (size in sizes) for (degree in listOf(0f, 20f, 45f, 90f, 315f)) {
                val preview = previews[i].cell(small.width, size, degree, 0)
                val export = mark.cell(photo.width, size, degree, 0)
                val larger = export.largerThan(photo)
                if (larger == Pair(false, false) || preview.largerThan(small) != larger) continue
                compared++
                val shown = center(small, preview, offset)
                val saved = center(photo, export, offset)
                val by = Offset(shown.x / small.width - saved.x / photo.width, shown.y / small.height - saved.y / photo.height)
                if (by.getDistance() > .06f) apart += "${mark.name} $photo $offset $size $degree: $by"
            }
        }
        // Next to a real change of the side, one of them can have changed already.
        assertTrue(apart.size <= compared / 100, "${apart.size} of $compared: ${apart.take(20)}")
        for (size in 52..60) {
            val (preview, export) = listOf(IntSize(1440, 72), IntSize(4000, 200)).map { center(it, texts[0].cell(it.width, size / 2f, 0f, 0)).y / it.height }
            assertEquals(export, preview, .02f, "size ${size / 2f}")
        }
    }

    /**
     * The way of a spot is 0 where it leaves the photo, so the mark stops there and does not jump. Later
     * another side can take over, but the mark never goes back and forth between two.
     */
    @Test
    fun draggingTheLastSpotOut_stopsTheMark() {
        var stopped = 0
        // The last two need the centre outside the photo, which no stored offset says exactly.
        val looks = listOf(25f, 50f, 80f).flatMap { size -> listOf(size to 0f, size to 20f, size to 315f) } + listOf(70f to 135f, 90f to 115f)
        for (mark in stickers + texts) for (photo in photos + panoramas) for ((size, degree) in looks) {
            val cell = mark.cell(photo.width, size, degree, 0)
            if (cell.largerThan(photo) != Pair(true, true)) continue
            val width = photo.width.toFloat()
            val height = photo.height.toFloat()
            val step = min(width, height) / 100f
            for (direction in 0 until 8) {
                val case = "${mark.name} $photo $size $degree $direction"
                val angle = (direction * 45 + 7) * PI.toFloat() / 180f
                var finger = center(photo, cell)
                var shown = finger
                var jumps = 0
                repeat(130) {
                    val follows = (finger - shown).getDistance() <= 1f && finger.x in 0f..width && finger.y in 0f..height
                    finger = Offset(
                        heldMarkCenter(width, cell.width, finger.x + step * cos(angle)),
                        heldMarkCenter(height, cell.height, finger.y + step * sin(angle)),
                    )
                    val next = center(photo, cell, repeatOffsetFor(width, height, cell.width, cell.height, finger, 0, 0, cell.spots))
                    // The mark a cell further on is the same place.
                    fun apart(by: Float, pitch: Int) = by - round(by / pitch) * pitch
                    val moved = hypot(apart(next.x - shown.x, cell.width), apart(next.y - shown.y, cell.height))
                    if (moved > 3f * step + 2f) jumps++
                    if (follows && finger.x in 0f..width && finger.y in 0f..height) {
                        assertTrue(moved <= 1.5f * step + 2f, "$case: $moved at $finger")
                        if ((finger - next).getDistance() > 1f) stopped++
                    }
                    shown = next
                }
                assertTrue(jumps <= 8, "$case: $jumps jumps")
            }
        }
        assertTrue(stopped > 100, "only $stopped drags took the last spot out")
    }
}
