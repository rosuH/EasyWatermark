package me.rosuh.easywatermark.desktop

import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * fix-9f: where the band bars start once FlatLaf has moved the traffic lights, and that every
 * failure leaves the window's band exactly as it was before (lights default, `toolbarStart` 76).
 * The reported rectangles are the ones the native library gave on macOS 27.3.
 */
class MacWindowButtonsTest {

    private class FakePort(
        override var ready: Boolean = true,
        var spacingResult: () -> Boolean = { true },
        var reported: () -> Rectangle? = { null },
    ) : MacWindowButtonsPort {
        val asked = mutableListOf<Int>()
        override fun setSpacing(spacing: Int): Boolean {
            asked += spacing
            return spacingResult()
        }
        override fun bounds(): Rectangle? = reported()
    }

    private fun buttons(spacing: MacWindowButtonsSpacing, port: FakePort, mac: Boolean = true) =
        MacWindowButtons(spacing, port, mac = mac, later = { it() })

    @Test
    fun band_startsTheBarsFirstControlWhereTheLightsAreaEnds() {
        // Large: lights 18.5 pt in, the area 98 wide (last light's frame at 80 + the 18 margin).
        assertEquals(90.dp, macTitleBandFor(Rectangle(0, 0, 98, 66))!!.toolbarStart)
        // Medium: area 84 wide.
        assertEquals(76.dp, macTitleBandFor(Rectangle(0, 0, 84, 40), MacWindowButtonsSpacing.Medium)!!.toolbarStart)
        // The bar adds its own space-8 back: its first control lands on the area's end.
        assertEquals(98.dp, macTitleBandFor(Rectangle(0, 0, 98, 66))!!.toolbarStart + 8.dp)
    }

    @Test
    fun band_keepsTheRowHeightTheLightsAreCentredIn_notAppKitsTitleBarHeight() {
        assertEquals(MacFullWindowContentTopInset, macTitleBandFor(Rectangle(0, 0, 98, 66))!!.height)
    }

    @Test
    fun band_large_centresThe48BarInThe52Row_whereTheLightsAre() {
        val band = macTitleBandFor(Rectangle(0, 0, 98, 66))!!
        assertEquals(MacTitleBand(52.dp, 90.dp, toolbarTop = 2.dp), band)
        // The bar's middle: 2 + 48 / 2 = 26, the lights' frames' middle (18 + 16 / 2).
        assertEquals(26.dp, band.toolbarTop + 48.dp / 2)
        // Medium's lights sit above a top-aligned bar's middle: the bar is not lowered.
        assertEquals(0.dp, macTitleBandFor(Rectangle(0, 0, 84, 40), MacWindowButtonsSpacing.Medium)!!.toolbarTop)
    }

    @Test
    fun band_unusableReportsKeepWhatTheCallerHas() {
        assertNull(macTitleBandFor(null))
        assertNull(macTitleBandFor(Rectangle(0, 0, 0, 0)))
        assertNull(macTitleBandFor(Rectangle(0, 0, -1, -1)))
    }

    @Test
    fun default_isTheBandBefore9f() {
        assertEquals(MacTitleBand(52.dp, 76.dp, toolbarTop = 0.dp), MacTitleBand.Default)
    }

    @Test
    fun apply_movesTheBandToTheReportedLights() {
        val port = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(MacWindowButtonsSpacing.Large, port)
        assertEquals(MacTitleBand.Default, b.band)
        b.apply()
        assertEquals(listOf(2), port.asked)
        assertEquals(MacTitleBand(52.dp, 90.dp, 2.dp), b.band)
    }

    @Test
    fun apply_waitsForThePeer() {
        val port = FakePort(ready = false, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(MacWindowButtonsSpacing.Large, port)
        b.apply()
        assertEquals(emptyList(), port.asked)
        assertEquals(MacTitleBand.Default, b.band)
        port.ready = true
        b.apply()
        assertEquals(MacTitleBand(52.dp, 90.dp, 2.dp), b.band)
    }

    @Test
    fun fallback_libraryMissing_keepsTheDefaultAndStopsAsking() {
        val port = FakePort(spacingResult = { false }, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(MacWindowButtonsSpacing.Large, port)
        b.apply()
        assertEquals(MacTitleBand.Default, b.band)
        assertFalse(b.usable)
        b.apply()
        b.refresh()
        assertEquals(listOf(2), port.asked, "no second attempt once the library failed")
        assertEquals(MacTitleBand.Default, b.band)
    }

    @Test
    fun fallback_linkErrorOrAnyThrowable_keepsTheDefault() {
        val port = FakePort(spacingResult = { throw UnsatisfiedLinkError("no flatlaf") })
        val b = buttons(MacWindowButtonsSpacing.Large, port)
        b.apply()
        assertEquals(MacTitleBand.Default, b.band)
        assertFalse(b.usable)
    }

    @Test
    fun fallback_boundsThrowing_keepsTheLastGoodBand() {
        var calls = 0
        val port = FakePort(reported = { if (calls++ == 0) Rectangle(0, 0, 98, 66) else throw IllegalStateException() })
        val b = buttons(MacWindowButtonsSpacing.Large, port)
        b.apply()
        b.refresh()
        assertEquals(MacTitleBand(52.dp, 90.dp, 2.dp), b.band)
    }

    @Test
    fun off_and_otherSystems_neverCallTheNativeLibrary() {
        val offPort = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val off = buttons(MacWindowButtonsSpacing.Off, offPort)
        off.apply()
        off.refresh()
        assertEquals(emptyList(), offPort.asked)
        assertEquals(MacTitleBand.Default, off.band)

        val windowsPort = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val windows = buttons(MacWindowButtonsSpacing.Large, windowsPort, mac = false)
        windows.apply()
        windows.refresh()
        assertEquals(emptyList(), windowsPort.asked)
        assertEquals(MacTitleBand.None, windows.band)
    }

    @Test
    fun spacing_property() {
        assertEquals(MacWindowButtonsSpacing.Large, MacWindowButtonsSpacing.fromProperty(null))
        assertEquals(MacWindowButtonsSpacing.Medium, MacWindowButtonsSpacing.fromProperty(" medium "))
        assertEquals(MacWindowButtonsSpacing.Off, MacWindowButtonsSpacing.fromProperty("OFF"))
        assertEquals(MacWindowButtonsSpacing.Large, MacWindowButtonsSpacing.fromProperty("huge"))
    }
}
