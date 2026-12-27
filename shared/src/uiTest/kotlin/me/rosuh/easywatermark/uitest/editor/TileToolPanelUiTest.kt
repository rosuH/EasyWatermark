@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The Tile panel inside the real phone shell (UI refresh 4C, ADR-0043-D3): Repeat / Single writes
 * `TileMode(REPEAT | CLAMP)`, the gaps write whole `HorizontalGap` / `VerticalGap` 0–500, and the
 * gap sliders stay enabled in Single (the lead's ruling on unsigned 0043-D4).
 */
class TileToolPanelUiTest {
    private val mode = EditorTestTags.panelControl(EditorTool.Tile, "mode")
    private val repeat = "$mode-repeat"
    private val single = "$mode-single"
    private val horizontal = EditorTestTags.panelControl(EditorTool.Tile, "horizontal")
    private val vertical = EditorTestTags.panelControl(EditorTool.Tile, "vertical")

    private fun androidx.compose.ui.test.ComposeUiTest.openTile() {
        tagged(EditorTestTags.tool(EditorTool.Tile)).performClick()
        waitForIdle()
    }

    @Test
    fun threeRowsInOrder_withTheOldEditorsTagsOnTheirRows() = runAdjustTileShell { _ ->
        openTile()
        tagged(EditorTestTags.panel(EditorTool.Tile)).assertExists()
        val tops = listOf(mode, horizontal, vertical).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "mode · horizontal · vertical")
        // `editorControl-TileMode` is a testmap trigger (editor-tile-mode-clamp).
        listOf("editorControl-TileMode", "editorControl-Horizon", "editorControl-Vertical").forEach { tagged(it).assertExists() }
        tagged(repeat).assertIsSelected()
        assertEquals("0", sliderControl(horizontal).stateText())
    }

    /** The rows say "Horizontal" and "Vertical"; read out alone they name what they set. */
    @Test
    fun gapSlidersAreNamedInFull() = runAdjustTileShell { _ ->
        openTile()
        onNode(hasContentDescription("Horizontal gap") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertExists()
        onNode(hasContentDescription("Vertical gap") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertExists()
    }

    @Test
    fun modeSegmentsWriteTileMode_andTheSelectedOneSendsNothing() = runAdjustTileShell { shell ->
        openTile()
        tagged(repeat).performClick()
        waitForIdle()
        assertTrue(shell.changes.isEmpty(), "tapping the selected mode writes nothing")
        tagged(single).performClick()
        waitForIdle()
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP)), shell.changes)
        tagged(single).assertIsSelected()
        tagged(repeat).performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.REPEAT), shell.changes.last())
    }

    @Test
    fun gapsWriteWholeNumbersInTheOldRange() = runAdjustTileShell { shell ->
        openTile()
        setSlider(horizontal, 40.4f)
        assertEquals(WatermarkConfigChange.HorizontalGap(40), shell.changes.last())
        setSlider(vertical, 59.6f)
        assertEquals(WatermarkConfigChange.VerticalGap(60), shell.changes.last())
        assertEquals("60", sliderControl(vertical).stateText())
        setSlider(horizontal, 900f)
        assertEquals(WatermarkConfigChange.HorizontalGap(500), shell.changes.last())
    }

    @Test
    fun gapSlidersStayEnabledInSingle_andKeepTheirValues() = runAdjustTileShell(
        shell = AdjustTileShell(WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, hGap = 40, vGap = 60)),
    ) { shell ->
        openTile()
        tagged(single).assertIsSelected()
        sliderControl(horizontal).assertIsEnabled()
        sliderControl(vertical).assertIsEnabled()
        assertEquals("40", sliderControl(horizontal).stateText())
        setSlider(vertical, 80f)
        assertEquals(WatermarkConfigChange.VerticalGap(80), shell.changes.last())
    }

    @Test
    fun stickerModeKeepsTile_andAtRestBackFallsThroughToTheHost() = runAdjustTileShell { shell ->
        shell.apply(WatermarkConfigChange.MarkMode(WatermarkMode.Image))
        waitForIdle()
        openTile()
        tagged(single).performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        assertFalse(shell.backEnabled, "the Tile panel has no layer of its own: Back is the host's")
    }

    @Test
    fun pointer_arrowsChooseTheMode_andStepTheGaps() = runAdjustTileShell(theme = KitTheme.DarkPointer) { shell ->
        openTile()
        tagged(repeat).requestFocus()
        tagged(repeat).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        val gap = sliderControl(horizontal)
        gap.requestFocus()
        gap.performKeyInput { pressKey(Key.PageUp) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.HorizontalGap(10), shell.changes.last())
    }
}
