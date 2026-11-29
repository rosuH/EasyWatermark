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

    // region Grid keyboard

    private val twoRowsOfFour = List(8) { GridPos(it / 4, it % 4) }

    @Test
    fun grid_leftRightFollowScreenPosition() {
        assertEquals(2, gridNavTarget(NavKey.Right, 1, twoRowsOfFour, rtl = false))
        assertEquals(0, gridNavTarget(NavKey.Left, 1, twoRowsOfFour, rtl = false))
        // RTL: the cell to the right on screen is the previous one.
        assertEquals(0, gridNavTarget(NavKey.Right, 1, twoRowsOfFour, rtl = true))
        assertEquals(2, gridNavTarget(NavKey.Left, 1, twoRowsOfFour, rtl = true))
        assertNull(gridNavTarget(NavKey.Right, 7, twoRowsOfFour, rtl = false))
    }

    @Test
    fun grid_upDownKeepTheColumn_homeEndGoToTheEnds() {
        assertEquals(6, gridNavTarget(NavKey.Down, 2, twoRowsOfFour, rtl = false))
        assertEquals(2, gridNavTarget(NavKey.Up, 6, twoRowsOfFour, rtl = false))
        assertNull(gridNavTarget(NavKey.Up, 2, twoRowsOfFour, rtl = false))
        assertEquals(0, gridNavTarget(NavKey.Home, 5, twoRowsOfFour, rtl = false))
        assertEquals(7, gridNavTarget(NavKey.End, 5, twoRowsOfFour, rtl = false))
    }

    @Test
    fun grid_skipsUnreachableItems() {
        val row = List(5) { GridPos(0, it) }
        assertEquals(3, gridNavTarget(NavKey.Right, 1, row, rtl = false) { it == 2 })
        assertEquals(1, gridNavTarget(NavKey.Home, 4, row, rtl = false) { it == 0 })
        // A short row below: Down picks the nearest column that exists.
        val ragged = listOf(GridPos(0, 0), GridPos(0, 1), GridPos(0, 2), GridPos(0, 3), GridPos(1, 0))
        assertEquals(4, gridNavTarget(NavKey.Down, 3, ragged, rtl = false))
    }

    @Test
    fun grid_singleColumnIgnoresLeftAndRight() {
        val column = List(3) { GridPos(it, 0) }
        assertNull(gridNavTarget(NavKey.Right, 0, column, rtl = false))
        assertEquals(1, gridNavTarget(NavKey.Down, 0, column, rtl = false))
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
    fun stickerRow_capacityMatchesThePage() {
        // 390 and 320 wide phones, less the panel's 16 gutters: 6 and 5 tiles.
        assertEquals(6, stickerRowCapacity(358.dp, 48.dp, 8.dp))
        assertEquals(5, stickerRowCapacity(288.dp, 48.dp, 8.dp))
        assertEquals(3, stickerRowCapacity(40.dp, 48.dp, 8.dp))
    }

    @Test
    fun fontSample_isOneLine() {
        assertEquals("a b c d", fontSampleLine("a\nb\r\nc\rd"))
    }

    @Test
    fun templateText_keepsTwoLinesAndMarksTheCut() {
        assertEquals("a\nb", templateDisplayText("a\nb", 2))
        assertEquals("a\nb\u2026", templateDisplayText("a\nb\nc", 2))
        assertEquals("one long line", templateDisplayText("one long line", 2))
    }

    @Test
    fun exportSize_readsWidthByHeight() {
        assertEquals("1067 \u00D7 1600", exportPixelSize(1067, 1600))
    }

    // endregion
}
