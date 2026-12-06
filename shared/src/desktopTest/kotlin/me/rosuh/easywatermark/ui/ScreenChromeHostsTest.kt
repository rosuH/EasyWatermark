package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR-0042-D3 / D4 source guards for what host unit tests cannot reach: the process-wide dark
 * locks stay removed, each host hands its system chrome to the root theme, every screen entry
 * declares its colour mode, and (D3 as amended) every product screen declares Dark.
 */
class ScreenChromeHostsTest {

    @Test
    fun ios_hasNoProcessWideColorScheme_andTheRootSetsTheWindowAppearance() {
        val app = readFirst("iosApp/iosApp/iOSApp.swift")
        val content = readFirst("iosApp/iosApp/ContentView.swift")
        assertFalse(app.contains(".preferredColorScheme("), "iOSApp must not pin a colour scheme")
        assertFalse(content.contains(".preferredColorScheme("), "ContentView must not pin one")
        val host = readFirst(
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt",
        )
        assertTrue(host.contains("chromeHost = rememberIosWindowChromeHost()"))
        assertTrue(host.contains("systemIsDark = rememberIosSystemIsDark()"))
        val chrome = readFirst(
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosSystemChrome.kt",
        )
        assertTrue(
            chrome.contains("window.overrideUserInterfaceStyle = style"),
            "the window (not only the Compose controller) carries the appearance, so SwiftUI " +
                "sheets and window-root presentations follow it",
        )
        assertTrue(chrome.contains("UIUserInterfaceStyleUnspecified"), "FollowSystem still leaves it (machinery kept)")
    }

    @Test
    fun desktop_doesNotForceDarkAqua_andTheWindowFollowsTheTopScreen() {
        val chrome = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindowChrome.kt",
        )
        val main = readFirst("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/Main.kt")
        val window = readFirst(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        )
        assertFalse(
            chrome.contains("System.setProperty(\"apple.awt.application.appearance\""),
            "the process appearance stays on the system setting",
        )
        assertFalse(main.contains("installDesktopProductAppearanceEarly"))
        assertTrue(chrome.contains("apple.awt.windowAppearance"))
        assertTrue(chrome.contains("class DesktopWindowChromeHost"))
        assertTrue(window.contains("chromeHost = remember(window) { DesktopWindowChromeHost(window) }"))
        assertTrue(
            window.contains("drawRect(chromeController.top.stage)"),
            "the window-root fill (title band) follows the screen on top",
        )
    }

    @Test
    fun android_barsFollowTheTopScreen_notTheRootTheme() {
        val activity = readFirst("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val theme = readFirst("app/src/main/java/me/rosuh/easywatermark/ui/Theme.kt")
        assertFalse(
            activity.contains("colorScheme.surface.luminance") ||
                activity.contains("surfaceColor.luminance()"),
            "bar icons must not be derived once from the root theme",
        )
        assertFalse(activity.contains("enableEdgeToEdge("), "only ActivitySystemBars styles the bars")
        assertTrue(
            Regex("""chromeHost = remember \{ ActivitySystemBars\(this@MainActivity\) \}""")
                .findAll(activity).count() == 2,
            "product root and recovery mode both hand their bars to the chrome controller",
        )
        assertTrue(theme.contains("class ActivitySystemBars"))
        assertTrue(theme.contains("enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)"))
    }

    @Test
    fun everyScreenEntry_declaresItsMode() {
        val entries = listOf(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/LaunchScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/AboutScreenShell.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/OpenSourceScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/RecoveryScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/GalleryDialogShell.kt",
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt",
        )
        for (path in entries) {
            assertTrue(readFirst(path).contains("EwmScreenTheme("), "$path wraps its screen")
        }
    }

    @Test
    fun everyProductScreen_declaresDark_noneFollowsTheSystem() {
        val fixedDark = listOf(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/LaunchScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/AboutScreenShell.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/OpenSourceScreen.kt",
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/RecoveryScreen.kt",
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt",
            "app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt",
        )
        for (path in fixedDark) {
            val source = readFirst(path)
            assertTrue(source.contains("EwmScreenTheme(EwmColorMode.Dark)"), "$path declares Dark")
            assertFalse(source.contains("EwmColorMode.FollowSystem"), "$path never follows the system")
        }
        // The gallery takes its mode from the host: Android passes Dark from both entries.
        val activity = readFirst("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val gallery = activity.substringAfter("GalleryDialog(").substringBefore("loading =")
        assertTrue(gallery.contains("colorMode = EwmColorMode.Dark"), "the in-app gallery is Dark")
        val shell = readFirst("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/GalleryDialogShell.kt")
        assertTrue(shell.contains("colorMode: EwmColorMode = EwmColorMode.Dark"), "the shell defaults to Dark")
    }

    private fun readFirst(vararg paths: String): String {
        val cwd = File("").absoluteFile
        val candidates = paths.flatMap { path ->
            listOf(File(path), File(cwd, path), File(cwd.parentFile, path))
        }
        return candidates.first { it.isFile }.readText()
    }
}
