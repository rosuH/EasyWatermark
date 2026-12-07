package me.rosuh.easywatermark.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Colour of the editor preview's selection chrome (frame, corner brackets, snap guides, handle,
 * angle HUD). Pure, so the rule is pinned by a unit test.
 *
 * The chrome is [accent] (`accent-text`) unless the text watermark it frames is drawn in a colour
 * that is perceptually close to [accent] (the default #FFB800 text under the default or a gold
 * wallpaper accent): a 1–2 dp line in the watermark's own colour vanishes into the glyphs. Then the
 * chrome takes [neutral] (the set's strongest neutral text colour, `ink`). If [neutral] is close
 * to the watermark as well (a white watermark under a near-white accent), whichever of the two is
 * farther from the watermark wins, ties keeping [accent].
 *
 * [watermarkArgb] is the text watermark's colour as drawn, or `null` for an image/icon watermark,
 * which has no single colour and keeps [accent]. Its alpha channel is ignored, like the
 * watermark's own opacity: the glyphs keep their hue at any opacity, and the dark halos under the
 * chrome already separate it from faint content.
 *
 * "Close" is the Euclidean distance in OKLab (Björn Ottosson, 2020; L in 0..1) below
 * [SELECTION_CHROME_CLOSE_DISTANCE]. OKLab is near-uniform, so one number serves every hue the
 * wallpaper accent can take. 0.02 is about one just-noticeable difference for flat patches; a thin line over glyphs needs
 * far more. Against #FFB800, 0.12 catches the golds and ambers (#FFC107 0.022, #F0AD00 0.038,
 * #FFD700 0.076, #D4A017 0.096, #FF8C00 0.102) and leaves clearly different colours alone
 * (#B8860B dark goldenrod 0.179, #FFFF00 0.175, #FFFFFF 0.243, #FF3535 0.261, #000000 0.845).
 */
internal fun resolveSelectionChromeColor(
    accent: Color,
    neutral: Color,
    watermarkArgb: Int?,
): Color {
    if (watermarkArgb == null) return accent
    val watermark = OkLab.of(watermarkArgb)
    val toAccent = watermark.distanceTo(OkLab.of(accent))
    if (toAccent >= SELECTION_CHROME_CLOSE_DISTANCE) return accent
    val toNeutral = watermark.distanceTo(OkLab.of(neutral))
    if (toNeutral >= SELECTION_CHROME_CLOSE_DISTANCE) return neutral
    return if (toNeutral > toAccent) neutral else accent
}

/** OKLab distance below which the chrome counts as close to the watermark; see [resolveSelectionChromeColor]. */
internal const val SELECTION_CHROME_CLOSE_DISTANCE: Float = 0.12f

/**
 * The under-strokes ("halos") drawn beneath the selection chrome's lines so they read on any photo,
 * and the edge of its filled surfaces (the handle while transforming, the angle HUD once snapped).
 *
 * Accent chrome keeps the original light black halos ([ACCENT]). Neutral chrome (`ink`, see
 * [resolveSelectionChromeColor]) is near-white or near-black and vanishes on a photo of the same
 * lightness, so the halo carries it there: the opposite of the chrome (black under a light chrome,
 * white under a dark one), much stronger and slightly wider, and its filled surfaces take a halo
 * edge instead of a same-coloured one.
 */
internal data class SelectionChromeHalo(
    /** Opaque halo colour; the alphas below apply to it. */
    val color: Color,
    /** Under the frame and the tiled (REPEAT) hairline. */
    val lineAlpha: Float,
    /** Under the corner brackets, the tiled corner ticks and the transform cross. */
    val markAlpha: Float,
    /** Under the snap guides. */
    val guideAlpha: Float,
    /** Added to every halo stroke width; the coloured line widths stay. */
    val extraWidth: Dp,
    /** Border of the filled chrome surfaces. */
    val filledBorder: Color,
) {
    val line: Color get() = color.copy(alpha = lineAlpha)
    val mark: Color get() = color.copy(alpha = markAlpha)
    val guide: Color get() = color.copy(alpha = guideAlpha)

    companion object {
        /** Halo values under accent chrome, unchanged from before the neutral fallback. */
        fun accent(chrome: Color): SelectionChromeHalo = SelectionChromeHalo(
            color = Color.Black,
            lineAlpha = 0.34f,
            markAlpha = 0.42f,
            guideAlpha = 0.30f,
            extraWidth = 0.dp,
            filledBorder = chrome,
        )
    }
}

/**
 * Halo for [chrome], the colour [resolveSelectionChromeColor] picked from [accent] and the neutral.
 * Accent chrome keeps [SelectionChromeHalo.accent]; any other chrome is the neutral fallback and
 * gets the strong inverse halo. Black or white follows the chrome's relative luminance against
 * 0.179, where black and white text on it reach the same WCAG contrast.
 */
internal fun resolveSelectionChromeHalo(chrome: Color, accent: Color): SelectionChromeHalo {
    if (chrome == accent) return SelectionChromeHalo.accent(chrome)
    val inverse = if (chrome.luminance() > 0.179f) Color.Black else Color.White
    return SelectionChromeHalo(
        color = inverse,
        lineAlpha = 0.66f,
        markAlpha = 0.76f,
        guideAlpha = 0.60f,
        extraWidth = 0.4.dp,
        filledBorder = inverse.copy(alpha = 0.76f),
    )
}

/** OKLab distance of two colours' opaque RGB (alpha ignored), for tests and tuning. */
internal fun okLabDistance(a: Int, b: Int): Float = OkLab.of(a).distanceTo(OkLab.of(b))

private class OkLab(val l: Float, val a: Float, val b: Float) {
    fun distanceTo(other: OkLab): Float {
        val dl = l - other.l
        val da = a - other.a
        val db = b - other.b
        return sqrt(dl * dl + da * da + db * db)
    }

    companion object {
        fun of(color: Color): OkLab = fromSrgb(color.red, color.green, color.blue)

        fun of(argb: Int): OkLab = fromSrgb(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
        )

        private fun linear(c: Float): Float =
            if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

        private fun fromSrgb(red: Float, green: Float, blue: Float): OkLab {
            val r = linear(red)
            val g = linear(green)
            val b = linear(blue)
            val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
            val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
            val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
            return OkLab(
                l = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
                a = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
                b = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
            )
        }
    }
}
