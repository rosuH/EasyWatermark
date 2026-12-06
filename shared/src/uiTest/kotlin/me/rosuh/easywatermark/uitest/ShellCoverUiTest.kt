package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * A covered page is out of the accessibility tree and takes no input, and comes back when the
 * cover leaves: Launch or the editor under About, About under Open source licences (device
 * acceptance, iOS VoiceOver reached "Choose images" behind About). The page underneath stays
 * composed throughout (docs/CONTEXT.md "Product shell About overlay").
 */
@OptIn(ExperimentalTestApi::class)
class ShellCoverUiTest {

    @Test
    fun launchUnderAbout_leavesTheTree_andComesBack() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        awaitTag("launchPickImageButton")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        awaitTag("aboutBack")
        waitForIdle()
        assertAbsent("launchPickImageButton")
        assertAbsent("launchAboutButton")
        assertAbsent("sharedComposeLaunchScreen")

        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(ProductShellNav.Route.Launch, session.route)
        awaitTag("launchPickImageButton")
        awaitTag("launchAboutButton")
    }

    @Test
    fun editorUnderAbout_leavesTheTree_andComesBack() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        awaitTag("sharedComposeSaveButton")
        session.aboutReturn = ProductShellNav.Route.Editor
        session.route = ProductShellNav.Route.About
        awaitTag("aboutBack")
        waitForIdle()
        assertAbsent("sharedComposeSaveButton")
        assertAbsent("sharedComposeEditorScreen")

        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(ProductShellNav.Route.Editor, session.route)
        awaitTag("sharedComposeSaveButton")
    }

    @Test
    fun aboutUnderLicences_leavesTheTree_andComesBack() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        awaitTag("launchAboutButton")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        awaitTag("aboutOpenSourceRow")
        session.showOpenSource = true
        awaitTag("openSourceBack")
        waitForIdle()
        assertAbsent("aboutOpenSourceRow")
        assertAbsent("aboutBack")
        assertAbsent("launchPickImageButton")

        onNodeWithTag("openSourceBack", useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(!session.showOpenSource)
        awaitTag("aboutOpenSourceRow")
        awaitTag("aboutBack")
        assertAbsent("launchPickImageButton")
    }

    /**
     * 6-R item 8: About leaving over a page with the same ground stays composed, and drawn, until its
     * exit has ended: mid-exit frames show it fading out over the page coming back, never the page
     * fading in from an empty frame.
     */
    @Test
    fun aboutStaysComposedThroughItsExit() = runSkikoComposeUiTest(size = Size(390f, 844f), density = Density(1f)) {
        var route by mutableStateOf(ProductShellNav.Route.Launch)
        val aboutColor = Color(0xFF00FF00)
        setContent {
            KitTestHost(KitTheme.DarkTouch, DpSize(390.dp, 844.dp), MotionPolicy.Full) {
                ProductShellHost(route = route, playProcessFirstReveal = false) { page ->
                    // No page reports a ground here: both count as the same ground.
                    val fill = if (page == ProductShellNav.Route.About) aboutColor else Color(0xFF0000FF)
                    Box(Modifier.fillMaxSize().background(fill).testTag("page-${page.name}"))
                }
            }
        }
        route = ProductShellNav.Route.About
        waitForIdle()
        onNodeWithTag("page-About").assertExists()
        mainClock.autoAdvance = false
        route = ProductShellNav.Route.Launch
        repeat(4) { mainClock.advanceTimeByFrame() }
        onNodeWithTag("page-About").assertExists()
        val mid = onRoot().captureToImage().toPixelMap()[195, 422]
        assertTrue(mid.green > 0.05f, "About still shows mid-exit (was $mid)")
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag("page-About").assertDoesNotExist()
        onNodeWithTag("page-Launch").assertExists()
    }

    // The merged tree is what accessibility services (TalkBack, VoiceOver) and agent tools read.
    private fun ComposeUiTest.awaitTag(tag: String) {
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun ComposeUiTest.assertAbsent(tag: String) {
        val found = onAllNodesWithTag(tag).fetchSemanticsNodes().size
        assertEquals(0, found, "'$tag' must be out of the accessibility tree while covered")
    }
}
