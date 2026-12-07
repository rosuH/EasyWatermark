package me.rosuh.easywatermark.desktop

import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR-0047: where the band bars start once FlatLaf has moved the traffic lights, and that every
 * failure leaves the window's band exactly as it was before (lights default, `toolbarStart` 76).
 * The reported rectangles are the ones the native library gave on macOS 27.3.
 */
class MacWindowButtonsTest {

    private class FakePort(
        override var ready: Boolean = true,
        override var showing: Boolean = true,
        var inFullScreen: Boolean = false,
        var spacingResult: () -> Boolean = { true },
        var reported: () -> Rectangle? = { null },
    ) : MacWindowButtonsPort {
        var asked = 0
        var reads = 0
        override fun setLargeSpacing(): Boolean {
            asked++
            return spacingResult()
        }
        override fun bounds(): Rectangle? {
            reads++
            return reported()
        }
        override fun fullScreen(): Boolean = inFullScreen
    }

    private fun buttons(port: FakePort, mac: Boolean = true) =
        MacWindowButtons(port, mac = mac, later = { it() })

    /** A [MacWindowButtons] whose delayed read waits in [queue] until the test runs it. */
    private fun queued(port: FakePort, queue: MutableList<() -> Unit>) =
        MacWindowButtons(port, mac = true, later = { queue += it })

    @Test
    fun band_startsTheBarsFirstControlOneSpace8InsideTheLightsArea() {
        // Lights 18.5 pt in, the area 98 wide (last light's frame at 80 + the 18 margin).
        val band = macTitleBandFor(Rectangle(0, 0, 98, 66))!!
        assertEquals(82.dp, band.toolbarStart)
        // The bar adds its own space-8: its first control's box starts one space-8 before the area's end.
        val controlStart = band.toolbarStart + 8.dp
        assertEquals(98.dp - 8.dp, controlStart)
        // ...and still clear of the last light's 16 pt frame (right edge 80): the box by 10, its
        // focus ring (2 offset + 2 width outside the box) by at least space-4.
        assertEquals(10.dp, controlStart - 80.dp)
        assertTrue(controlStart - 4.dp - 80.dp >= 4.dp)
        // The inset follows the reported area, wherever AppKit ends it.
        assertEquals(96.dp, macTitleBandFor(Rectangle(0, 0, 112, 66))!!.toolbarStart)
        assertEquals(0.dp, macTitleBandFor(Rectangle(0, 0, 10, 66))!!.toolbarStart, "never negative")
    }

    @Test
    fun band_keepsTheRowHeightTheLightsAreCentredIn_notAppKitsTitleBarHeight() {
        assertEquals(MacFullWindowContentTopInset, macTitleBandFor(Rectangle(0, 0, 98, 66))!!.height)
    }

    @Test
    fun band_large_centresThe48BarInThe52Row_whereTheLightsAre() {
        val band = macTitleBandFor(Rectangle(0, 0, 98, 66))!!
        assertEquals(MacTitleBand(52.dp, 82.dp, toolbarTop = 2.dp), band)
        // The bar's middle: 2 + 48 / 2 = 26, the lights' frames' middle (18 + 16 / 2).
        assertEquals(26.dp, band.toolbarTop + 48.dp / 2)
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
        val b = buttons(port)
        assertEquals(MacTitleBand.Default, b.band)
        b.apply()
        assertEquals(1, port.asked)
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
    }

    @Test
    fun apply_waitsForThePeer() {
        val port = FakePort(ready = false, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertEquals(0, port.asked)
        assertEquals(MacTitleBand.Default, b.band)
        port.ready = true
        b.apply()
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
    }

    @Test
    fun fallback_libraryMissing_keepsTheDefaultAndStopsAsking() {
        val port = FakePort(spacingResult = { false }, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertEquals(MacTitleBand.Default, b.band)
        assertFalse(b.usable)
        b.apply()
        assertEquals(1, port.asked, "no second attempt once the library failed")
        assertEquals(0, port.reads)
        assertEquals(MacTitleBand.Default, b.band)
    }

    @Test
    fun fallback_linkErrorOrAnyThrowable_keepsTheDefault() {
        val port = FakePort(spacingResult = { throw UnsatisfiedLinkError("no flatlaf") })
        val b = buttons(port)
        b.apply()
        assertEquals(MacTitleBand.Default, b.band)
        assertFalse(b.usable)
    }

    @Test
    fun fallback_boundsThrowing_keepsTheLastGoodBand() {
        var calls = 0
        val port = FakePort(reported = { if (calls++ == 0) Rectangle(0, 0, 98, 66) else throw IllegalStateException() })
        val b = buttons(port)
        b.apply()
        assertEquals(2, port.reads, "the immediate read, then the one after the layout pass")
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
        assertFalse(b.settled, "a failed read does not settle")
    }

    @Test
    fun reads_onlyAfterAnApply_andNeverAgainOnceSettled() {
        val port = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertEquals(2, port.reads)
        assertTrue(b.settled)
        // Chrome re-applies (screen changes, theme) still assert the spacing, which FlatLaf leaves
        // alone when it is already set, but read nothing.
        repeat(5) { b.apply() }
        assertEquals(6, port.asked)
        assertEquals(2, port.reads)
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
    }

    @Test
    fun applies_whileTheDelayedReadIsPending_readNothingMore() {
        // realizeMacTitleBarAfterShown applies three times in a row.
        val queue = mutableListOf<() -> Unit>()
        val port = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val b = queued(port, queue)
        repeat(3) { b.apply() }
        assertEquals(1, port.reads)
        assertEquals(1, queue.size, "one delayed read")
        queue.removeAt(0)()
        assertEquals(2, port.reads)
        assertTrue(b.settled)
    }

    @Test
    fun fullScreen_readsNothing_andTheNextApplyAfterItReadsAgain() {
        val port = FakePort(inFullScreen = true, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertEquals(0, port.reads)
        assertEquals(MacTitleBand.Default, b.band)
        assertFalse(b.settled)
        port.inFullScreen = false
        b.apply()
        assertEquals(2, port.reads)
        assertTrue(b.settled)
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
    }

    @Test
    fun fullScreen_enteredBeforeTheDelayedRead_skipsIt() {
        val queue = mutableListOf<() -> Unit>()
        val port = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val b = queued(port, queue)
        b.apply()
        port.inFullScreen = true
        queue.removeAt(0)()
        assertEquals(1, port.reads)
        assertFalse(b.settled)
    }

    @Test
    fun readBeforeTheWindowIsShown_movesTheBandButDoesNotSettle() {
        // The first apply runs when the peer is made, before AppKit orders the window on screen.
        val port = FakePort(showing = false, reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertEquals(MacTitleBand(52.dp, 82.dp, 2.dp), b.band)
        assertFalse(b.settled)
        port.showing = true
        b.apply()
        assertTrue(b.settled)
        assertEquals(4, port.reads)
    }

    @Test
    fun unusableReports_doNotSettle() {
        var area: Rectangle? = null
        val port = FakePort(reported = { area })
        val b = buttons(port)
        b.apply()
        assertFalse(b.settled)
        assertEquals(MacTitleBand.Default, b.band)
        area = Rectangle(0, 0, 98, 66)
        b.apply()
        assertTrue(b.settled)
    }

    @Test
    fun aNewPeer_readsAgain() {
        val port = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val b = buttons(port)
        b.apply()
        assertTrue(b.settled)
        b.peerCreated()
        assertEquals(4, port.reads)
        assertTrue(b.settled)
    }

    @Test
    fun otherSystems_neverCallTheNativeLibrary() {
        val windowsPort = FakePort(reported = { Rectangle(0, 0, 98, 66) })
        val windows = buttons(windowsPort, mac = false)
        assertFalse(windows.usable)
        windows.apply()
        windows.peerCreated()
        assertEquals(0, windowsPort.asked)
        assertEquals(MacTitleBand.None, windows.band)
    }
}
