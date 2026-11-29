package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorList
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorPage
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSection
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorTabbed
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme
import kotlin.test.Test
import kotlin.test.assertEquals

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
