package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.render.png.encodeToPngBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.impl.use

/**
 * The **Desktop (JVM/Skiko) production watermark text renderer** — platform half of the
 * commonMain text path ([WatermarkCellComposer.composeTextCell]). Android production also uses
 * commonMain text via `AndroidCommonRaster` (ADR-0018); native `WatermarkRenderer` / `StaticLayout`
 * is measurement/golden oracle only (not byte-identical, especially CJK).
 *
 * Owns the irreducibly-platform **font resolver** — desktop Skiko's `createFontFamilyResolver()`
 * (no `Context`). Production Text mode uses [FontFamily.Default] (ADR-0025); multi-MB Noto faces
 * are test-only under `desktopTest/resources/fonts/`. **No compose-resources / CMP-9547.**
 *
 * Everything else (measure, size, rotate, paint) is shared [WatermarkCellComposer.composeTextCell].
 * Density is `Density(1f)` (image-space: `1.sp == 1px`, S3a).
 */
object DesktopWatermarkTextRenderer {

    /**
     * H2: process-wide shared [FontFamily.Resolver] for [textRasterEnv] — avoids
     * `createFontFamilyResolver()` allocation on every raster call.
     */
    private val sharedFontFamilyResolver by lazy(LazyThreadSafetyMode.PUBLICATION) {
        createFontFamilyResolver()
    }

    /** The Desktop (Skiko) text-raster environment: shared resolver + image-space density. */
    fun textRasterEnv(density: Density = Density(1f)): TextRasterEnv = TextRasterEnv(
        fontFamilyResolver = sharedFontFamilyResolver,
        density = density,
        layoutDirection = LayoutDirection.Ltr,
    )

    /**
     * Render ONE watermark text cell through [WatermarkCellComposer.composeTextCell] with the
     * system-default family (ADR-0025).
     *
     * @param text watermark text (may contain `\n` for multiline and CJK)
     * @param textSize the `WaterMark.textSize` value (image-space fraction of [imageWidth])
     * @param imageWidth target image width; `fontPx = WatermarkGeometry.fontPx(textSize, imageWidth)` (S3a)
     * @param degree rotation in degrees (matches `WaterMark.degree`)
     * @param color fill colour (default white, like the production text cell)
     * @param hGapPercent horizontal gap percent; @param vGapPercent vertical gap percent
     * @param typeface text typeface → Compose `fontWeight`/`fontStyle` (default Normal; synthesized)
     * @param textStyle paint style → Compose text `drawStyle` (default Fill)
     */
    fun renderTextCell(
        text: String,
        textSize: Float = 24f,
        imageWidth: Int = WatermarkGeometry.REF_WIDTH.toInt(),
        degree: Float = 0f,
        color: Color = Color.White,
        hGapPercent: Int = 0,
        vGapPercent: Int = 0,
        typeface: TextTypeface = TextTypeface.Normal,
        textStyle: TextPaintStyle = TextPaintStyle.Fill,
    ): ImageBitmap {
        val fontPx = WatermarkGeometry.fontPx(textSize, imageWidth)
        val (fontWeight, fontStyle) = typeface.toComposeFontStyle()
        val content = WatermarkTextContent(
            text = text,
            style = TextStyle(
                fontSize = fontPx.sp,
                fontFamily = FontFamily.Default,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                drawStyle = textStyle.toComposeDrawStyle(),
            ),
            color = color,
        )
        return WatermarkCellComposer.composeTextCell(
            env = textRasterEnv(),
            content = content,
            degree = degree,
            hGapPercent = hGapPercent,
            vGapPercent = vGapPercent,
        )
    }

    /** PNG file bytes of [bitmap] through the shared encoder. */
    fun encodePng(bitmap: ImageBitmap): ByteArray = bitmap.encodeToPngBlocking()

    /**
     * Encode [bitmap] to [format]. PNG is lossless. JPEG has no alpha, so a [bitmap] with alpha gets
     * opaque white behind it first, **drawn into [bitmap] itself** unless it is frozen: pass one
     * the caller is done with. [quality] is the usual 0..100 scale (libjpeg's, as ImageIO uses it).
     */
    fun encode(bitmap: ImageBitmap, format: ImageFormat, quality: Int = 100): ByteArray = when (format) {
        ImageFormat.PNG -> encodePng(bitmap)
        ImageFormat.JPEG -> encodeJpeg(bitmap, quality)
    }

    private fun encodeJpeg(bitmap: ImageBitmap, quality: Int): ByteArray {
        val opaque = if (bitmap.hasAlpha) onWhite(bitmap) else bitmap
        try {
            return checkNotNull(opaque.asSkiaBitmap().peekPixels()).use { pixels ->
                // Given a colour space, Skia embeds a colour profile; the file must carry nothing but the
                // image (ADR-0009), and untagged means sRGB. This changes the view, not the bitmap. Not
                // through Bitmap.pixelRef: Skiko never frees the pixels of a bitmap that was asked for it.
                pixels.setColorSpace(null)
                Image.makeFromPixmap(pixels).use { image ->
                    val data = checkNotNull(image.encodeToData(EncodedImageFormat.JPEG, quality.coerceIn(0, 100))) {
                        "Could not encode a ${bitmap.width}x${bitmap.height} JPEG"
                    }
                    data.use { it.bytes }
                }
            }
        } finally {
            if (opaque !== bitmap) opaque.asSkiaBitmap().close()
        }
    }

    /** [bitmap] with white behind it: the same bitmap, or a copy of a frozen one. */
    private fun onWhite(bitmap: ImageBitmap): ImageBitmap {
        val white = Paint().apply { color = Color.White }
        val frozen = bitmap.asSkiaBitmap().isImmutable
        val target = if (frozen) ImageBitmap(bitmap.width, bitmap.height, hasAlpha = false) else bitmap
        if (!frozen) white.blendMode = BlendMode.DstOver
        val canvas = Canvas(target)
        // An open canvas holds the pixels of its bitmap, also after the bitmap is closed.
        canvas.nativeCanvas.use {
            canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), white)
            if (frozen) canvas.drawImage(bitmap, Offset.Zero, Paint())
        }
        return target
    }

    /** Convenience: render a text cell and return its PNG bytes in one call (used by `:desktopApp`). */
    fun renderTextCellPng(
        text: String,
        textSize: Float = 24f,
        imageWidth: Int = WatermarkGeometry.REF_WIDTH.toInt(),
        degree: Float = 0f,
        color: Color = Color.White,
        hGapPercent: Int = 0,
        vGapPercent: Int = 0,
    ): ByteArray = encodePng(
        renderTextCell(text, textSize, imageWidth, degree, color, hGapPercent, vGapPercent),
    )

    /**
 * A **Compose-free** rendered result (cell dims + PNG bytes) so a plain-JVM consumer like
 * `:desktopApp` can render + report a watermark text cell without putting `androidx.compose.ui`
 * (`ImageBitmap`) on its own compile classpath. The renderer scaffold stays minimal.
     */
    data class RenderedTextCell(val width: Int, val height: Int, val png: ByteArray) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is RenderedTextCell && width == other.width &&
                height == other.height && png.contentEquals(other.png))

        override fun hashCode(): Int =
            (width * 31 + height) * 31 + png.contentHashCode()
    }

    /**
 * Render a text cell and return its dims + PNG bytes as a **Compose-free** holder (used by
 * `:desktopApp`). The signature deliberately avoids the `androidx.compose.ui.graphics.Color`
 * Value class: exposing a value-class parameter across the module boundary mangles the synthetic * `$default` method name and breaks a plain-JVM caller at runtime. Fill colour is white (the
 * production text-cell default); colour-parameterized rendering uses [renderTextCell] within
 * Compose-aware code. [colorArgb] takes a plain packed ARGB int if a non-white fill is needed.
     */
    fun renderTextCellResult(
        text: String,
        textSize: Float = 24f,
        imageWidth: Int = WatermarkGeometry.REF_WIDTH.toInt(),
        degree: Float = 0f,
        hGapPercent: Int = 0,
        vGapPercent: Int = 0,
        colorArgb: Int = 0xFFFFFFFF.toInt(),
    ): RenderedTextCell {
        val cell = renderTextCell(
            text, textSize, imageWidth, degree, Color(colorArgb), hGapPercent, vGapPercent,
        )
        return RenderedTextCell(cell.width, cell.height, encodePng(cell))
    }
}
