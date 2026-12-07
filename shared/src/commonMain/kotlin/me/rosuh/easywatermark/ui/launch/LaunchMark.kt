package me.rosuh.easywatermark.ui.launch

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlin.coroutines.cancellation.CancellationException
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.WatermarkFontAccess
import me.rosuh.easywatermark.render.toComposeFontStyle

/**
 * How Launch reaches a saved watermark's font and sticker (ADR-0045-D3, lead's ruling D3b): the
 * same access the host's editor preview uses. [fonts] resolves an imported or system font; null
 * means the host has none, and the system default is used. [sticker] decodes the saved sticker
 * file (any thread; it is called off the main thread); null or a throw means it cannot be read.
 */
class LaunchMarkAccess(
    val fonts: WatermarkFontAccess?,
    val sticker: (suspend (WaterMark) -> ImageBitmap?)? = null,
)

/**
 * The saved watermark as Launch draws it (LaunchPhone "底纹 › 内容"): the text with its lines,
 * weight, fill or stroke and font, or the sticker; the colour; the angle. The saved size, gaps,
 * tile mode and opacity are not part of it: the backdrop has its own scale and strengths.
 */
@Immutable
internal sealed interface LaunchMark {
    /** Rotation in degrees, clockwise (the watermark's `degree`). */
    val angle: Float

    data class Text(
        val text: String,
        val family: FontFamily?,
        val weight: FontWeight,
        val fontStyle: FontStyle,
        val stroke: Boolean,
        val color: Color,
        override val angle: Float,
    ) : LaunchMark {
        val lines: List<String> get() = text.split('\n')
    }

    class Sticker(val image: ImageBitmap, override val angle: Float) : LaunchMark
}

/**
 * Resolves [watermark] for drawing, or null when it cannot be drawn as saved (a font that does
 * not resolve, a sticker that does not decode, an image mark without a file): a watermark that
 * cannot be resolved means no backdrop, never a different one (lead's ruling D3b).
 */
internal suspend fun resolveLaunchMark(watermark: WaterMark, access: LaunchMarkAccess?): LaunchMark? {
    try {
        return when (watermark.markMode) {
            WatermarkMode.Text -> {
                // Nothing to show, or more than a backdrop mark can show: no backdrop (bounded before any measuring).
                val text = watermark.text
                if (text.isBlank()) return null
                if (text.length > LaunchFieldSpec.MAX_CHARS || text.count { it == '\n' } + 1 > LaunchFieldSpec.MAX_LINES) return null
                val family: FontFamily? = when {
                    watermark.fontRef == WatermarkFontRef.Default -> null
                    access?.fonts == null -> null
                    else -> when (val resolved = access.fonts.resolve(watermark.fontRef)) {
                        is FontResolution.Success -> resolved.family
                        is FontResolution.Failure -> return null
                    }
                }
                val (weight, style) = watermark.textTypeface.toComposeFontStyle()
                LaunchMark.Text(
                    text = text,
                    family = family,
                    weight = weight,
                    fontStyle = style,
                    stroke = watermark.textStyle == TextPaintStyle.Stroke,
                    // The saved colour is content colour; its opacity is not used (absolute layer strengths).
                    color = Color(watermark.textColor).copy(alpha = 1f),
                    angle = watermark.degree,
                )
            }
            WatermarkMode.Image -> {
                if (watermark.iconUri.value.isBlank()) return null
                val image = access?.sticker?.invoke(watermark) ?: return null
                if (image.width <= 0 || image.height <= 0) return null
                LaunchMark.Sticker(image, watermark.degree)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        return null
    }
}
