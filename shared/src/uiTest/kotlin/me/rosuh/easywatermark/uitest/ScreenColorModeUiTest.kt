package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.SystemChromeController
import me.rosuh.easywatermark.ui.theme.SystemChromeHost

/**
 * ADR-0042-D3 / D4 in a real composition: per-screen colour modes against an overridden system
 * appearance, the chrome controller following the screen on top through the product shell, no
 * transition colour in a dark↔light swap, and every product screen staying dark under a light
 * system (ADR-0042-D3 as amended: no product screen follows the system any more).
 *
 * The mechanism tests use synthetic [GroundPage]s on the shell's routes, one of them a
 * FollowSystem page, because no product screen declares FollowSystem; the machinery stays so a
 * screen can follow the system again by changing its declared mode.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenColorModeUiTest {

    private val lightStage = EwmLightColors.stage
    private val darkStage = EwmDarkColors.stage

    /** A page that is nothing but its own ground, in the given mode. */
    @Composable
    private fun GroundPage(mode: EwmColorMode) {
        EwmScreenTheme(mode) {
            Box(Modifier.fillMaxSize().background(EwmTheme.colors.stage))
        }
    }

    @Test
    fun followSystemScreen_resolvesAgainstTheOverriddenSystem() = runComposeUiTest {
        var systemIsDark by mutableStateOf(false)
        setContent {
            AppTheme(systemIsDark = systemIsDark) {
                Box(Modifier.size(40.dp).testTag("follow")) { GroundPage(EwmColorMode.FollowSystem) }
            }
        }
        waitForIdle()
        assertTrue(centrePixel("follow").near(lightStage), "light system: the light set")
        systemIsDark = true
        waitForIdle()
        assertTrue(centrePixel("follow").near(darkStage), "switches with the system, no animation")
    }

    @Test
    fun darkScreen_ignoresALightSystem() = runComposeUiTest {
        setContent {
            AppTheme(systemIsDark = false) {
                Box(Modifier.size(40.dp).testTag("dark")) { GroundPage(EwmColorMode.Dark) }
            }
        }
        waitForIdle()
        assertTrue(centrePixel("dark").near(darkStage), "Dark ignores the light system")
    }

    @Test
    fun chrome_followsTheScreenOnTopThroughTheShell() = runComposeUiTest {
        val controller = SystemChromeController()
        val applied = mutableListOf<ScreenChrome>()
        val host = SystemChromeHost { applied += it }
        var route by mutableStateOf(ProductShellNav.Route.Launch)
        var aboutReturn by mutableStateOf(ProductShellNav.Route.Launch)
        setContent {
            ProvideMotionPolicy(MotionPolicy.Off) {
                AppTheme(systemIsDark = false, chromeController = controller, chromeHost = host) {
                    Box(Modifier.size(120.dp, 80.dp)) {
                        ProductShellHost(
                            route = route,
                            aboutReturn = aboutReturn,
                            playProcessFirstReveal = false,
                        ) { page ->
                            when (page) {
                                ProductShellNav.Route.Launch -> GroundPage(EwmColorMode.FollowSystem)
                                ProductShellNav.Route.Editor -> GroundPage(EwmColorMode.Dark)
                                ProductShellNav.Route.About -> GroundPage(EwmColorMode.FollowSystem)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertFalse(controller.top.isDark, "the FollowSystem page on the Launch route is light")
        assertEquals(controller.top, applied.last())

        route = ProductShellNav.Route.Editor
        waitForIdle()
        assertTrue(controller.top.isDark, "the Dark page on the editor route is dark")
        assertEquals(1, controller.size, "the outgoing page left after the swap")
        assertEquals(controller.top, applied.last())

        aboutReturn = ProductShellNav.Route.Editor
        route = ProductShellNav.Route.About
        waitForIdle()
        assertFalse(controller.top.isDark, "the FollowSystem page on the About route is on top")
        assertEquals(2, controller.size, "the editor route stays composed under About")
        assertEquals(controller.top, applied.last())

        route = ProductShellNav.Route.Editor
        waitForIdle()
        assertTrue(controller.top.isDark, "About left: the editor route is on top again")
        assertEquals(1, controller.size)
        assertEquals(controller.top, applied.last())

        route = ProductShellNav.Route.Launch
        waitForIdle()
        assertFalse(controller.top.isDark, "the Launch route re-entered later than the editor")
        assertEquals(controller.top, applied.last())
    }

    @Test
    fun lightToDarkSwap_showsOnlyThePagesGroundsMidTransition() = runComposeUiTest {
        swapShowsOnlyTwoGrounds(from = ProductShellNav.Route.Launch, to = ProductShellNav.Route.Editor)
    }

    @Test
    fun darkToLightSwap_showsOnlyThePagesGroundsMidTransition() = runComposeUiTest {
        swapShowsOnlyTwoGrounds(from = ProductShellNav.Route.Editor, to = ProductShellNav.Route.Launch)
    }

    /**
     * A synthetic light page (system light, FollowSystem) on the Launch route and a dark one on
     * the editor route: halfway through the swap every pixel is one of the two grounds, and both
     * are on screen (guide 01: no transition colour). A whole-page cross-fade would paint a grey
     * between them. (The product's Launch is dark, so its real swap has one ground only.)
     */
    private fun ComposeUiTest.swapShowsOnlyTwoGrounds(
        from: ProductShellNav.Route,
        to: ProductShellNav.Route,
    ) {
        var route by mutableStateOf(from)
        setContent {
            ProvideMotionPolicy(MotionPolicy.Full) {
                AppTheme(systemIsDark = false) {
                    Box(Modifier.size(120.dp, 80.dp).testTag("shell")) {
                        ProductShellHost(route = route, playProcessFirstReveal = false) { page ->
                            when (page) {
                                ProductShellNav.Route.Launch -> GroundPage(EwmColorMode.FollowSystem)
                                ProductShellNav.Route.Editor -> GroundPage(EwmColorMode.Dark)
                                ProductShellNav.Route.About -> Unit
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        route = to
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy((EwmTheme.motion.durView / 2).toLong())

        val pixels = onNodeWithTag("shell").captureToImage().toPixelMap()
        var light = 0
        var dark = 0
        val strays = mutableListOf<String>()
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val c = pixels[x, y]
                when {
                    c.near(lightStage) -> light++
                    c.near(darkStage) -> dark++
                    strays.size < 5 -> strays += "($x,$y)=$c"
                }
            }
        }
        mainClock.autoAdvance = true
        assertTrue(strays.isEmpty(), "transition colour at $strays")
        assertTrue(light > 0 && dark > 0, "mid-swap shows both pages (light=$light dark=$dark)")
    }

    @Test
    fun everyProductScreen_isDarkUnderALightSystem() = runComposeUiTest {
        L1Live.activeTest = "everyProductScreen_isDarkUnderALightSystem"
        val session = L1Session()
        val controller = SystemChromeController()
        setContent { L1ProductTree(session, systemIsDark = false, chromeController = controller) }

        awaitTag("sharedComposeLaunchScreen")
        // ADR-0042-D3 as amended: Launch is dark whatever the system setting.
        assertReportedDark(controller, "Launch")
        assertTrue(cornerPixel("sharedComposeLaunchScreen").near(darkStage), "Launch ground")

        // Launch → About under a light system: no colour change, both dark.
        session.aboutReturn = ProductShellNav.Route.Launch
        session.route = ProductShellNav.Route.About
        waitForIdle()
        assertReportedDark(controller, "About over Launch")
        session.showOpenSource = true
        waitForIdle()
        assertReportedDark(controller, "Open source over Launch")
        session.showOpenSource = false
        session.route = ProductShellNav.Route.Launch
        waitForIdle()
        assertReportedDark(controller, "Launch again")

        // Launch → editor: dark to dark.
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).performClick()
        awaitTag("sharedComposeEditorScreen")
        assertReportedDark(controller, "Editor")

        session.aboutReturn = ProductShellNav.Route.Editor
        session.route = ProductShellNav.Route.About
        waitForIdle()
        assertReportedDark(controller, "About over the editor")
        assertTrue(controller.size >= 2, "About is reported over the editor")

        session.showOpenSource = true
        waitForIdle()
        assertReportedDark(controller, "Open source")
        session.showOpenSource = false
        session.route = ProductShellNav.Route.Editor
        waitForIdle()

        session.showGallery = true
        waitForIdle()
        assertReportedDark(controller, "Gallery from the editor")
        session.showGallery = false
        waitForIdle()

        session.showRecovery = true
        waitForIdle()
        assertReportedDark(controller, "Recovery")
        assertTrue(cornerPixel("sharedComposeRecoveryScreen").near(EwmDarkColors.surface), "Recovery ground")
        session.showRecovery = false
        waitForIdle()

        session.showLibraryReadUpsell = true
        waitForIdle()
        assertReportedDark(controller, "Faster-preview explanation")
        session.showLibraryReadUpsell = false
        waitForIdle()
        assertReportedDark(controller, "Editor again once the explanation has left")
    }

    @Test
    fun gallery_fromLaunch_isDarkUnderALightSystem() = runComposeUiTest {
        L1Live.activeTest = "gallery_fromLaunch_isDarkUnderALightSystem"
        val session = L1Session()
        val controller = SystemChromeController()
        setContent { L1ProductTree(session, systemIsDark = false, chromeController = controller) }
        awaitTag("sharedComposeLaunchScreen")
        session.showGallery = true
        waitForIdle()
        assertReportedDark(controller, "Gallery from Launch")
        assertTrue(cornerPixel("sharedComposeGalleryDialog").near(EwmDarkColors.surface), "Gallery ground")
    }

    private fun assertReportedDark(controller: SystemChromeController, screen: String) {
        assertTrue(controller.size > 0, "$screen reports to the chrome controller")
        assertTrue(controller.top.isDark, "$screen resolves the dark set")
        assertEquals(darkStage, controller.top.stage, "$screen ground")
        assertEquals(EwmColorMode.Dark, controller.top.mode, "$screen declares Dark")
    }

    private fun ComposeUiTest.awaitTag(tag: String) {
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun ComposeUiTest.centrePixel(tag: String): Color {
        val map = onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap()
        return map[map.width / 2, map.height / 2]
    }

    private fun ComposeUiTest.cornerPixel(tag: String): Color =
        onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap()[2, 2]

    private fun Color.near(other: Color): Boolean =
        abs(red - other.red) <= TOLERANCE &&
            abs(green - other.green) <= TOLERANCE &&
            abs(blue - other.blue) <= TOLERANCE

    private fun assertFalse(value: Boolean, message: String) = assertTrue(!value, message)

    private companion object {
        /** One 8-bit step either way: capture and sRGB round-trips. */
        const val TOLERANCE = 1.5f / 255f
    }
}
