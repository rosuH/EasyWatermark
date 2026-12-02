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
 * How far AppKit moves the lights in and down, through FlatLaf's native library: it gives the
 * window an empty NSToolbar (`Medium` = unified compact, `Large` = unified), which makes the title
 * bar taller and lays the lights out as unified-toolbar windows have them. [Off] adds nothing (the
 * window as before 9f). `-Dewm.desktop.macButtonsSpacing=medium|large|off` overrides [Chosen].
 */
internal enum class MacWindowButtonsSpacing(val nativeValue: Int) {
    Off(0),
    Medium(1),
    Large(2),
    ;

    companion object {
        /**
         * Large: on macOS 27.3 it puts the 14 pt lights 18.5 pt from the left and the top (centre
         * 25.5, a 52 pt row's middle); Medium gives 11.5 / 12.5 (centre 19.5), further from option A.
         */
        val Chosen = Large

        fun fromProperty(value: String? = System.getProperty("ewm.desktop.macButtonsSpacing")): MacWindowButtonsSpacing =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: Chosen
    }
}

/**
 * [MacTitleBand] for the lights' area FlatLaf reports ([buttons], window points): x and y are 0,
 * the width runs from the window's edge past the last light by one leading margin (AppKit's own
 * rule, and what option A asks: the gap after the lights equals their left and top margins), the
 * height is AppKit's title-bar view (66 pt for `Large` on macOS 27, taller than the lights need).
 *
 * [MacTitleBand.toolbarStart] puts the bar's first control where that area ends: a bar adds its
 * own `space-8` ([barPadding], EwmTopBar) after its start inset, so the inset is the area's end
 * less that padding.
 *
 * [MacTitleBand.height] stays [MacFullWindowContentTopInset]: with [MacWindowButtonsSpacing.Large]
 * AppKit centres the lights in a 52 pt row (frames 18 pt from the top and from the row's bottom,
 * as measured on macOS 27.3), and the report gives the title bar's height, not that row. The bar
 * ([barHeight], `bar-pointer`) is centred in the same row by [MacTitleBand.toolbarTop]. Medium has
 * no such row (lights centred in its 40 pt bar, above the bar's middle): the bar stays at the top.
 * Null when the report is unusable (no peer yet, an error), which keeps the band the caller has.
 */
internal fun macTitleBandFor(
    buttons: Rectangle?,
    spacing: MacWindowButtonsSpacing = MacWindowButtonsSpacing.Large,
    barPadding: Dp = EwmSpace.Default.space8,
    barHeight: Dp = EwmSize.Default.barPointer,
): MacTitleBand? {
    if (buttons == null || buttons.width <= 0 || buttons.height <= 0) return null
    return MacTitleBand(
        height = MacFullWindowContentTopInset,
        toolbarStart = ((buttons.x + buttons.width).dp - barPadding).coerceAtLeast(0.dp),
        toolbarTop = if (spacing == MacWindowButtonsSpacing.Large) {
            ((MacFullWindowContentTopInset - barHeight) / 2).coerceAtLeast(0.dp)
        } else {
            0.dp
        },
    )
}

/** The native calls [MacWindowButtons] makes for one window (a seam: tests give a fake). */
internal interface MacWindowButtonsPort {
    /** Whether the window has its native peer (the calls below need it). */
    val ready: Boolean

    /** Asks for [spacing] ([MacWindowButtonsSpacing.nativeValue]); false when the library is not there. */
    fun setSpacing(spacing: Int): Boolean

    /** The lights' area in window points, or null. */
    fun bounds(): Rectangle?
}

/**
 * One window's traffic-light placement (fix-9f prototype). [band] is Compose state: the editor
 * and About lay out against it. macOS only, and only when FlatLaf's native library loads: FlatLaf
 * is never the Look and Feel here, only `FlatNativeMacLibrary` is called. Any failure (other OS,
 * library missing or refused, a JDK it does not support, `Off`) leaves [band] at
 * [MacTitleBand.Default] and the window as AppKit made it.
 */
internal class MacWindowButtons(
    private val spacing: MacWindowButtonsSpacing,
    private val port: MacWindowButtonsPort,
    mac: Boolean = isMacOs(),
    /** Runs a block once AppKit has had a layout pass (a Swing timer; tests run it at once). */
    private val later: (() -> Unit) -> Unit = { block -> Timer(250) { block() }.apply { isRepeats = false }.start() },
) {
    var band: MacTitleBand by mutableStateOf(if (mac) MacTitleBand.Default else MacTitleBand.None)
        private set

    /** Whether the native side is still worth asking: false off macOS, for `Off`, and once it failed. */
    var usable = mac && spacing != MacWindowButtonsSpacing.Off
        private set

    /**
     * Asks AppKit for the spacing, then reads back where the lights went. Idempotent (FlatLaf keeps
     * one toolbar per window and only restyles it when the style differs), so every chrome
     * re-apply may call it. A no-op before the window has its peer.
     */
    fun apply() {
        if (!usable || !port.ready) return
        val ok = try {
            port.setSpacing(spacing.nativeValue)
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            usable = false
            band = MacTitleBand.Default
            return
        }
        refresh()
        // AppKit lays the title bar out on its next pass: read again once that has happened.
        later(::refresh)
    }

    /** Reads the lights' area again (resize, show); keeps [band] when the read is unusable. */
    fun refresh() {
        if (!usable || !port.ready) return
        val reported = try {
            port.bounds()
        } catch (_: Throwable) {
            null
        }
        System.getProperty("ewm.desktop.macButtonsLog")?.let { path ->
            runCatching { java.io.File(path).appendText("${System.currentTimeMillis()} $spacing reported=$reported\n") }
        }
        val next = macTitleBandFor(reported, spacing) ?: return
        if (next != band) band = next
    }

    companion object {
        private const val Key = "ewm.macWindowButtons"

        /**
         * The window's instance, created on first use. On macOS it installs the listeners that
         * apply the spacing as soon as the window gets its peer (before AppKit first orders it on
         * screen) and read the lights back on every resize and show.
         */
        fun of(window: Window, spacing: MacWindowButtonsSpacing = MacWindowButtonsSpacing.fromProperty()): MacWindowButtons {
            val root = (window as? RootPaneContainer)?.rootPane
            (root?.getClientProperty(Key) as? MacWindowButtons)?.let { return it }
            val buttons = MacWindowButtons(spacing, FlatLafMacButtons(window))
            if (root == null) return buttons
            root.putClientProperty(Key, buttons)
            if (buttons.usable) {
                root.addHierarchyListener { e ->
                    if (e.changeFlags and HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L && window.isDisplayable) {
                        buttons.apply()
                    }
                }
                window.addComponentListener(object : ComponentAdapter() {
                    override fun componentResized(e: ComponentEvent) = buttons.refresh()
                    override fun componentShown(e: ComponentEvent) = buttons.refresh()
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

    override fun setSpacing(spacing: Int): Boolean =
        com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded() &&
            com.formdev.flatlaf.ui.FlatNativeMacLibrary.setWindowButtonsSpacing(window, spacing)

    override fun bounds(): Rectangle? =
        if (com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded()) {
            com.formdev.flatlaf.ui.FlatNativeMacLibrary.getWindowButtonsBounds(window)
        } else {
            null
        }
}
