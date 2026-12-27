package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode

/** A mark covers the same part of the photo in the editor preview and in the exported file. */
class WatermarkRelativeSizeTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    private val photos = mapOf(
        "3 MP" to IntSize(2048, 1536),
        "12 MP" to IntSize(4032, 3024),
        "48 MP" to IntSize(8064, 6048),
        "12 MP portrait" to IntSize(3024, 4032),
    )

    private val sticker = WaterMark.default.copy(markMode = WatermarkMode.Image, degree = 0f, hGap = 0, vGap = 0)

    /** [size] as an editor decodes it: never more than [maxEdge] on the longer side. */
    private fun within(size: IntSize, maxEdge: Int): IntSize {
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(size.width, size.height))
        return IntSize((size.width * scale).roundToInt(), (size.height * scale).roundToInt())
    }

    /** Width of one mark as a part of the photo's width. */
    private fun share(photo: IntSize, wm: WaterMark, icon: IntSize): Float {
        val cell = CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, ImageBitmap(icon.width, icon.height))
        return cell.contentWidth / photo.width
    }

    private fun mismatches(wm: WaterMark, iconFile: IntSize): List<String> = photos.flatMap { (name, photo) ->
        listOf(PreviewResolutionPolicy.BUCKET_1080, PreviewResolutionPolicy.BUCKET_1920).mapNotNull { edge ->
            val previewed = share(within(photo, edge), wm, within(iconFile, WatermarkIconCache.ICON_MAX_EDGE_PX))
            val exported = share(photo, wm, iconFile)
            "$name, preview $edge, sticker ${iconFile.width}: preview $previewed, export $exported"
                .takeIf { abs(previewed - exported) > 0.01f * previewed + 1f / within(photo, edge).width }
        }
    }

    @Test
    fun text_hasTheSameShareInPreviewAndExport() {
        val found = mismatches(WaterMark.default.copy(text = "EasyWatermark", degree = 0f), IntSize(1, 1))
        assertTrue(found.isEmpty(), found.joinToString("\n", "\n"))
    }

    @Test
    fun builtInSticker_hasTheSameShareInPreviewAndExport() {
        val found = mismatches(sticker, IntSize(256, 256))
        assertTrue(found.isEmpty(), found.joinToString("\n", "\n"))
    }

    @Test
    fun importedSticker_hasTheSameShareInPreviewAndExport() {
        val found = mismatches(sticker, IntSize(1024, 512))
        assertTrue(found.isEmpty(), found.joinToString("\n", "\n"))
    }

    @Test
    fun smallSticker_hasTheSameShareInPreviewAndExport_andIsNotEnlargedToTheBase() {
        val found = mismatches(sticker, IntSize(64, 64))
        assertTrue(found.isEmpty(), found.joinToString("\n", "\n"))
        assertEquals(64f / 1440f, share(IntSize(4032, 3024), sticker, IntSize(64, 64)), 0.001f)
    }

    /** Android samples by powers of two, so its editor holds a sticker of 256 to 511 px. */
    @Test
    fun aStickerDecodedAtAnotherSize_hasTheSameShare() {
        val shares = listOf(256, 300, 500, 511, 1000, 4000).map { share(IntSize(1440, 1080), sticker, IntSize(it, it)) }
        shares.forEach { assertEquals(256f / 1440f, it, 0.001f, "$shares") }
    }

    @Test
    fun theSize_stillFollowsTheSlider() {
        val photo = IntSize(1440, 1080)
        val normal = share(photo, sticker.copy(textSize = 14f), IntSize(256, 256))
        assertEquals(normal * 2, share(photo, sticker.copy(textSize = 28f), IntSize(256, 256)), 0.002f)
    }

    /** The visible pixels of one mark on the finished photo, not only the cell's numbers. */
    @Test
    fun exportedPixels_coverTheSameShareAsThePreview() {
        fun drawn(photo: IntSize, icon: Int): Float {
            val red = ImageBitmap(icon, icon).also {
                Canvas(it).drawRect(0f, 0f, icon.toFloat(), icon.toFloat(), Paint().apply { color = Color.Red })
            }
            val target = ImageBitmap(photo.width, photo.height)
            CommonWatermarkPipeline.composeInto(target, sticker.copy(tileMode = WatermarkTileMode.CLAMP), env, red, 0f, 0f)
            val row = IntArray(photo.width)
            // Through the middle of the mark, whose cell starts in the photo's corner.
            target.readPixels(row, startY = photo.height / 6, height = 1)
            return row.count { it ushr 24 > 127 } / photo.width.toFloat()
        }
        val previewed = drawn(IntSize(1440, 1080), 256)
        assertEquals(256f / 1440f, previewed, 0.003f)
        assertEquals(previewed, drawn(IntSize(2048, 1536), 1024), 0.003f)
        assertEquals(previewed, drawn(IntSize(4032, 3024), 1024), 0.003f)
    }

    /**
     * A Single mark that would not show is brought in, to the same part of the photo on both sides. The two
     * decodes of a sticker differ in where exactly it has visible pixels, so the places do too, by little.
     * Left out: a ring or frame many times as high as a panorama, where another side of it can come in.
     */
    @Test
    fun aSingleMarkThatWasMovedIn_liesAtTheSameShareInPreviewAndExport() {
        val art = mapOf<String, DrawScope.() -> Unit>(
            "solid" to { drawRect(Color.Red) },
            "ring" to { drawCircle(Color.Red, size.width * .475f, style = Stroke(size.width * .05f)) },
            "frame" to { drawRect(Color.Red, Offset(size.width * .025f, size.width * .025f), size * .95f, style = Stroke(size.width * .05f)) },
        )
        fun icon(edge: Int, draw: DrawScope.() -> Unit) = ImageBitmap(edge, edge).also {
            CanvasDrawScope().draw(env.density, env.layoutDirection, Canvas(it), Size(edge.toFloat(), edge.toFloat()), draw)
        }
        val previewIcons = art.mapValues { icon(256, it.value) }
        val exportIcons = art.mapValues { icon(1024, it.value) }
        /** The middle of the mark as a part of the photo, and whether that is not where its offset puts it. */
        fun place(photo: IntSize, wm: WaterMark, icon: ImageBitmap, offset: Offset): Pair<Offset, Boolean> {
            val cell = CommonWatermarkPipeline.composeCellRaster(photo.width, wm, env, icon)
            val start = cell.singleStart(photo.width.toFloat(), photo.height.toFloat(), offset)
            val moved = start != Offset(offset.x * photo.width, offset.y * photo.height)
            return Offset((start.x + cell.logicalWidth / 2f) / photo.width, (start.y + cell.logicalHeight / 2f) / photo.height) to moved
        }
        val single = sticker.copy(tileMode = WatermarkTileMode.CLAMP)
        var movedIn = 0
        val failed = mutableListOf<String>()
        for ((name, photo) in photos + ("panorama" to IntSize(6000, 1000))) {
            for (mark in art.keys) for (degree in listOf(0f, 30f, 315f)) for ((size, gap) in listOf(14f to 300, 40f to 300, 80f to 0, 100f to 0)) {
                if (name == "panorama" && size > 40f) continue
                for (offset in listOf(Offset(.5f, .5f), Offset(1.2f, -.7f), Offset(-2f, -2f))) {
                    val wm = single.copy(degree = degree, textSize = size, hGap = gap, vGap = gap)
                    val (previewed, movedInPreview) = place(within(photo, 1920), wm, previewIcons.getValue(mark), offset)
                    val (exported, movedInExport) = place(photo, wm, exportIcons.getValue(mark), offset)
                    if (movedInPreview && movedInExport) movedIn++
                    if (movedInPreview != movedInExport || (previewed - exported).getDistance() > .03f) {
                        failed += "$name $mark $degree size $size gap $gap at $offset: preview $previewed $movedInPreview, export $exported $movedInExport"
                    }
                }
            }
        }
        assertTrue(movedIn > 100, "only $movedIn marks were moved in")
        assertTrue(failed.isEmpty(), "${failed.size} differ:\n" + failed.take(20).joinToString("\n"))
    }
}
