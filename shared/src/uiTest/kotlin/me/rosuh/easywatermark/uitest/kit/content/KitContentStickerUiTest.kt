@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.EwmHaptics
import me.rosuh.easywatermark.ui.haptics.ProvideEwmHaptics
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionGlyphTag
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManage
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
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

    private val rowTag: (EwmStickerGridTile) -> String = { tile ->
        when (tile) {
            EwmStickerGridTile.None -> "none"
            EwmStickerGridTile.Import -> "import"
            EwmStickerGridTile.All -> "all"
            is EwmStickerGridTile.Sticker -> "s-${tile.key}"
        }
    }

    @Test
    fun grid_row_endsInAll() {
        var opened = 0
        runKitTest(content = {
            EwmStickerGrid(mine, builtIns, "b5", labels, {}, {}, {}, Modifier.width(358.dp), layout = EwmStickerGridLayout.Row, onOpenAll = { opened++ })
        }) {
            // 358 wide (a 390 phone less its gutters): 无 and 导入 on the rail, the applied one first and two
            // more in wells, then "+N" for the six stickers not shown.
            onNodeWithContentDescription("Built-in 5").assertIsSelected()
            onNodeWithContentDescription("None").assertRole(Role.RadioButton).assertIsNotSelected()
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).assertCountEquals(6)
            onNodeWithText("+6").assertIsDisplayed()
            onNodeWithContentDescription("All stickers").assertRole(Role.Button).assertClickFires { opened }
        }
    }

    @Test
    fun grid_row_railThenSquareWells_edgeToEdge() = runKitTest(content = {
        Box(Modifier.width(358.dp).height(96.dp).testTag("frame"), contentAlignment = Alignment.Center) {
            EwmStickerGrid(
                mine, builtIns, "b5", labels, {}, {}, {}, layout = EwmStickerGridLayout.Row, itemTestTag = rowTag,
            )
        }
    }) {
        val none = boundsInFrame("none")
        val import = boundsInFrame("import")
        val wells = listOf("s-b5", "s-m0", "s-b0", "all").map { boundsInFrame(it) }
        // The rail: 无 over 导入, each a whole 48 × 48 touch target, the two filling the 96 double row.
        listOf(none, import).forEach {
            assertNear(0f, it.left.value, "rail on the left edge")
            assertNear(48f, it.width.value, "rail width")
            assertNear(48f, it.height.value, "rail target height")
        }
        assertNear(0f, none.top.value, "无's target reaches the row's top")
        assertNear(none.bottom.value, import.top.value, "the targets meet")
        assertNear(96f, import.bottom.value, "导入's target reaches the row's bottom")
        // The wells: square, equal, 12 after the rail, 8 apart, the last on the right edge.
        val edge = (358f - 48f - 12f - 3 * 8f) / 4
        wells.forEach {
            assertNear(edge, it.width.value, "well width")
            assertNear(edge, it.height.value, "wells are square")
            assertNear(wells[0].top.value, it.top.value, "wells share a top")
        }
        assertNear(none.right.value + 12f, wells[0].left.value, "12 after the rail")
        wells.zipWithNext { a, b -> assertNear(a.right.value + 8f, b.left.value, "8 between wells") }
        assertNear(358f, wells.last().right.value, "the last well on the right edge")
        // The block (and the drawn rail, a well high) sits in the middle of the 96 double row.
        assertNear((96f - edge) / 2, wells[0].top.value, "centred in the double row")
        onNodeWithTag("none").onChildAt(0).assertMinimumTarget(KitTheme.DarkTouch.density)
        onNodeWithTag("import").onChildAt(0).assertMinimumTarget(KitTheme.DarkTouch.density)
    }

    @Test
    fun grid_row_capacityFollowsTheWidth() {
        mapOf(288 to 2, 328 to 3, 358 to 3, 398 to 4).forEach { (width, stickers) ->
            runKitTest(content = {
                EwmStickerGrid(
                    mine, builtIns, null, labels, {}, {}, {}, Modifier.width(width.dp),
                    layout = EwmStickerGridLayout.Row, itemTestTag = rowTag,
                )
            }) {
                onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).assertCountEquals(stickers + 3)
                onNodeWithText("+${builtIns.size + mine.size - stickers}").assertIsDisplayed()
            }
        }
    }

    @Test
    fun grid_row_pointerInspector_twoWellsCappedAt72() = runKitTest(theme = KitTheme.DarkPointer, content = {
        EwmStickerGrid(
            mine, builtIns, null, labels, {}, {}, {}, Modifier.width(296.dp).testTag("frame"),
            layout = EwmStickerGridLayout.Row, itemTestTag = rowTag,
        )
    }) {
        // The tabbed inspector's content width: two stickers and "+N", the wells at their 72 cap, spread
        // edge to edge. Pointer targets (28) fit inside the drawn rail, so the row is a well high.
        val wells = listOf("s-m0", "s-b0", "all").map { boundsInFrame(it) }
        wells.forEach { assertNear(72f, it.width.value, "well width") }
        assertNear(296f, wells.last().right.value, "the last well on the right edge")
        val none = boundsInFrame("none")
        val import = boundsInFrame("import")
        assertNear(48f, none.width.value, "rail width")
        assertNear(wells[0].top.value, none.top.value, "rail top")
        assertNear(wells[0].bottom.value, import.bottom.value, "rail bottom")
        assertNear(72f, boundsInFrame("frame").height.value, "the row is a well high")
        onNodeWithText("+7").assertIsDisplayed()
    }

    @Test
    fun grid_row_allShowsACaret_whenEverySticker_fits() {
        var opened = 0
        runKitTest(content = {
            EwmStickerGrid(
                emptyList(), builtIns.take(2), null, labels, {}, {}, {}, Modifier.width(358.dp),
                layout = EwmStickerGridLayout.Row, onOpenAll = { opened++ }, itemTestTag = rowTag,
            )
        }) {
            // Nothing hidden: no "+0"; the well shows the caret and still opens the library.
            onAllNodes(hasText("+", substring = true)).assertCountEquals(0)
            onNode(hasTestTag(EwmStickerActionGlyphTag) and hasAnyAncestor(hasTestTag("all")), useUnmergedTree = true).assertExists()
            onNodeWithContentDescription("All stickers").assertClickFires { opened }
        }
    }

    @Test
    fun grid_row_selectedSemantics_stickerAndNone() {
        var applied by mutableStateOf<Any?>("b1")
        runKitTest(content = {
            EwmStickerGrid(
                emptyList(), builtIns, applied, labels, { applied = it }, { applied = null }, {}, Modifier.width(358.dp),
                layout = EwmStickerGridLayout.Row,
            )
        }) {
            onNodeWithContentDescription("Built-in 1").assertRole(Role.RadioButton).assertIsSelected()
            onNodeWithContentDescription("None").assertRole(Role.RadioButton).assertIsNotSelected()
            onNodeWithContentDescription("Import").assertRole(Role.Button)
            onNodeWithContentDescription("None").performClick()
            assertEquals(null, applied)
            onNodeWithContentDescription("None").assertIsSelected()
            onNodeWithContentDescription("Built-in 1").assertIsNotSelected()
            // The applied one stays where it was: the order is taken when the row appears, not per pick.
            onNodeWithContentDescription("Built-in 2").performClick()
            assertEquals("b2", applied)
            onNodeWithContentDescription("Built-in 2").assertIsSelected()
            onNodeWithContentDescription("Built-in 1").assertExists()
        }
    }

    @Test
    fun grid_row_aPickTicksOnce_actionsDoNot_longPressManages() {
        val haptics = RowRecordingHaptics()
        var applied by mutableStateOf<Any?>("b1")
        var managed: Any? = null
        var opened = 0
        var imported = 0
        runKitTest(content = {
            ProvideEwmHaptics(haptics) {
                EwmStickerGrid(
                    mine, builtIns, applied, labels, { applied = it }, { applied = null }, { imported++ }, Modifier.width(358.dp),
                    layout = EwmStickerGridLayout.Row, onOpenAll = { opened++ }, onEnterManage = { managed = it },
                    itemTestTag = rowTag,
                )
            }
        }) {
            onNodeWithTag("s-b0").onChildAt(0).performTouchInput { click() }
            runOnIdle { assertEquals(listOf(EwmHapticEvent.Select), haptics.events) }
            onNodeWithTag("s-b0").onChildAt(0).performTouchInput { click() }
            runOnIdle { assertEquals(listOf(EwmHapticEvent.Select), haptics.events, "the applied sticker does not tick") }
            onNodeWithTag("none").onChildAt(0).performTouchInput { click() }
            runOnIdle { assertEquals(List(2) { EwmHapticEvent.Select }, haptics.events, "None is a pick") }
            onNodeWithTag("import").onChildAt(0).performTouchInput { click() }
            onNodeWithTag("all").onChildAt(0).performTouchInput { click() }
            runOnIdle {
                assertEquals(1, imported)
                assertEquals(1, opened)
                assertEquals(2, haptics.events.size, "Import and +N do not tick")
            }
            onNodeWithTag("s-m0").onChildAt(0).performTouchInput { longClick() }
            runOnIdle {
                assertEquals("m0", managed)
                assertEquals(EwmHapticEvent.LongPress, haptics.events.last(), "a long press on own sticker plays its haptic")
            }
        }
    }

    private fun ComposeUiTest.boundsInFrame(tag: String): DpRect {
        val frame = onNodeWithTag("frame").getUnclippedBoundsInRoot()
        val it = onNodeWithTag(tag).getUnclippedBoundsInRoot()
        return DpRect(it.left - frame.left, it.top - frame.top, it.right - frame.left, it.bottom - frame.top)
    }

    /** Within a pixel: the test window's density is 1, so a 68.5 well lays out 68 or 69 wide. */
    private fun assertNear(expected: Float, actual: Float, what: String) =
        assertTrue(abs(expected - actual) <= 1f, "$what: expected $expected, was $actual")
}

/** Records what the row asked the window's haptics to play. */
private class RowRecordingHaptics : EwmHaptics {
    val events = mutableListOf<EwmHapticEvent>()
    override fun perform(event: EwmHapticEvent) {
        events += event
    }
}
