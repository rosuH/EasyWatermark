@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.editor.EditorShortcutLabels
import me.rosuh.easywatermark.ui.editor.LocalStageSelectionSink
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.kit.content.EwmExportListItem
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * UI refresh 7B: the Desktop filmstrip's right-click Remove (EditorDesktopMenus), the Reset view
 * tooltip's accelerator, and the export row's Tooltip for a cut file name (ExportList).
 */
class EditorPhase7bUiTest {
    private val desktop = DpSize(1280.dp, 800.dp)
    private val photos = listOf(
        ImageInfoUi(MediaRef("/tmp/p7b-1.jpg"), width = 4000, height = 3000),
        ImageInfoUi(MediaRef("/tmp/p7b-2.jpg"), width = 3000, height = 4000),
    )

    private class Host {
        val shell = FontColorShell()
        val removed = mutableListOf<MediaRef>()
        var resetShortcut: String? = null
    }

    @Composable
    private fun Content(host: Host, images: List<ImageInfoUi>, size: DpSize) {
        EditorScreen(
            imageList = images,
            waterMark = host.shell.waterMark,
            selectedImage = images.last(),
            templates = emptyList(),
            preview = { modifier ->
                val sink = LocalStageSelectionSink.current
                SideEffect { host.resetShortcut = sink?.resetViewShortcut }
                Box(modifier.testTag("testPreview"))
            },
            thumbnail = { _, _, modifier -> Box(modifier) },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = null,
            onImageSelected = {},
            onConfigChange = host.shell::apply,
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = editorLayoutClass(size.width.value, size.height.value),
            fontPanelState = host.shell.fonts,
            onFontPanelEvent = host.shell::onFontEvent,
            shortcuts = EditorShortcutLabels(addImages = "⌘O", export = "⌘S", resetView = "⌘0", removePhoto = "Delete"),
            onRemovePhoto = { host.removed += it.uri },
        )
    }

    private fun run(images: List<ImageInfoUi>, theme: KitTheme = KitTheme.DarkPointer, size: DpSize = desktop, block: ComposeUiTest.(Host) -> Unit) =
        runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
            val host = Host()
            setContent { KitTestHost(theme, size, MotionPolicy.Off) { Content(host, images, size) } }
            waitForIdle()
            block(host)
        }

    private fun ComposeUiTest.cell(position: String) = onAllNodes(hasContentDescription(position))[0]

    @Test
    fun pointer_rightClickOnAPhoto_offersRemoveWithItsKey_andRemovesThatPhoto() = run(photos) { host ->
        // Photo 1 is not the current one: the Menu acts on the photo under the pointer.
        cell("Photo 1 of 2").performMouseInput { rightClick(center) }
        waitForIdle()
        onNodeWithText("Remove").assertExists()
        onNodeWithText("Delete").assertExists()
        onNodeWithText("Remove").performClick()
        waitForIdle()
        assertEquals(listOf(photos[0].uri), host.removed)
        onAllNodes(hasText("Remove")).assertCountEquals(0)
    }

    /**
     * A narrow Pointer window (the dock shell: an iPad in Split View with a trackpad, a narrow Desktop
     * window) offers the same right-click Remove. Runs on iOS too: the iOS test runtime delivers the
     * secondary click and the menu (7-R item 7).
     */
    @Test
    fun narrowPointerWindow_dockShellOffersTheFilmstripRemoveToo() = run(photos, size = DpSize(600.dp, 800.dp)) { host ->
        cell("Photo 1 of 2").performMouseInput { rightClick(center) }
        waitForIdle()
        onNodeWithText("Remove").performClick()
        waitForIdle()
        assertEquals(listOf(photos[0].uri), host.removed)
    }

    @Test
    fun pointer_theOnlyPhotoOffersNoMenu() = run(photos.take(1)) { host ->
        cell("Photo 1 of 1").performMouseInput { rightClick(center) }
        waitForIdle()
        onAllNodes(hasText("Remove")).assertCountEquals(0)
        assertTrue(host.removed.isEmpty())
    }

    @Test
    fun touch_noMenu() = run(photos, KitTheme.DarkTouch) { host ->
        cell("Photo 1 of 2").performMouseInput { rightClick(center) }
        waitForIdle()
        onAllNodes(hasText("Remove")).assertCountEquals(0)
        assertTrue(host.removed.isEmpty())
    }

    @Test
    fun theResetViewAcceleratorReachesTheStage() = run(photos) { host ->
        assertEquals("⌘0", host.resetShortcut)
    }

    @Test
    fun exportRow_aCutNameShowsInFullOnHover_aShortOneDoesNot() {
        val long = "DSC_0412_a_very_long_file_name_from_a_camera_roll_export"
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Column {
                    EwmExportListItem(long, ".jpg", 4000, 6000, EwmExportItemState.Idle, Modifier.width(240.dp).testTag("long"))
                    EwmExportListItem("IMG_1", ".jpg", 3024, 4032, EwmExportItemState.Idle, Modifier.width(240.dp).testTag("short"))
                }
            },
        ) {
            mainClock.autoAdvance = false
            onNodeWithTag("short").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(1000)
            onAllNodes(hasText("IMG_1.jpg")).assertCountEquals(0)
            onNodeWithTag("long").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(1000)
            onAllNodes(hasText("$long.jpg")).assertCountEquals(1)
        }
    }
}
