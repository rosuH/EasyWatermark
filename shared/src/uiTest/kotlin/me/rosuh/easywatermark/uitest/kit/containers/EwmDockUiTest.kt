package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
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
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmDockUiTest {

    private val tools = listOf(
        EwmToolTab("content", "Content", EwmIcons.ContentText),
        EwmToolTab("adjust", "Adjust", EwmIcons.Adjust),
        EwmToolTab("tile", "Tile", EwmIcons.Tile),
    )

    @Test
    fun rest_showsTheSelectedPanel_over160_andTabsSwitchIt_inEveryTheme() {
        var selected by mutableStateOf("adjust")
        runKitTestInEveryTheme(motion = MotionPolicy.Off, content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(tools, selected, { selected = it }, panel = { tool ->
                    EwmDockRow(Modifier.testTag("row-$tool")) { EwmText("panel $tool") }
                })
            }
        }) {
            onNodeWithText("panel adjust").assertIsDisplayed()
            onNodeWithText("Tile").performClick()
            assertEquals("tile", selected)
            onNodeWithText("panel tile").assertIsDisplayed()
            onAllNodes(hasText("panel adjust")).assertCountEquals(0)
            runOnIdle { selected = "adjust" }
        }
    }

    @Test
    fun panel_keepsDockPanelHeight_withThreeRows_andTheRulerRow() = runKitTest(
        motion = MotionPolicy.Off,
        content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(tools, "adjust", {}, panel = {
                    Box(Modifier.testTag("panel")) {
                        androidx.compose.foundation.layout.Column {
                            EwmDockRow(span = EwmDockRowSpan.FirstWithScale) {
                                Box(Modifier.testTag("ruler").height(56.dp)) { EwmText("ruler") }
                            }
                            EwmDockRow(Modifier.testTag("b")) { EwmText("b") }
                            EwmDockRow { EwmText("c") }
                        }
                    }
                })
            }
        },
    ) {
        // Three rows report 48 each; the ruler's extra space-8 is drawn in the panel's top padding.
        onNodeWithTag("panel").assertHeightIsEqualTo(144.dp)
        val panel = onNodeWithTag("panel").getBoundsInRoot()
        val ruler = onNodeWithTag("ruler").getBoundsInRoot()
        assertEquals((panel.top - 8.dp).value, ruler.top.value, 0.5f, "the ruler row rises into the top padding")
        assertEquals(56f, (ruler.bottom - ruler.top).value, 0.5f, "row + space-8")
        assertEquals(ruler.bottom.value, onNodeWithTag("b").getBoundsInRoot().top.value, 0.5f, "the next row starts where the scale ends")
    }

    @Test
    fun firstWithScale_aRulerThatFitsTheRow_staysAnOrdinaryRow() = runKitTest(
        motion = MotionPolicy.Off,
        content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(tools, "adjust", {}, panel = {
                    Box(Modifier.testTag("panel")) {
                        androidx.compose.foundation.layout.Column {
                            // Pointer's ruler: 32 + space-12 = 44, inside the 48 row.
                            EwmDockRow(span = EwmDockRowSpan.FirstWithScale) {
                                Box(Modifier.testTag("ruler").height(44.dp)) { EwmText("ruler") }
                            }
                            EwmDockRow { EwmText("b") }
                            EwmDockRow { EwmText("c") }
                        }
                    }
                })
            }
        },
    ) {
        onNodeWithTag("panel").assertHeightIsEqualTo(144.dp)
        val panel = onNodeWithTag("panel").getBoundsInRoot()
        assertEquals((panel.top + 2.dp).value, onNodeWithTag("ruler").getBoundsInRoot().top.value, 0.5f, "centred in its own row, nothing raised")
    }

    @Test
    fun expanded_showsTheLibrary_andKeepsTheTabs() = runKitTest(
        size = DpSize(480.dp, 900.dp),
        motion = MotionPolicy.Off,
        content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(
                    tools,
                    "content",
                    {},
                    panel = { EwmText("panel") },
                    state = EwmDockState.Expanded,
                    windowHeight = 800.dp,
                    libraryTitle = "Stickers",
                    library = { Box(Modifier.testTag("library").fillMaxSize()) },
                )
            }
        },
    ) {
        onNodeWithText("Stickers").assertIsDisplayed()
        onNodeWithText("Adjust").assertIsDisplayed()
        onAllNodes(hasText("panel")).assertCountEquals(0)
        // 0.48 × 800 = 384 high, minus the 52 header and the 16 bottom padding.
        onNodeWithTag("library").assertHeightIsEqualTo(384.dp - 52.dp - 16.dp)
    }

    @Test
    fun typing_hidesPanelAndTabs_andTheTemplateListTakesTheKeyboardsPlace() {
        var open by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Off, content = {
            Box(Modifier.width(390.dp)) {
                EwmDock(
                    tools,
                    "content",
                    {},
                    panel = { EwmText("panel") },
                    state = EwmDockState.Typing(templatesOpen = open),
                    keyboardHeight = 200.dp,
                    input = { EwmText("input") },
                    templates = { EwmText("template one") },
                )
            }
        }) {
            onNodeWithText("input").assertIsDisplayed()
            onAllNodes(hasText("Adjust")).assertCountEquals(0)
            onAllNodes(hasText("panel")).assertCountEquals(0)
            onAllNodes(hasText("template one")).assertCountEquals(0)
            runOnIdle { open = true }
            onNodeWithText("template one").assertIsDisplayed()
        }
    }

    @Test
    fun float_showsOnlyTheTabs_untilAToolOpens_thenItsPanelRisesAboveThem() {
        var selected by mutableStateOf<String?>(null)
        runKitTest(motion = MotionPolicy.Off, content = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.width(390.dp).padding(top = 200.dp)) {
                    EwmDock(tools, selected, { selected = it }, panel = { tool -> EwmText("panel $tool") }, modifier = Modifier.testTag("dock"), float = true)
                }
            }
        }) {
            onAllNodes(hasText("panel adjust")).assertCountEquals(0)
            onNodeWithTag("dock").assertHeightIsAtLeast(60.dp)
            onNodeWithText("Adjust").performClick()
            val panel = onNodeWithText("panel adjust").assertIsDisplayed().getBoundsInRoot()
            val dock = onNodeWithTag("dock").getBoundsInRoot()
            assertTrue(panel.bottom <= dock.top, "the float panel sits above the tabs")
        }
    }
}
