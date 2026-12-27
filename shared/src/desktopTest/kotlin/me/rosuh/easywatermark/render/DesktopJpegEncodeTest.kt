package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import org.jetbrains.skia.impl.use
import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Structural proof of the Desktop format-aware encode primitive ([DesktopWatermarkTextRenderer.encode]),
 * not a byte-exact JPEG golden: JPEG is lossy and its bytes depend on the encoder's version. Asserts:
 * JPEG magic, re-decode dimensions, not-PNG, quality monotonicity (with slack), the **alpha flatten** (a
 * transparent input must NOT encode to black), the same picture as the JDK encoder at every quality,
 * and no metadata. PNG is lossless: what it decodes to is what was encoded.
 */
class DesktopJpegEncodeTest {

    private fun bitmap(w: Int, h: Int, draw: DrawScope.() -> Unit): ImageBitmap {
        val bmp = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
            draw()
        }
        return bmp
    }

    private val JPEG_SOI = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private fun startsWithJpeg(b: ByteArray) =
        b.size >= 3 && b[0] == JPEG_SOI[0] && b[1] == JPEG_SOI[1] && b[2] == JPEG_SOI[2]
    private fun isPng(b: ByteArray) = b.size >= 1 && b[0] == 0x89.toByte()

    @Test
    fun jpeg_has_magic_redecodes_to_dims_and_is_not_png() {
        val src = bitmap(64, 48) { drawRect(Color(0xFF3366CC)) }
        val jpeg = DesktopWatermarkTextRenderer.encode(src, ImageFormat.JPEG, quality = 80)
        assertTrue(startsWithJpeg(jpeg), "encoded bytes must start with the JPEG SOI magic FF D8 FF")
        assertFalse(isPng(jpeg), "JPEG output must not be a PNG")
        val decoded = DesktopImageDecoder.decode(jpeg)
        assertEquals(64, decoded.width, "JPEG must re-decode to the source width")
        assertEquals(48, decoded.height, "JPEG must re-decode to the source height")
    }

    /** Pixels and not bytes: the shared encoder compresses them in its own way (ADR-0051). */
    @Test
    fun png_holds_exactly_the_encoded_pixels() {
        val src = DesktopWatermarkComposer.sampleBackground(120, 90)
        val png = DesktopWatermarkTextRenderer.encode(src, ImageFormat.PNG)
        assertTrue(isPng(png))
        val decoded = ImageIO.read(ByteArrayInputStream(png)).toComposeImageBitmap()
        assertContentEquals(pixels(src), pixels(decoded))
    }

    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }

    /**
     * The JDK's encoder wrote these files before. Its quality setting means the same here: the same
     * quantization tables and chroma subsampling, so the picture is as good and the file no larger.
     */
    @Test
    fun jpeg_isAsGoodAsTheJdks_atTheSameQuality_andNotLarger() {
        val src = DesktopWatermarkComposer.sampleBackground(640, 480)
        for (quality in listOf(20, 60, 80, 95, 100)) {
            val ours = DesktopWatermarkTextRenderer.encode(src, ImageFormat.JPEG, quality)
            val jdks = jdkJpeg(src, quality)
            assertContentEquals(segments(jdks, 0xDB), segments(ours, 0xDB), "quantization tables at q$quality")
            assertContentEquals(segments(jdks, 0xC0), segments(ours, 0xC0), "size and subsampling at q$quality")
            val (psnr, jdkPsnr) = psnr(src, ours) to psnr(src, jdks)
            println("jpeg q$quality: ${ours.size} bytes, $psnr dB; JDK ${jdks.size} bytes, $jdkPsnr dB")
            assertTrue(psnr > jdkPsnr - 0.1, "q$quality: $psnr dB against $jdkPsnr dB")
            assertTrue(ours.size <= jdks.size * 1.02, "q$quality: ${ours.size} bytes against ${jdks.size}")
        }
    }

    /** ADR-0009: nothing but the picture, not even a colour profile, whatever the photo carried. */
    @Test
    fun jpeg_ofADecodedPhoto_carriesNoMetadata() {
        for (orientation in listOf(1, 6)) {
            val photo = DesktopImageDecoder.decode(DesktopExifTestFixture.jpegWithOrientation(orientation))
            val markers = segmentMarkers(DesktopWatermarkTextRenderer.encode(photo, ImageFormat.JPEG, 80))
            assertEquals(setOf(0xE0, 0xDB, 0xC0, 0xC4, 0xDA), markers.toSet(), "JFIF, tables, frame and scan only")
        }
    }

    /**
     * The garbage collector does not see pixels, so what an export leaves behind adds up from photo to
     * photo. Measured on the process, because nothing in Skiko tells who still holds a bitmap.
     */
    @Test
    fun encode_leavesNoPixelsBehind() {
        val pictures = mapOf(
            "opaque" to { ImageBitmap(2000, 1500, hasAlpha = false) },
            "transparent" to { ImageBitmap(2000, 1500) },
            "frozen" to { ImageBitmap(2000, 1500).freezeForDraw() },
        )
        for ((name, picture) in pictures) {
            fun encodeOne() = picture().let { bitmap ->
                bitmap.asSkiaBitmap().use { DesktopWatermarkTextRenderer.encode(bitmap, ImageFormat.JPEG, 80) }
            }
            assertLeavesNoPixels(name) { encodeOne() }
        }
    }

    /**
     * [encode_leavesNoPixelsBehind] for all that happens to one photo: decode, watermark, encode. As a
     * JPEG, because the PNG encoder's garbage makes the Java heap grow about as much as a leak would.
     */
    @Test
    fun export_leavesNoPixelsBehind() {
        val photo = DesktopWatermarkTextRenderer.encode(
            DesktopWatermarkComposer.sampleBackground(2000, 1500), ImageFormat.JPEG, 80,
        )
        val request = DesktopRenderRequest(
            WaterMark.default.copy(text = "Export"), UserPreferences(ImageFormat.JPEG, 80), 0.5f, 0.5f,
        )
        assertLeavesNoPixels("exported") { DesktopWatermarkComposer.composeRealImage(photo, request) }
    }

    /** [handleOne] is given 30 pictures of 2000 x 1500, one after the other. */
    private fun assertLeavesNoPixels(name: String, handleOne: () -> Unit) {
        repeat(3) { handleOne() }
        val before = residentMiB() ?: return println("no ps here: not measured")
        repeat(30) { handleOne() }
        val grown = checkNotNull(residentMiB()) - before
        println("30 $name photos of 11 MiB: $grown MiB more")
        assertTrue(grown < 120, "30 $name photos of 11 MiB left $grown MiB behind")
    }

    private fun residentMiB(): Long? = runCatching {
        val ps = ProcessBuilder("ps", "-o", "rss=", "-p", ProcessHandle.current().pid().toString()).start()
        ps.inputStream.bufferedReader().readText().trim().toLong() / 1024
    }.getOrNull()

    private fun jdkJpeg(bitmap: ImageBitmap, quality: Int): ByteArray {
        val rgb = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_RGB)
        rgb.setRGB(0, 0, bitmap.width, bitmap.height, pixels(bitmap), 0, bitmap.width)
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val bytes = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(bytes).use { stream ->
            writer.output = stream
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = quality / 100f
            }
            writer.write(null, IIOImage(rgb, null, null), param)
            writer.dispose()
        }
        return bytes.toByteArray()
    }

    private fun psnr(source: ImageBitmap, jpeg: ByteArray): Double {
        val a = pixels(source)
        val b = pixels(ImageIO.read(ByteArrayInputStream(jpeg)).toComposeImageBitmap())
        var squares = 0.0
        for (i in a.indices) for (shift in listOf(0, 8, 16)) {
            val d = (a[i] shr shift and 0xFF) - (b[i] shr shift and 0xFF)
            squares += d * d
        }
        return 10 * log10(255.0 * 255.0 / (squares / (a.size * 3)))
    }

    /** (marker, payload) of every segment up to the scan. */
    private fun allSegments(jpeg: ByteArray): List<Pair<Int, ByteArray>> = buildList {
        var at = 2
        while (true) {
            val marker = jpeg[at + 1].toInt() and 0xFF
            val length = (jpeg[at + 2].toInt() and 0xFF shl 8) or (jpeg[at + 3].toInt() and 0xFF)
            add(marker to jpeg.copyOfRange(at + 4, at + 2 + length))
            if (marker == 0xDA) return@buildList
            at += 2 + length
        }
    }

    private fun segmentMarkers(jpeg: ByteArray) = allSegments(jpeg).map { it.first }

    private fun segments(jpeg: ByteArray, marker: Int): ByteArray =
        allSegments(jpeg).filter { it.first == marker }.fold(ByteArray(0)) { all, (_, payload) -> all + payload }

    @Test
    fun lower_quality_jpeg_is_not_larger() {
        // A detailed background gives meaningful, comparable JPEG sizes.
        val src = DesktopWatermarkComposer.sampleBackground(256, 256)
        val low = DesktopWatermarkTextRenderer.encode(src, ImageFormat.JPEG, quality = 20)
        val high = DesktopWatermarkTextRenderer.encode(src, ImageFormat.JPEG, quality = 95)
        assertTrue(
            low.size <= high.size,
            "lower-quality JPEG must not be larger than higher-quality (low=${low.size} high=${high.size})",
        )
    }

    @Test
    fun jpeg_flattens_alpha_to_white_not_black() {
        // Fully transparent input (alpha 0 everywhere). A naive ARGB→JPEG encode renders this BLACK;
        // the flatten fills opaque white first, so it must re-decode bright, not near-black.
        val transparent = bitmap(32, 32) { /* draw nothing → alpha 0 */ }
        val jpeg = DesktopWatermarkTextRenderer.encode(transparent, ImageFormat.JPEG, quality = 90)
        assertTrue(startsWithJpeg(jpeg), "valid JPEG for a transparent input")
        val px = DesktopImageDecoder.decode(jpeg).toPixelMap()
        val c = px[px.width / 2, px.height / 2]
        assertTrue(
            c.red > 0.5f && c.green > 0.5f && c.blue > 0.5f,
            "transparent input must flatten to white (not black): r=${c.red} g=${c.green} b=${c.blue}",
        )
    }

    @Test
    fun composer_emits_png_default_and_jpeg_on_request() {
        val fixture = DesktopWatermarkComposer.sampleBackgroundPng(width = 128, height = 96)
        val cfg = me.rosuh.easywatermark.data.model.WaterMark.default.copy(
            text = "X",
            tileMode = WatermarkTileMode.REPEAT,
        )
        val asPng = DesktopWatermarkComposer.composeRealImage(
            fixture,
            DesktopRenderRequest(cfg, me.rosuh.easywatermark.data.model.UserPreferences(ImageFormat.PNG, 100), 0.5f, 0.5f),
        )
        val asJpeg = DesktopWatermarkComposer.composeRealImage(
            fixture,
            DesktopRenderRequest(cfg, me.rosuh.easywatermark.data.model.UserPreferences(ImageFormat.JPEG, 80), 0.5f, 0.5f),
        )
        assertTrue(isPng(asPng.png), "PNG request must emit PNG")
        assertTrue(startsWithJpeg(asJpeg.png), "JPEG request must emit JPEG bytes")
        assertEquals(asPng.width, asJpeg.width, "format must not change composed width")
        assertEquals(asPng.height, asJpeg.height, "format must not change composed height")
    }
}
