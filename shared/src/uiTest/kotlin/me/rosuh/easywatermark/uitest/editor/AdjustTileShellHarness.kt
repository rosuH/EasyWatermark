@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The real phone shell (`EditorScreen`, `legacyPhoneEditor = false`) for the Adjust and Tile panel
 * tests (UI refresh 4C). The host applies the changes those panels send the way the session does
 * (`ConfigEditor`: percent → byte, clamps), so a panel reads back what it wrote.
 */
internal class AdjustTileShell(initial: WaterMark = WaterMark.default) {
    var waterMark by mutableStateOf(initial)
    val changes = mutableListOf<WatermarkConfigChange>()
    var backEnabled = false
    var onBack: () -> Unit = {}

    fun apply(change: WatermarkConfigChange) {
        changes += change
        waterMark = when (change) {
            is WatermarkConfigChange.TextSize -> waterMark.copy(textSize = WatermarkConfigRules.clampTextSize(change.size))
            is WatermarkConfigChange.AlphaPercent -> waterMark.copy(
                alpha = WatermarkConfigRules.clampAlphaByte(WatermarkConfigRules.alphaPercentToByte(change.percent)),
            )
            is WatermarkConfigChange.Degree -> waterMark.copy(degree = WatermarkConfigRules.clampDegree(change.degree))
            is WatermarkConfigChange.TileMode -> waterMark.copy(tileMode = change.tileMode)
            is WatermarkConfigChange.HorizontalGap -> waterMark.copy(hGap = WatermarkConfigRules.clampHorizontalGap(change.gap))
            is WatermarkConfigChange.VerticalGap -> waterMark.copy(vGap = WatermarkConfigRules.clampVerticalGap(change.gap))
            is WatermarkConfigChange.MarkMode -> waterMark.copy(markMode = change.mode)
            else -> waterMark
        }
    }
}

internal val AdjustTilePhone = DpSize(390.dp, 844.dp)
private val photo = ImageInfoUi(MediaRef("/tmp/adjust-tile-photo.jpg"), width = 4000, height = 3000)

internal fun runAdjustTileShell(
    theme: KitTheme = KitTheme.DarkTouch,
    size: DpSize = AdjustTilePhone,
    shell: AdjustTileShell = AdjustTileShell(),
    block: ComposeUiTest.(AdjustTileShell) -> Unit,
) = runComposeUiTest {
    setContent { KitTestHost(theme, size, MotionPolicy.Off) { AdjustTileShellContent(shell) } }
    waitForIdle()
    block(shell)
}

@Composable
private fun AdjustTileShellContent(shell: AdjustTileShell) {
    EditorScreen(
        imageList = listOf(photo),
        waterMark = shell.waterMark,
        selectedImage = photo,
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
        onGoAboutScreen = {},
        onImageSelected = {},
        onConfigChange = shell::apply,
        onUseTemplate = {},
        onAddTemplate = {},
        onUpdateTemplate = {},
        onDeleteTemplate = {},
        layoutClass = EditorLayoutClass.Compact,
        overlayBackHandler = { enabled, onBack ->
            shell.backEnabled = enabled
            shell.onBack = onBack
        },
        legacyPhoneEditor = false,
    )
}

internal fun ComposeUiTest.tagged(tag: String): SemanticsNodeInteraction = onNodeWithTag(tag, useUnmergedTree = true)

/** The slider control (the node with `setProgress`, or the range when disabled) inside the node tagged [tag]. */
internal fun ComposeUiTest.sliderControl(tag: String): SemanticsNodeInteraction = onNode(
    SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo) and hasAnyAncestor(hasTestTag(tag)),
    useUnmergedTree = true,
)

internal fun ComposeUiTest.setSlider(tag: String, value: Float) {
    sliderControl(tag).performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
    waitForIdle()
}

internal fun SemanticsNodeInteraction.stateText(): String =
    fetchSemanticsNode().config[SemanticsProperties.StateDescription]
