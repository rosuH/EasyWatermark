package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR-0027-A2 wallpaper accent rule (lead's ruling). Pairs checked: `on-accent` on `accent`
 * (the higher of black / white), `accent-text` on `surface` (≥ 4.5:1, reached in fixed lightness
 * steps). `accent-hover` / `accent-pressed` follow the base set's lightness shift and
 * `text-selection` the base alpha. Everything outside the accent group stays the dark set's value.
 */
class WallpaperAccentTest {

    private val surface = EwmDarkColors.surface

    @Test
    fun accent_isSeedAsGiven() {
        val seed = Color(0xFF3F51B5)
        assertEquals(seed, WallpaperAccent.colorsFor(seed).accent)
    }

    @Test
    fun onAccent_isBlackOrWhiteWithHigherContrast() {
        assertEquals(Color.Black, WallpaperAccent.onAccentFor(Color(0xFFFFB800)))
        assertEquals(Color.Black, WallpaperAccent.onAccentFor(Color(0xFFADC6FF)))
        assertEquals(Color.White, WallpaperAccent.onAccentFor(Color(0xFF1A237E)))
        assertEquals(Color.White, WallpaperAccent.onAccentFor(Color(0xFF6A1B9A)))
        for (seed in SEEDS) {
            val onAccent = WallpaperAccent.onAccentFor(seed)
            val other = if (onAccent == Color.Black) Color.White else Color.Black
            assertTrue(
                WallpaperAccent.contrastRatio(onAccent, seed) >=
                    WallpaperAccent.contrastRatio(other, seed),
                "on-accent for $seed",
            )
        }
    }

    @Test
    fun accentText_passingSeedIsUnchanged() {
        // Typical Android 12+ dark-scheme primaries are tone 80: already readable on surface.
        val seed = Color(0xFFADC6FF)
        assertTrue(WallpaperAccent.contrastRatio(seed, surface) >= 4.5f)
        assertEquals(seed, WallpaperAccent.accentTextFor(seed, surface))
        assertEquals(EwmDarkColors.accent, WallpaperAccent.accentTextFor(EwmDarkColors.accent, surface))
    }

    @Test
    fun accentText_darkSeedIsLightenedInFixedStepsToTheFirstPassingStep() {
        val hue = 230f
        val saturation = 0.5f
        val lightness = 0.3f
        val seed = Color.hsl(hue, saturation, lightness)
        assertTrue(WallpaperAccent.contrastRatio(seed, surface) < 4.5f)

        var k = 1
        while (WallpaperAccent.contrastRatio(stepped(hue, saturation, lightness, k), surface) < 4.5f) k++
        val expected = stepped(hue, saturation, lightness, k)

        val actual = WallpaperAccent.accentTextFor(seed, surface)
        assertClose(expected, actual)
        assertTrue(WallpaperAccent.contrastRatio(actual, surface) >= WallpaperAccent.MIN_TEXT_CONTRAST)
        assertTrue(
            WallpaperAccent.contrastRatio(stepped(hue, saturation, lightness, k - 1), surface) <
                WallpaperAccent.MIN_TEXT_CONTRAST,
            "the step before the result must still fail",
        )
    }

    @Test
    fun accentText_alwaysReadableOnSurface() {
        for (seed in SEEDS) {
            val text = WallpaperAccent.colorsFor(seed).accentText
            assertTrue(
                WallpaperAccent.contrastRatio(text, surface) >= WallpaperAccent.MIN_TEXT_CONTRAST,
                "accent-text for $seed",
            )
        }
        // Grey and black seeds have no hue: lightening still terminates and passes.
        assertTrue(
            WallpaperAccent.contrastRatio(WallpaperAccent.accentTextFor(Color.Black, surface), surface) >= 4.5f,
        )
    }

    @Test
    fun onlyTheAccentGroupChanges() {
        val base = EwmDarkColors
        val c = WallpaperAccent.colorsFor(Color(0xFF00897B))
        val untouched = listOf(
            base.stage to c.stage, base.surface to c.surface, base.field to c.field,
            base.hover to c.hover, base.selected to c.selected, base.line to c.line,
            base.lineStrong to c.lineStrong, base.ink to c.ink, base.ink2 to c.ink2,
            base.ink3 to c.ink3, base.danger to c.danger, base.success to c.success, base.scrim to c.scrim,
            base.cropMark to c.cropMark, base.launchFramedShade to c.launchFramedShade,
            base.swatchEdge to c.swatchEdge, base.canvasUi to c.canvasUi,
            base.canvasHalo to c.canvasHalo, base.presetWhite to c.presetWhite,
            base.presetBlack to c.presetBlack, base.presetAmber to c.presetAmber,
            base.presetRed to c.presetRed, base.presetPink to c.presetPink,
            base.presetCyan to c.presetCyan, base.presetGreen to c.presetGreen,
        )
        untouched.forEachIndexed { i, (expected, actual) -> assertEquals(expected, actual, "token #$i") }
        // Aliases follow the replaced target.
        assertEquals(c.accentText, c.focus)
    }

    @Test
    fun seedEqualToBaseAccent_isIdentityForTheWholeAccentGroup() {
        val base = EwmDarkColors
        val c = WallpaperAccent.colorsFor(base.accent)
        assertEquals(base.accent, c.accent)
        assertEquals(base.accentHover, c.accentHover)
        assertEquals(base.accentPressed, c.accentPressed)
        assertEquals(base.textSelection, c.textSelection)
        assertEquals(base.accentText, c.accentText)
        // Continuity: a seed one step off the base accent lands within a step or two of the base
        // variants (the identity is not a jump).
        val near = WallpaperAccent.colorsFor(Color(0xFFFFB801))
        assertClose(base.accentHover, near.accentHover, steps = 2)
        assertClose(base.accentPressed, near.accentPressed, steps = 2)
    }

    @Test
    fun hoverAndPressed_shiftLightnessLikeTheBaseSet() {
        val base = EwmDarkColors
        val seed = Color.hsl(200f, 0.6f, 0.55f)
        val c = WallpaperAccent.colorsFor(seed)
        val hoverDelta = lightness(base.accentHover) - lightness(base.accent)
        val pressedDelta = lightness(base.accentPressed) - lightness(base.accent)
        assertTrue(hoverDelta < 0f && pressedDelta < hoverDelta, "base set darkens on hover, more on press")
        assertClose(Color.hsl(200f, 0.6f, 0.55f + hoverDelta), c.accentHover)
        assertClose(Color.hsl(200f, 0.6f, 0.55f + pressedDelta), c.accentPressed)
        // Clamped at 0: a near-black seed cannot go below black.
        val dark = WallpaperAccent.colorsFor(Color.hsl(200f, 0.6f, 0.01f))
        assertClose(Color.hsl(200f, 0.6f, 0f), dark.accentPressed)
    }

    @Test
    fun textSelection_isAccentAtTheBaseAlpha() {
        val seed = Color(0xFF00897B)
        val c = WallpaperAccent.colorsFor(seed)
        assertEquals(seed.copy(alpha = EwmDarkColors.textSelection.alpha), c.textSelection)
    }

    private fun lightness(c: Color): Float {
        val hi = maxOf(c.red, c.green, c.blue)
        val lo = minOf(c.red, c.green, c.blue)
        return (hi + lo) / 2f
    }

    private fun stepped(h: Float, s: Float, l: Float, k: Int): Color =
        Color.hsl(h, s, minOf(1f, l + k * WallpaperAccent.LIGHTNESS_STEP))

    private fun assertClose(expected: Color, actual: Color, steps: Int = 1) {
        val tolerance = steps / 255f + 1e-4f
        assertTrue(
            abs(expected.red - actual.red) <= tolerance &&
                abs(expected.green - actual.green) <= tolerance &&
                abs(expected.blue - actual.blue) <= tolerance,
            "expected $expected, got $actual",
        )
    }

    private companion object {
        val SEEDS = listOf(
            Color(0xFF3F51B5), Color(0xFF1A237E), Color(0xFF6A1B9A), Color(0xFFB71C1C),
            Color(0xFF1B5E20), Color(0xFF004D40), Color(0xFF795548), Color(0xFF607D8B),
            Color(0xFFADC6FF), Color(0xFFFFB800), Color(0xFF000000), Color(0xFF808080),
        )
    }
}
