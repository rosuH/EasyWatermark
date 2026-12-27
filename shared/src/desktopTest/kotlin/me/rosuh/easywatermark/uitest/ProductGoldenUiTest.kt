package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.takahirom.roborazzi.captureRoboImage
import kotlin.test.Test
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool

/**
 * Roborazzi goldens for the main product surfaces, driven through the same in-memory tree as the
 * L1 cases ([L1ProductTree]): light system appearance, motion off, density 1, the window exactly
 * the composed size, a solid fixture photo. Desktop only (uiTest is also compiled for iOS, which
 * has no Roborazzi). Goldens: `shared/src/desktopTest/roborazzi/`, recorded on macOS 27; fonts are the
 * host's system default (ADR-0025) and their edges differ between macOS major versions, so another
 * OS needs its own goldens. When re-recording on another major version, change `GOLDEN_MACOS` in
 * `e2e/verify.py`: the gate compares them only on that version.
 *
 * Record: `:shared:recordRoborazziDesktop`. Compare: `:shared:verifyRoborazziDesktop --rerun`.
 * A golden proves the pixels did not move; the behaviour of each surface is asserted in
 * [L1ProductUiTest].
 */
@OptIn(ExperimentalTestApi::class)
class ProductGoldenUiTest {

    @Test
    fun launch_phone() = golden(PhoneW, PhoneH, L1Session()) {
        waitForTag("sharedComposeLaunchScreen")
    }

    @Test
    fun about_phone() = golden(PhoneW, PhoneH, L1Session().apply {
        aboutReturn = ProductShellNav.Route.Launch
        route = ProductShellNav.Route.About
    }) {
        waitForTag("aboutBack")
    }

    @Test
    fun editor_phone() = golden(PhoneW, PhoneH, L1Session().apply { seamFeedImage() }) {
        waitForEditor()
    }

    @Test
    fun editor_phone_colorTool() = golden(PhoneW, PhoneH, L1Session().apply { seamFeedImage() }) {
        waitForEditor()
        onNodeWithTag(EditorTestTags.tool(EditorTool.Color), useUnmergedTree = true).performClick()
        waitForTag(EditorTestTags.panel(EditorTool.Color))
    }

    /** At the 800 dp floor the editor is the dual-pane inspector shell (ADR-0026). */
    @Test
    fun editor_dualPane() = golden(L1ExpandedWidthDp, L1ExpandedHeightDp, L1Session().apply { seamFeedImage() }) {
        waitForEditor()
        waitForTag("editorLayoutExpanded")
    }

    @Test
    fun exportSheet_ready() = golden(PhoneW, PhoneH, L1Session().apply { seamFeedImage() }) {
        waitForEditor()
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportPrimary")
    }

    @Test
    fun exportSheet_done() = golden(PhoneW, PhoneH, L1Session().apply { seamFeedImage() }) { session ->
        waitForEditor()
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportPrimary")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { session.exportRecovery.isAllSuccess }
        waitForTag("sharedComposeExportOpenGallery")
    }

    private fun golden(
        widthDp: Float,
        heightDp: Float,
        session: L1Session,
        settle: ComposeUiTest.(L1Session) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(widthDp, heightDp), density = Density(1f)) {
        setContent {
            L1ProductTree(session, Modifier.size(widthDp.dp, heightDp.dp), systemIsDark = false)
        }
        settle(session)
        waitForIdle()
        // A sheet is its own layer (a second root); capture the topmost one.
        onAllNodes(isRoot()).onLast().captureRoboImage()
    }

    private fun ComposeUiTest.waitForEditor() {
        waitForTag("sharedComposeEditorScreen")
        waitForTag("sharedComposeWatermarkPreview")
    }

    private fun ComposeUiTest.waitForTag(tag: String) = waitUntil(timeoutMillis = 5_000) {
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        val PhoneW = L1CompactWidthDp
        val PhoneH = L1CompactHeightDp
    }
}
