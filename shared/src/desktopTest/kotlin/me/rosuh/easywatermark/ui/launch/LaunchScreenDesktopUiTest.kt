package me.rosuh.easywatermark.ui.launch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.ui.LaunchScreen
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import me.rosuh.easywatermark.ui.theme.SystemChromeController

/**
 * Launch on the component layer (design system v21: LaunchPhone, LaunchTablet, LaunchDesktop,
 * LaunchDesktopDrop; ADR-0045, ADR-0042-D3 as amended): tags kept, the layout per window, the
 * Desktop drop copy, always dark whatever the system setting, the backdrop only once the saved
 * watermark is in.
 */
@OptIn(ExperimentalTestApi::class)
class LaunchScreenDesktopUiTest {

    @Composable
    private fun Host(
        width: Dp,
        height: Dp,
        systemIsDark: Boolean = true,
        density: EwmDensity = EwmDensity.Touch,
        watermark: WaterMark? = null,
        dropTarget: Boolean = false,
        dragOver: Boolean = false,
        obscured: Boolean = false,
        topBarTopInset: Dp = 0.dp,
        onPick: () -> Unit = {},
        onAbout: () -> Unit = {},
        chromeController: SystemChromeController = remember { SystemChromeController() },
    ) {
        ProvideMotionPolicy(MotionPolicy.Off) {
            AppTheme(density = density, systemIsDark = systemIsDark, chromeController = chromeController) {
                Box(Modifier.size(width, height).testTag("host")) {
                    LaunchScreen(
                        onPickImage = onPick,
                        onGoAbout = onAbout,
                        watermark = watermark,
                        dropTarget = dropTarget,
                        dragOver = dragOver,
                        obscured = obscured,
                        topBarTopInset = topBarTopInset,
                    )
                }
            }
        }
    }

    @Test
    fun phone_keepsItsTags_andBothActionsFire() = runDesktopComposeUiTest(390, 844) {
        var picks = 0
        var abouts = 0
        setContent { Host(390.dp, 844.dp, onPick = { picks++ }, onAbout = { abouts++ }) }
        onNodeWithTag("sharedComposeLaunchScreen", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Easy Watermark").assertIsDisplayed()
        onNodeWithText("Easy Watermark").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).performClick()
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        assertEquals(1, picks)
        assertEquals(1, abouts)
        // The thumb zone: full width inside the 16 gutters, a step above the bottom.
        val button = onNodeWithTag("launchPickImageButton", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val root = onNodeWithTag("host").fetchSemanticsNode().boundsInRoot
        val d = density.density
        assertEquals(16f, (button.left - root.left) / d, 1f)
        assertEquals(16f, (root.right - button.right) / d, 1f)
        assertEquals(24f, (root.bottom - button.bottom) / d, 1f)
        // About at the end of the bar row.
        val about = onNodeWithTag("launchAboutButton", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(about.right > root.right - 60f * d && about.top < root.top + 60f * d, "About at the top end")
    }

    @Test
    fun mediumTallWindow_capsTheButtonAtTheDockWidth() = runDesktopComposeUiTest(744, 1133) {
        setContent { Host(744.dp, 1133.dp) }
        val button = onNodeWithTag("launchPickImageButton", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(EwmSize.Default.dockMax.value, button.width / density.density, 1f)
    }

    @Test
    fun tablet_dropAreaKeepsTheAppName() = runDesktopComposeUiTest(834, 1194) {
        setContent { Host(834.dp, 1194.dp) }
        onNodeWithText("Easy Watermark").assertIsDisplayed()
        // Centred in the window, not in the thumb zone.
        val button = onNodeWithTag("launchPickImageButton", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val d = density.density
        assertTrue(button.bottom / d < 1194f / 2f + 200f, "button sits under the centred Lockup")
        assertTrue(button.width / d < 400f, "not stretched to the window")
    }

    @Test
    fun desktop_dropAreaSaysDropImages() = runDesktopComposeUiTest(1280, 800) {
        setContent { Host(1280.dp, 800.dp, density = EwmDensity.Pointer, dropTarget = true) }
        onNodeWithText("Drop images into the window").assertIsDisplayed()
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).assertIsDisplayed()
    }

    /** macOS: About comes down to the window controls' line; the drop area stays in the window's middle. */
    @Test
    fun desktop_topBarInsetLowersAbout_andKeepsTheContentCentred() = runDesktopComposeUiTest(1280, 800) {
        var inset by mutableStateOf(0.dp)
        setContent { Host(1280.dp, 800.dp, density = EwmDensity.Pointer, dropTarget = true, topBarTopInset = inset) }
        fun bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        waitForIdle()
        val about = bounds("launchAboutButton")
        val pick = bounds("launchPickImageButton")
        inset = 2.dp
        waitForIdle()
        val d = density.density
        assertEquals(2f, (bounds("launchAboutButton").center.y - about.center.y) / d, 0.5f)
        assertEquals(pick.center.y, bounds("launchPickImageButton").center.y, d, "still centred")
    }

    @Test
    fun isDark_underALightOrADarkSystem() = runDesktopComposeUiTest(390, 844) {
        var dark by mutableStateOf(false)
        setContent { Host(390.dp, 844.dp, systemIsDark = dark) }
        waitForIdle()
        assertTrue(pixel(4, 4).near(EwmDarkColors.stage), "light system: still the dark stage")
        dark = true
        waitForIdle()
        assertTrue(pixel(4, 4).near(EwmDarkColors.stage), "dark system: dark stage")
    }

    @Test
    fun underALightSystem_resolvesTheDarkSet_andReportsDarkChrome() = runDesktopComposeUiTest(390, 844) {
        // ADR-0042-D3 as amended: Launch declares Dark; the system setting does not reach it.
        val controller = SystemChromeController()
        setContent { Host(390.dp, 844.dp, systemIsDark = false, chromeController = controller) }
        waitForIdle()
        assertEquals(1, controller.size, "Launch reports to the chrome controller")
        assertEquals(EwmColorMode.Dark, controller.top.mode, "Launch declares Dark")
        assertTrue(controller.top.isDark, "dark chrome: light system-bar icons, dark window appearance")
        assertEquals(EwmDarkColors.stage, controller.top.stage, "the window fill and title band are the dark stage")
        assertTrue(pixel(4, 4).near(EwmDarkColors.stage), "Launch paints the dark stage")
    }

    @Test
    fun dragOver_paintsTheHoverGroundAndTheRingAtTheEdge() = runDesktopComposeUiTest(1280, 800) {
        setContent { Host(1280.dp, 800.dp, systemIsDark = true, density = EwmDensity.Pointer, dropTarget = true, dragOver = true) }
        waitForIdle()
        assertTrue(pixel(40, 300).near(EwmDarkColors.hover), "hover ground")
        assertTrue(pixel(0, 300).near(EwmDarkColors.focus), "focus ring inside the window's edge")
    }

    @Test
    fun backdrop_appearsOnlyOnceTheSavedWatermarkIsIn() = runDesktopComposeUiTest(390, 844) {
        var saved by mutableStateOf<WaterMark?>(null)
        setContent { Host(390.dp, 844.dp, systemIsDark = true, watermark = saved) }
        waitForIdle()
        val before = offStagePixels()
        saved = WaterMark.default.copy(text = "rosu original", textColor = 0xFFFFB800.toInt())
        waitUntil(timeoutMillis = 5_000) { offStagePixels() > before + 500 }
    }

    @Test
    fun backdrop_waitsWhileAHostOverlayCoversLaunch() = runDesktopComposeUiTest(390, 844) {
        var covered by mutableStateOf(true)
        val saved = WaterMark.default.copy(text = "rosu original", textColor = 0xFFFFB800.toInt())
        setContent { Host(390.dp, 844.dp, systemIsDark = true, watermark = saved, obscured = covered) }
        waitForIdle()
        val base = offStagePixels()
        Thread.sleep(1_000)
        waitForIdle()
        assertTrue(offStagePixels() < base + 500, "nothing prepared or revealed behind the overlay")
        covered = false
        waitUntil(timeoutMillis = 5_000) { offStagePixels() > base + 500 }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.pixel(x: Int, y: Int): Color =
        onNodeWithTag("host").captureToImage().toPixelMap()[x, y]

    /** Pixels in the top half of the window (above the Lockup) that are not the dark stage. */
    private fun androidx.compose.ui.test.ComposeUiTest.offStagePixels(): Int {
        val map = onNodeWithTag("host").captureToImage().toPixelMap()
        var n = 0
        for (y in map.height / 10 until map.height * 2 / 5) {
            for (x in 0 until map.width) if (!map[x, y].near(EwmDarkColors.stage)) n++
        }
        return n
    }

    private fun Color.near(other: Color): Boolean =
        abs(red - other.red) <= 1.5f / 255f && abs(green - other.green) <= 1.5f / 255f && abs(blue - other.blue) <= 1.5f / 255f
}
