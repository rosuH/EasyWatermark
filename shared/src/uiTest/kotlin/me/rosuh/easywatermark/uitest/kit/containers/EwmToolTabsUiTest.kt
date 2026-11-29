package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabs
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmToolTabsUiTest {

    private val five = listOf(
        EwmToolTab("content", "Content", EwmIcons.ContentText),
        EwmToolTab("font", "Font", EwmIcons.Font),
        EwmToolTab("color", "Color", EwmIcons.Color),
        EwmToolTab("adjust", "Adjust", EwmIcons.Adjust),
        EwmToolTab("tile", "Tile", EwmIcons.Tile),
    )

    @Test
    fun tabs_areSelectableTabs_withTarget_andClickSelects_inEveryTheme() {
        var selected by mutableStateOf("adjust")
        runKitTestInEveryTheme(content = {
            Box(Modifier.width(400.dp)) { EwmToolTabs(five, selected, { selected = it }) }
        }) { theme ->
            onNodeWithText("Adjust").assertRole(Role.Tab).assertIsSelected().assertMinimumTarget(theme.density)
            onNodeWithText("Font").assertRole(Role.Tab).assertIsNotSelected().performClick()
            assertEquals("font", selected)
            onNodeWithText("Font").assertIsSelected()
            onNodeWithText("Adjust").assertIsNotSelected()
            runOnIdle { selected = "adjust" }
        }
    }

    @Test
    fun everyTab_isAFifth_evenWithThree() = runKitTest(content = {
        Box(Modifier.width(408.dp)) {
            EwmToolTabs(listOf(five[0], five[3], five[4]), "content", {})
        }
    }) {
        // (408 - 2 × space-4) / 5 = 80
        onNodeWithText("Content").assertWidthIsEqualTo(80.dp)
        onNodeWithText("Tile").assertWidthIsEqualTo(80.dp)
        onAllNodes(hasText("Font")).assertCountEquals(0)
    }

    @Test
    fun tabs_exposeCollectionPosition() = runKitTest(content = {
        Box(Modifier.width(400.dp)) { EwmToolTabs(five, "adjust", {}) }
    }) {
        onNodeWithText("Adjust").assert(
            SemanticsMatcher("collection item 3") { it.config.getOrNull(SemanticsProperties.CollectionItemInfo)?.columnIndex == 3 },
        )
    }

    @Test
    fun arrows_selectInReadingDirection_homeAndEndJump() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            var selected by mutableStateOf("adjust")
            runKitTest(layoutDirection = direction, content = {
                Box(Modifier.width(400.dp)) { EwmToolTabs(five, selected, { selected = it }) }
            }) {
                onNodeWithText("Adjust").requestFocus()
                onNodeWithText("Adjust").performKeyInput { pressKey(Key.DirectionRight) }
                assertEquals(if (direction == LayoutDirection.Ltr) "tile" else "color", selected)
                onNodeWithText(if (direction == LayoutDirection.Ltr) "Tile" else "Color").performKeyInput { pressKey(Key.MoveHome) }
                assertEquals("content", selected)
                onNodeWithText("Content").performKeyInput { pressKey(Key.MoveEnd) }
                assertEquals("tile", selected)
            }
        }
    }

    @Test
    fun noSelection_selectsNothing() = runKitTest(content = {
        Box(Modifier.width(400.dp)) { EwmToolTabs(five, null, {}) }
    }) {
        five.forEach { onNodeWithText(it.label).assertIsNotSelected() }
    }
}
