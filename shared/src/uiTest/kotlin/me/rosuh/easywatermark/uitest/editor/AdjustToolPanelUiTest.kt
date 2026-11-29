@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The Adjust panel inside the real phone shell (UI refresh 4C, ADR-0043-D3): size, opacity and the
 * angle ruler write the old Style sliders' changes (same ranges, units and snapping), the panel keeps
 * the dock at 160, and it works in sticker mode and with the keyboard on Pointer.
 */
class AdjustToolPanelUiTest {
    private val size = EditorTestTags.panelControl(EditorTool.Adjust, "size")
    private val opacity = EditorTestTags.panelControl(EditorTool.Adjust, "opacity")
    private val angle = EditorTestTags.panelControl(EditorTool.Adjust, "angle")

    private fun androidx.compose.ui.test.ComposeUiTest.openAdjust() {
        tagged(EditorTestTags.tool(EditorTool.Adjust)).performClick()
        waitForIdle()
    }

    @Test
    fun threeRowsInOrder_withTheOldEditorsTagsOnTheirRows() = runAdjustTileShell { _ ->
        openAdjust()
        tagged(EditorTestTags.panel(EditorTool.Adjust)).assertExists()
        val tops = listOf(size, opacity, angle).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "size · opacity · angle")
        listOf("editorControl-TextSize", "editorControl-Alpha", "editorControl-Degree").forEach { tagged(it).assertExists() }
        // The defaults as the session holds them: 14, byte 255 shown as 100%, 315°.
        assertEquals("14", sliderControl(size).stateText())
        assertEquals("100%", sliderControl(opacity).stateText())
        assertEquals("315°", sliderControl(angle).stateText())
    }

    @Test
    fun eachSliderWritesTheOldChange_snappedToWholeSteps() = runAdjustTileShell { shell ->
        openAdjust()
        setSlider(size, 40.4f)
        assertEquals(WatermarkConfigChange.TextSize(40f), shell.changes.last())
        setSlider(opacity, 60f)
        assertEquals(WatermarkConfigChange.AlphaPercent(60f), shell.changes.last())
        // Stored as a byte (153), shown back as a percent.
        assertEquals(153, shell.waterMark.alpha)
        assertEquals("60%", sliderControl(opacity).stateText())
        setSlider(angle, 44.6f)
        assertEquals(WatermarkConfigChange.Degree(45f), shell.changes.last())
        assertEquals("45°", sliderControl(angle).stateText())
        // The ends of the old ranges.
        setSlider(size, 0f)
        assertEquals(WatermarkConfigChange.TextSize(1f), shell.changes.last())
        setSlider(angle, 400f)
        assertEquals(WatermarkConfigChange.Degree(360f), shell.changes.last())
        assertTrue(shell.changes.none { it is WatermarkConfigChange.Text || it is WatermarkConfigChange.TileMode })
    }

    @Test
    fun panelKeepsTheDockHeight_soTheStageNeverMoves() = runAdjustTileShell { _ ->
        val stage = tagged("sharedComposeWatermarkPreview").getBoundsInRoot()
        openAdjust()
        assertEquals(stage, tagged("sharedComposeWatermarkPreview").getBoundsInRoot())
        // The ruler's scale stays inside the panel: nothing below the angle row reaches the tool tabs.
        val ruler = tagged(angle).getBoundsInRoot()
        val tab = tagged(EditorTestTags.tool(EditorTool.Adjust)).getBoundsInRoot()
        assertTrue(ruler.bottom <= tab.top, "the angle ruler ends above the tool tabs")
    }

    @Test
    fun stickerModeKeepsAdjust_andAtRestBackFallsThroughToTheHost() = runAdjustTileShell { shell ->
        shell.apply(WatermarkConfigChange.MarkMode(WatermarkMode.Image))
        waitForIdle()
        openAdjust()
        tagged(size).assertExists()
        setSlider(size, 20f)
        assertEquals(WatermarkConfigChange.TextSize(20f), shell.changes.last())
        assertFalse(shell.backEnabled, "the Adjust panel has no layer of its own: Back is the host's")
    }

    @Test
    fun pointer_keysStepTheThumb_andTheValueFieldCommitsCorrected() = runAdjustTileShell(theme = KitTheme.DarkPointer) { shell ->
        openAdjust()
        val control = sliderControl(angle)
        control.requestFocus()
        control.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(316f), shell.changes.last())
        control.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionLeft) } }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(306f), shell.changes.last())
        control.performKeyInput { pressKey(Key.MoveHome) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(0f), shell.changes.last())

        // Pointer rows end in a ValueField: typed entry is corrected to the range, never an error.
        setSlider(opacity, 50f)
        val field = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(opacity)), useUnmergedTree = true)
        field.requestFocus()
        field.performTextReplacement("140")
        field.performImeAction()
        waitForIdle()
        assertEquals(WatermarkConfigChange.AlphaPercent(100f), shell.changes.last())
    }
}
