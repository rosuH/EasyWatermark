@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * An import prepares the first photo before the editor is laid out, in the size [desktopPreviewPaneSize]
 * expects. Here the real editor is laid out in the same windows: a changed shell that is not followed
 * there would decode the first photo twice again.
 */
class DesktopPreviewPaneSizeTest {

    private val macTitleBar = EditorTitleBarInsets(top = 28.dp, toolbarStart = 80.dp, toolbarTop = 0.dp)

    @Test
    fun theEditorsPreview_hasTheExpectedSize_inEveryShell() {
        val windows = listOf(
            DpSize(1280.dp, 800.dp),
            DpSize(1728.dp, 1080.dp),
            DpSize(1000.dp, 700.dp),
            DpSize(820.dp, 640.dp),
            DpSize(700.dp, 900.dp),
            DpSize(480.dp, 800.dp),
            DpSize(900.dp, 460.dp),
        )
        val off = buildList {
            for (window in windows) for (titleBar in listOf(EditorTitleBarInsets.None, macTitleBar)) {
                val laidOut = laidOut(window, titleBar)
                val expected = desktopPreviewPaneSize(window, density = 1f, titleBar = titleBar)
                println("preview pane in $window (title bar ${titleBar.top}): laid out $laidOut, expected $expected")
                if (abs(laidOut.width - expected.width) > 2 || abs(laidOut.height - expected.height) > 2) {
                    add("$window with title bar ${titleBar.top}: laid out $laidOut, expected $expected")
                }
            }
        }
        assertTrue(off.isEmpty(), off.joinToString("\n"))
    }

    private fun laidOut(window: DpSize, titleBar: EditorTitleBarInsets): IntSize {
        var size = IntSize.Zero
        val photo = ImageInfoUi(MediaRef("/tmp/pane.jpg"), width = 4000, height = 3000)
        runSkikoComposeUiTest(size = Size(window.width.value, window.height.value), density = Density(1f)) {
            setContent {
                KitTestHost(KitTheme.DarkPointer, window, MotionPolicy.Off, LayoutDirection.Ltr) {
                    EditorScreen(
                        imageList = listOf(photo),
                        waterMark = WaterMark.default,
                        selectedImage = photo,
                        templates = emptyList(),
                        preview = { modifier -> Box(modifier.onSizeChanged { size = it }) },
                        thumbnail = { _, _, modifier -> Box(modifier) },
                        onBack = {},
                        onAddMoreImages = {},
                        onShowSaveDialog = {},
                        onGoAboutScreen = null,
                        onImageSelected = {},
                        onConfigChange = {},
                        onUseTemplate = {},
                        onAddTemplate = {},
                        onUpdateTemplate = {},
                        onDeleteTemplate = {},
                        layoutClass = editorLayoutClass(window.width.value, window.height.value),
                        titleBar = titleBar,
                    )
                }
            }
            waitForIdle()
        }
        return size
    }
}
