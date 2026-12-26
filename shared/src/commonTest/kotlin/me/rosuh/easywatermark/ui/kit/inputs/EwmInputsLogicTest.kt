package me.rosuh.easywatermark.ui.kit.inputs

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

    @Test
    fun snapPointNear_catchesTheNearestPointWithinTheRadius_only() {
        val r = 0f..360f
        val quarters = listOf(0f, 90f, 180f, 270f, 360f)
        assertEquals(90f, ewmSnapPointNear(93.9f, r, quarters, 4f))
        assertEquals(90f, ewmSnapPointNear(86f, r, quarters, 4f))
        assertNull(ewmSnapPointNear(94.1f, r, quarters, 4f))
        assertNull(ewmSnapPointNear(45f, r, quarters, 4f))
        // Two points in reach: the nearer wins.
        assertEquals(92f, ewmSnapPointNear(93f, r, listOf(90f, 92f), 4f))
        // Points outside the range, and a radius of zero, catch nothing.
        assertNull(ewmSnapPointNear(498f, 0f..500f, listOf(510f), 20f))
        assertNull(ewmSnapPointNear(90f, r, quarters, 0f))
        assertNull(ewmSnapPointNear(90f, r, emptyList(), 4f))
    }

    @Test
    fun dragValue_landsExactlyOnACaughtPoint_elseOnTheStepGrid() {
        val r = 0f..360f
        val points = listOf(90f, 315f)
        assertEquals(90f, ewmDragValue(87.2f, r, 1f, points, 4f))
        assertEquals(315f, ewmDragValue(318.6f, r, 1f, points, 4f))
        // Outside every radius: the plain step rule.
        assertEquals(85f, ewmDragValue(84.6f, r, 1f, points, 4f))
        // A caught point that is off the grid still yields a legal value (opacity 128/255 = 50.2 %).
        assertEquals(50f, ewmDragValue(51.5f, 0f..100f, 1f, listOf(50.196f), 2f))
        // Quality 20..100 by 20: 80 caught from 74, which the grid alone would take to 80 too.
        assertEquals(80f, ewmDragValue(74f, 20f..100f, 20f, listOf(80f), 8f))
        assertEquals(60f, ewmDragValue(66f, 20f..100f, 20f, listOf(80f), 8f))
    }

    @Test
    fun dragSnap_neverHoldsWhereTheDragBegan_noKeyItStartsOn_andNoStartValue() {
        val r = 0f..100f
        // Started at 50, on the key 50: every move inside the radius follows the raw value.
        val snap = EwmSliderDragSnap(listOf(50f), origin = 50f)
        assertEquals(50f, snap.moveTo(50f, r, 1f, 2f, 6f))
        assertEquals(51f, snap.moveTo(51f, r, 1f, 2f, 6f))
        assertEquals(49f, snap.moveTo(49f, r, 1f, 2f, 6f))
        assertEquals(false, snap.entered)
        // A touch claim a slop away (past the radius, inside the arm) and the correction back: free.
        assertEquals(55f, snap.moveTo(55f, r, 1f, 2f, 6f))
        assertEquals(51f, snap.moveTo(51f, r, 1f, 2f, 6f))
        assertEquals(false, snap.entered)
        // Out past the arm distance and back: the key is armed now and catches, once.
        assertEquals(57f, snap.moveTo(57f, r, 1f, 2f, 6f))
        assertEquals(50f, snap.moveTo(51.5f, r, 1f, 2f, 6f))
        assertEquals(true, snap.entered)
        assertEquals(50f, snap.moveTo(49f, r, 1f, 2f, 6f))
        assertEquals(false, snap.entered, "staying inside is not a new entry")
        // It lets go as soon as the raw value is outside the radius.
        assertEquals(53f, snap.moveTo(52.6f, r, 1f, 2f, 6f))
    }

    @Test
    fun dragSnap_theStartValueCatchesOnlyAfterATripPastTheArmDistance() {
        val r = 0f..100f
        val snap = EwmSliderDragSnap(emptyList(), origin = 30f)
        snap.moveTo(30f, r, 1f, 2f, 6f)
        // A touch claim a slop away, then the small correction back: free, not pulled to 30.
        assertEquals(34f, snap.moveTo(34f, r, 1f, 2f, 6f))
        assertEquals(31f, snap.moveTo(31f, r, 1f, 2f, 6f))
        assertEquals(false, snap.entered)
        // A real trip away, then back within the radius: lands on 30 exactly, one entry.
        assertEquals(60f, snap.moveTo(60f, r, 1f, 2f, 6f))
        assertEquals(30f, snap.moveTo(31.5f, r, 1f, 2f, 6f))
        assertEquals(true, snap.entered)
    }

    @Test
    fun dragSnap_armedPointsFromThePress_andNothingWithoutARadius() {
        val r = 0f..360f
        // The press at 120 arms 90 (30° away, past the arm); a drag entering it lands there.
        val snap = EwmSliderDragSnap(listOf(90f, 180f, 128f), origin = 120f)
        snap.moveTo(120f, r, 1f, 4f, 12f)
        // 128 is within the arm of the press: the drag passes over it freely.
        assertEquals(127f, snap.moveTo(127f, r, 1f, 4f, 12f))
        assertEquals(false, snap.entered)
        assertEquals(90f, snap.moveTo(93f, r, 1f, 4f, 12f))
        assertEquals(true, snap.entered)
        // That trip armed 128: coming back to it catches.
        assertEquals(128f, snap.moveTo(126.5f, r, 1f, 4f, 12f))
        assertEquals(true, snap.entered)
        // Out-of-range points never catch; a zero radius catches nothing.
        val none = EwmSliderDragSnap(listOf(90f, 400f), origin = 120f)
        none.moveTo(200f, r, 1f, 0f, 0f)
        assertEquals(90f, none.moveTo(90.2f, r, 1f, 0f, 0f))
        assertEquals(false, none.entered)
    }

    /**
     * The value a screen-reader swipe up lands on: VoiceOver adds the range over `steps`, TalkBack
     * the range over `steps + 1`; the slider then snaps the result.
     */
    private fun swipes(from: Float, range: ClosedFloatingPointRange<Float>, step: Float): List<Float> {
        val steps = ewmAccessibilitySteps(range, step)
        val span = range.endInclusive - range.start
        return listOf(steps, steps + 1).map { ewmSnapValue(from + span / it, range, step) }
    }

    @Test
    fun accessibilitySteps_longRangesMoveTheSameWholeAmountOnBothPlatforms() {
        assertEquals(35, ewmAccessibilitySteps(0f..360f, 1f))
        assertEquals(listOf(100f, 100f), swipes(90f, 0f..360f, 1f), "angle: 10°")
        assertEquals(19, ewmAccessibilitySteps(0f..100f, 1f))
        assertEquals(listOf(55f, 55f), swipes(50f, 0f..100f, 1f), "opacity: 5 %")
        assertEquals(19, ewmAccessibilitySteps(1f..100f, 1f))
        assertEquals(listOf(19f, 19f), swipes(14f, 1f..100f, 1f), "size: 5")
        assertEquals(49, ewmAccessibilitySteps(0f..500f, 1f))
        assertEquals(listOf(10f, 10f), swipes(0f, 0f..500f, 1f), "gap: 10")
        assertEquals(true, ewmAccessibilitySwipeIsCoarse(1f..100f, 1f))
    }

    @Test
    fun accessibilitySteps_aShortRangeKeepsOneValueASwipe() {
        assertEquals(3, ewmAccessibilitySteps(20f..100f, 20f))
        assertEquals(listOf(60f, 60f), swipes(40f, 20f..100f, 20f), "quality: one step")
        assertEquals(false, ewmAccessibilitySwipeIsCoarse(20f..100f, 20f))
    }
}
