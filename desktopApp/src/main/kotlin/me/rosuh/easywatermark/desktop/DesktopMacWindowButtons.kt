package me.rosuh.easywatermark.desktop

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyEvent
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import javax.swing.Timer
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace

/**
 * The macOS title band the editor toolbar and About's bar share with the traffic lights:
 * [height] keeps the rail layout and full-bleed content below it, [toolbarStart] is where a bar in
 * the band starts (the bar then adds its own `space-8`), [toolbarTop] lowers the bar so its row
 * meets the lights' row. Window points, which are dp on Compose Desktop (density = the screen's
 * backing scale).
 */
@Immutable
internal data class MacTitleBand(val height: Dp, val toolbarStart: Dp, val toolbarTop: Dp = 0.dp) {
    companion object {
        /**
         * The lights where AppKit puts them without a toolbar (8.5 pt in and down, centres at 15.5
         * pt on macOS 27.3) and the design system's 76 after them. Every fallback lands here,
         * exactly as before 9f.
         */
        val Default = MacTitleBand(height = MacFullWindowContentTopInset, toolbarStart = 76.dp)

        /** No band: Windows and Linux keep a system title bar. */
        val None = MacTitleBand(0.dp, 0.dp)
    }
}

/**
 * [MacTitleBand] for the lights' area FlatLaf reports ([buttons], window points) once AppKit has
 * moved them: x and y are 0, the width runs from the window's edge past the last light by one
 * leading margin (AppKit's own rule: 98 on macOS 27.3, the last light's 16 pt frame ending at 80
 * plus the 18 margin), the height is AppKit's title-bar view (66 pt on macOS 27, taller than the
 * lights need).
 *
 * [MacTitleBand.toolbarStart] is the area's end less the bar's own `space-8` ([barPadding],
 * EwmTopBar) and one more `space-8` ([barOverlap]), so the bar's first control box starts one
 * `space-8` inside the area AppKit reports: the Back glyph about 20 pt after the last light's disc
 * on macOS 27.3, not the 28 it sat at with the box on the area's end. That is fine because the
 * area ends a full margin (18 pt) past the last light's frame: the box still starts 10 pt clear
 * of the frame, its hover / pressed layer stays inside the box, and its focus ring (2 offset + 2
 * width, the only thing drawn outside the box) stays 6 pt clear, more than `space-4`.
 *
 * [MacTitleBand.height] stays [MacFullWindowContentTopInset]: AppKit centres the lights in a 52 pt
 * row (frames 18 pt from the top and from the row's bottom, as measured on macOS 27.3), and the
 * report gives the title bar's height, not that row. The bar ([barHeight], `bar-pointer`) is
 * centred in the same row by [MacTitleBand.toolbarTop].
 * Null when the report is unusable (no peer yet, an error), which keeps the band the caller has.
 */
internal fun macTitleBandFor(
    buttons: Rectangle?,
    barPadding: Dp = EwmSpace.Default.space8,
    barOverlap: Dp = EwmSpace.Default.space8,
    barHeight: Dp = EwmSize.Default.barPointer,
): MacTitleBand? {
    if (buttons == null || buttons.width <= 0 || buttons.height <= 0) return null
    return MacTitleBand(
        height = MacFullWindowContentTopInset,
        toolbarStart = ((buttons.x + buttons.width).dp - barPadding - barOverlap).coerceAtLeast(0.dp),
        toolbarTop = ((MacFullWindowContentTopInset - barHeight) / 2).coerceAtLeast(0.dp),
    )
}

/** The native calls [MacWindowButtons] makes for one window (a seam: tests give a fake). */
internal interface MacWindowButtonsPort {
    /** Whether the window has its native peer (the calls below need it). */
    val ready: Boolean

    /** Whether the window is on screen (AppKit has laid its title bar out for display). */
    val showing: Boolean

    /**
     * Asks AppKit for FlatLaf's large window-button spacing (an empty unified `NSToolbar`: the
     * lights 18.5 pt from the left and the top on macOS 27.3); false when the library is not there.
     */
    fun setLargeSpacing(): Boolean

    /** The lights' area in window points, or null. */
    fun bounds(): Rectangle?

    /** Whether the window is in full screen (the lights hidden, the area FlatLaf reports remembered). */
    fun fullScreen(): Boolean
}

/**
 * One window's traffic-light placement (ADR-0047). [band] is Compose state: the editor
 * and About lay out against it. macOS only, and only when FlatLaf's native library loads: FlatLaf
 * is never the Look and Feel here, only `FlatNativeMacLibrary` is called. Any failure (other OS,
 * library missing or refused, a JDK it does not support) leaves [band] at
 * [MacTitleBand.Default] and the window as AppKit made it.
 */
internal class MacWindowButtons(
    private val port: MacWindowButtonsPort,
    mac: Boolean = isMacOs(),
    /** Runs a block once AppKit has had a layout pass (a Swing timer; tests run it at once). */
    private val later: (() -> Unit) -> Unit = { block -> Timer(250) { block() }.apply { isRepeats = false }.start() },
) {
    var band: MacTitleBand by mutableStateOf(if (mac) MacTitleBand.Default else MacTitleBand.None)
        private set

    /** Whether the native side is still worth asking: false off macOS and once it failed. */
    var usable = mac
        private set

    /**
     * Whether [band] is final for this peer: the read after an apply's layout pass gave a usable
     * area while the window was on screen and not in full screen. From then on nothing reads the
     * lights again: they sit where the spacing put them whatever the window's size (the same area
     * at 620 × 800, 980 × 540 and 1280 × 800 on macOS 27.3).
     */
    var settled = false
        private set

    /** The read after the layout pass is scheduled and has not run yet. */
    private var pending = false

    /**
     * Asks AppKit for the spacing, then reads back where the lights went: once at once and once
     * after AppKit's next layout pass ([later]), and only until [settled]. Every chrome re-apply may
     * call it: FlatLaf leaves a window whose toolbar already has the asked style alone (no AppKit
     * work), and a settled band is not read again. A no-op before the window has its peer.
     *
     * The reads stay this rare because FlatLaf 3.6.1 reads AppKit's views from the calling thread
     * (the AWT event thread), not AppKit's; there is no read on resize, on show once settled, or in
     * full screen (the lights are hidden and FlatLaf reports remembered values).
     */
    fun apply() {
        if (!usable || !port.ready) return
        val ok = try {
            port.setLargeSpacing()
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            usable = false
            band = MacTitleBand.Default
            return
        }
        if (settled || pending) return
        read(settle = false)
        // AppKit lays the title bar out on its next pass: read again once that has happened.
        pending = true
        later {
            pending = false
            read(settle = true)
        }
    }

    /** A new native window (the peer was made again): its lights have not been placed yet. */
    fun peerCreated() {
        settled = false
        apply()
    }

    /** Reads the lights' area; keeps [band] when the read is unusable or the window is in full screen. */
    private fun read(settle: Boolean) {
        if (!usable || !port.ready) return
        val reported = try {
            if (port.fullScreen()) return
            port.bounds()
        } catch (_: Throwable) {
            null
        }
        val next = macTitleBandFor(reported) ?: return
        if (next != band) band = next
        if (settle && port.showing) settled = true
    }

    companion object {
        private const val Key = "ewm.macWindowButtons"

        /**
         * The window's instance, created on first use. On macOS it installs the listeners that
         * apply the spacing as soon as the window gets its peer (before AppKit first orders it on
         * screen) and once more when it is shown if the band has not settled by then.
         */
        fun of(window: Window): MacWindowButtons {
            val root = (window as? RootPaneContainer)?.rootPane
            (root?.getClientProperty(Key) as? MacWindowButtons)?.let { return it }
            val buttons = MacWindowButtons(FlatLafMacButtons(window))
            if (root == null) return buttons
            root.putClientProperty(Key, buttons)
            if (buttons.usable) {
                root.addHierarchyListener { e ->
                    if (e.changeFlags and HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L && window.isDisplayable) {
                        buttons.peerCreated()
                    }
                }
                window.addComponentListener(object : ComponentAdapter() {
                    override fun componentShown(e: ComponentEvent) {
                        if (!buttons.settled) buttons.apply()
                    }
                })
                if (window.isDisplayable) SwingUtilities.invokeLater { buttons.apply() }
            }
            return buttons
        }
    }
}

/**
 * The only place FlatLaf is referenced. The JVM resolves its classes on the first call, which
 * happens on macOS only ([MacWindowButtons.usable] is false elsewhere).
 */
private class FlatLafMacButtons(private val window: Window) : MacWindowButtonsPort {
    override val ready: Boolean get() = window.isDisplayable

    override val showing: Boolean get() = window.isShowing

    override fun setLargeSpacing(): Boolean =
        com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded() &&
            com.formdev.flatlaf.ui.FlatNativeMacLibrary.setWindowButtonsSpacing(
                window,
                com.formdev.flatlaf.ui.FlatNativeMacLibrary.BUTTONS_SPACING_LARGE,
            )

    override fun bounds(): Rectangle? =
        if (com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded()) {
            com.formdev.flatlaf.ui.FlatNativeMacLibrary.getWindowButtonsBounds(window)
        } else {
            null
        }

    override fun fullScreen(): Boolean =
        com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded() &&
            com.formdev.flatlaf.ui.FlatNativeMacLibrary.isWindowFullScreen(window)
}
