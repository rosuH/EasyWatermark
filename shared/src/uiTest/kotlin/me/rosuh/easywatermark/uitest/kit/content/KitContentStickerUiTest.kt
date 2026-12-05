@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit.content

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManage
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

class KitContentStickerUiTest {

    private val labels = EwmStickerGridLabels("None", "Import", "All", "All stickers", "Mine", "Built-in")
    private val builtIns = List(8) { EwmStickerGridItem("b$it", "Built-in $it", null, familyStart = it % 4 == 0) }
    private val mine = listOf(EwmStickerGridItem("m0", "Mine 0", null))

    @Test
    fun tile_everyTheme_everyVariantRenders_radioWithTarget() = runKitTestInEveryTheme(
        content = {
            Row {
                EwmStickerTile(null, "applied", true, {}, Modifier.width(80.dp))
                EwmStickerTile(null, "busy", false, {}, Modifier.width(80.dp), busy = true)
                EwmStickerTile(null, "inert", true, {}, Modifier.width(80.dp), manage = EwmStickerManage.Inert)
                EwmStickerTile(null, "checked", false, {}, Modifier.width(80.dp), manage = EwmStickerManage.Checked)
                EwmStickerActionTile(EwmStickerActionKind.None, "None", {}, Modifier.width(80.dp), selected = true)
                EwmStickerActionTile(EwmStickerActionKind.All, "All", {}, Modifier.width(80.dp), contentDescription = "All stickers")
            }
        },
    ) { theme ->
        onNodeWithContentDescription("applied").assertRole(Role.RadioButton).assertIsSelected().assertMinimumTarget(theme.density)
        onNodeWithContentDescription("checked").assertRole(Role.Checkbox)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        onNodeWithContentDescription("All stickers").assertRole(Role.Button)
        onNodeWithText("None").assertIsDisplayed()
    }

    @Test
    fun tile_clickApplies_inertAndBusyIgnore_longPressEntersManage() {
        var clicks = 0
        var longs = 0
        runKitTest(content = {
            Row {
                EwmStickerTile(null, "live", false, { clicks++ }, Modifier.width(80.dp).testTag("live"), onLongClick = { longs++ })
                EwmStickerTile(null, "inert", false, { clicks++ }, Modifier.width(80.dp).testTag("inert"), manage = EwmStickerManage.Inert)
                EwmStickerTile(null, "busy", false, { clicks++ }, Modifier.width(80.dp).testTag("busy"), busy = true)
            }
        }) {
            onNodeWithContentDescription("live").assertClickFires { clicks }
            onNodeWithContentDescription("inert").assertClickIgnored { clicks }
            onNodeWithContentDescription("busy").assertClickIgnored { clicks }
            onNodeWithTag("live").performTouchInput { longClick() }
            assertEquals(1, longs)
        }
    }

    @Test
    fun grid_library_appliesClearsAndImports() {
        var applied: Any? = "b1"
        var imports = 0
        runKitTestInEveryTheme(
            motion = MotionPolicy.Off,
            content = {
                EwmStickerGrid(mine, builtIns, "b1", labels, { applied = it }, { applied = null }, { imports++ }, Modifier.width(360.dp))
            },
        ) {
            onNodeWithContentDescription("Built-in 1").assertIsSelected()
            onNodeWithContentDescription("Built-in 3").performClick()
            assertEquals("b3", applied)
            onNodeWithText("None").performClick()
            assertEquals(null, applied)
            onNodeWithText("Import").performClick()
            onNodeWithText("Mine").assertIsDisplayed()
            onNodeWithText("Built-in").assertIsDisplayed()
        }
        assertEquals(4, imports)
    }

    @Test
    fun grid_withoutMine_showsNoSectionLabels() = runKitTest(content = {
        EwmStickerGrid(emptyList(), builtIns, null, labels, {}, {}, {}, Modifier.width(360.dp))
    }) {
        onNodeWithText("None").assertIsSelected()
        onAllNodes(hasText("Mine")).assertCountEquals(0)
        onAllNodes(hasText("Built-in")).assertCountEquals(0)
    }

    @Test
    fun grid_manage_ownStickersToggle_othersInert() {
        var toggled: Any? = null
        var applied = 0
        runKitTest(content = {
            EwmStickerGrid(
                mine, builtIns, "b1", labels, { applied++ }, {}, {}, Modifier.width(360.dp),
                manage = emptySet(), onToggle = { toggled = it },
            )
        }) {
            onNodeWithContentDescription("Mine 0").assertRole(Role.Checkbox).performClick()
            assertEquals("m0", toggled)
            // The applied built-in loses its highlight and takes no input while managing.
            onNodeWithContentDescription("Built-in 1").assertIsNotSelected().assertClickIgnored { applied }
        }
    }

    @Test
    fun grid_row_endsInAll() {
        var opened = 0
        runKitTest(content = {
            EwmStickerGrid(mine, builtIns, "b5", labels, {}, {}, {}, Modifier.width(358.dp), layout = EwmStickerGridLayout.Row, onOpenAll = { opened++ })
        }) {
            // 358 wide: five tiles at least as wide as the row is high: 无, 导入, the applied one first, one more, 全部.
            onNodeWithContentDescription("Built-in 5").assertIsSelected()
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).assertCountEquals(5)
            onNodeWithContentDescription("All stickers").assertClickFires { opened }
        }
    }
}
