package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.theme.EwmDarkShadows
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EwmFoundationLogicTest {
    private val window = IntSize(1000, 800)
    private val gap = 4
    private val margin = 8

    private fun place(
        anchor: IntRect,
        content: IntSize,
        side: EwmPopupSide = EwmPopupSide.Below,
        align: EwmPopupAlign = EwmPopupAlign.Start,
        direction: LayoutDirection = LayoutDirection.Ltr,
        insets: EwmPopupInsets = EwmPopupInsets.None,
    ) = ewmPlacePopup(anchor, window, content, direction, side, align, gap, margin, insets)

    @Test
    fun below_startAligned_gapFromAnchor() {
        val p = place(IntRect(100, 100, 200, 140), IntSize(300, 200))
        assertEquals(EwmPopupPlacement(IntOffset(100, 144), EwmPopupSide.Below), p)
    }

    @Test
    fun rtl_startAlignsToTheAnchorsRightEdge() {
        val p = place(IntRect(500, 100, 600, 140), IntSize(300, 200), direction = LayoutDirection.Rtl)
        assertEquals(IntOffset(300, 144), p.offset)
    }

    @Test
    fun flipsAbove_whenBelowDoesNotFit_andAboveHasMoreRoom() {
        val p = place(IntRect(100, 600, 200, 640), IntSize(300, 300))
        assertEquals(EwmPopupPlacement(IntOffset(100, 600 - gap - 300), EwmPopupSide.Above), p)
    }

    @Test
    fun staysBelow_whenNeitherFits_butBelowHasMoreRoom_andIsKeptInTheWindow() {
        val p = place(IntRect(100, 300, 200, 340), IntSize(300, 700))
        assertEquals(EwmPopupSide.Below, p.side)
        // 700 tall from 344 would leave the window: pushed up to keep the bottom margin.
        assertEquals(800 - margin - 700, p.offset.y)
    }

    @Test
    fun abovePreference_flipsBelow_underTheTopEdge() {
        val p = place(IntRect(100, 10, 140, 50), IntSize(80, 30), side = EwmPopupSide.Above, align = EwmPopupAlign.Center)
        assertEquals(EwmPopupSide.Below, p.side)
        assertEquals(IntOffset(80, 54), p.offset)
    }

    @Test
    fun keptInsideTheWindowHorizontally_byTheMargin() {
        val right = place(IntRect(900, 100, 990, 140), IntSize(300, 100))
        assertEquals(1000 - margin - 300, right.offset.x)
        val left = place(IntRect(0, 100, 20, 140), IntSize(100, 40), align = EwmPopupAlign.Center)
        assertEquals(margin, left.offset.x)
    }

    @Test
    fun insets_placeTheVisibleBox_notThePaddedPopup() {
        val insets = EwmPopupInsets(left = 32, top = 20, right = 32, bottom = 44)
        val p = place(IntRect(100, 100, 200, 140), IntSize(300 + 64, 200 + 64), insets = insets)
        assertEquals(IntOffset(100 - 32, 144 - 20), p.offset)
    }

    @Test
    fun unusableBottom_keyboard_flipsAboveAndKeepsOutOfIt() {
        // A 300 px keyboard: below the anchor only 800 - 300 - 8 - 444 = 48 px remain.
        val keyboard = EwmPopupInsets(bottom = 300)
        val p = placePopup(
            IntRect(100, 400, 200, 440), window, IntSize(200, 150), LayoutDirection.Ltr,
            EwmPopupSide.Below, EwmPopupAlign.Start, gap, margin, EwmPopupInsets.None, keyboard,
        )
        assertEquals(EwmPopupPlacement(IntOffset(100, 400 - gap - 150), EwmPopupSide.Above), p)
        // Without the keyboard it stays below, as before.
        assertEquals(EwmPopupSide.Below, place(IntRect(100, 400, 200, 440), IntSize(200, 150)).side)
    }

    @Test
    fun unusableTop_statusBar_isRespectedByTheMargin() {
        val p = placePopup(
            IntRect(100, 60, 200, 100), window, IntSize(200, 900), LayoutDirection.Ltr,
            EwmPopupSide.Below, EwmPopupAlign.Start, gap, margin, EwmPopupInsets.None, EwmPopupInsets(top = 40, bottom = 30),
        )
        // Taller than the room: kept to the top of the usable area.
        assertEquals(40 + margin, p.offset.y)
    }

    @Test
    fun popoverShadow_outsets_coverTheFurthestLayerPerSide() {
        // shadow-popover: 0 12 32 0 and 0 0 0 1.
        val o = EwmDarkShadows.shadowPopover.outsets()
        assertEquals(EwmShadowOutsets(32.dp, 20.dp, 32.dp, 44.dp), o)
    }

    @Test
    fun falloff_isOneInside_zeroOutside_halfAtTheEdge() {
        assertEquals(1f, falloff(-32f, 32f))
        assertEquals(0f, falloff(32f, 32f))
        assertTrue(kotlin.math.abs(falloff(0f, 32f) - 0.5f) < 1e-3f)
        assertTrue(falloff(-8f, 32f) > falloff(8f, 32f))
        assertEquals(1f, falloff(-1f, 0f))
    }

    @Test
    fun ewmTween_scalesTokenDurationsByPolicy() {
        val quick = EwmMotion.Default.durQuick
        assertEquals(quick, ewmTween<Float>(MotionPolicy.Full, quick).durationMillis)
        assertEquals((quick * 0.4f).toInt(), ewmTween<Float>(MotionPolicy.Reduced, quick).durationMillis)
        assertEquals(0, ewmTween<Float>(MotionPolicy.Off, quick).durationMillis)
    }
}
