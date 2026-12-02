package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Desktop macOS title bar is transparent + fullWindowContent. Launch / About fills
 * must paint under the traffic lights; About's toolbar shares the title band and gives
 * way to the lights at its start. Client properties must be set in SwingWindow
 * init — after the window is displayable they are ignored (opaque black title bar).
 */
class DesktopAboutTitleBarChromeTest {

    @Test
    fun mac_title_bar_installed_in_swing_window_init() {
        val window = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        )
        val chrome = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindowChrome.kt",
        )
        assertTrue(
            window.contains("SwingWindow("),
            "must use SwingWindow so chrome can be installed before the window is displayable",
        )
        assertTrue(
            window.contains("init = {"),
            "mac title-bar client properties must be set in SwingWindow init",
        )
        val initAt = window.indexOf("init = {")
        val applyAt = window.indexOf("applyProductWindowChrome", initAt)
        assertTrue(
            initAt >= 0 && applyAt > initAt && applyAt < initAt + 240,
            "SwingWindow init must call applyProductWindowChrome before first show",
        )
        assertTrue(
            chrome.contains("apple.awt.fullWindowContent") &&
                chrome.contains("apple.awt.transparentTitleBar"),
            "macOS chrome must request fullWindowContent + transparent title bar",
        )
        assertTrue(
            chrome.contains("fun realizeMacTitleBarAfterShown") &&
                chrome.contains("setStyleBits"),
            "after first show must nudge the frame and push NSWindow style bits",
        )
        assertTrue(
            window.contains("realizeMacTitleBarAfterShown"),
            "Desktop window must realize mac title-bar chrome after first show",
        )
    }

    @Test
    fun launch_paints_under_title_bar_no_root_inset() {
        val window = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        )
        val launchBlock = window.substringAfter("ProductShellNav.Route.Launch").substringBefore(
            "ProductShellNav.Route.About",
        )
        assertFalse(
            launchBlock.contains("macFullWindowContentInsets()"),
            "Launch root must not use macFullWindowContentInsets — that leaves a dark title band",
        )
        assertTrue(
            launchBlock.contains("LaunchScreen("),
            "Launch route must still host LaunchScreen",
        )
    }

    @Test
    fun about_toolbar_shares_the_title_band_after_the_traffic_lights() {
        // AboutDesktop: on macOS the page toolbar and the title bar are one row; the toolbar's start
        // gives way to the traffic lights (startInset from the window), nothing is inset from the top.
        val window = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        )
        val about = readFirst(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/AboutScreenShell.kt",
        )
        val page = readFirst(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/AboutPage.kt",
        )
        val buttons = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopMacWindowButtons.kt",
        )
        val aboutBlock = window.substringAfter("ProductShellNav.Route.About -> {").substringBefore(
            "ProductShellNav.Route.Editor -> {",
        )
        assertTrue(
            aboutBlock.contains("topBarStartInset = macBand.toolbarStart"),
            "Desktop About must give the toolbar the traffic-light room",
        )
        assertTrue(
            buttons.contains("mac: Boolean = isMacOs()") &&
                buttons.contains("if (mac) MacTitleBand.Default else MacTitleBand.None"),
            "the traffic-light room is macOS only (Windows / Linux keep a system title bar)",
        )
        assertFalse(
            aboutBlock.contains("macFullWindowContentInsets()") || aboutBlock.contains("macTitleBarContentPadding()"),
            "About must not inset from the top: the toolbar is the title band",
        )
        assertTrue(
            about.contains("topBarStartInset = topBarStartInset") &&
                page.contains("startInset = topBarStartInset"),
            "AboutScreen must hand the start inset to its TopBar",
        )
        val licencesCall = window.substringAfter("OpenSourceOverlayHost(").substringBefore(")\n")
        assertTrue(
            licencesCall.contains("topBarStartInset = macBand.toolbarStart"),
            "the licences page over About keeps the same toolbar position",
        )
        // The window chrome no longer changes per route (no photo theme, ADR-0027-A1); the
        // constant `stage` fill is pinned by NativeLaunchFillTest.
    }

    private fun readFirst(vararg paths: String): String {
        val cwd = File("").absoluteFile
        val candidates = paths.flatMap { path ->
            listOf(File(path), File(cwd, path), File(cwd.parentFile, path))
        }
        return candidates.first { it.isFile }.readText()
    }
}
