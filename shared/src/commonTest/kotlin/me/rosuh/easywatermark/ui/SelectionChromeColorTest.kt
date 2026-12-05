package me.rosuh.easywatermark.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SelectionChromeColorTest {
    private val gold = EwmDarkColors.accentText // #FFB800
    private val ink = EwmDarkColors.ink // #F2F2F2

    private fun chrome(watermark: Long?, accent: Color = gold, neutral: Color = ink): Color =
        resolveSelectionChromeColor(accent, neutral, watermark?.toInt())

    @Test
    fun sameColourAsAccentSwitchesToNeutral() {
        assertEquals(ink, chrome(0xFFFFB800))
        // The default watermark colour is the default accent.
        assertEquals(ink, resolveSelectionChromeColor(gold, ink, WaterMark.default.textColor))
    }

    @Test
    fun watermarkAlphaIsIgnored() {
        assertEquals(ink, chrome(0x33FFB800))
        assertEquals(ink, chrome(0x00FFB800))
        assertEquals(gold, chrome(0x33FF3535))
    }

    @Test
    fun nearGoldsAndAmbersSwitch() {
        listOf(
            0xFFFFC107, // amber
            0xFFF0AD00, // accent-hover
            0xFFDB9D00, // accent-pressed
            0xFFFFA000,
            0xFFFFCC00,
            0xFFFFD700, // gold
            0xFFD4A017,
            0xFFFF9800,
        ).forEach { argb ->
            assertEquals(ink, chrome(argb), "#${argb.toString(16)} should be close to the gold accent")
        }
    }

    @Test
    fun clearlyDifferentHuesKeepTheAccent() {
        listOf(
            0xFFFFFFFF, // white
            0xFF000000, // black
            0xFFFF3535, // preset red
            0xFF2962FF, // blue
            0xFF00D1FF, // preset cyan
            0xFF1BFF3F, // preset green
            0xFFFF008A, // preset pink
            0xFFFFFF00, // pure yellow
        ).forEach { argb ->
            assertEquals(gold, chrome(argb), "#${argb.toString(16)} should keep the accent chrome")
        }
    }

    @Test
    fun imageWatermarkKeepsTheAccent() {
        assertEquals(gold, chrome(null))
        assertEquals(EwmLightColors.accentText, chrome(null, accent = EwmLightColors.accentText))
    }

    @Test
    fun neutralCloseTooPicksTheFartherOfTheTwo() {
        // A near-white wallpaper accent and a white watermark: accent (0.030) and ink (0.039) are
        // both close; ink is the farther one.
        val nearWhiteAccent = Color(0xFFFAF4FF)
        val white = 0xFFFFFFFF.toInt()
        assertTrue(okLabDistance(white, 0xFFFAF4FF.toInt()) < SELECTION_CHROME_CLOSE_DISTANCE)
        assertTrue(okLabDistance(white, 0xFFF2F2F2.toInt()) < SELECTION_CHROME_CLOSE_DISTANCE)
        assertEquals(ink, chrome(0xFFFFFFFF, accent = nearWhiteAccent))
        // A white accent and a #EEEEEE watermark: accent (0.051) is farther than ink (0.012).
        assertEquals(Color.White, chrome(0xFFEEEEEE, accent = Color.White))
    }

    @Test
    fun thresholdSitsBetweenTheGoldsAndTheNextHues() {
        val accent = 0xFFFFB800.toInt()
        assertTrue(okLabDistance(accent, 0xFFFF8C00.toInt()) < SELECTION_CHROME_CLOSE_DISTANCE)
        assertTrue(okLabDistance(accent, 0xFFB8860B.toInt()) >= SELECTION_CHROME_CLOSE_DISTANCE)
        assertTrue(okLabDistance(accent, 0xFFFFFFFF.toInt()) >= SELECTION_CHROME_CLOSE_DISTANCE)
    }

    @Test
    fun accentChromeKeepsTheOriginalHalos() {
        listOf(gold, EwmLightColors.accentText).forEach { accent ->
            val halo = resolveSelectionChromeHalo(accent, accent)
            assertEquals(Color.Black, halo.color)
            assertEquals(Color.Black.copy(alpha = 0.34f), halo.line)
            assertEquals(Color.Black.copy(alpha = 0.42f), halo.mark)
            assertEquals(Color.Black.copy(alpha = 0.30f), halo.guide)
            assertEquals(0.dp, halo.extraWidth)
            assertEquals(2.2.dp, 2.2.dp + halo.extraWidth)
            assertEquals(accent, halo.filledBorder)
        }
    }

    @Test
    fun lightNeutralChromeGetsAStrongBlackHalo() {
        // Dark set: `ink` #F2F2F2 on a white photo reads only through its halo.
        val halo = resolveSelectionChromeHalo(ink, gold)
        assertEquals(Color.Black, halo.color)
        assertStrongHalo(halo)
        assertEquals(Color.Black.copy(alpha = halo.markAlpha), halo.filledBorder)
    }

    @Test
    fun darkNeutralChromeGetsAStrongWhiteHalo() {
        // Light set: `ink` #161616 on a black photo needs the white inverse.
        val halo = resolveSelectionChromeHalo(EwmLightColors.ink, EwmLightColors.accentText)
        assertEquals(Color.White, halo.color)
        assertStrongHalo(halo)
        assertEquals(Color.White.copy(alpha = halo.markAlpha), halo.filledBorder)
    }

    @Test
    fun neutralChromeFromTheResolverGetsTheNeutralHalo() {
        val chrome = chrome(0xFFFFB800)
        assertEquals(Color.Black, resolveSelectionChromeHalo(chrome, gold).color)
        assertTrue(resolveSelectionChromeHalo(chrome, gold).lineAlpha > 0.34f)
    }

    private fun assertStrongHalo(halo: SelectionChromeHalo) {
        assertTrue(halo.lineAlpha in 0.6f..0.7f, "line ${halo.lineAlpha}")
        assertTrue(halo.markAlpha > halo.lineAlpha, "mark ${halo.markAlpha}")
        assertTrue(halo.guideAlpha >= 0.6f, "guide ${halo.guideAlpha}")
        assertTrue(halo.extraWidth > 0.dp && halo.extraWidth <= 0.5.dp, "width ${halo.extraWidth}")
    }

    @Test
    fun lightSetNeutralIsUsedWhenTheWatermarkMatchesTheLightAccent() {
        // Light set: accent-text #7A4F00, ink #161616 (far from the brown watermark).
        assertEquals(
            EwmLightColors.ink,
            chrome(0xFF7A4F00, accent = EwmLightColors.accentText, neutral = EwmLightColors.ink),
        )
    }
}
