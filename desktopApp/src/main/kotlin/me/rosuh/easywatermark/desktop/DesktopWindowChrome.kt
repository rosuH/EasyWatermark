package me.rosuh.easywatermark.desktop

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.awt.Color
import java.awt.Window
import javax.swing.JRootPane
import javax.swing.RootPaneContainer
import javax.swing.SwingUtilities
import androidx.compose.ui.graphics.luminance
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.SystemChromeHost

/**
 * The window's fill before any screen has composed (AWT pre-paint, the shell's letterbox): Launch's
 * `stage` for the system's light or dark, the colour Launch paints first (ADR-0042-D3,
 * ADR-0032-A3). Pinned by NativeLaunchFillTest.
 */
internal fun launchWindowFill(systemIsDark: Boolean): ComposeColor =
    if (systemIsDark) EwmDarkColors.stage else EwmLightColors.stage

/** True when running on macOS (Darwin). */
internal fun isMacOs(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/**
 * The File menu's commands and their one accelerator each (guide 07 "桌面", ADR-0046-D9: "Open…"
 * that replaced the batch is gone, ⌘O / Ctrl+O always adds images, Export stays ⌘S, Save As
 * ⌘⇧S). The menu item, the window's key handler and the toolbar tooltips (ADR-0046-D12: shortcuts
 * live in the menu bar and tooltips, never in a button) all read them from here, so they agree.
 * ⌘ on macOS, Ctrl on Windows and Linux.
 */
internal enum class DesktopFileCommand(private val key: Key, private val letter: Char, private val shift: Boolean) {
    AddImages(Key.O, 'O', shift = false),
    Export(Key.S, 'S', shift = false),
    SaveAs(Key.S, 'S', shift = true),
    ;

    /** The menu item's accelerator. */
    fun keyShortcut(mac: Boolean = isMacOs()): KeyShortcut =
        if (mac) KeyShortcut(key, meta = true, shift = shift) else KeyShortcut(key, ctrl = true, shift = shift)

    /** Tooltip text, written as the design system writes it: `⌘O`, `⌘⇧S`; `Ctrl+O`, `Ctrl+Shift+S`. */
    fun label(mac: Boolean = isMacOs()): String = when {
        mac -> "⌘" + (if (shift) "⇧" else "") + letter
        else -> "Ctrl+" + (if (shift) "Shift+" else "") + letter
    }

    /** Whether [event] (a press) is this command's chord: the platform's modifier, Shift as declared, nothing else. */
    fun matches(event: KeyEvent, mac: Boolean = isMacOs()): Boolean =
        event.type == KeyEventType.KeyDown &&
            event.key == key &&
            event.isShiftPressed == shift &&
            !event.isAltPressed &&
            (if (mac) event.isMetaPressed && !event.isCtrlPressed else event.isCtrlPressed && !event.isMetaPressed)

    companion object {
        /** The command [event] asks for, or null. */
        fun of(event: KeyEvent, mac: Boolean = isMacOs()): DesktopFileCommand? = entries.firstOrNull { it.matches(event, mac) }
    }
}

/**
 * ⌘0 / Ctrl+0 (guide 07 "桌面", Stage page "键盘", EditorDesktopPlacing): restore the stage's full
 * view. The platform's modifier and nothing else; the main row's 0 or the keypad's.
 */
internal fun isDesktopResetViewChord(event: KeyEvent, mac: Boolean = isMacOs()): Boolean =
    event.type == KeyEventType.KeyDown &&
        (event.key == Key.Zero || event.key == Key.NumPad0) &&
        !event.isShiftPressed &&
        !event.isAltPressed &&
        (if (mac) event.isMetaPressed && !event.isCtrlPressed else event.isCtrlPressed && !event.isMetaPressed)

/** [isDesktopResetViewChord]'s tooltip text, written as [DesktopFileCommand.label] writes the others: `⌘0`, `Ctrl+0`. */
internal fun desktopResetViewLabel(mac: Boolean = isMacOs()): String = if (mac) "⌘0" else "Ctrl+0"

/** The remove-photo key's hint in the filmstrip Menu (EditorDesktopMenus: 「移除」带快捷键提示「Delete」). */
internal const val DesktopRemovePhotoKeyLabel = "Delete"

/**
 * Delete in the editor (guide 07 "桌面"): [batch] without the first item [matches] picks, and the
 * one that becomes current (the next, else the one before). Null when nothing matches, or when it is
 * the batch's only photo: an empty batch is Back's business (the editor never shows nothing).
 */
internal fun <T> desktopBatchWithout(batch: List<T>, matches: (T) -> Boolean): Pair<List<T>, T>? {
    val index = batch.indexOfFirst(matches)
    if (index < 0 || batch.size < 2) return null
    val rest = batch.filterIndexed { i, _ -> i != index }
    return rest to rest[minOf(index, rest.lastIndex)]
}

/**
 * Top inset for product content when macOS fullWindowContent is active so controls sit
 * **below** the traffic-light strip (not under it). Background still paints edge-to-edge.
 *
 * ~52.dp matches a standard title-bar band on Retina-scale Compose Desktop windows; slightly
 * taller than the minimal 28pt bar so IconButtons clear the lights comfortably.
 */
internal val MacFullWindowContentTopInset: Dp = 52.dp

/**
 * JetBrains Runtime's per-window macOS appearance (`NSWindow.appearance`), applied at runtime when
 * the root pane's client property changes. Stock OpenJDK (17 and later) has no such property: its
 * only appearance switch is the process-wide `apple.awt.application.appearance`, read once when
 * AWT starts the application, and an unknown client property is ignored.
 *
 * ADR-0042-D4 open point b, as found: the process appearance is no longer forced dark; it stays on
 * the system setting (a `-Dapple.awt.application.appearance=…` still pins it). The window
 * background and the title band are product fill under a transparent title bar, so they follow
 * the screen on top through [applyProductWindowChrome] on every runtime. On JetBrains Runtime the
 * window's own appearance (traffic-light and frame contrast) follows it as well; on stock OpenJDK
 * it follows the system. Native `FileDialog`s are separate windows and follow the application
 * appearance, i.e. the system, on both (open point a).
 */
private const val MacWindowAppearanceProperty = "apple.awt.windowAppearance"

/**
 * Tint the live window so system title-bar / edges match the product surface of the screen on
 * top (ADR-0042-D4).
 *
 * [chrome] defaults to the dark `stage` token, the Desktop window background (ADR-0042-D2);
 * [dark] picks the macOS window appearance on JetBrains Runtime (see
 * [MacWindowAppearanceProperty]).
 *
 * **macOS (option 2):** fullWindowContent + transparent title bar so Compose fill paints
 * under the traffic lights. Those JRootPane client properties are ignored after the
 * window is displayable — call this from [androidx.compose.ui.awt.SwingWindow] `init`
 * (before first show), then again when [chrome] changes.
 *
 * The editor takes the band itself (`EditorScreen(titleBar = …)`: the phone shell's top bar and
 * the inspector toolbar merge into it, the rail layout stays below [MacFullWindowContentTopInset]). Launch / About /
 * Open Source paint edge-to-edge (olive, About halo under the lights) and inset only
 * content that would sit under the traffic lights via [macTitleBarContentPadding].
 * Title text is hidden (product surface is the brand).
 * **Windows / Linux:** AWT backgrounds only.
 */
internal fun applyProductWindowChrome(
    window: Window,
    chrome: ComposeColor = EwmDarkColors.stage,
    dark: Boolean = chrome.luminance() < 0.5f,
) {
    val awt = chrome.toAwtColor()
    val apply = Runnable {
        try {
            window.background = awt
            val rootContainer = window as? RootPaneContainer
            rootContainer?.contentPane?.background = awt
            val root = rootContainer?.rootPane
            if (root != null) {
                root.background = awt
                applyMacFullWindowContent(root)
                applyMacWindowAppearance(root, dark)
            }
            if (window.isDisplayable) {
                applyMacStyleBitsViaPeer(window)
            }
            // Before the peer exists this only installs the listeners that move the lights as
            // soon as it does; afterwards it re-asserts the spacing (no-op off macOS).
            MacWindowButtons.of(window).apply()
        } catch (_: Throwable) {
            // Best-effort only.
        }
    }
    if (SwingUtilities.isEventDispatchThread()) {
        apply.run()
    } else {
        SwingUtilities.invokeLater(apply)
    }
}

/**
 * After first show: re-apply chrome and nudge the frame so the Skia layer
 * picks up fullWindowContent bounds (CMP-235: properties after display + resize).
 */
internal fun realizeMacTitleBarAfterShown(
    window: Window,
    chrome: ComposeColor = EwmDarkColors.stage,
) {
    applyProductWindowChrome(window, chrome)
    if (!isMacOs()) return
    val w = window.width
    val h = window.height
    if (w > 1 && h > 1) {
        window.setSize(w, h + 1)
        applyProductWindowChrome(window, chrome)
        window.setSize(w, h)
        applyProductWindowChrome(window, chrome)
    }
}

/** Compose sRGB → AWT (ignores color space; product colors are opaque sRGB). */
internal fun ComposeColor.toAwtColor(): Color {
    val a = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
    val r = (red * 255f + 0.5f).toInt().coerceIn(0, 255)
    val g = (green * 255f + 0.5f).toInt().coerceIn(0, 255)
    val b = (blue * 255f + 0.5f).toInt().coerceIn(0, 255)
    return Color(r, g, b, a)
}

/**
 * Content-only title-bar inset for full-bleed screens (About / Open Source).
 * Do **not** apply this to the screen root — that clips the About halo into a dark band.
 */
internal fun macTitleBarContentPadding(): PaddingValues =
    if (isMacOs()) PaddingValues(top = MacFullWindowContentTopInset) else PaddingValues()

/**
 * Desktop side of [me.rosuh.easywatermark.ui.theme.SystemChromeController]: the window background,
 * title band and (JetBrains Runtime) window appearance follow the screen on top.
 */
internal class DesktopWindowChromeHost(private val window: Window) : SystemChromeHost {
    override fun apply(chrome: ScreenChrome) {
        applyProductWindowChrome(window, chrome.stage, dark = chrome.isDark)
    }
}

private fun applyMacWindowAppearance(root: JRootPane, dark: Boolean) {
    if (!isMacOs()) return
    root.putClientProperty(
        MacWindowAppearanceProperty,
        if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua",
    )
}

private fun applyMacFullWindowContent(root: JRootPane) {
    if (!isMacOs()) return
    // SwingWindow init (before displayable) + again after first show.
    root.putClientProperty("apple.awt.fullWindowContent", true)
    root.putClientProperty("apple.awt.transparentTitleBar", true)
    // Hide system title string (would float over product fill with system typography).
    root.putClientProperty("apple.awt.windowTitleVisible", false)
}

/**
 * Homebrew OpenJDK can leave client properties on the JRootPane without
 * pushing TRANSPARENT_TITLE_BAR / FULL_WINDOW_CONTENT into the NSWindow.
 * Call [sun.lwawt.macosx.CPlatformWindow.setStyleBits] directly when the
 * peer exists. Bits must match CPlatformWindow (JDK 17).
 */
private fun applyMacStyleBitsViaPeer(window: Window) {
    if (!isMacOs()) return
    try {
        val accessor = Class.forName("sun.awt.AWTAccessor")
            .getMethod("getComponentAccessor")
            .invoke(null)
        val peer = accessor.javaClass.methods
            .first { it.name == "getPeer" && it.parameterCount == 1 }
            .invoke(accessor, window)
            ?: return
        val platformWindow = peer.javaClass.methods
            .first { it.name == "getPlatformWindow" && it.parameterCount == 0 }
            .invoke(peer)
            ?: return
        val setStyleBits = platformWindow.javaClass.getDeclaredMethod(
            "setStyleBits",
            Integer.TYPE,
            java.lang.Boolean.TYPE,
        )
        setStyleBits.isAccessible = true
        val fullWindowContent = 1 shl 14
        val transparentTitleBar = 1 shl 18
        val titleVisible = 1 shl 25
        setStyleBits.invoke(platformWindow, fullWindowContent, true)
        setStyleBits.invoke(platformWindow, transparentTitleBar, true)
        setStyleBits.invoke(platformWindow, titleVisible, false)
    } catch (_: Throwable) {
        // Missing --add-opens or non-mac peer: client properties stay the path.
    }
}
