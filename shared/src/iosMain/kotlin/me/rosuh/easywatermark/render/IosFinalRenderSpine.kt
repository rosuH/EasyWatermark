@file:OptIn(ExperimentalForeignApi::class)

package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.text.font.FontFamily
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretCPointer
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.render.png.encodeToPng
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Color as SkiaColor
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Data as SkiaData
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import org.jetbrains.skia.impl.use
import platform.Foundation.NSData

/**
 * Immutable Final Export request (C3). All fields required — no center-offset defaults.
 * Freezes config, prefs, and per-item offset before source/file IO. Does not own paths or Session.
 */
data class IosRenderRequest(
    val config: WaterMark,
    val prefs: UserPreferences,
    val offsetX: Float,
    val offsetY: Float,
)

/**
 * Internal Final Export result: encoded bytes + actual format + upright dimensions.
 * Not a Session/Port public result type (Stage D may promote later).
 */
data class IosEncodedImage(
    val bytes: ByteArray,
    val format: ImageFormat,
    val width: Int,
    val height: Int,
    val byteCount: Int,
) {
    init {
        require(byteCount == bytes.size) {
            "IosEncodedImage.byteCount ($byteCount) must equal bytes.size (${bytes.size})"
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is IosEncodedImage &&
                format == other.format &&
                width == other.width &&
                height == other.height &&
                byteCount == other.byteCount &&
                bytes.contentEquals(other.bytes)
            )

    override fun hashCode(): Int =
        ((format.hashCode() * 31 + width) * 31 + height) * 31 + bytes.contentHashCode()
}

/**
 * One finished export: the encoded file, still in the encoder's memory where that is native, so that
 * writing it needs no copy. Close it after the write.
 */
internal class IosEncodedFrame private constructor(
    val format: ImageFormat,
    val width: Int,
    val height: Int,
    private val png: ByteArray?,
    private val jpeg: SkiaData?,
) {
    constructor(width: Int, height: Int, png: ByteArray) : this(ImageFormat.PNG, width, height, png, null)
    constructor(width: Int, height: Int, jpeg: SkiaData) : this(ImageFormat.JPEG, width, height, null, jpeg)

    val byteCount: Int get() = png?.size ?: jpeg!!.size

    fun toByteArray(): ByteArray = png ?: jpeg!!.bytes

    fun writeAtomically(path: String): Boolean = if (png != null) {
        IosByteArrayInterop.writeAtomically(png, path)
    } else {
        val address = interpretCPointer<ByteVar>(jpeg!!.writableData())
        address != null && IosByteArrayInterop.writeAtomically(address, jpeg.size, path)
    }

    fun close() {
        jpeg?.close()
    }
}

/**
 * iOS Final Export spine (C3, ADR-0051): full-resolution decode into one sRGB bitmap
 * ([IosExportFrameDecoder]) → [CommonWatermarkPipeline.composeInto] that bitmap → encode it (JPEG
 * white-flatten + quality; PNG alpha preserve). There is one full frame, plus a second one while a
 * photo with an EXIF rotation is turned.
 *
 * [composeForExport] and [encodeExplicitSrgb] are the same steps on separate frames, for
 * [IosWatermarkRenderBridge] and as the reference in tests.
 *
 * Production Text passes [FontFamily.Default] (ADR-0025); Image does not load fonts.
 * Preview remains [IosPreviewRaster] (720 budget, in-memory, no encode).
 */
/** J5: export pipeline implementation — not called from Swift. */
internal object IosFinalRenderSpine {

    /**
     * Explicit sRGB S32 working [ImageInfo] used before encode. Color space must be non-null sRGB.
     */
    fun explicitSrgbImageInfo(width: Int, height: Int, alphaType: ColorAlphaType): ImageInfo {
        val info = ImageInfo.makeS32(width.coerceAtLeast(1), height.coerceAtLeast(1), alphaType)
        require(info.colorSpace == ColorSpace.sRGB) {
            "IosFinalRenderSpine: explicit sRGB working surface required (got ${info.colorSpace})"
        }
        return info
    }

    /**
     * Full-resolution decode + common compose only (no encode), for the compatibility bridge: RENDER
     * vs ENCODE failures stay structurally separate there.
     */
    fun composeForExport(
        imageBytes: ByteArray,
        request: IosRenderRequest,
        iconBytes: ByteArray? = null,
        fontFamily: FontFamily? = null,
    ): ImageBitmap {
        val background = IosImageDecoder.decode(imageBytes)
        val icon = if (request.config.markMode == WatermarkMode.Image) {
            require(iconBytes != null && iconBytes.isNotEmpty()) {
                "Image-mode Final Export requires non-empty iconBytes"
            }
            IosImageDecoder.decode(iconBytes)
        } else {
            null
        }
        val familyForText = if (request.config.markMode == WatermarkMode.Text) fontFamily else null
        return CommonWatermarkPipeline.compose(
            background = background,
            config = request.config,
            env = IosTextRasterEnv.textRasterEnv(),
            icon = icon,
            offsetX = request.offsetX,
            offsetY = request.offsetY,
            fontFamily = familyForText,
        )
    }

    /**
     * Full-resolution product compose+encode.
     *
     * @param fontFamily optional injectable family; production Text uses [FontFamily.Default] (ADR-0025).
     *   Image mode ignores fonts (pipeline Image path).
     */
    fun renderAndEncode(
        imageBytes: ByteArray,
        request: IosRenderRequest,
        iconBytes: ByteArray? = null,
        fontFamily: FontFamily? = null,
    ): IosEncodedImage {
        val encoded = runBlocking {
            exportFrame(IosByteArrayInterop.toNSData(imageBytes), request, iconBytes, fontFamily)
        }
        try {
            val bytes = encoded.toByteArray()
            return IosEncodedImage(bytes, encoded.format, encoded.width, encoded.height, bytes.size)
        } finally {
            encoded.close()
        }
    }

    /** [renderAndEncode] for the export port. [photo] is read in place, so it may be a mapped file. */
    suspend fun exportFrame(
        photo: NSData,
        request: IosRenderRequest,
        iconBytes: ByteArray? = null,
        fontFamily: FontFamily? = null,
    ): IosEncodedFrame {
        val frame = if (request.config.markMode == WatermarkMode.Image) {
            require(iconBytes != null && iconBytes.isNotEmpty()) {
                "Image-mode Final Export requires non-empty iconBytes"
            }
            IosExportIcon.use(iconBytes) { icon -> watermarked(photo, request, icon, fontFamily = null) }
        } else {
            watermarked(photo, request, icon = null, fontFamily)
        }
        val bitmap = frame.bitmap
        try {
            return when (request.prefs.outputFormat) {
                ImageFormat.JPEG -> {
                    if (!frame.opaque && !bitmap.computeIsOpaque()) flattenOnWhite(bitmap)
                    val jpeg = encodeJpeg(bitmap, request.prefs.compressLevel.coerceIn(0, 100))
                    IosEncodedFrame(bitmap.width, bitmap.height, jpeg)
                }
                ImageFormat.PNG ->
                    IosEncodedFrame(bitmap.width, bitmap.height, bitmap.asComposeImageBitmap().encodeToPng())
            }
        } finally {
            // Native memory: the garbage collector does not feel its size, and the next photo needs it.
            bitmap.close()
        }
    }

    /** The decoded [photo] with the watermark on it. The caller closes the frame. */
    private fun watermarked(
        photo: NSData,
        request: IosRenderRequest,
        icon: ImageBitmap?,
        fontFamily: FontFamily?,
    ): IosExportFrame {
        val frame = IosExportFrameDecoder.decode(photo)
        try {
            CommonWatermarkPipeline.composeInto(
                target = frame.bitmap.asComposeImageBitmap(),
                config = request.config,
                env = IosTextRasterEnv.textRasterEnv(),
                icon = icon,
                offsetX = request.offsetX,
                offsetY = request.offsetY,
                fontFamily = fontFamily,
            )
        } catch (t: Throwable) {
            frame.bitmap.close()
            throw t
        }
        return frame
    }

    /** White behind the photo, in place: the pixels of drawing it over a white frame. */
    private fun flattenOnWhite(bitmap: SkiaBitmap) {
        SkiaCanvas(bitmap).use { canvas ->
            Paint().use { white ->
                white.color = SkiaColor.WHITE
                white.blendMode = BlendMode.DST_OVER
                canvas.drawPaint(white)
            }
        }
    }

    /** Encodes the memory of [bitmap] itself, as opaque sRGB. */
    private fun encodeJpeg(bitmap: SkiaBitmap, quality: Int): SkiaData {
        check(bitmap.setAlphaType(ColorAlphaType.OPAQUE)) { "IosFinalRenderSpine: 8888 bitmap refused opaque" }
        return checkNotNull(bitmap.peekPixels()) { "IosFinalRenderSpine: frame has no pixels" }.use { pixels ->
            // A photo with another profile has no label here; the file says sRGB.
            pixels.setColorSpace(ColorSpace.sRGB)
            SkiaImage.makeFromPixmap(pixels).use { image ->
                image.encodeToData(EncodedImageFormat.JPEG, quality)
                    ?: error("IosFinalRenderSpine: Skia encodeToData returned null for JPEG")
            }
        }
    }

    /**
     * Draw [composed] into a new Skia S32 sRGB working surface, then encode.
     * JPEG: opaque white fill then draw (alpha flatten). PNG: premul alpha preserved.
     */
    fun encodeExplicitSrgb(
        composed: ImageBitmap,
        format: ImageFormat,
        quality: Int,
    ): ByteArray {
        val w = composed.width.coerceAtLeast(1)
        val h = composed.height.coerceAtLeast(1)
        val alphaType = when (format) {
            ImageFormat.JPEG -> ColorAlphaType.OPAQUE
            ImageFormat.PNG -> ColorAlphaType.PREMUL
        }
        val info = explicitSrgbImageInfo(w, h, alphaType)
        val surface = Surface.makeRaster(info)
            ?: error("IosFinalRenderSpine: Surface.makeRaster failed (${w}x$h)")
        val canvas = surface.canvas
        if (format == ImageFormat.JPEG) {
            canvas.clear(SkiaColor.WHITE)
        } else {
            canvas.clear(SkiaColor.TRANSPARENT)
        }
        val srcImage = SkiaImage.makeFromBitmap(composed.asSkiaBitmap())
        canvas.drawImage(srcImage, 0f, 0f)
        val snapshot = surface.makeImageSnapshot()
            ?: error("IosFinalRenderSpine: makeImageSnapshot returned null")
        val encFormat = when (format) {
            ImageFormat.JPEG -> EncodedImageFormat.JPEG
            ImageFormat.PNG -> EncodedImageFormat.PNG
        }
        val q = when (format) {
            ImageFormat.JPEG -> quality.coerceIn(0, 100)
            ImageFormat.PNG -> 100
        }
        val data = snapshot.encodeToData(encFormat, q)
            ?: error("IosFinalRenderSpine: Skia encodeToData returned null for $format")
        return data.bytes
    }
}
