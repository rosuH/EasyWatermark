@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The real five-group inspector (`EditorScreen` on an inspector window, `legacyEditor = false`) for
 * the Adjust and Tile group tests (UI refresh 5C): Desktop's 1280 × 800 on Pointer, a tablet's
 * 1024 × 1366 on Touch. The host is the phone tests' [AdjustTileShell], which applies the changes
 * as the session does, so a group reads back what it wrote.
 */
internal val InspectorPointerWindow = DpSize(1280.dp, 800.dp)
internal val InspectorTouchWindow = DpSize(1024.dp, 1366.dp)

private val inspectorPhoto = ImageInfoUi(MediaRef("/tmp/adjust-tile-inspector.jpg"), width = 4000, height = 3000)

internal fun runAdjustTileInspector(
    theme: KitTheme = KitTheme.DarkPointer,
    size: DpSize = if (theme.density == EwmDensity.Pointer) InspectorPointerWindow else InspectorTouchWindow,
    shell: AdjustTileShell = AdjustTileShell(),
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    block: ComposeUiTest.(AdjustTileShell) -> Unit,
) = runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
    setContent {
        KitTestHost(theme, size, MotionPolicy.Off, layoutDirection) { AdjustTileInspectorContent(shell, size) }
    }
    waitForIdle()
    block(shell)
}

@Composable
private fun AdjustTileInspectorContent(shell: AdjustTileShell, size: DpSize) {
    EditorScreen(
        imageList = listOf(inspectorPhoto),
        waterMark = shell.waterMark,
        selectedImage = inspectorPhoto,
        templates = emptyList(),
        icons = EditorUiIcons(
            back = SharedProductDrawables.backPainter(),
            addMoreImages = SharedProductDrawables.pickerImagePainter(),
            save = SharedProductDrawables.savePainter(),
            about = SharedProductDrawables.aboutPainter(),
            templateList = SharedProductDrawables.templateListPainter(),
        ),
        preview = { modifier -> Box(modifier.testTag("testPreview")) },
        thumbnail = { _, _, modifier -> Box(modifier) },
        optionItem = { _, _ -> },
        colorOption = { _, _, _ -> },
        iconOption = { _, _, _ -> },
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
        modifier = Modifier,
        layoutClass = editorLayoutClass(size.width.value, size.height.value),
        overlayBackHandler = { enabled, onBack ->
            shell.backEnabled = enabled
            shell.onBack = onBack
        },
        legacyEditor = false,
    )
}

/** The fold toggle of [tool]'s group header (its title merged into the toggle). */
internal fun ComposeUiTest.inspectorGroupHeader(tool: EditorTool, title: String): SemanticsNodeInteraction =
    onNode(hasText(title) and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(tool))))
