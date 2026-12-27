package me.rosuh.easywatermark.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.Dimension
import java.awt.Insets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Desktop window's minimum (owner's decision: content at least 360 dp wide on every OS; the
 * height floor is only the macOS title band) and the optional start size the launchers ask for.
 */
class DesktopWindowMinimumSizeTest {

    @Test
    fun minimum_isThePhoneShellWidth_andTheTitleBandHeight() {
        assertEquals(360.dp, DesktopMinContentWidth)
        assertEquals(MacFullWindowContentTopInset, DesktopMinContentHeight)
        assertEquals(Dimension(360, 52), desktopWindowMinimumSize(null))
        assertEquals(Dimension(360, 52), desktopWindowMinimumSize(Insets(0, 0, 0, 0)))
    }

    @Test
    fun minimum_addsTheFrameInsets_soTheContentKeepsTheMinimum() {
        // A Windows-like frame: system title bar on top, resize borders at the sides and bottom.
        assertEquals(Dimension(360 + 8 + 8, 52 + 31 + 8), desktopWindowMinimumSize(Insets(31, 8, 8, 8)))
        // Negative insets (never reported, but never shrink the minimum).
        assertEquals(Dimension(360, 52), desktopWindowMinimumSize(Insets(-4, -4, -4, -4)))
    }

    @Test
    fun startSize_belowTheMinimum_isClampedUp() {
        assertEquals(DpSize(360.dp, 800.dp), desktopStartSize(200f, 800f))
        assertEquals(DpSize(360.dp, 800.dp), desktopStartSize(359.5f, 800f))
        assertEquals(DpSize(360.dp, 52.dp), desktopStartSize(320f, 10f))
    }

    @Test
    fun startSize_atOrAboveTheMinimum_isKept() {
        assertEquals(DpSize(360.dp, 640.dp), desktopStartSize(360f, 640f))
        assertEquals(DpSize(1440.dp, 900.dp), desktopStartSize(1440f, 900f))
        assertEquals(DpSize(599.5f.dp, 52.dp), desktopStartSize(599.5f, 52f))
    }

    @Test
    fun startSize_needsBothDimensions_positiveAndFinite() {
        assertNull(desktopStartSize(null, null))
        assertNull(desktopStartSize(800f, null))
        assertNull(desktopStartSize(null, 600f))
        assertNull(desktopStartSize(0f, 600f))
        assertNull(desktopStartSize(800f, -1f))
        assertNull(desktopStartSize(Float.NaN, 600f))
        assertNull(desktopStartSize(800f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun defaultSize_isTheDesignFrame_withinTheScreen_neverBelowTheMinimum() {
        assertEquals(DpSize(1280.dp, 800.dp), desktopDefaultSize(DpSize(1920.dp, 1055.dp)))
        assertEquals(DpSize(1280.dp, 800.dp), desktopDefaultSize(DpSize(1280.dp, 800.dp)))
        assertEquals(DpSize(1280.dp, 680.dp), desktopDefaultSize(DpSize(1366.dp, 680.dp)))
        assertEquals(DpSize(1024.dp, 728.dp), desktopDefaultSize(DpSize(1024.dp, 728.dp)))
        assertEquals(DpSize(360.dp, 52.dp), desktopDefaultSize(DpSize(200.dp, 20.dp)))
    }

    @Test
    fun update_onlyWhenTheMinimumChanges() {
        // Nothing set yet: set it.
        assertEquals(Dimension(360, 52), desktopMinimumSizeUpdate(null, null))
        // Already the minimum for these insets: leave it.
        assertNull(desktopMinimumSizeUpdate(Dimension(360, 52), Insets(0, 0, 0, 0)))
        assertNull(desktopMinimumSizeUpdate(Dimension(376, 91), Insets(31, 8, 8, 8)))
        // The peer arrived with a frame, or the window moved to a screen with another frame.
        assertEquals(Dimension(376, 91), desktopMinimumSizeUpdate(Dimension(360, 52), Insets(31, 8, 8, 8)))
        assertEquals(Dimension(360, 52), desktopMinimumSizeUpdate(Dimension(376, 91), Insets(0, 0, 0, 0)))
    }
}
