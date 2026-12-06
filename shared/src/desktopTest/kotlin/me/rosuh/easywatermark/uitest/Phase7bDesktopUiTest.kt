@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.editor.EditorShortcutLabels
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.editor.FontColorShell
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.overlays.TestButton
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * Desktop only: tests that drive a pointer and then need keyboard focus. In the iOS test runtime
 * (`runComposeUiTest` on the simulator), once any pointer event has been injected (mouse or touch)
 * no node takes focus any more, not even on an explicit semantics RequestFocus of a plain button,
 * so a key pressed after a click or right-click has no target there (7-R item 7). The menu and the
 * focus return themselves are covered on both by EditorPhase7bUiTest and EwmSheetUiTest.
 */
class Phase7bDesktopUiTest {
    private val photos = listOf(
        ImageInfoUi(MediaRef("/tmp/p7b-1.jpg"), width = 4000, height = 3000),
        ImageInfoUi(MediaRef("/tmp/p7b-2.jpg"), width = 3000, height = 4000),
    )

    /** 7-R: the Delete key the menu item shows works in the open menu, for the photo the menu names; Backspace too. */
    @Test
    fun pointer_deleteOrBackspaceInTheOpenMenuRemovesThatPhoto() {
        val size = DpSize(1280.dp, 800.dp)
        val removed = mutableListOf<MediaRef>()
        val shell = FontColorShell()
        runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
            setContent {
                KitTestHost(KitTheme.DarkPointer, size, MotionPolicy.Off) {
                    EditorScreen(
                        imageList = photos,
                        waterMark = shell.waterMark,
                        selectedImage = photos.last(),
                        templates = emptyList(),
                        preview = { modifier -> Box(modifier) },
                        thumbnail = { _, _, modifier -> Box(modifier) },
                        onBack = {},
                        onAddMoreImages = {},
                        onShowSaveDialog = {},
                        onGoAboutScreen = null,
                        onImageSelected = {},
                        onConfigChange = shell::apply,
                        onUseTemplate = {},
                        onAddTemplate = {},
                        onUpdateTemplate = {},
                        onDeleteTemplate = {},
                        layoutClass = editorLayoutClass(size.width.value, size.height.value),
                        fontPanelState = shell.fonts,
                        onFontPanelEvent = shell::onFontEvent,
                        shortcuts = EditorShortcutLabels(null, null, removePhoto = "Delete"),
                        onRemovePhoto = { removed += it.uri },
                    )
                }
            }
            waitForIdle()
            onAllNodes(hasContentDescription("Photo 1 of 2"))[0].performMouseInput { rightClick(center) }
            waitForIdle()
            onNodeWithText("Remove").performKeyInput { pressKey(Key.Delete) }
            waitForIdle()
            assertEquals(listOf(photos[0].uri), removed)
            onAllNodes(hasText("Remove")).assertCountEquals(0)
            onAllNodes(hasContentDescription("Photo 2 of 2"))[0].performMouseInput { rightClick(center) }
            waitForIdle()
            onNodeWithText("Remove").performKeyInput { pressKey(Key.Backspace) }
            waitForIdle()
            assertEquals(listOf(photos[0].uri, photos[1].uri), removed)
            onAllNodes(hasText("Remove")).assertCountEquals(0)
        }
    }

    /**
     * Sheet page "关闭后焦点回到「导出」", the Desktop mouse path: the opener has focus again once the
     * sheet has gone. A Desktop mouse click focuses the button by itself, so this alone does not prove
     * the restore; EwmSheetUiTest does (semantics clicks, which move no focus).
     */
    @Test
    fun pointerSheet_focusGoesBackToTheButtonThatOpenedIt() {
        var open by mutableStateOf(false)
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Column {
                    EwmButton("Other", {}, Modifier.testTag("other"))
                    EwmButton("Export", { open = true }, Modifier.testTag("opener"))
                    EwmSheet(
                        visible = open,
                        onDismissRequest = { open = false },
                        title = "Export sheet",
                        closeButton = { TestButton("Close", "close") { open = false } },
                    ) { EwmText("Format") }
                }
            },
        ) {
            // Focus elsewhere, then a mouse click opens it.
            onNodeWithTag("other").performSemanticsAction(SemanticsActions.RequestFocus)
            onNodeWithTag("other").assertIsFocused()
            onNodeWithTag("opener").performMouseInput { click(center) }
            waitForIdle()
            onNodeWithTag("close").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            onAllNodes(hasText("Format")).assertCountEquals(0)
            onNodeWithTag("opener").assertIsFocused()
        }
    }
}
