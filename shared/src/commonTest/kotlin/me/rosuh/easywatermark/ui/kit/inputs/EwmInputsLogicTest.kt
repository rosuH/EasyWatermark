package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Pure rules of the inputs group: value correction and formatting, hex parsing, choice-group keys. */
class EwmInputsLogicTest {

    @Test
    fun formatValue_wholeStepsShowIntegers_otherwiseOneDecimal() {
        assertEquals("315", ewmFormatValue(315f, 1f))
        assertEquals("80", ewmFormatValue(80f, 20f))
        assertEquals("14", ewmFormatValue(14.4f, null))
        assertEquals("0.5", ewmFormatValue(0.5f, 0.5f))
        assertEquals("-1.5", ewmFormatValue(-1.5f, 0.5f))
    }

    @Test
    fun correctValue_clampsAndSnaps_likeTheSpecExamples() {
        // ValueField "改正": angle 420 → 360, quality 70 → 80.
        assertEquals(360f, ewmCorrectValueInput("420", 315f, 0f..360f, 1f))
        assertEquals(80f, ewmCorrectValueInput("70", 60f, 20f..100f, 20f))
        assertEquals(0f, ewmCorrectValueInput("-5", 10f, 0f..500f, 1f))
        assertEquals(46f, ewmCorrectValueInput(" 45.6 ", 0f, 0f..360f, 1f))
    }

    @Test
    fun correctValue_ignoresTheUnit_andRestoresWhenNotANumber() {
        assertEquals(315f, ewmCorrectValueInput("315°", 0f, 0f..360f, 1f))
        assertEquals(80f, ewmCorrectValueInput("80%", 0f, 0f..100f, 1f))
        assertEquals(42f, ewmCorrectValueInput("abc", 42f, 0f..100f, 1f))
        assertEquals(42f, ewmCorrectValueInput("", 42f, 0f..100f, 1f))
    }

    @Test
    fun parseHex_acceptsThreeAndSixDigits_withPrefixesAndSpaces() {
        assertEquals(0x33AA77, ewmParseHexInput("3a7"))
        assertEquals(0xFFB800, ewmParseHexInput("#FFB800"))
        assertEquals(0xFFB800, ewmParseHexInput("0xffb800"))
        assertEquals(0xFFB800, ewmParseHexInput(" ff b8 00 "))
    }

    @Test
    fun parseHex_rejectsOtherLengthsAndStrayCharacters() {
        // Eight-digit ARGB is gone with the picker's alpha channel.
        assertNull(ewmParseHexInput("FFFFB800"))
        assertNull(ewmParseHexInput("FFB80G0"))
        assertNull(ewmParseHexInput("FFB8"))
        assertNull(ewmParseHexInput(""))
    }

    @Test
    fun formatHex_isSixUpperCaseDigits() {
        assertEquals("FFB800", ewmFormatHex(0xFFB800))
        assertEquals("00000A", ewmFormatHex(0x0A))
        assertEquals("FFB800", ewmFormatHex(0xFFFFB800.toInt()))
    }

    @Test
    fun chipText_showsLineBreaksAsSpaces() {
        assertEquals("图片仅供测试 请勿作其他用途", ewmChipDisplayText("图片仅供测试\n请勿作其他用途"))
        assertEquals("a b c", ewmChipDisplayText("a\r\nb\rc"))
    }

    @Test
    fun choiceKeys_moveAndSkipDisabled_mirrorInRtl() {
        val all: (Int) -> Boolean = { true }
        assertEquals(1, ewmChoiceKeyTarget(Key.DirectionRight, 0, 3, rtl = false, enabled = all))
        assertEquals(0, ewmChoiceKeyTarget(Key.DirectionLeft, 1, 3, rtl = false, enabled = all))
        // Right-to-left: ← goes forward.
        assertEquals(1, ewmChoiceKeyTarget(Key.DirectionLeft, 0, 3, rtl = true, enabled = all))
        // Skips a disabled item, and stops at the ends (no wrap).
        assertEquals(2, ewmChoiceKeyTarget(Key.DirectionRight, 0, 3, rtl = false) { it != 1 })
        assertNull(ewmChoiceKeyTarget(Key.DirectionRight, 2, 3, rtl = false, enabled = all))
        assertEquals(0, ewmChoiceKeyTarget(Key.MoveHome, 2, 3, rtl = false, enabled = all))
        assertEquals(2, ewmChoiceKeyTarget(Key.MoveEnd, 0, 3, rtl = false, enabled = all))
        assertNull(ewmChoiceKeyTarget(Key.Tab, 0, 3, rtl = false, enabled = all))
    }

    @Test
    fun choiceTabStop_isTheChosenItem_elseTheFirstEnabled() {
        assertEquals(2, ewmChoiceTabStop(2, 4) { true })
        assertEquals(0, ewmChoiceTabStop(-1, 4) { true })
        assertEquals(1, ewmChoiceTabStop(0, 4) { it != 0 })
        assertEquals(-1, ewmChoiceTabStop(0, 2) { false })
    }

    @Test
    fun snapAndStep_keepBothEndsLegal_whenTheLastIntervalIsShort() {
        val r = 0f..100f
        // Review round: 0..100 by 30 used to stop at 90.
        assertEquals(100f, ewmSnapValue(100f, r, 30f))
        assertEquals(100f, ewmSnapValue(96f, r, 30f))
        assertEquals(90f, ewmSnapValue(95f, r, 30f))
        assertEquals(60f, ewmSnapValue(70f, r, 30f))
        assertEquals(100f, ewmStepValue(90f, r, 30f, 1))
        assertEquals(90f, ewmStepValue(100f, r, 30f, -1))
        assertEquals(100f, ewmStepValue(60f, r, 30f, 10))
        assertEquals(0f, ewmStepValue(30f, r, 30f, -10))
        // Quality 20..100 by 20 is unchanged; whole numbers when there is no step.
        assertEquals(80f, ewmSnapValue(70f, 20f..100f, 20f))
        assertEquals(14f, ewmSnapValue(14.4f, 1f..100f, null))
        assertEquals(100f, ewmCorrectValueInput("100", 60f, r, 30f))
    }
}
