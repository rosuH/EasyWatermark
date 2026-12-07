package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Android wallpaper colour (ADR-0027-A2): the system dynamic colour replaces only the accent
 * group of a colour set; surfaces, text, lines, status colours and watermark presets never
 * change (design system v21, guide 01). Pure, so the rule is pinned by a unit test and the host
 * only supplies the seeds. The same rule serves the dark and the light set: only the direction in
 * which `accent-text` is moved for contrast depends on the set.
 *
 * - `accent` = the seed as given (the system dynamic primary of the dark scheme).
 * - `on-accent` = black or white, whichever contrasts more with `accent`.
 * - `accent-text` = the text seed (the dark scheme's primary on the dark set, the light scheme's
 *   primary on the light set) moved in fixed HSL-lightness steps of [LIGHTNESS_STEP] (lighter on a
 *   dark `surface`, darker on a light one) until it reaches [MIN_TEXT_CONTRAST] against `surface`;
 *   a text seed that already passes is unchanged.
 * - `accent-hover` / `accent-pressed` = `accent` shifted by the HSL-lightness difference the base
 *   set has between its own `accent` and hover / pressed (clamped to 0..1), hue and saturation
 *   of the seed kept.
 * - `text-selection` = `accent` at the base token's alpha.
 */
object WallpaperAccent {
    /** WCAG AA for body text; guide 01 asks it of every text/background pair. */
    const val MIN_TEXT_CONTRAST: Float = 4.5f

    /** HSL lightness added per step while searching for a readable `accent-text`. */
    const val LIGHTNESS_STEP: Float = 0.05f

    /**
     * [base] with `accent`, `on-accent` and `accent-text` taken from the wallpaper. [seed] is the
     * accent; [textSeed] is where `accent-text` starts (the dark scheme's primary for
     * [EwmDarkColors], the light scheme's primary for [EwmLightColors]).
     */
    fun colorsFor(
        seed: Color,
        base: EwmColors = EwmDarkColors,
        textSeed: Color = seed,
    ): EwmColors =
        base.withAccentGroup(
            accent = seed,
            accentHover = shiftedLike(seed, base.accent, base.accentHover),
            accentPressed = shiftedLike(seed, base.accent, base.accentPressed),
            onAccent = onAccentFor(seed),
            accentText = accentTextFor(textSeed, base.surface),
            textSelection = seed.copy(alpha = base.textSelection.alpha),
        )

    /**
     * [seed] with its HSL lightness moved by `L(baseVariant) − L(baseAccent)`, channels rounded to
     * 8 bits like every token value. The base variants do not share the base accent's hue exactly
     * (`accent-pressed` #DB9D00 is 0.3° off #FFB800), so the shift alone would land one step
     * away from them; a seed equal to the base accent returns the base variant itself.
     */
    fun shiftedLike(seed: Color, baseAccent: Color, baseVariant: Color): Color {
        if (seed == baseAccent) return baseVariant
        val delta = Hsl.of(baseVariant).lightness - Hsl.of(baseAccent).lightness
        val hsl = Hsl.of(seed)
        val shifted = Color.hsl(
            hsl.hue,
            hsl.saturation,
            (hsl.lightness + delta).coerceIn(0f, 1f),
            seed.alpha,
        )
        return Color(
            red = quantize(shifted.red),
            green = quantize(shifted.green),
            blue = quantize(shifted.blue),
            alpha = shifted.alpha,
        )
    }

    private fun quantize(channel: Float): Float = (channel * 255f).roundToInt() / 255f

    fun onAccentFor(accent: Color): Color =
        if (contrastRatio(Color.Black, accent) >= contrastRatio(Color.White, accent)) {
            Color.Black
        } else {
            Color.White
        }

    fun accentTextFor(accent: Color, surface: Color): Color {
        if (contrastRatio(accent, surface) >= MIN_TEXT_CONTRAST) return accent
        // Away from the surface: lighter on a dark one, darker on a light one.
        val step = if (surface.luminance() > 0.5f) -LIGHTNESS_STEP else LIGHTNESS_STEP
        val hsl = Hsl.of(accent)
        var lightness = hsl.lightness
        var candidate = accent
        // At most 1 / LIGHTNESS_STEP steps: lightness 1 is white and 0 is black, and the end the
        // search runs to passes on any surface of the matching set.
        while (if (step > 0f) lightness < 1f else lightness > 0f) {
            lightness = (lightness + step).coerceIn(0f, 1f)
            candidate = Color.hsl(hsl.hue, hsl.saturation, lightness, accent.alpha)
            if (contrastRatio(candidate, surface) >= MIN_TEXT_CONTRAST) break
        }
        return candidate
    }

    /** WCAG 2 contrast ratio of two opaque colours, 1 … 21. */
    fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private class Hsl(val hue: Float, val saturation: Float, val lightness: Float) {
        companion object {
            fun of(color: Color): Hsl {
                val r = color.red
                val g = color.green
                val b = color.blue
                val hi = max(r, max(g, b))
                val lo = min(r, min(g, b))
                val l = (hi + lo) / 2f
                val d = hi - lo
                if (d == 0f) return Hsl(0f, 0f, l)
                val s = d / (1f - kotlin.math.abs(2f * l - 1f))
                val h = when (hi) {
                    r -> 60f * (((g - b) / d) % 6f)
                    g -> 60f * ((b - r) / d + 2f)
                    else -> 60f * ((r - g) / d + 4f)
                }
                return Hsl(if (h < 0f) h + 360f else h, s.coerceIn(0f, 1f), l)
            }
        }
    }
}

/** Same set with the accent group replaced; every other token is carried over unchanged. */
internal fun EwmColors.withAccentGroup(
    accent: Color,
    accentHover: Color,
    accentPressed: Color,
    onAccent: Color,
    accentText: Color,
    textSelection: Color,
): EwmColors = EwmColors(
    stage = stage,
    surface = surface,
    field = field,
    hover = hover,
    selected = selected,
    line = line,
    lineStrong = lineStrong,
    ink = ink,
    ink2 = ink2,
    ink3 = ink3,
    accent = accent,
    accentHover = accentHover,
    accentPressed = accentPressed,
    onAccent = onAccent,
    accentText = accentText,
    textSelection = textSelection,
    danger = danger,
    success = success,
    scrim = scrim,
    cropMark = cropMark,
    launchFramedShade = launchFramedShade,
    swatchEdge = swatchEdge,
    canvasUi = canvasUi,
    canvasHalo = canvasHalo,
    presetWhite = presetWhite,
    presetBlack = presetBlack,
    presetAmber = presetAmber,
    presetRed = presetRed,
    presetPink = presetPink,
    presetCyan = presetCyan,
    presetGreen = presetGreen,
)
