package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Transparency
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.ComponentColorModel
import java.awt.image.DataBuffer
import java.awt.image.IndexColorModel
import java.awt.image.Raster
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use

/**
 * [DesktopImageDecoder] reads files with Skia where it used ImageIO: the same size and, but for the
 * rounding between two decoders, the same colours. The kinds of file ImageIO got wrong are checked
 * against the values that were stored.
 */
class DesktopImageDecoderTest {

    // region the same picture as ImageIO

    @Test
    fun opaqueFiles_matchImageIo() {
        val photo = photo(200, 120)
        assertMatchesImageIo("jpeg 4:2:0", written(photo, "jpg"))
        assertMatchesImageIo("png rgb", written(photo, "png"))
        assertMatchesImageIo("bmp", written(photo, "bmp"))
        assertMatchesImageIo("gif", written(indexed(200, 120, transparent = false), "gif"))
        assertMatchesImageIo("png palette", written(indexed(200, 120, transparent = false), "png"))
        assertMatchesImageIo("png 16-bit", written(deep(200, 120), "png"))
        assertMatchesImageIo("jpeg with its own sRGB-sized rows", written(photo(37, 23), "jpg"))
    }

    @Test
    fun filesWithAlpha_matchImageIo_premultiplied() {
        assertMatchesImageIo("png argb", written(translucent(200, 120), "png"))
        assertMatchesImageIo("png palette with a transparent entry", written(indexed(200, 120, transparent = true), "png"))
    }

    @Test
    fun wideGamutJpeg_isConvertedToSrgb() {
        // Skia embeds the profile of a tagged image, which gives a real Display P3 file.
        val bytes = displayP3Jpeg()
        assertMatchesImageIo("jpeg display p3", bytes)
        val bitmap = DesktopImageDecoder.decode(bytes).asSkiaBitmap()
        assertTrue(bitmap.imageInfo.colorInfo.colorSpace!!.isSRGB)
        // (200, 40, 40) in Display P3 is a stronger red than sRGB's own (200, 40, 40).
        val stored = bitmap.getColor(16, 16)
        assertTrue((stored shr 16 and 0xFF) > 210, "converted, not taken as sRGB: ${stored.toUInt().toString(16)}")
    }

    @Test
    fun formatsOnlyImageIoKnows_andTruncatedJpegs_fallBackToIt() {
        assertMatchesImageIo("tiff", written(photo(200, 120), "tiff"))
        val whole = written(photo(640, 480), "jpg")
        assertMatchesImageIo("jpeg cut short", whole.copyOf(whole.size / 2))
    }

    /** The largest difference per channel, premultiplied; 1 is the rounding of two decoders. */
    private fun assertMatchesImageIo(kind: String, bytes: ByteArray, tolerance: Int = 1) {
        val expected = ImageIO.read(ByteArrayInputStream(bytes)) ?: error("$kind: ImageIO cannot read it")
        val actual = DesktopImageDecoder.decode(bytes)
        assertEquals(expected.width to expected.height, actual.width to actual.height, "$kind: size")
        val before = premultiplied(expected.toComposeImageBitmap())
        val difference = largestDifference(before, premultiplied(actual))
        println("DesktopImageDecoder vs ImageIO, $kind: largest difference per channel $difference")
        assertTrue(difference <= tolerance, "$kind differs by $difference")
    }

    // endregion

    // region what ImageIO got wrong

    @Test
    fun grayscale_keepsTheStoredValues() {
        val gray = BufferedImage(256, 8, BufferedImage.TYPE_BYTE_GRAY).apply {
            for (x in 0 until 256) for (y in 0 until 8) raster.setSample(x, y, 0, x)
        }
        for (format in listOf("png", "jpg")) {
            val decoded = argb(DesktopImageDecoder.decode(written(gray, format)))
            for (x in 0 until 256) {
                val pixel = decoded[4 * 256 + x]
                val (r, g, b) = Triple(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)
                assertTrue(r == g && g == b, "$format stays gray")
                assertTrue(abs(r - x) <= 2, "$format: $x became $r")
            }
        }
    }

    @Test
    fun cmykJpeg_decodes() {
        // Four plain bands without a colour transform; as with every CMYK JPEG, 255 is no ink.
        val raster = Raster.createInterleavedRaster(DataBuffer.TYPE_BYTE, 64, 48, 4, null)
        for (y in 0 until 48) for (x in 0 until 64) raster.setPixel(x, y, if (x < 32) intArrayOf(255, 255, 255, 255) else intArrayOf(255, 0, 0, 255))
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            writer.write(null, IIOImage(raster, null, null), null)
            writer.dispose()
        }
        val decoded = DesktopImageDecoder.decode(out.toByteArray())
        assertEquals(64 to 48, decoded.width to decoded.height)
        val pixels = argb(decoded)
        println("cmyk paper=${pixels[8].toUInt().toString(16)} red=${pixels[56].toUInt().toString(16)}")
        assertTrue(pixels.all { it ushr 24 == 0xFF })
        assertTrue(near(pixels[8], 0xFFFFFFFF.toInt(), 3), "no ink is white")
        assertTrue(pixels[56] shr 16 and 0xFF > 180 && pixels[56] and 0xFF < 80, "magenta and yellow make red")
    }

    @Test
    fun webp_decodes_whichImageIoCannot() {
        val source = opaque(64, 48) { _, _ -> 0xFF3366CC.toInt() }
        val webp = Image.makeFromBitmap(source).use { it.encodeToData(EncodedImageFormat.WEBP, 100)!!.bytes }
        assertEquals(null, ImageIO.read(ByteArrayInputStream(webp)))
        val decoded = DesktopImageDecoder.decode(webp)
        assertEquals(64 to 48, decoded.width to decoded.height)
        assertTrue(near(argb(decoded)[100], 0xFF3366CC.toInt(), 4))
    }

    @Test
    fun unreadableFiles_fail() {
        val png = written(photo(200, 120), "png")
        assertFailsWith<IllegalStateException> { DesktopImageDecoder.decode(ByteArray(0)) }
        assertFailsWith<IllegalStateException> { DesktopImageDecoder.decode(ByteArray(4096) { (it * 31).toByte() }) }
        assertFailsWith<Exception> { DesktopImageDecoder.decode(png.copyOf(png.size / 3)) }
        assertFailsWith<Exception> { DesktopImageDecoder.decode(png.copyOf(20)) }
    }

    // endregion

    // region orientation and scaling

    @Test
    fun everyOrientation_isAppliedOnce_atFullSizeAndInPreviews() {
        val plain = written(photo(320, 200), "jpg")
        for (maxEdge in listOf(0, 100, 77)) {
            fun decode(bytes: ByteArray) =
                if (maxEdge == 0) DesktopImageDecoder.decode(bytes) else DesktopImageDecoder.decodeThumbnail(bytes, maxEdge)
            val stored = decode(plain)
            for (orientation in 1..8) {
                val upright = decode(withOrientation(plain, orientation))
                val label = "orientation $orientation at $maxEdge"
                val turned = orientation >= 5
                assertEquals(
                    if (turned) stored.height to stored.width else stored.width to stored.height,
                    upright.width to upright.height,
                    label,
                )
                assertContentEquals(turnedPixels(stored, orientation), argb(upright), label)
            }
        }
    }

    /** The EXIF definition, pixel by pixel: where in the stored picture an upright one comes from. */
    private fun turnedPixels(stored: ImageBitmap, orientation: Int): IntArray {
        val pixels = argb(stored)
        val w = stored.width
        val h = stored.height
        val width = if (orientation >= 5) h else w
        val height = if (orientation >= 5) w else h
        return IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val (sx, sy) = when (orientation) {
                1 -> x to y
                2 -> w - 1 - x to y
                3 -> w - 1 - x to h - 1 - y
                4 -> x to h - 1 - y
                5 -> y to x
                6 -> y to h - 1 - x
                7 -> w - 1 - y to h - 1 - x
                else -> w - 1 - y to x
            }
            pixels[sy * w + sx]
        }
    }

    @Test
    fun preview_isTheFullPictureMadeSmall() {
        val photo = photo(1600, 1200)
        for (format in listOf("jpg", "png")) {
            val bytes = written(photo, format)
            for (edge in listOf(1500, 800, 700, 160)) {
                val preview = DesktopImageDecoder.decodeThumbnail(bytes, edge)
                assertEquals(edge to (1200 * (edge / 1600f)).toInt(), preview.width to preview.height)
                val expected = argb(boxScaled(DesktopImageDecoder.decode(bytes), preview.width, preview.height))
                val actual = argb(preview)
                var sum = 0L
                var worst = 0
                for (i in actual.indices) for (shift in listOf(0, 8, 16)) {
                    val d = abs((actual[i] shr shift and 0xFF) - (expected[i] shr shift and 0xFF))
                    sum += d
                    worst = maxOf(worst, d)
                }
                val mean = sum / (actual.size * 3.0)
                println("preview $format@$edge: mean difference $mean, largest $worst")
                assertTrue(mean < 1.5, "$format@$edge: mean difference $mean")
            }
        }
    }

    @Test
    fun smallPhoto_keepsItsSize_andEveryBitmapIsTheCallersOwn() {
        val bytes = written(photo(90, 60), "png")
        val first = DesktopImageDecoder.decodeThumbnail(bytes, 720)
        assertEquals(90 to 60, first.width to first.height)
        assertTrue(!first.asSkiaBitmap().isImmutable, "export draws into the decoded photo")
        val second = DesktopImageDecoder.decode(bytes)
        first.asSkiaBitmap().erase(0)
        assertTrue(argb(second).any { it != 0 })
    }

    private fun boxScaled(source: ImageBitmap, width: Int, height: Int): ImageBitmap {
        val from = argb(source)
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val sx = source.width.toDouble() / width
        val sy = source.height.toDouble() / height
        for (y in 0 until height) for (x in 0 until width) {
            val sums = DoubleArray(3)
            var weight = 0.0
            var v = (y * sy).toInt()
            while (v < source.height && v < (y + 1) * sy) {
                val wy = minOf(v + 1.0, (y + 1) * sy) - maxOf(v.toDouble(), y * sy)
                var u = (x * sx).toInt()
                while (u < source.width && u < (x + 1) * sx) {
                    val w = wy * (minOf(u + 1.0, (x + 1) * sx) - maxOf(u.toDouble(), x * sx))
                    val pixel = from[v * source.width + u]
                    for (c in 0..2) sums[c] += w * (pixel shr (c * 8) and 0xFF)
                    weight += w
                    u++
                }
                v++
            }
            var pixel = 0xFF shl 24
            for (c in 0..2) pixel = pixel or ((sums[c] / weight + 0.5).toInt() shl (c * 8))
            out.setRGB(x, y, pixel)
        }
        return out.toComposeImageBitmap()
    }

    // endregion

    // region pictures

    private fun color(x: Int, y: Int, w: Int, h: Int): Int {
        val r = (x * 255 / w)
        val g = (y * 255 / h)
        val b = (127 + 100 * sin(x / 17.0) * sin(y / 11.0)).toInt()
        return 0xFF shl 24 or (r shl 16) or (g shl 8) or b
    }

    private fun photo(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        for (y in 0 until h) for (x in 0 until w) setRGB(x, y, color(x, y, w, h))
    }

    private fun translucent(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply {
        for (y in 0 until h) for (x in 0 until w) setRGB(x, y, color(x, y, w, h) and 0xFFFFFF or ((x * 255 / (w - 1)) shl 24))
    }

    private fun indexed(w: Int, h: Int, transparent: Boolean): BufferedImage {
        val levels = ByteArray(256) { it.toByte() }
        val reversed = ByteArray(256) { (255 - it).toByte() }
        val model = IndexColorModel(8, 256, levels, reversed, levels, if (transparent) 0 else -1)
        return BufferedImage(w, h, BufferedImage.TYPE_BYTE_INDEXED, model).apply {
            for (y in 0 until h) for (x in 0 until w) raster.setSample(x, y, 0, (x + y) and 0xFF)
        }
    }

    private fun deep(w: Int, h: Int): BufferedImage {
        val model = ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB), false, false, Transparency.OPAQUE, DataBuffer.TYPE_USHORT)
        val raster = model.createCompatibleWritableRaster(w, h)
        for (y in 0 until h) for (x in 0 until w) raster.setPixel(x, y, intArrayOf(x * 65535 / w, y * 65535 / h, (x * y * 7) and 0xFFFF))
        return BufferedImage(model, raster, false, null)
    }

    private fun opaque(w: Int, h: Int, colorSpace: org.jetbrains.skia.ColorSpace = org.jetbrains.skia.ColorSpace.sRGB, pixel: (Int, Int) -> Int) =
        Bitmap().apply {
            allocPixels(ImageInfo.makeN32(w, h, ColorAlphaType.OPAQUE, colorSpace))
            val bytes = ByteArray(w * h * 4)
            for (y in 0 until h) for (x in 0 until w) {
                val c = pixel(x, y)
                val at = (y * w + x) * 4
                bytes[at] = c.toByte()
                bytes[at + 1] = (c shr 8).toByte()
                bytes[at + 2] = (c shr 16).toByte()
                bytes[at + 3] = -1
            }
            installPixels(ImageInfo(w, h, org.jetbrains.skia.ColorType.BGRA_8888, ColorAlphaType.OPAQUE, colorSpace), bytes, w * 4)
            setImmutable()
        }

    private fun displayP3Jpeg(): ByteArray {
        val bitmap = opaque(64, 48, org.jetbrains.skia.ColorSpace.displayP3) { _, _ -> 0xFFC82828.toInt() }
        return Image.makeFromBitmap(bitmap).use { it.encodeToData(EncodedImageFormat.JPEG, 95)!!.bytes }
    }

    private fun written(image: BufferedImage, format: String): ByteArray {
        val out = ByteArrayOutputStream()
        check(ImageIO.getImageWriters(ImageTypeSpecifier.createFromRenderedImage(image), format).hasNext())
        check(ImageIO.write(image, format, out)) { "no writer for $format" }
        return out.toByteArray()
    }

    private fun withOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val donor = DesktopExifTestFixture.jpegWithOrientation(orientation)
        val length = (donor[4].toInt() and 0xFF shl 8) or (donor[5].toInt() and 0xFF)
        return jpeg.copyOf(2) + donor.copyOfRange(2, 4 + length) + jpeg.copyOfRange(2, jpeg.size)
    }

    // endregion

    // region pixels

    private fun argb(bitmap: ImageBitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }

    private fun premultiplied(bitmap: ImageBitmap): IntArray = argb(bitmap).also { pixels ->
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val a = pixel ushr 24
            fun channel(shift: Int) = ((pixel shr shift and 0xFF) * a + 127) / 255
            pixels[i] = a shl 24 or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
    }

    private fun largestDifference(a: IntArray, b: IntArray): Int {
        var worst = 0
        for (i in a.indices) for (shift in listOf(0, 8, 16, 24)) {
            worst = maxOf(worst, abs((a[i] ushr shift and 0xFF) - (b[i] ushr shift and 0xFF)))
        }
        return worst
    }

    private fun near(a: Int, b: Int, tolerance: Int) = largestDifference(intArrayOf(a), intArrayOf(b)) <= tolerance

    // endregion
}
