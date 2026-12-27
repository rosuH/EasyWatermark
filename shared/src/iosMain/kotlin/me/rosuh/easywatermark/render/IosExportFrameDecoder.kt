@file:OptIn(ExperimentalForeignApi::class)

package me.rosuh.easywatermark.render

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.rawValue
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data as SkiaData
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.impl.use
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData

/**
 * A full-size photo that one export owns: upright, writable, labelled sRGB or not at all (which counts
 * as sRGB). [opaque] is what the container says; false also covers "not known".
 */
internal class IosExportFrame(val bitmap: SkiaBitmap, val opaque: Boolean)

/**
 * Decodes a photo for the export straight into the bitmap the watermark is drawn on and the encoder
 * reads. The pixels are those of [IosImageDecoder.decode], which goes through a lazy Skia image and
 * a second full frame; preview, icons and the Swift bridge keep that one.
 */
internal object IosExportFrameDecoder {

    fun decode(encoded: NSData): IosExportFrame {
        if (IosImageDecoder.isHeif(IosByteArrayInterop.prefix(encoded, HEADER_BYTES))) {
            runCatching { IosImageIODecoder.decodePrimaryForExport(encoded) }.getOrNull()
                ?.let { return IosExportFrame(it, opaque = false) }
        } else {
            runCatching { decodeWithCodec(encoded) }.getOrNull()?.let { return it }
        }
        // A truncated file, a grey or animated one, or a codec Skia does not have.
        val image = IosImageDecoder.decodeSkia(IosByteArrayInterop.fromNSData(encoded))
        return IosExportFrame(drawn(image), opaque = false)
    }

    /**
     * [image] as Compose's `toComposeImageBitmap` draws it. That one never closes its canvas, which keeps a
     * closed bitmap in memory until a garbage collection. [image] is closed.
     */
    internal fun drawn(image: SkiaImage): SkiaBitmap = image.use {
        // Without a colour space, as there: nothing is converted.
        val frame = allocate(ImageInfo.makeN32(it.width, it.height, ColorAlphaType.PREMUL))
        SkiaCanvas(frame).use { canvas -> canvas.drawImage(it, 0f, 0f) }
        frame
    }

    /** Null for a file that Skia does not decode straight into 32-bit pixels. */
    internal fun decodeWithCodec(encoded: NSData): IosExportFrame? = withSkiaData(encoded) { data ->
        Codec.makeFromData(data).use { codec ->
            val fullColour = codec.colorType == ColorType.RGBA_8888 || codec.colorType == ColorType.BGRA_8888
            if (!fullColour || codec.frameCount > 1) return@use null
            val opaque = codec.alphaType == ColorAlphaType.OPAQUE
            // The numbers are read as they are stored, as before: Skia converts nothing for a frame
            // without a colour space, and from here on that counts as sRGB. Bitmap.pixelRef could give
            // the pixels a new label, but Skiko never frees a bitmap that was asked for it.
            val sRgb = codec.colorSpace?.takeIf { it.isSRGB }
            val frame = allocate(ImageInfo(codec.width, codec.height, ColorType.N32, ColorAlphaType.PREMUL, sRgb))
            try {
                codec.readPixels(frame)
                IosExportFrame(upright(frame, codec.encodedOrigin), opaque)
            } catch (t: Throwable) {
                if (!frame.isClosed) frame.close()
                throw t
            }
        }
    }

    /** EXIF orientation, drawn the way Skia's lazy image does it. [stored] is closed if it is turned. */
    private fun upright(stored: SkiaBitmap, origin: EncodedOrigin): SkiaBitmap {
        if (origin == EncodedOrigin.TOP_LEFT) return stored
        val width = if (origin.swapsWidthHeight()) stored.height else stored.width
        val height = if (origin.swapsWidthHeight()) stored.width else stored.height
        val turned = allocate(ImageInfo.makeS32(width, height, ColorAlphaType.PREMUL))
        stored.setImmutable()
        SkiaImage.makeFromBitmap(stored).use { image ->
            SkiaCanvas(turned).use { canvas ->
                Paint().use { paint ->
                    paint.blendMode = BlendMode.SRC
                    canvas.concat(origin.toMatrix(width, height))
                    canvas.drawImage(image, 0f, 0f, paint)
                }
            }
        }
        stored.close()
        return turned
    }

    private fun allocate(info: ImageInfo): SkiaBitmap {
        val bitmap = SkiaBitmap()
        if (!bitmap.allocPixels(info)) {
            bitmap.close()
            error("IosExportFrameDecoder: no memory for ${info.width}x${info.height}")
        }
        return bitmap
    }

    /** Lends the file's bytes to Skia without a copy; [block] must not keep the [SkiaData]. */
    private inline fun <T> withSkiaData(encoded: NSData, block: (SkiaData) -> T): T {
        val address = encoded.bytes ?: error("IosExportFrameDecoder: empty file")
        val retained = CFBridgingRetain(encoded)
        try {
            return SkiaData.makeEmpty().use { owner ->
                SkiaData.makeWithoutCopy(address.rawValue, encoded.length.toInt(), owner).use(block)
            }
        } finally {
            CFBridgingRelease(retained)
        }
    }

    /** Enough for the ISO box that names a HEIF brand. */
    private const val HEADER_BYTES = 12
}
