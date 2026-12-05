@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The inspector's Tile group in the real five-group inspector (UI refresh 5C; EditorDesktop
 * "检查器的五组", Inspector "方式在标题行末端", SegmentedControl, Slider): Repeat / Single sits at the
 * end of the group's title row and stays there, usable, while the group is folded; the gap sliders
 * below write the dock panel's changes and stay enabled in Single (lead's ruling on ADR-0043-D4);
 * keys on Pointer; the Touch inspector (tablet) has the same controls in touch rows.
 */
class TileInspectorGroupUiTest {
    private val mode = EditorTestTags.panelControl(EditorTool.Tile, "mode")
    private val repeat = "$mode-repeat"
    private val single = "$mode-single"
    private val horizontal = EditorTestTags.panelControl(EditorTool.Tile, "horizontal")
    private val vertical = EditorTestTags.panelControl(EditorTool.Tile, "vertical")

    private fun androidx.compose.ui.test.ComposeUiTest.assertModeInTheTitleRow() {
        val group = EditorTestTags.inspectorGroup(EditorTool.Tile)
        onNode(hasTestTag(mode) and hasAnyAncestor(hasTestTag(group)), useUnmergedTree = true).assertExists()
        // In the title row, not among the rows under it.
        onNode(hasTestTag(mode) and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Tile))), useUnmergedTree = true)
            .assertDoesNotExist()
        val header = inspectorGroupHeader(EditorTool.Tile, "Tile").getBoundsInRoot()
        val control = tagged(mode).getBoundsInRoot()
        assertTrue(control.top >= header.top && control.bottom <= header.bottom + 1.dp, "the segments share the title row")
        assertTrue(control.left >= header.right - 1.dp, "after the title (left to right)")
    }

    @Test
    fun pointer_modeEndsTheTitleRow_gapsBelow_withTheOldTags() = runAdjustTileInspector { _ ->
        assertModeInTheTitleRow()
        tagged("editorControl-TileMode").assertExists()
        listOf("editorControl-Horizon", "editorControl-Vertical").forEach { tagged(it).assertExists() }
        val tops = listOf(mode, horizontal, vertical).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "mode · horizontal · vertical")
        tagged(repeat).assertIsSelected()
        tagged(single).assertIsNotSelected()
    }

    @Test
    fun segmentsWriteTileMode_andTheGapsStayEnabledInSingle() = runAdjustTileInspector { shell ->
        tagged(single).performScrollTo().performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        tagged(single).assertIsSelected()
        // The selected segment again sends nothing.
        val count = shell.changes.size
        tagged(single).performClick()
        waitForIdle()
        assertEquals(count, shell.changes.size)
        listOf(horizontal, vertical).forEach {
            assertNull(sliderControl(it).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled), "$it takes input in Single")
        }
        setSlider(horizontal, 120.6f)
        assertEquals(WatermarkConfigChange.HorizontalGap(121), shell.changes.last())
        setSlider(vertical, 900f)
        assertEquals(WatermarkConfigChange.VerticalGap(500), shell.changes.last())
        tagged(repeat).performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.REPEAT), shell.changes.last())
    }

    @Test
    fun foldedGroupKeepsItsModeInTheTitleRow_andItStillWorks() = runAdjustTileInspector { shell ->
        val header = inspectorGroupHeader(EditorTool.Tile, "Tile")
        header.performScrollTo().performClick()
        waitForIdle()
        tagged(EditorTestTags.panel(EditorTool.Tile)).assertDoesNotExist()
        tagged(horizontal).assertDoesNotExist()
        assertModeInTheTitleRow()
        tagged(single).performScrollTo().performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        // Unfolding brings the gaps back.
        header.performClick()
        waitForIdle()
        tagged(horizontal).assertExists()
    }

    @Test
    fun pointer_arrowKeysChooseTheSegment() = runAdjustTileInspector { shell ->
        val selected = tagged(repeat)
        selected.requestFocus()
        selected.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        tagged(single).performKeyInput { pressKey(Key.MoveHome) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.REPEAT), shell.changes.last())
        // A gap slider takes its keys too: one step, then the end.
        val gap = sliderControl(vertical)
        gap.requestFocus()
        gap.performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.VerticalGap(1), shell.changes.last())
    }

    @Test
    fun touch_tabletHasTheSameControls_inTouchRows() = runAdjustTileInspector(KitTheme.DarkTouch) { shell ->
        assertModeInTheTitleRow()
        listOf("editorControl-Horizon", "editorControl-Vertical").forEach {
            val row = tagged(it).getBoundsInRoot()
            assertTrue(row.bottom - row.top >= 48.dp, "$it is a Touch row")
        }
        tagged(single).performScrollTo().performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP), shell.changes.last())
        setSlider(horizontal, 40f)
        assertEquals(WatermarkConfigChange.HorizontalGap(40), shell.changes.last())
    }

    @Test
    fun storedMirrorShowsNoSegment_andStickerModeKeepsTheGroup() = runAdjustTileInspector(
        shell = AdjustTileShell(WaterMark.default.copy(tileMode = WatermarkTileMode.MIRROR, markMode = WatermarkMode.Image)),
    ) { _ ->
        tagged(EditorTestTags.inspectorGroup(EditorTool.Tile)).assertExists()
        tagged(repeat).assertIsNotSelected()
        tagged(single).assertIsNotSelected()
    }

    @Test
    fun rightToLeft_modeStaysAtTheTitleRowsEnd() = runAdjustTileInspector(layoutDirection = LayoutDirection.Rtl) { _ ->
        val header = inspectorGroupHeader(EditorTool.Tile, "Tile").getBoundsInRoot()
        val control = tagged(mode).getBoundsInRoot()
        assertTrue(control.right <= header.left + 1.dp, "the end is on the left in right to left")
    }
}
