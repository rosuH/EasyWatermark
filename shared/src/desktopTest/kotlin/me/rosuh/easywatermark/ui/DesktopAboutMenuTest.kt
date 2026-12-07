package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR-0046-D5 (Desktop only; D4 is not signed, so the touch editors keep their About button):
 * About leaves the Desktop editor toolbar and lives in the application menu — the macOS app menu
 * through the AWT about handler, Help › About on Windows and Linux. Launch keeps its About button.
 */
class DesktopAboutMenuTest {

    @Test
    fun desktopEditor_hasNoAboutButton_touchEditorsKeepIt() {
        val window = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val topBar = read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/editor/EditorPhoneScreen.kt")
        assertTrue(window.contains("onGoAboutScreen = null"), "Desktop editor passes no About")
        assertTrue(
            topBar.contains("if (onGoAboutScreen != null)"),
            "the editor bar leaves About out when there is no handler",
        )
        val android = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val ios = read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt")
        assertFalse(android.contains("onGoAboutScreen = null"), "Android editor keeps About (D4 unsigned)")
        assertFalse(ios.contains("onGoAboutScreen = null"), "iOS editor keeps About (D4 unsigned)")
        val launchBlock = window.substringAfter("ProductShellNav.Route.Launch -> {").substringBefore("ProductShellNav.Route.About -> {")
        assertTrue(launchBlock.contains("onGoAbout"), "Launch keeps its About button")
    }

    @Test
    fun about_isInTheApplicationMenu() {
        val window = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val menu = window.substringAfter("MenuBar {").substringBefore("SideEffect {")
        assertTrue(
            Regex("""if \(!isMac\) \{\s*Menu\(stringResource\(Res\.string\.desktop_menu_help\)""").containsMatchIn(menu),
            "Windows / Linux: a Help menu",
        )
        assertTrue(
            menu.contains("Item(stringResource(Res.string.about_title_about), onClick = { openAboutFromMenu() })"),
            "Help › About opens About",
        )
        assertTrue(menu.contains("setAboutHandler { openAboutLatest.value() }"), "macOS: the app menu's About")
        assertTrue(menu.contains("Desktop.Action.APP_ABOUT"), "only where the platform supports it")
        assertTrue(menu.contains("setAboutHandler(null)"), "the process-wide handler goes with the window")
        val open = window.substringAfter("fun openAboutFromMenu()").substringBefore("\n    }\n")
        assertTrue(open.contains("LaunchScreenUiState.About -> showOpenSource = false"), "already on About: back to it")
        assertTrue(open.contains("LaunchScreenUiState.Editor") && open.contains("LaunchScreenUiState.Launch"))
    }

    private fun read(path: String): String {
        val cwd = File("").absoluteFile
        return listOf(File(path), File(cwd, path), File(cwd.parentFile, path)).first { it.isFile }.readText()
    }
}
