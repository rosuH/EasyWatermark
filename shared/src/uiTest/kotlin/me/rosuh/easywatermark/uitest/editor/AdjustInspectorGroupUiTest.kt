@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The inspector's Adjust group in the real five-group inspector (UI refresh 5C; EditorDesktop
 * "检查器的五组", EditorDesktopInspector, Slider, ValueField): the angle ruler, size and opacity
 * (the dock panel's order) write the dock panel's changes (same ranges, units, snapping and tags),
 * every Pointer row ends in its ValueField and takes keys, the tracks of Adjust and Tile share the
 * inspector's label column, and the Touch inspector (tablet) keeps touch rows with a static value.
 */
class AdjustInspectorGroupUiTest {
    private val size = EditorTestTags.panelControl(EditorTool.Adjust, "size")
    private val opacity = EditorTestTags.panelControl(EditorTool.Adjust, "opacity")
    private val angle = EditorTestTags.panelControl(EditorTool.Adjust, "angle")
    private val horizontal = EditorTestTags.panelControl(EditorTool.Tile, "horizontal")
    private val vertical = EditorTestTags.panelControl(EditorTool.Tile, "vertical")

    private fun androidx.compose.ui.test.ComposeUiTest.valueField(tag: String) =
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    @Test
    fun pointer_threeRowsInTheGroup_withTheOldTags_andAValueFieldEach() = runAdjustTileInspector { _ ->
        tagged(EditorTestTags.inspectorGroup(EditorTool.Adjust)).assertExists()
        // The rows sit in the group's content, in order.
        listOf(size, opacity, angle).forEach {
            onNode(hasTestTag(it) and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Adjust))), useUnmergedTree = true).assertExists()
        }
        val tops = listOf(angle, size, opacity).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "angle · size · opacity (the dock panel's order)")
        val rowTops = listOf("editorControl-Degree", "editorControl-TextSize", "editorControl-Alpha").map { tagged(it).getBoundsInRoot().top }
        assertEquals(rowTops.sorted(), rowTops, "the old tags' rows: angle · size · opacity")
        assertEquals("14", sliderControl(size).stateText())
        assertEquals("100%", sliderControl(opacity).stateText())
        assertEquals("315°", sliderControl(angle).stateText())
        // Pointer: every slider row ends in an input (ValueField), Slider page "指针".
        listOf(size, opacity, angle).forEach { valueField(it).assertExists() }
        // Rows are at least the Pointer row (32).
        listOf("editorControl-TextSize", "editorControl-Alpha", "editorControl-Degree").forEach {
            val row = tagged(it).getBoundsInRoot()
            assertTrue(row.bottom - row.top >= 32.dp, "$it is a Pointer row")
        }
    }

    /**
     * The short window's tabbed inspector draws the dock panel itself: angle, size, opacity, the
     * ruler raised into the panel's top padding but still under the tool tabs, and each row in the
     * dock's 48 rhythm below it.
     */
    @Test
    fun tabbed_shortWindowShowsTheDockPanelsOrder_underTheTabs() {
        listOf(KitTheme.DarkPointer, KitTheme.DarkTouch).forEach { theme ->
            runAdjustTileInspector(theme, size = DpSize(900.dp, 500.dp)) { _ ->
                tagged(EditorTestTags.tool(EditorTool.Adjust)).performClick()
                waitForIdle()
                val tops = listOf(angle, size, opacity).map { tagged(it).getBoundsInRoot().top }
                assertEquals(tops.sorted(), tops, "$theme: angle · size · opacity")
                val tab = tagged(EditorTestTags.tool(EditorTool.Adjust)).getBoundsInRoot()
                // Unclipped (the scroll viewport clips getBoundsInRoot): the raised ruler still starts under the tabs.
                val ruler = sliderControl(angle).fetchSemanticsNode()
                val rulerTop = (ruler.positionInRoot.y / ruler.layoutInfo.density.density).dp
                assertTrue(rulerTop >= tab.bottom - 0.5.dp, "$theme: the ruler stays under the tabs: $rulerTop vs ${tab.bottom}")
                val rows = listOf("editorControl-Degree", "editorControl-TextSize", "editorControl-Alpha").map { tagged(it).getBoundsInRoot() }
                rows.zipWithNext().forEach { (a, b) -> assertEquals(a.bottom.value, b.top.value, 0.5f, "$theme: rows 0 apart") }
            }
        }
    }

    @Test
    fun eachSliderWritesTheDockPanelsChange_snappedToWholeSteps() = runAdjustTileInspector { shell ->
        setSlider(size, 40.4f)
        assertEquals(WatermarkConfigChange.TextSize(40f), shell.changes.last())
        setSlider(opacity, 60f)
        assertEquals(WatermarkConfigChange.AlphaPercent(60f), shell.changes.last())
        assertEquals(153, shell.waterMark.alpha, "stored as a byte")
        assertEquals("60%", sliderControl(opacity).stateText())
        setSlider(angle, 44.6f)
        assertEquals(WatermarkConfigChange.Degree(45f), shell.changes.last())
        setSlider(size, 0f)
        assertEquals(WatermarkConfigChange.TextSize(1f), shell.changes.last())
        setSlider(angle, 400f)
        assertEquals(WatermarkConfigChange.Degree(360f), shell.changes.last())
        assertTrue(shell.changes.none { it is WatermarkConfigChange.Text || it is WatermarkConfigChange.TileMode })
    }

    @Test
    fun pointer_keysStepTheThumb_andTheValueFieldCommitsCorrected() = runAdjustTileInspector { shell ->
        val control = sliderControl(angle)
        control.requestFocus()
        control.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(316f), shell.changes.last())
        control.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionLeft) } }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(306f), shell.changes.last())
        control.performKeyInput { pressKey(Key.MoveEnd) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Degree(360f), shell.changes.last())

        // ValueField: typed entry is corrected to the range, Enter commits (EditorDesktop "能做什么").
        val field = valueField(size)
        field.requestFocus()
        field.performTextReplacement("250")
        field.performImeAction()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TextSize(100f), shell.changes.last())
        // ↑ in the field steps once.
        val opacityField = valueField(opacity)
        opacityField.requestFocus()
        opacityField.performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.AlphaPercent(99f), shell.changes.last())
    }

    @Test
    fun adjustAndTileTracksShareTheInspectorLabelColumn() {
        listOf(KitTheme.DarkPointer, KitTheme.DarkTouch).forEach { theme ->
            runAdjustTileInspector(theme) { _ ->
                val controls = listOf(size, opacity, angle, horizontal, vertical)
                val trackStarts = controls.map { sliderControl(it).getBoundsInRoot().left }
                trackStarts.forEach { assertEquals(trackStarts.first().value, it.value, 0.5f, "$theme: every track starts at one line") }
                // The column is at least `inspector-label` 64 (plus the slider's own gap) from the row's start.
                val rowStart = tagged("editorControl-TextSize").getBoundsInRoot().left
                assertTrue(trackStarts.first() - rowStart >= 64.dp, "$theme: the label column is the inspector's 64")
            }
        }
    }

    @Test
    fun touch_tabletRowsAreTouchRows_withAStaticValue() = runAdjustTileInspector(KitTheme.DarkTouch) { shell ->
        tagged(EditorTestTags.inspectorGroup(EditorTool.Adjust)).assertExists()
        listOf("editorControl-TextSize", "editorControl-Alpha", "editorControl-Degree").forEach {
            val row = tagged(it).getBoundsInRoot()
            assertTrue(row.bottom - row.top >= 48.dp, "$it is a Touch row")
        }
        // No typed input on Touch (Slider page "不要在触屏上放可输入的数值框").
        assertEquals(
            0,
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Adjust))), useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
        setSlider(opacity, 25f)
        assertEquals(WatermarkConfigChange.AlphaPercent(25f), shell.changes.last())
        setSlider(angle, 90f)
        assertEquals(WatermarkConfigChange.Degree(90f), shell.changes.last())
    }

    @Test
    fun stickerModeKeepsTheAdjustGroup() = runAdjustTileInspector { shell ->
        shell.apply(WatermarkConfigChange.MarkMode(WatermarkMode.Image))
        waitForIdle()
        tagged(EditorTestTags.inspectorGroup(EditorTool.Adjust)).assertExists()
        setSlider(size, 20f)
        assertEquals(WatermarkConfigChange.TextSize(20f), shell.changes.last())
    }
}
