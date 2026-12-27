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
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.ui.clampSingleWatermarkCenter
import me.rosuh.easywatermark.ui.drawOverlayTiles
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.shownSingleOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A Single (CLAMP) mark leaves visible pixels on the exported photo, wherever and however large it is.
 * It stays at its offset while anything of it shows there, else it comes in by the shortest way
 * ([singleStart]).
 */
class SingleMarkVisibleTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    private fun bitmap(width: Int, height: Int, draw: DrawScope.() -> Unit) =
        ImageBitmap(width, height, ImageBitmapConfig.Argb8888).also {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(it), Size(width.toFloat(), height.toFloat()), draw)
        }

    private val icons = mapOf(
        "ring" to bitmap(256, 256) { drawCircle(Color.Red, 256 * .475f, style = Stroke(256 * .05f)) },
        "frame" to bitmap(256, 256) { drawRect(Color.Red, Offset(6f, 6f), Size(244f, 244f), style = Stroke(12f)) },
        "wide frame" to bitmap(256, 160) { drawRect(Color.Red, Offset(6f, 6f), Size(244f, 148f), style = Stroke(12f)) },
        "solid" to bitmap(256, 256) { drawRect(Color.Red) },
    )

    private val photos = listOf(IntSize(375, 500), IntSize(500, 375), IntSize(800, 150))

    /** Half of [photos], so that the many cases stay fast. */
    private val stickerPhotos = listOf(IntSize(188, 250), IntSize(250, 188), IntSize(400, 75))
    private val sizes = listOf(60f, 70f, 80f, 90f, 100f)
    private val default = Offset(.5f, .5f)

    private fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }

    private fun export(photo: IntSize, wm: WaterMark, icon: ImageBitmap?, offset: Offset): IntArray {
        val out = bitmap(photo.width, photo.height) { drawRect(Color.White) }
        CommonWatermarkPipeline.composeInto(out, wm, env, icon, offset.x, offset.y)
        return pixels(out)
    }

    /** The cell at its offset and nowhere else, as every version up to 3.2.0 drew it. */
    private fun atTheOffset(photo: IntSize, wm: WaterMark, icon: ImageBitmap?, offset: Offset): IntArray {
        val cell = CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, icon)
        return pixels(
            bitmap(photo.width, photo.height) {
                drawRect(Color.White)
                drawWatermarkTiles(
                    cell.bitmap, WatermarkTileMode.CLAMP, photo.width.toFloat(), photo.height.toFloat(), offset.x, offset.y,
                    tileWidth = cell.logicalWidth, tileHeight = cell.logicalHeight,
                    drawWidth = cell.drawWidth, drawHeight = cell.drawHeight, spots = null,
                )
            },
        )
    }

    private fun preview(photo: IntSize, wm: WaterMark, icon: ImageBitmap?, offset: Offset): IntArray {
        val cell = CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, icon)
        val overlay = overlayCellFrom(cell, wm, offset.x, offset.y, photo.width)
        return pixels(
            bitmap(photo.width, photo.height) {
                drawRect(Color.White)
                drawOverlayTiles(overlay, photo.width.toFloat(), photo.height.toFloat())
            },
        )
    }

    /** Pixels of a red mark on white that anybody would see: [VISIBLE_ALPHA] and more. */
    private fun visible(pixels: IntArray) = pixels.count { 255 - ((it shr 8) and 0xFF) >= VISIBLE_ALPHA }

    private fun strongest(pixels: IntArray) = pixels.maxOf { 255 - ((it shr 8) and 0xFF) }

    private val single = WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, alpha = 255, hGap = 0, vGap = 0, textColor = 0xFFFF0000.toInt())

    /** The default place, the nearest a drag stores to the edges, and places left over from a smaller mark or another photo. */
    private val offsets = listOf(default, Offset(0f, 0f), Offset(.18f, .82f), Offset(-.5f, -.5f), Offset(-2f, -2f), Offset(1.2f, -.7f))

    private class Case(val name: String, val photo: IntSize, val wm: WaterMark, val icon: ImageBitmap?, val offset: Offset)

    private fun assertNone(cases: List<Case>, what: String, fails: (Case) -> Boolean) {
        val failed = cases.filter(fails).map { it.name }
        assertTrue(failed.isEmpty(), "${failed.size} of ${cases.size} $what: ${failed.take(12)}")
    }

    private fun stickers(sizes: List<Float>) = icons.flatMap { (name, icon) ->
        stickerPhotos.flatMap { photo ->
            offsets.flatMap { offset ->
                listOf(0f, 30f, 315f).flatMap { degree ->
                    sizes.map { size ->
                        val wm = single.copy(markMode = WatermarkMode.Image, textSize = size, degree = degree)
                        Case("$name $photo $offset $degree $size", photo, wm, icon, offset)
                    }
                }
            }
        }
    }

    /** The gap sliders work in Single mode too: a wide gap moves the mark away from the corner of its cell. */
    private fun texts(offsets: List<Offset>) = listOf("SAMPLE", "For bank use only 2026", "FOR BANK USE\n\nSAMPLE").flatMap { text ->
        photos.flatMap { photo ->
            offsets.flatMap { offset ->
                listOf(0f, 45f, 315f).flatMap { degree ->
                    listOf(0, 100, 300, 500).flatMap { gap ->
                        listOf(14f, 30f, 60f, 100f).map { size ->
                            val wm = single.copy(markMode = WatermarkMode.Text, text = text, textSize = size, degree = degree, hGap = gap, vGap = gap)
                            Case("'$text' $photo $offset $degree gap $gap size $size", photo, wm, null, offset)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun aSticker_showsAtEverySizeAndPlace() =
        assertNone(stickers(sizes), "show nothing") { visible(export(it.photo, it.wm, it.icon, it.offset)) == 0 }

    /** Otherwise the cases above would pass without [singleStart]. */
    @Test
    fun enoughStickers_wouldNotShowAtTheirOffset() {
        val cases = stickers(sizes).filter { it.offset == default }
        val lost = cases.count { visible(atTheOffset(it.photo, it.wm, it.icon, it.offset)) == 0 }
        assertTrue(lost > 20, "only $lost of ${cases.size} stickers are off the photo at the default place")
    }

    @Test
    fun aText_showsWithEveryGap() =
        assertNone(texts(listOf(default)), "show nothing") { visible(export(it.photo, it.wm, it.icon, it.offset)) == 0 }

    @Test
    fun aMarkThatShows_staysWhereItIs() {
        var kept = 0
        assertNone(stickers(listOf(5f, 14f, 40f, 70f, 100f)) + texts(listOf(default, Offset(.18f, .82f))), "moved") {
            val before = atTheOffset(it.photo, it.wm, it.icon, it.offset)
            if (visible(before) == 0) return@assertNone false
            kept++
            !before.contentEquals(export(it.photo, it.wm, it.icon, it.offset))
        }
        assertTrue(kept > 500, "only $kept marks showed at their offset")
    }

    @Test
    fun previewAndExport_drawTheSame() =
        assertNone(stickers(listOf(40f, 80f)) + texts(listOf(default)), "differ") {
            !preview(it.photo, it.wm, it.icon, it.offset).contentEquals(export(it.photo, it.wm, it.icon, it.offset))
        }

    /** The owner's choice: all of a mark that fits, by the shortest way, so at the edges nearest to it. */
    @Test
    fun aMarkThatFits_comesInWholeAtTheNearestEdge() {
        val photo = IntSize(1000, 750)
        val icon = bitmap(128, 128) { drawRect(Color.Red) }
        val wm = single.copy(markMode = WatermarkMode.Image, textSize = 40f, hGap = 300, vGap = 300, degree = 0f)
        assertEquals(0, visible(atTheOffset(photo, wm, icon, default)))
        val out = export(photo, wm, icon, default)
        val side = (128 * WatermarkGeometry.iconScale(40f, photo.width, 128, 128)).toInt()
        // Its edges can lie on half pixels.
        assertTrue(visible(out) in side * side..(side + 1) * (side + 1), "${visible(out)} of ${side * side} pixels show")
        assertTrue(255 - ((out[749 * 1000 + 999] shr 8) and 0xFF) > 0, "not in the nearest corner")
    }

    /** Asked again at the place it was brought to, the mark stays: a drop commits that place. */
    @Test
    fun aPlaceTheMarkWasBroughtTo_holds() =
        assertNone(stickers(listOf(60f, 100f)) + texts(listOf(default)), "move again") {
            val width = it.photo.width.toFloat()
            val height = it.photo.height.toFloat()
            val cell = CommonWatermarkPipeline.composeCellRaster(it.photo.width, it.wm, env, it.icon)
            val start = cell.singleStart(width, height, it.offset)
            val again = cell.singleStart(width, height, shownSingleOffset(width, height, it.offset, start))
            (again - start).getDistance() > .01f
        }

    /**
     * The preview and the export have different rasters of a mark. A place that a drag stores shows the
     * mark at the same place in both, also where the drag stops with next to nothing of it in the photo.
     */
    @Test
    fun aPlaceStoredByADrag_isTheSameInTheExport() {
        val failed = mutableListOf<String>()
        var stops = 0
        for (shown in listOf(IntSize(1440, 1080), IntSize(1080, 1440))) {
            val scale = 2.8f
            val saved = IntSize(shown.width * 14 / 5, shown.height * 14 / 5)
            for (text in listOf(WaterMark.default.text, "For bank use only", "SAMPLE")) {
                for (degree in listOf(0f, 30f, 315f)) {
                    val wm = single.copy(markMode = WatermarkMode.Text, text = text, textSize = 14f, degree = degree)
                    val preview = CommonWatermarkPipeline.composeCellRaster(shown.width, wm, env)
                    val export = CommonWatermarkPipeline.composeCellRaster(saved.width, wm, env)
                    val half = Offset(preview.logicalWidth / 2f, preview.logicalHeight / 2f)
                    val places = mutableSetOf(Offset(-0.12514408f, -0.02037037f))
                    // All around the photo, from outside it: the clamp decides where each drag stops.
                    for (i in 0..500) {
                        val along = -.2f + 1.4f * i / 500
                        for (to in listOf(Offset(along, -.3f), Offset(along, 1.3f), Offset(-.3f, along), Offset(1.3f, along))) {
                            val stop = clampSingleWatermarkCenter(
                                Offset(to.x * shown.width, to.y * shown.height), shown, preview.contentWidth, preview.contentHeight, degree,
                            ) - half
                            places += Offset(stop.x / shown.width, stop.y / shown.height)
                        }
                    }
                    for (stop in places) {
                        stops++
                        val stored = preview.shownSingleOffset(shown, stop)
                        val inPreview = preview.singleStart(shown.width.toFloat(), shown.height.toFloat(), stored) + half
                        val inExport = export.singleStart(saved.width.toFloat(), saved.height.toFloat(), stored) +
                            Offset(export.logicalWidth / 2f, export.logicalHeight / 2f)
                        val apart = (inExport / scale - inPreview).getDistance()
                        // The cells differ by a few pixels in size, so their middles do too.
                        if (apart > 6f) failed += "$shown '$text' $degree $stop: $apart px"
                    }
                }
            }
        }
        assertTrue(failed.isEmpty(), "${failed.size} of $stops stops differ: ${failed.take(8)}")
    }

    /** The outermost pixels of a letter are faint, and one that is only partly in the photo is fainter. */
    @Test
    fun whatCountsAsShown_isSeenInThePhoto() {
        val bank = single.copy(markMode = WatermarkMode.Text, text = "For bank use only", textSize = 30f, degree = 315f)
        val photo = IntSize(1440, 1080)
        assertTrue(visible(export(photo, bank, null, Offset(-0.024170198f, -0.25309247f))) > 0, "nothing of the text is seen")

        val small = IntSize(240, 180)
        val cases = listOf(0f, 30f, 315f).flatMap { degree ->
            val wm = bank.copy(degree = degree)
            val cell = CommonWatermarkPipeline.composeCellRaster(small.width, wm, env)
            val ink = assertNotNull(cell.spots).inkOf(cell.bitmap)
            val pad = Offset((cell.logicalWidth - cell.drawWidth) / 2f, (cell.logicalHeight - cell.drawHeight) / 2f)
            // From all out to a few pixels in, over each edge in steps of a part of a pixel.
            (0..40).flatMap { step ->
                val inside = step * .13f - .5f
                listOf(
                    Offset(inside - pad.x - ink.right, 20f),
                    Offset(small.width - inside - pad.x - ink.left, 20f),
                    Offset(20f, inside - pad.y - ink.bottom),
                    Offset(20f, small.height - inside - pad.y - ink.top),
                ).map { Case("$degree $it", small, wm, null, Offset(it.x / small.width, it.y / small.height)) }
            }
        }
        // The drawing rounds its mix of pixels, so a pixel this close to the limit may count or not.
        val rounding = 4
        assertNone(cases, "show nothing") { strongest(export(it.photo, it.wm, null, it.offset)) < VISIBLE_ALPHA - rounding }
        assertNone(cases, "moved") {
            val before = atTheOffset(it.photo, it.wm, null, it.offset)
            strongest(before) >= VISIBLE_ALPHA + rounding && !before.contentEquals(export(it.photo, it.wm, null, it.offset))
        }
    }

    /** A sticker can be faint all over. Half in the photo, at a part of a pixel, it stays. */
    @Test
    fun aFaintMark_staysWhereItShows() {
        val photo = IntSize(200, 150)
        val icon = bitmap(64, 64) { drawRect(Color.Red.copy(alpha = .15f)) }
        val wm = single.copy(markMode = WatermarkMode.Image, textSize = 14f, degree = 0f)
        val offset = Offset(-32.5f / 200, 40.5f / 150)
        assertTrue(atTheOffset(photo, wm, icon, offset).contentEquals(export(photo, wm, icon, offset)))
    }

    /** All spots of a mark can lie in its empty parts, as between the strokes of these. */
    @Test
    fun aMarkThatIsEmptyAtItsSpots_comesInWithAPiece() {
        val cases = listOf("二", "=", ":").flatMap { text ->
            listOf(IntSize(4000, 100), IntSize(1000, 25)).map { photo ->
                val wm = single.copy(markMode = WatermarkMode.Text, text = text, textSize = 100f, degree = 0f)
                Case("'$text' $photo", photo, wm, null, default)
            }
        }
        assertNone(cases, "show nothing") { visible(export(it.photo, it.wm, null, it.offset)) == 0 }
    }

    /** A mark exactly as wide as the photo has one place on that axis, and rounding must not leave it none. */
    @Test
    fun aMarkExactlyAsWideAsThePhoto_comesIn() {
        val cell = bitmap(47, 31) { drawRect(Color.Red) }
        val spots = iconSpots(iconInk(cell), 47f, 31f, degree = 0f)
        for (width in 48..3000) {
            for (gap in listOf(0, 1, 333)) {
                val start = singleStart(
                    width.toFloat(), 900f, cell, width + gap, 700, width, 700, offsetX = 3.3f, offsetY = .1f, spots,
                )
                assertEquals(-gap / 2f, start.x, .01f, "width $width gap $gap")
            }
        }
    }

    /** A size slider moves a ring steadily: rounding must not make it hop between sides as near. */
    @Test
    fun aRingAroundThePhoto_keepsItsSideWhileItGrows() {
        val photo = IntSize(250, 50)
        val icon = icons.getValue("ring")
        var before: Offset? = null
        for (step in 0..40) {
            val wm = single.copy(markMode = WatermarkMode.Image, textSize = 90f + step * .25f, degree = 0f)
            val cell = CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, icon)
            val half = Offset(cell.logicalWidth / 2f, cell.logicalHeight / 2f)
            val centred = Offset((125f - half.x) / 250f, (25f - half.y) / 50f)
            val center = cell.singleStart(250f, 50f, centred) + half
            before?.let { assertTrue((center - it).getDistance() < 15f, "hops from $it to $center at step $step") }
            before = center
        }
    }
}
