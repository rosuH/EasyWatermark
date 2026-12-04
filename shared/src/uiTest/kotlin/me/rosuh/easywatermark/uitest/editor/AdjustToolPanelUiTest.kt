@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The Adjust panel inside the real phone shell (UI refresh 4C, ADR-0043-D3): the angle ruler, size
 * and opacity write the old Style sliders' changes (same ranges, units and snapping), the panel keeps
 * the dock at 160 with the ruler's scale between Angle and Size, and it works in sticker mode and
 * with the keyboard on Pointer.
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
        val tops = listOf(angle, size, opacity).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "angle · size · opacity")
        val rowTops = listOf("editorControl-Degree", "editorControl-TextSize", "editorControl-Alpha").map { tagged(it).getBoundsInRoot().top }
        assertEquals(rowTops.sorted(), rowTops, "the old tags' rows: angle · size · opacity")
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
        // The ruler stays inside the panel: it starts under the dock's 1 px line and ends above Size.
        val ruler = tagged(angle).getBoundsInRoot()
        val dock = tagged(EditorTestTags.Dock).getBoundsInRoot()
        assertTrue(ruler.top >= dock.top + 1.dp - 0.5.dp, "the angle ruler starts under the dock's line: ${ruler.top} vs ${dock.top}")
        assertTrue(ruler.bottom <= tagged(size).getBoundsInRoot().top + 0.5.dp, "the angle ruler ends where Size begins")
    }

    /**
     * Angle first (owner, 2026-12-04): the panel stays `dock-panel` 160 (the 1 px line, `space-8`,
     * three 48 rows, `space-8`); the ruler rises into the top padding (`FirstWithScale`), so its
     * numbers end at least `space-8` above the first ink of the Size row, and the last row is an
     * ordinary one: Opacity's thumb ends as far above the tool tabs as the Tile panel's last slider's.
     * Read from the pixels (not `surface` = ink), Dark Touch.
     */
    @Test
    fun angleFirst_scaleClearsSize_panelKeeps160_opacityEndsLikeTilesLastRow() = runAdjustTileShell { _ ->
        openAdjust()
        val row = EwmSize.Default.rowTouch
        val pad = EwmSpace.Default.space8
        val panel = tagged(EditorTestTags.panel(EditorTool.Adjust)).getBoundsInRoot()
        val dock = tagged(EditorTestTags.Dock).getBoundsInRoot()
        assertEquals((row * 3).value, (panel.bottom - panel.top).value, 0.5f, "three 48 rows")
        assertEquals((dock.top + 1.dp + pad).value, panel.top.value, 0.5f, "space-8 above the rows")
        assertEquals(EwmSize.Default.dockPanel.value, (panel.bottom + pad - (panel.top - pad)).value, 0.5f, "dock-panel 160")
        val tabs = tagged(EditorTestTags.tool(EditorTool.Adjust)).getBoundsInRoot()
        assertTrue(tabs.top >= panel.bottom + pad - 0.5.dp, "space-8 under the rows: rows end ${panel.bottom}, tabs start ${tabs.top}")

        val ink = dockInk()
        // Between the angle track and the size track, the longest band without ink is the one
        // between the ruler's numbers and the Size row's label, value and thumb.
        val angleTrack = tagged(angle).getBoundsInRoot().top + row / 2
        val sizeControl = tagged(size).getBoundsInRoot()
        val sizeTrack = (sizeControl.top + sizeControl.bottom) / 2
        var best = 0 to 0
        var start = -1
        for (y in ink.y(angleTrack) until ink.y(sizeTrack)) {
            if (!ink.line(y)) {
                if (start < 0) start = y
                if (y + 1 - start > best.second - best.first) best = start to y + 1
            } else {
                start = -1
            }
        }
        val scaleBottom = ink.dp(best.first)
        val sizeInkTop = ink.dp(best.second)
        println("Adjust dock: panel frame ${panel.top - pad}..${panel.bottom + pad}, angle track $angleTrack, scale ink ends $scaleBottom, size ink starts $sizeInkTop, size track $sizeTrack")
        assertTrue(scaleBottom >= angleTrack + 18.dp, "the band lies after the ruler's ticks and numbers: $scaleBottom")
        assertTrue(sizeInkTop >= sizeControl.top, "the band ends in the Size row: $sizeInkTop vs ${sizeControl.top}")
        assertTrue(sizeInkTop - scaleBottom >= pad - 0.5.dp, "the numbers end space-8 above Size: $scaleBottom → $sizeInkTop")

        // The last row: the lowest ink over Opacity's track (its thumb) to the frame's bottom, as Tile's.
        val frameBottom = panel.bottom + pad
        val opacityGap = frameBottom - ink.lowestInk(sliderControl(opacity).getBoundsInRoot(), frameBottom)
        val opacityRowGap = tabs.top - tagged("editorControl-Alpha").getBoundsInRoot().bottom
        tagged(EditorTestTags.tool(EditorTool.Tile)).performClick()
        waitForIdle()
        val tilePanel = tagged(EditorTestTags.panel(EditorTool.Tile)).getBoundsInRoot()
        assertEquals(panel.bottom.value, tilePanel.bottom.value, 0.5f, "both panels end at one line")
        val vertical = EditorTestTags.panelControl(EditorTool.Tile, "vertical")
        val tileGap = frameBottom - dockInk().lowestInk(sliderControl(vertical).getBoundsInRoot(), frameBottom)
        println("Adjust dock: opacity ink to frame bottom $opacityGap, tile vertical $tileGap")
        assertEquals(tileGap.value, opacityGap.value, 1f, "Opacity ends like Tile's last row")
        assertEquals(
            (tabs.top - tagged("editorControl-Vertical").getBoundsInRoot().bottom).value,
            opacityRowGap.value,
            0.5f,
            "Opacity's row ends like Tile's last row",
        )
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

/** The dock's pixels: a line or a column range has ink when a pixel is not `surface` (Dark Touch). */
private class DockInk(val map: PixelMap, val px: Float, val top: Dp, val left: Dp) {
    private val surface = KitTheme.DarkTouch.colors.surface
    fun y(at: Dp): Int = ((at - top).value * px).roundToInt()
    fun x(at: Dp): Int = ((at - left).value * px).roundToInt()
    fun dp(y: Int): Dp = top + (y / px).dp
    fun line(y: Int, from: Int = 0, to: Int = map.width): Boolean = (from until to).any { map[it, y] != surface }

    /** The bottom of the lowest ink inside [bounds]' columns, from its top down to [limit]. */
    fun lowestInk(bounds: androidx.compose.ui.unit.DpRect, limit: Dp): Dp {
        val from = x(bounds.left)
        val to = x(bounds.right)
        val last = (y(bounds.top) until y(limit)).last { line(it, from, to) }
        return dp(last + 1)
    }
}

private fun ComposeUiTest.dockInk(): DockInk {
    val dock = tagged(EditorTestTags.Dock)
    val bounds = dock.getBoundsInRoot()
    return DockInk(dock.captureToImage().toPixelMap(), dock.fetchSemanticsNode().layoutInfo.density.density, bounds.top, bounds.left)
}
