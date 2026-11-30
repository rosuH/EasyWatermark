package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Structural contracts for the four restrained-motion seams.
 * Source-level: no device, no screenshot.
 */
class RestrainedMotionSeamsTest {

    @Test
    fun dialog_usesFadeScaleAndWaitsExit() {
        val src = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/compose/EwmContentDialog.kt",
        )
        assertTrue(src.contains("fadeIn"), "dialog enter must fade")
        assertTrue(src.contains("scaleIn"), "dialog enter must scale")
        assertTrue(src.contains("fadeOut") && src.contains("scaleOut"), "dialog exit must be symmetric")
        assertTrue(src.contains("contentEnterScale") || src.contains("0.97"), "scale floor 0.97")
        assertTrue(src.contains("shellShortMs"), "dialog duration is shellShortMs")
        assertTrue(src.contains("motionDurationMs"), "dialog honors MotionPolicy")
        assertTrue(src.contains("FastOutSlowInEasing"), "existing easing, not a new curve")
        assertTrue(src.contains("delay("), "dismiss must wait exit before dispose")
        assertTrue(src.contains("closeRequest"), "in-content Done must share the exit path")
    }

    @Test
    fun openSource_sharedOverlayOnThreeHosts() {
        val overlay = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/about/OpenSourceOverlayHost.kt",
        )
        val android = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val desktop = read(
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        )
        val ios = read(
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt",
        )
        val shell = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/ProductShellHost.kt",
        )
        assertTrue(overlay.contains("OpenSourceOverlayHost"), "shared host exists")
        // ADR-0044-D1: the licences page moves by the one page transition, About under it too.
        assertTrue(overlay.contains("EwmPageMotion") && overlay.contains("placement.spec"), "page transition")
        assertTrue(overlay.contains("visible = visible"), "keep composed so exit can play")
        assertTrue(android.contains("OpenSourceOverlayHost("))
        assertTrue(desktop.contains("OpenSourceOverlayHost("))
        assertTrue(ios.contains("OpenSourceOverlayHost("))
        assertFalse(
            Regex("""if\s*\(\s*showOpenSource\s*\)\s*\{[\s\S]*OpenSourceScreen\(""").containsMatchIn(android),
            "Android must not hard-cut OpenSourceScreen",
        )
        assertFalse(
            Regex("""if\s*\(\s*showOpenSource\s*\)\s*\{[\s\S]*OpenSourceScreen\(""").containsMatchIn(desktop),
            "Desktop must not hard-cut OpenSourceScreen",
        )
        assertFalse(
            Regex("""if\s*\(\s*showOpenSource\s*\)\s*\{[\s\S]*OpenSourceScreen\(""").containsMatchIn(ios),
            "iOS must not hard-cut OpenSourceScreen",
        )
        assertTrue(shell.contains("aboutUnderLicences"), "About under the licences page leaves as a page does")
        for (src in listOf(shell, overlay)) {
            assertFalse(
                src.contains("UnderCoveredScale") || src.contains("0.75f") || src.contains("shellMediumMs"),
                "no About 0.75 / 0.5 cover, no 340 ms family (ADR-0044-D1)",
            )
        }
    }

    @Test
    fun editorTopBar_pressedAlphaKeepsTestTags() {
        val src = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/EditorTopBar.kt",
        )
        assertTrue(src.contains("collectIsPressedAsState"))
        assertTrue(src.contains("0.45f") || src.contains("PressedIconAlpha"))
        assertTrue(src.contains("sharedComposeAddMoreButton"))
        assertTrue(src.contains("sharedComposeSaveButton"))
        assertFalse(src.contains("hover"), "no hover scale")
    }

    @Test
    fun coldLaunch_oneshotInProductShellHost() {
        val host = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/ProductShellHost.kt",
        )
        val gate = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/ColdLaunchReveal.kt",
        )
        val launch = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/LaunchScreen.kt",
        )
        val androidHost = read(
            "app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt",
        )
        assertTrue(gate.contains("shouldPlay"))
        assertTrue(gate.contains("observeFirstBase"))
        assertFalse(gate.contains("requestHostHold"))
        assertFalse(gate.contains("releaseHostHold"))
        assertFalse(gate.contains("isHostHoldActive"))
        assertTrue(host.contains("ColdLaunchReveal.observeFirstBase"))
        assertTrue(host.contains("playProcessFirstReveal"))
        assertTrue(host.contains("PopScale"), "iOS / Desktop reveal grows from 0.97")
        assertTrue(host.contains("motionAllowsTravel(motionPolicy)"), "Reduced keeps the fade alone (ADR-0044-D2)")
        assertTrue(host.contains("coldLayerActive"))
        assertTrue(androidHost.contains("playProcessFirstReveal = false"))
        assertFalse(androidHost.contains("installSplashScreen"))
        assertFalse(
            launch.contains("ColdLaunchReveal") || launch.contains("contentEnterScale"),
            "do not one-shot cold reveal on LaunchScreen first composition",
        )
    }

    private fun resolveRepoFile(relative: String): File {
        val cwd = File(System.getProperty("user.dir")!!)
        val candidates = listOf(
            File(cwd, relative),
            File(cwd.parentFile, relative),
            File(cwd, "../$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from user.dir=$cwd")
    }

    private fun read(path: String): String = resolveRepoFile(path).readText()
}
