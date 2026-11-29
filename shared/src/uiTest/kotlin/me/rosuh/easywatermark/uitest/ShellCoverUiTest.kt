package me.rosuh.easywatermark.uitest

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.ProductShellNav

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
