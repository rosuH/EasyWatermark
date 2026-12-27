package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

/**
 * The **Desktop platform image-decode boundary**: encoded bytes or a file in, an upright
 * sRGB [ImageBitmap] out. commonMain only ever sees decoded bitmaps.
 *
 * Skia reads the file straight into the bitmap the caller gets, honouring an embedded colour profile.
 * What Skia refuses (TIFF, and JPEGs cut short, which ImageIO shows with the missing part grey) goes
 * through the JDK's ImageIO.
 *
 * EXIF orientation is baked in here, once: [Codec] and ImageIO both return the stored pixels. A preview
 * is scaled first, so that only the small image is turned; the size is computed from the upright one.
 *
 * Every returned bitmap is new and mutable, and belongs to the caller: export draws the watermark
 * into it ([CommonWatermarkPipeline.composeInto]).
 */
object DesktopImageDecoder {

    /**
     * Full-size decode of [bytes]. Throws [IllegalStateException] when neither Skia nor ImageIO knows
     * the format, [java.io.IOException] when the file is broken beyond reading.
     */
    fun decode(bytes: ByteArray): ImageBitmap = decodeWithin(bytes, maxEdgePx = 0)

    /** Full-size decode of an image [file]. */
    fun decode(file: File): ImageBitmap = decode(readImageFile(file))

    /** [decodeThumbnail] of a file on disk. */
    fun decodeThumbnail(file: File, maxEdgePx: Int = 96): ImageBitmap =
        decodeThumbnail(readImageFile(file), maxEdgePx)

    /**
     * Decode [bytes] so that the longer edge is at most [maxEdgePx]; a smaller image keeps its size.
     * For previews and thumbnails, not for export.
     */
    fun decodeThumbnail(bytes: ByteArray, maxEdgePx: Int = 96): ImageBitmap {
        if (bytes.isEmpty()) error("DesktopImageDecoder: empty image bytes")
        return decodeWithin(bytes, maxEdgePx)
    }

    private fun readImageFile(file: File): ByteArray =
        file.readBytes().also { if (it.isEmpty()) error("DesktopImageDecoder: file ${file.path} is empty/missing") }

    private fun decodeWithin(bytes: ByteArray, maxEdgePx: Int): ImageBitmap =
        (decodeWithSkia(bytes, maxEdgePx) ?: decodeWithImageIo(bytes, maxEdgePx)).asComposeImageBitmap()

    /** Null when Skia does not know the format or cannot read all of the image. */
    private fun decodeWithSkia(bytes: ByteArray, maxEdgePx: Int): Bitmap? {
        val data = Data.makeFromBytes(bytes)
        val codec = try {
            Codec.makeFromData(data)
        } catch (_: IllegalArgumentException) {
            data.close()
            return null
        }
        return data.use {
            codec.use {
                val target = sizeWithin(codec.width, codec.height, maxEdgePx)
                val pixels = newBitmap(codec.readSize(target), codec.imageInfo.colorAlphaType)
                try {
                    codec.readPixels(pixels)
                } catch (_: RuntimeException) {
                    // IllegalArgument, UnsupportedOperation or plain Runtime: Skiko throws all three for codec errors.
                    pixels.close()
                    return null
                }
                pixels.scaledTo(target).upright(codec.encodedOrigin)
            }
        }
    }

    private fun decodeWithImageIo(bytes: ByteArray, maxEdgePx: Int): Bitmap {
        // ImageIO.read(InputStream) would copy the image through a temp file.
        val image = ImageIO.read(MemoryCacheImageInputStream(ByteArrayInputStream(bytes)))
            ?: error("DesktopImageDecoder: could not decode the supplied ${bytes.size}-byte image (unsupported/corrupt)")
        val target = sizeWithin(image.width, image.height, maxEdgePx)
        // The enum's entries are in EXIF order, after an unused one for 0.
        return image.toSkia().scaledTo(target).upright(EncodedOrigin.entries[parseExifOrientation(bytes)])
    }

    private fun BufferedImage.toSkia(): Bitmap {
        val alpha = if (colorModel.hasAlpha()) ColorAlphaType.PREMUL else ColorAlphaType.OPAQUE
        val pixels = newBitmap(IntSize(width, height), alpha)
        // Unpremultiplied, which a canvas must not draw into.
        toComposeImageBitmap().asSkiaBitmap().use { it.copyInto(pixels) }
        return pixels
    }

    /** The size [decodeThumbnail] gives an image of [width] x [height]. */
    internal fun sizeWithin(width: Int, height: Int, maxEdgePx: Int): IntSize {
        val longest = maxOf(width, height)
        if (longest <= maxEdgePx || maxEdgePx <= 0) return IntSize(width, height)
        val scale = maxEdgePx.toFloat() / longest.toFloat()
        return IntSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
    }

    /**
     * The smallest size the codec can decode to directly that still covers [target]. JPEG does eighths;
     * more than four of them take longer than the whole image, which is what the decoder is tuned for.
     */
    private fun Codec.readSize(target: IntSize): IntSize {
        if (encodedImageFormat != EncodedImageFormat.JPEG) return IntSize(width, height)
        for (eighths in 1..4) {
            val size = IntSize((width * eighths + 7) / 8, (height * eighths + 7) / 8)
            if (size.width >= target.width && size.height >= target.height) return size
        }
        return IntSize(width, height)
    }

    private fun newBitmap(size: IntSize, alphaType: ColorAlphaType): Bitmap {
        val alpha = if (alphaType == ColorAlphaType.OPAQUE) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
        val bitmap = Bitmap()
        check(bitmap.allocPixels(ImageInfo(size.width, size.height, ColorType.N32, alpha, ColorSpace.sRGB))) {
            "DesktopImageDecoder: no memory for a ${size.width}x${size.height} image"
        }
        return bitmap
    }

    private fun Bitmap.copyInto(target: Bitmap) {
        val copied = checkNotNull(peekPixels()).use { from ->
            checkNotNull(target.peekPixels()).use { to -> from.readPixels(to) }
        }
        check(copied) { "DesktopImageDecoder: could not convert the decoded pixels" }
    }

    /** This bitmap at [target] size; closes this one when that is another bitmap. */
    private fun Bitmap.scaledTo(target: IntSize): Bitmap {
        if (width == target.width && height == target.height) return this
        // Below half the size, plain bilinear would skip source pixels.
        val sampling = if (width >= target.width * 2 || height >= target.height * 2) {
            FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
        } else {
            SamplingMode.LINEAR
        }
        return use { source ->
            val scaled = newBitmap(target, source.alphaType)
            val done = checkNotNull(source.peekPixels()).use { from ->
                checkNotNull(scaled.peekPixels()).use { to -> from.scalePixels(to, sampling) }
            }
            check(done) { "DesktopImageDecoder: could not scale the decoded pixels" }
            scaled
        }
    }

    /** This bitmap turned as its EXIF [origin] asks; closes this one when that is another bitmap. */
    private fun Bitmap.upright(origin: EncodedOrigin): Bitmap {
        if (origin == EncodedOrigin.TOP_LEFT) return this
        return use { stored ->
            val size = if (origin.swapsWidthHeight()) IntSize(stored.height, stored.width) else IntSize(stored.width, stored.height)
            val turned = newBitmap(size, stored.alphaType)
            // Immutable, so that the image shares the pixels instead of copying them.
            Image.makeFromBitmap(stored.setImmutable()).use { image ->
                Canvas(turned).use { canvas ->
                    canvas.concat(origin.toMatrix(size.width, size.height))
                    canvas.drawImage(image, 0f, 0f)
                }
            }
            turned
        }
    }

    // ---- EXIF orientation (tiny local JPEG APP1/TIFF reader — no dependency) ---------------------

    /**
     * [parseExifOrientation] of a file, from its beginning alone: APP1 is 64 KiB at most and has only a
     * few segments before it, such as JFIF or a colour profile.
     */
    internal fun exifOrientation(file: File): Int =
        parseExifOrientation(file.inputStream().use { it.readNBytes(EXIF_SEARCH_BYTES) })

    private const val EXIF_SEARCH_BYTES = 256 * 1024

    /**
 * Parse the JPEG EXIF Orientation tag (0x0112) from raw [bytes]. Returns 1..8 (1 = normal) or **1** for
 * Any non-JPEG / missing-EXIF / malformed input (best-effort, never throws). Scans the JPEG marker * segments for APP1 (`0xFFE1`) carrying the `Exif\0\0` header, then reads the IFD0 entry for tag
 * 0x0112 from the embedded TIFF block (honouring `II`/`MM` byte order).
     */
    internal fun parseExifOrientation(bytes: ByteArray): Int {
        // JPEG SOI = FF D8.
        if (bytes.size < 4 || (bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) return 1
        var p = 2
        while (p + 4 <= bytes.size) {
            if ((bytes[p].toInt() and 0xFF) != 0xFF) return 1 // not at a marker → give up
            val marker = bytes[p + 1].toInt() and 0xFF
            // Standalone markers (no length): RSTn / SOI / EOI / TEM — none carry EXIF; stop at SOS (DA).
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || (marker in 0xD0..0xD7)) { p += 2; continue }
            if (marker == 0xDA) return 1 // start of scan — header is over, no EXIF found
            val segLen = ((bytes[p + 2].toInt() and 0xFF) shl 8) or (bytes[p + 3].toInt() and 0xFF)
            if (segLen < 2 || p + 2 + segLen > bytes.size) return 1
            val payloadStart = p + 4
            val payloadLen = segLen - 2
            if (marker == 0xE1 && payloadLen >= 6 &&
                bytes[payloadStart] == 'E'.code.toByte() && bytes[payloadStart + 1] == 'x'.code.toByte() &&
                bytes[payloadStart + 2] == 'i'.code.toByte() && bytes[payloadStart + 3] == 'f'.code.toByte() &&
                bytes[payloadStart + 4].toInt() == 0 && bytes[payloadStart + 5].toInt() == 0
            ) {
                return readOrientationFromTiff(bytes, payloadStart + 6, payloadStart + payloadLen)
            }
            p += 2 + segLen
        }
        return 1
    }

    /** Read tag 0x0112 from the TIFF block [tiffStart, end). Returns 1 on any malformation. */
    private fun readOrientationFromTiff(bytes: ByteArray, tiffStart: Int, end: Int): Int {
        val tiffStartLong = tiffStart.toLong()
        val endLong = end.toLong()
        fun hasTiffRange(off: Long, byteCount: Long): Boolean =
            byteCount >= 0 && tiffStartLong <= off && off <= endLong - byteCount

        if (tiffStart < 0 || end > bytes.size || tiffStartLong > endLong || !hasTiffRange(tiffStartLong, 8)) return 1
        val little = when {
            bytes[tiffStart].toInt() and 0xFF == 0x49 && bytes[tiffStart + 1].toInt() and 0xFF == 0x49 -> true  // "II"
            bytes[tiffStart].toInt() and 0xFF == 0x4D && bytes[tiffStart + 1].toInt() and 0xFF == 0x4D -> false // "MM"
            else -> return 1
        }
        fun u16(off: Int): Int = if (!hasTiffRange(off.toLong(), 2)) -1 else if (little) {
            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        } else {
            ((bytes[off].toInt() and 0xFF) shl 8) or (bytes[off + 1].toInt() and 0xFF)
        }
        fun u32(off: Int): Long = if (!hasTiffRange(off.toLong(), 4)) -1 else if (little) {
            ((bytes[off].toInt() and 0xFF).toLong()) or ((bytes[off + 1].toInt() and 0xFF).toLong() shl 8) or
                ((bytes[off + 2].toInt() and 0xFF).toLong() shl 16) or ((bytes[off + 3].toInt() and 0xFF).toLong() shl 24)
        } else {
            ((bytes[off].toInt() and 0xFF).toLong() shl 24) or ((bytes[off + 1].toInt() and 0xFF).toLong() shl 16) or
                ((bytes[off + 2].toInt() and 0xFF).toLong() shl 8) or (bytes[off + 3].toInt() and 0xFF).toLong()
        }
        if (u16(tiffStart + 2) != 0x002A) return 1 // TIFF magic
        val ifdOffset = u32(tiffStart + 4)
        if (ifdOffset < 8 || ifdOffset == -1L) return 1
        val ifd0Long = tiffStartLong + ifdOffset
        if (!hasTiffRange(ifd0Long, 2)) return 1
        val ifd0 = ifd0Long.toInt()
        val count = u16(ifd0)
        if (count < 0) return 1
        val entriesStart = ifd0Long + 2
        val entriesByteCount = count.toLong() * 12
        if (!hasTiffRange(entriesStart, entriesByteCount)) return 1
        for (i in 0 until count) {
            val entry = (entriesStart + i.toLong() * 12).toInt()
            if (u16(entry) == 0x0112) { // Orientation, SHORT — value left-justified in the 4-byte value field
                val v = u16(entry + 8)
                return if (v in 1..8) v else 1
            }
        }
        return 1
    }
}
