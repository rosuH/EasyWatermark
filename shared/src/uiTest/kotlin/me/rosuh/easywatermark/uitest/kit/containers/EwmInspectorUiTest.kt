package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorCaretTag
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorList
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorPage
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSection
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorTabbed
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertNoTravel
import me.rosuh.easywatermark.uitest.kit.assertTravels
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmInspectorUiTest {

    private val sections = listOf(
        EwmInspectorSection("content", "Content", EwmIcons.ContentText),
        EwmInspectorSection("font", "Font", EwmIcons.Font),
        EwmInspectorSection("adjust", "Adjust", EwmIcons.Adjust),
    )

    private val size = DpSize(480.dp, 600.dp)

    @Test
    fun collapsibleHeader_isAButtonWithState_andFolds_inEveryTheme() {
        val expanded = mutableStateMapOf("content" to true, "font" to true, "adjust" to true)
        runKitTestInEveryTheme(size = size, motion = MotionPolicy.Off, content = {
            EwmInspector(
                sections,
                modifier = Modifier.testTag("inspector"),
                isExpanded = { expanded.getValue(it) },
                onExpandedChange = { key, value -> expanded[key] = value },
            ) { key -> EwmInspectorRow { EwmText("rows of $key") } }
        }) { theme ->
            onNodeWithTag("inspector").assertWidthIsEqualTo(320.dp)
            onNodeWithText("Font")
                .assertRole(Role.Button)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
                .assertMinimumTarget(theme.density)
            onNodeWithText("rows of font").assertIsDisplayed()
            onNodeWithText("Font").performClick()
            assertEquals(false, expanded["font"])
            onAllNodes(hasText("rows of font")).assertCountEquals(0)
            onNodeWithText("Font").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
            onNodeWithText("Font").performClick()
            onNodeWithText("rows of font").assertIsDisplayed()
        }
    }

    // Guide 05 / ADR-0044: the caret's turn is travel. The caret's tag sits inside its rotation
    // layer, so its bounds in root grow at any angle between 0 and 90 degrees (a square turned
    // part-way), and its image shows the angle it is drawn at.

    @Test
    fun caret_underReducedMotion_standsAtItsFinalAngleFromTheFirstFrame() {
        val expanded = mutableStateMapOf("content" to true, "font" to true, "adjust" to true)
        runKitTest(size = size, motion = MotionPolicy.Reduced, content = { inspector(expanded) }) {
            waitForIdle()
            val open = caretImage()
            val (frames, settled) = caretFramesWhile { expanded["content"] = false }
            assertTrue(!settled.sameAs(open), "the caret did not turn when its group folded")
            frames.forEachIndexed { i, frame ->
                assertTrue(frame.sameAs(settled), "caret not at its folded angle on frame ${i + 1}")
            }
            assertNoTravel(EwmInspectorCaretTag) { expanded["content"] = true }
            assertTrue(caretImage().sameAs(open), "the caret did not turn back when its group opened")
        }
    }

    @Test
    fun caret_underFullMotion_turnsThroughTheAnglesBetween() {
        val expanded = mutableStateMapOf("content" to true, "font" to true, "adjust" to true)
        runKitTest(size = size, motion = MotionPolicy.Full, content = { inspector(expanded) }) {
            assertTravels(EwmInspectorCaretTag) { expanded["content"] = false }
            assertTravels(EwmInspectorCaretTag) { expanded["content"] = true }
        }
    }

    @androidx.compose.runtime.Composable
    private fun inspector(expanded: MutableMap<String, Boolean>) = EwmInspector(
        sections,
        isExpanded = { expanded.getValue(it) },
        onExpandedChange = { key, value -> expanded[key] = value },
    ) { key -> EwmInspectorRow { EwmText("rows of $key") } }

    /** The first group's caret as drawn now. */
    private fun ComposeUiTest.caretImage(): PixelMap =
        onAllNodesWithTag(EwmInspectorCaretTag, useUnmergedTree = true)[0].captureToImage().toPixelMap()

    /** Pauses the clock, runs [change], records the caret on each of [count] frames, then lets it settle. */
    private fun ComposeUiTest.caretFramesWhile(count: Int = 12, change: () -> Unit): Pair<List<PixelMap>, PixelMap> {
        waitForIdle()
        mainClock.autoAdvance = false
        val frames = mutableListOf<PixelMap>()
        try {
            runOnUiThread(change)
            repeat(count) {
                mainClock.advanceTimeByFrame()
                frames += caretImage()
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()
        return frames to caretImage()
    }

    private fun PixelMap.sameAs(other: PixelMap): Boolean =
        width == other.width && height == other.height &&
            (0 until width).all { x -> (0 until height).all { y -> this[x, y] == other[x, y] } }

    @Test
    fun wideWindow_headersAreNotButtons() = runKitTest(size = size, content = {
        EwmInspector(sections, width = EwmInspectorWidth.M, collapsible = false, modifier = Modifier.testTag("inspector")) { key ->
            EwmText("rows of $key")
        }
    }) {
        onNodeWithTag("inspector").assertWidthIsEqualTo(360.dp)
        onNodeWithText("Font").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        onNodeWithText("rows of font").assertIsDisplayed()
    }

    /** Pointer: the first row stands off the title row, whose segments fill it nearly to the bottom; Touch has the room already. */
    @Test
    fun firstRow_standsOffTheTitleRow_onPointerOnly() = runKitTestInEveryTheme(size = size, motion = MotionPolicy.Off, content = {
        EwmInspector(sections) { key -> Box(Modifier.testTag("rows-$key").height(20.dp).width(100.dp)) }
    }) { theme ->
        val header = onNodeWithText("Content").getBoundsInRoot()
        val rows = onNodeWithTag("rows-content").getBoundsInRoot()
        val expected = if (theme.density == EwmDensity.Pointer) 4f else 0f
        assertEquals(expected, (rows.top - header.bottom).value, 0.5f, "$theme")
    }

    @Test
    fun page_takesOver_andBackReturnsToTheGroups() {
        var page by mutableStateOf<String?>("export")
        var backs = 0
        runKitTest(size = size, motion = MotionPolicy.Off, content = {
            EwmInspector(sections, pageKey = page, page = {
                EwmInspectorPage(
                    "Export",
                    navigation = { Box(Modifier.testTag("back").width(40.dp).height(40.dp).clickable { backs++; page = null }) },
                    footer = { EwmText("footer") },
                ) { EwmText("export list") }
            }) { key -> EwmText("rows of $key") }
        }) {
            onNodeWithText("Export").assertIsDisplayed()
            onNodeWithText("footer").assertIsDisplayed()
            onAllNodes(hasText("rows of font")).assertCountEquals(0)
            onNodeWithTag("back").performClick()
            assertEquals(1, backs)
            onNodeWithText("rows of font").assertIsDisplayed()
            onAllNodes(hasText("export list")).assertCountEquals(0)
        }
    }

    @Test
    fun tabbed_showsTabsOnePanelAndTheFooter() {
        var selected by mutableStateOf("adjust")
        val tabs = sections.map { EwmToolTab(it.value, it.title, it.icon) }
        runKitTest(size = size, motion = MotionPolicy.Off, content = {
            EwmInspectorTabbed(tabs, selected, { selected = it }, footer = { EwmText("export button") }) { key ->
                EwmText("panel $key")
            }
        }) {
            onNodeWithText("panel adjust").assertIsDisplayed()
            onNodeWithText("export button").assertIsDisplayed()
            onNodeWithText("Font").performClick()
            onNodeWithText("panel font").assertIsDisplayed()
            onAllNodes(hasText("panel adjust")).assertCountEquals(0)
        }
    }

    /**
     * One rhythm for the same panels: the short window's tabbed inspector lays a tool's dock rows out
     * as the phone dock does — 48 rows 0 apart, `space-8` above and below — so a panel looks the same
     * in portrait, split screen and landscape.
     */
    @Test
    fun tabbed_laysThePanelOutWithTheDocksRhythm() {
        val row = EwmSize.Default.rowTouch
        val pad = EwmSpace.Default.space8
        val tabs = sections.map { EwmToolTab(it.value, it.title, it.icon) }
        val rows: @androidx.compose.runtime.Composable () -> Unit = {
            Column(Modifier.testTag("rows")) {
                repeat(3) { EwmDockRow(Modifier.testTag("row$it")) { EwmText("row $it") } }
            }
        }
        // Unclipped: the scroll viewport clips getBoundsInRoot.
        fun androidx.compose.ui.test.ComposeUiTest.box(tag: String): androidx.compose.ui.unit.DpRect {
            val node = onNodeWithTag(tag).fetchSemanticsNode()
            val d = node.layoutInfo.density.density
            val left = (node.positionInRoot.x / d).dp
            val top = (node.positionInRoot.y / d).dp
            return androidx.compose.ui.unit.DpRect(left, top, left + (node.size.width / d).dp, top + (node.size.height / d).dp)
        }
        fun androidx.compose.ui.test.ComposeUiTest.assertRowsZeroApart(where: String) {
            val bounds = (0..2).map { box("row$it") }
            bounds.forEach { assertEquals(row.value, (it.bottom - it.top).value, 0.5f, "$where: a 48 row") }
            bounds.zipWithNext().forEach { (a, b) -> assertEquals(a.bottom.value, b.top.value, 0.5f, "$where: rows 0 apart") }
        }
        // The phone dock: its 1 px line, space-8, the rows, space-8 (dock-panel 160).
        var dockAbove = 0f
        var dockBelow = 0f
        runKitTest(size = DpSize(480.dp, 600.dp), motion = MotionPolicy.Off, content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(tabs, "font", {}, panel = { rows() }, modifier = Modifier.testTag("dock"))
            }
        }) {
            assertRowsZeroApart("dock")
            val dock = onNodeWithTag("dock").getBoundsInRoot()
            val panel = box("rows")
            dockAbove = (panel.top - dock.top - 1.dp).value
            dockBelow = EwmSize.Default.dockPanel.value - dockAbove - (panel.bottom - panel.top).value
        }
        assertEquals(pad.value, dockAbove, 0.5f)
        assertEquals(pad.value, dockBelow, 0.5f)
        // The tabbed inspector, short enough that the panel scrolls: space-8 above at the top,
        // space-8 below once scrolled to the end.
        runKitTest(size = DpSize(480.dp, 250.dp), motion = MotionPolicy.Off, content = {
            EwmInspectorTabbed(tabs, "font", {}, footer = { EwmText("export button") }) { rows() }
        }) {
            assertRowsZeroApart("tabbed")
            val viewport = onNode(hasScrollAction() and hasAnyDescendant(hasTestTag("rows")))
            val viewportBox = viewport.getBoundsInRoot()
            assertEquals(dockAbove, (box("rows").top - viewportBox.top).value, 0.5f, "tabbed: space above the rows")
            viewport.performTouchInput { swipeUp() }
            waitForIdle()
            val end = box("rows")
            assertTrue(end.bottom < viewportBox.bottom, "the panel scrolled to its end")
            assertEquals(dockBelow, (viewportBox.bottom - end.bottom).value, 0.5f, "tabbed: space below the rows")
        }
    }

    @Test
    fun list_showsAtMostFiveRows_andScrollsTheRest() = runKitTest(content = {
        Box(Modifier.width(300.dp)) {
            EwmInspectorList(Modifier.testTag("list")) {
                repeat(8) { Box(Modifier.testTag("row$it").height(30.dp).width(300.dp)) }
            }
        }
    }) {
        onNodeWithTag("list").assertHeightIsEqualTo(150.dp)
    }

    @Test
    fun list_withFewRows_isAsTallAsTheRows() = runKitTest(content = {
        Box(Modifier.width(300.dp)) {
            EwmInspectorList(Modifier.testTag("list")) {
                repeat(2) { Box(Modifier.height(30.dp).width(300.dp)) }
            }
        }
    }) {
        onNodeWithTag("list").assertHeightIsEqualTo(60.dp)
    }
}
