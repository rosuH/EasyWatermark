package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Pure logic of the content group: colour math, grid keyboard targets, sticker row order, text helpers. */
class EwmContentLogicTest {

    // region Colour

    @Test
    fun hsv_roundTripsEveryPresetAndAMidTone() {
        listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFB800, 0xFFFF3535, 0xFFFF008A, 0xFF00D1FF, 0xFF1BFF3F, 0xFF3A7BD5).forEach { argb ->
            val color = Color(argb)
            assertEquals(ewmHexOf(color), ewmHexOf(EwmHsv.of(color).toColor()), "round trip of ${ewmHexOf(color)}")
        }
    }

    @Test
    fun hsv_ofPureColours() {
        val red = EwmHsv.of(Color.Red)
        assertEquals(0f, red.hue)
        assertEquals(1f, red.saturation)
        assertEquals(1f, red.value)
        val blue = EwmHsv.of(Color(0xFF0000FF))
        assertTrue(abs(blue.hue - 240f) < 0.01f)
    }

    @Test
    fun reconcile_keepsHueThroughGreyAndSaturationThroughBlack() {
        val blue = EwmHsv(220f, 0.7f, 0.8f)
        val grey = EwmHsv.reconcile(blue, Color(0xFF808080))
        assertEquals(220f, grey.hue)
        assertEquals(0f, grey.saturation)
        val black = EwmHsv.reconcile(blue, Color.Black)
        assertEquals(220f, black.hue)
        assertEquals(0.7f, black.saturation)
        assertEquals(0f, black.value)
    }

    @Test
    fun reconcile_returnsThePreviousPositionForItsOwnEcho() {
        val previous = EwmHsv(123.4f, 0.33f, 0.66f)
        assertSame(previous, EwmHsv.reconcile(previous, previous.toColor()))
    }

    @Test
    fun hex_formatsUpperCaseAndParsesThreeOrSixDigits() {
        assertEquals("3A7BD5", ewmHexOf(Color(0xFF3A7BD5)))
        assertEquals("000000", ewmHexOf(Color.Black))
        assertEquals(Color(0xFF3A7BD5), ewmParseHex("#3a7bd5"))
        assertEquals(Color(0xFFFFAA00), ewmParseHex("fa0"))
        assertNull(ewmParseHex("12345"))
        assertNull(ewmParseHex("-12345"))
        assertNull(ewmParseHex("GGGGGG"))
    }

    // endregion

    // region Sticker row, text helpers

    @Test
    fun stickerRow_putsTheAppliedStickerFirst() {
        val a = EwmStickerGridItem("a", "a", null)
        val b = EwmStickerGridItem("b", "b", null)
        val c = EwmStickerGridItem("c", "c", null)
        assertEquals(listOf("c", "a", "b"), stickerRowOrder(listOf(a), listOf(b, c), applied = "c").map { it.key })
        assertEquals(listOf("a", "b", "c"), stickerRowOrder(listOf(a), listOf(b, c), applied = null).map { it.key })
    }

    @Test
    fun stickerRow_wellsPerPhoneWidth() {
        // Phone width less the panel's two 16 gutters: 3 stickers at 390 and 360, 2 at 320, 4 at 430 (+ the "+N" well).
        assertEquals(3, stickerRowWells(390.dp - 32.dp).stickers)
        assertEquals(3, stickerRowWells(360.dp - 32.dp).stickers)
        assertEquals(2, stickerRowWells(320.dp - 32.dp).stickers)
        assertEquals(4, stickerRowWells(430.dp - 32.dp).stickers)
        // The tabbed inspector (S 320, Pointer gutters 12): 2 stickers.
        assertEquals(2, stickerRowWells(320.dp - 24.dp).stickers)
    }

    @Test
    fun stickerRow_wellsShareTheStripEdgeToEdge_cappedAt72() {
        fun close(expected: Float, actual: Float) = assertTrue(abs(expected - actual) < 0.01f, "$expected vs $actual")
        // 390: strip 358 - 48 - 12 = 298 = 4 wells + 3 gaps of 8.
        close(68.5f, stickerRowWells(358.dp).edge.value)
        close(61f, stickerRowWells(328.dp).edge.value)
        close(70.666f, stickerRowWells(288.dp).edge.value)
        close(61.2f, stickerRowWells(398.dp).edge.value)
        // Too few wells for the strip: never wider than 72 (the row then spreads them).
        close(72f, stickerRowWells(296.dp).edge.value)
        listOf(300.dp, 328.dp, 358.dp, 398.dp, 600.dp).forEach { width ->
            val wells = stickerRowWells(width)
            val strip = width - ContentGeometry.StickerRailWidth - ContentGeometry.StickerRailGap
            val used = wells.edge * (wells.stickers + 1) + ContentGeometry.StickerWellGap * wells.stickers
            assertTrue(used.value <= strip.value + 0.01f, "$width: $wells overflows $strip")
            assertTrue(wells.edge >= ContentGeometry.StickerWellMin && wells.edge <= ContentGeometry.StickerWellMax, "$width: $wells")
        }
    }

    @Test
    fun stickerRow_keepsOneStickerAndTheAllWell_however_narrow() {
        assertEquals(1, stickerRowWells(40.dp).stickers)
        assertEquals(1, stickerRowWells(0.dp).stickers)
        assertTrue(stickerRowWells(0.dp).edge >= 0.dp)
    }

    @Test
    fun templateText_keepsTwoLinesAndMarksTheCut() {
        assertEquals("a\nb", templateDisplayText("a\nb", 2))
        assertEquals("a\nb\u2026", templateDisplayText("a\nb\nc", 2))
        assertEquals("one long line", templateDisplayText("one long line", 2))
    }

    // endregion
}
