@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridTile
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/** The kit items of phase 5-Z (the large-window editor's finish); each fails on the code before its fix. */
class KitPhase5ZFixesUiTest {
    private val labels = EwmStickerGridLabels("No sticker", "Import image", "All stickers", "All stickers", "Mine", "Built-in")
    private val builtIns = List(16) { EwmStickerGridItem("b$it", "Built-in $it", null, familyStart = it % 4 == 0) }

    /** Item 10: closed overlays add no node to the layout they sit in, so a `spacedBy` column keeps one gap. */
    @Test
    fun closedOverlays_takeNoPartInTheParentsArrangement() = runKitTest(
        KitTheme.DarkPointer,
        motion = MotionPolicy.Off,
        content = {
            Column(Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(10.dp).testTag("above"))
                EwmMenu(false, {}, contentDescription = "Menu") { EwmMenuItem("Edit", {}) }
                EwmMenu(false, {}, contentDescription = "Menu", anchor = EwmMenuAnchor.AtWindow(Offset(4f, 4f))) { EwmMenuItem("Edit", {}) }
                EwmPopover(false, {}, contentDescription = "Fonts") {}
                EwmConfirmPopover(false, {}, title = "Delete?", confirmText = "Delete", onConfirm = {}, dismissText = "Cancel")
                EwmConfirmPopover(false, {}, title = "Delete?", confirmText = "Delete", onConfirm = {}, dismissText = "Cancel", anchorBounds = IntRect(0, 0, 10, 10))
                Box(Modifier.fillMaxWidth().height(10.dp).testTag("below"))
            }
        },
    ) {
        val gap = onNodeWithTag("below").getBoundsInRoot().top - onNodeWithTag("above").getBoundsInRoot().bottom
        assertEquals(8f, gap.value, 0.5f, "one gap between the two boxes, got $gap")
    }

    /** Item 10: without a probe the Popover still knows its anchor (at least the trigger's width) and a menu at a point opens there. */
    @Test
    fun overlays_sizeAndPlaceAgainstTheLayoutTheyAreIn_withoutAProbe() = runKitTest(
        KitTheme.DarkPointer,
        size = DpSize(600.dp, 600.dp),
        motion = MotionPolicy.Off,
        content = {
            Column {
                Box(Modifier.width(300.dp).height(32.dp).testTag("trigger")) {
                    EwmPopover(true, {}, contentDescription = "Fonts", modifier = Modifier.testTag("popover")) {
                        Box(Modifier.width(40.dp).height(40.dp))
                    }
                }
                Box(Modifier.width(200.dp).height(200.dp).testTag("area")) {
                    EwmMenu(true, {}, contentDescription = "Menu", anchor = EwmMenuAnchor.At(Offset(30f, 40f)), modifier = Modifier.testTag("menu")) {
                        EwmMenuItem("Remove", {})
                    }
                }
            }
        },
    ) {
        waitForIdle()
        val trigger = onNodeWithTag("trigger").fetchSemanticsNode().boundsInWindow
        val popover = onNodeWithTag("popover").fetchSemanticsNode().boundsInWindow
        assertTrue(popover.width >= trigger.width - 1f, "the Popover is at least as wide as its trigger: $popover vs $trigger")
        assertTrue(abs(popover.top - (trigger.bottom + 4f)) < 1.5f, "space-4 under the trigger: $popover vs $trigger")
        val area = onNodeWithTag("area").fetchSemanticsNode().boundsInWindow
        val menu = onNodeWithTag("menu").fetchSemanticsNode().boundsInWindow
        assertTrue(abs(menu.left - (area.left + 30f)) < 1.5f && abs(menu.top - (area.top + 40f + 4f)) < 1.5f, "at the point: $menu in $area")
    }

    /** Item 7: the confirm overload takes the verb's variant and both buttons' tags, as EwmDialog does. */
    @Test
    fun confirmPopover_overloadTagsTheButtons_andTakesTheVariant() {
        var confirmed = 0
        var dismissed = 0
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Off, content = {
            Box {
                EwmConfirmPopover(
                    expanded = true,
                    onDismissRequest = { dismissed++ },
                    title = "Use this template?",
                    confirmText = "Use",
                    onConfirm = { confirmed++ },
                    dismissText = "Cancel",
                    confirmVariant = EwmButtonVariant.Primary,
                    confirmTestTag = "confirm",
                    dismissTestTag = "dismiss",
                )
            }
        }) {
            onNodeWithTag("confirm").performClick()
            onNodeWithTag("dismiss").performClick()
            assertEquals(1, confirmed)
            assertEquals(1, dismissed)
        }
    }

    /** Item 6: the row's own full-text Tooltip on Pointer, only when the text is cut. */
    @Test
    fun templateRow_showsTheFullTextOnlyWhenCut() {
        val short = "Do not repost"
        val long = "© EasyWatermark sample — for review only, do not forward or repost anywhere, thank you"
        val lines = "One\nTwo\nThree"
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Off, content = {
            Column(Modifier.width(240.dp)) {
                EwmTemplateRow(short, {}, Modifier.testTag("short"))
                EwmTemplateRow(long, {}, Modifier.testTag("long"))
                EwmTemplateRow(lines, {}, Modifier.testTag("lines"))
            }
        }) {
            mainClock.autoAdvance = false
            fun hover(tag: String) {
                onNodeWithTag(tag).performMouseInput { moveTo(Offset(20f, center.y)) }
                mainClock.advanceTimeBy(800)
            }
            hover("short")
            onAllNodes(hasText(short)).assertCountEquals(0)
            hover("long")
            onAllNodes(hasText(long)).assertCountEquals(1)
            hover("lines")
            onAllNodes(hasText(lines)).assertCountEquals(1)
        }
        // Touch: the long press is the row's menu, never a bubble.
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
            Column(Modifier.width(240.dp)) { EwmTemplateRow(long, {}, Modifier.testTag("long")) }
        }) {
            mainClock.autoAdvance = false
            onNodeWithTag("long").performMouseInput { moveTo(Offset(20f, center.y)) }
            mainClock.advanceTimeBy(800)
            onAllNodes(hasText(long)).assertCountEquals(0)
        }
    }

    /** Item 8: a glyph-only segment names itself in a Tooltip on Pointer (and only there). */
    @Test
    fun segmentedControl_glyphOnlySegmentsShowTheirNameOnPointer() {
        val items = listOf(
            EwmSegment("regular", "Regular weight", glyph = EwmSegmentGlyph(), showLabel = false),
            EwmSegment("bold", "Bold weight", glyph = EwmSegmentGlyph(bold = true), showLabel = false),
            EwmSegment("text", "Labelled"),
        )
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Off, content = {
            EwmSegmentedControl(items, "regular", {}, "Weight", Modifier.width(300.dp), itemTestTag = { it })
        }) {
            mainClock.autoAdvance = false
            onNodeWithTag("bold").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(800)
            onAllNodes(hasText("Bold weight")).assertCountEquals(1)
            onNodeWithTag("text").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(800)
            onAllNodes(hasText("Bold weight")).assertCountEquals(0)
            // A drawn label gets no bubble: one text node, the label itself.
            onAllNodes(hasText("Labelled")).assertCountEquals(1)
        }
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
            EwmSegmentedControl(items, "regular", {}, "Weight", Modifier.width(300.dp), itemTestTag = { it })
        }) {
            mainClock.autoAdvance = false
            onNodeWithTag("bold").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(800)
            onAllNodes(hasText("Bold weight")).assertCountEquals(0)
        }
    }

    /** Item 9: the swatches without their custom well; Touch rows of four then three. */
    @Test
    fun colorSwatches_withoutTheCustomWell() {
        listOf(KitTheme.DarkPointer, KitTheme.DarkTouch).forEach { theme ->
            runKitTest(theme, motion = MotionPolicy.Off, content = {
                EwmColorSwatches(
                    selected = EwmSwatch.Custom,
                    customColor = Color.Red,
                    onSelect = {},
                    itemTestTag = { if (it is EwmSwatch.Preset) "p${it.index}" else "custom" },
                    includeCustom = false,
                )
            }) {
                onNodeWithTag("custom").assertDoesNotExist()
                (0 until 7).forEach { onNodeWithTag("p$it").assertExists() }
                // Custom selects nothing here.
                (0 until 7).forEach { onNodeWithTag("p$it").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false)) }
                if (theme == KitTheme.DarkTouch) {
                    val first = onNodeWithTag("p0").getBoundsInRoot()
                    val fifth = onNodeWithTag("p4").getBoundsInRoot()
                    val seventh = onNodeWithTag("p6").getBoundsInRoot()
                    assertTrue(fifth.top >= first.bottom && abs((fifth.left - first.left).value) < 1f, "four to a row")
                    assertEquals(fifth.top, seventh.top, "the last three share the second row")
                }
            }
        }
    }

    /** Item 9: the hex field's chip carries its own tag (the picker toggle), apart from the field. */
    @Test
    fun hexField_chipTestTagTagsTheChip() {
        var toggles = 0
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Off, content = {
            EwmHexField(
                Color(0xFFFFB800),
                {},
                "Colour",
                Modifier.testTag("field"),
                chip = EwmHexChip.Toggle(false) { toggles++ },
                chipTestTag = "chip",
            )
        }) {
            onNode(hasTestTag("chip") and hasClickAction() and hasContentDescription("Color picker") and hasAnyAncestor(hasTestTag("field")), useUnmergedTree = true)
                .performClick()
            assertEquals(1, toggles)
        }
    }

    /**
     * Items 9 and 11: a user sticker's removal reports what the confirmation stands against: the
     * hover badge's bounds, or the tile's for the Delete key (Pointer) and the screen reader's
     * "Delete sticker" action; nothing in manage mode.
     */
    @Test
    fun stickerTile_removeReportsTheBadgeOrTheTile_keyAndActionToo() {
        val removed = mutableListOf<Pair<Any, IntRect>>()
        val mine = listOf(EwmStickerGridItem("a", "Sticker 1", null), EwmStickerGridItem("b", "Sticker 2", null))
        val tag: (EwmStickerGridTile) -> String = { if (it is EwmStickerGridTile.Sticker) "s-${it.key}" else it.toString() }
        runKitTest(KitTheme.DarkPointer, size = DpSize(400.dp, 800.dp), motion = MotionPolicy.Off, content = {
            EwmStickerGrid(
                mine = mine, builtIns = builtIns, applied = null, labels = labels,
                onApply = {}, onClear = {}, onImport = {}, modifier = Modifier.width(320.dp),
                itemTestTag = tag, onRemoveAt = { key, bounds -> removed += key to bounds },
            )
        }) {
            val tile = onNodeWithTag("s-a").fetchSemanticsNode().boundsInWindow
            onNodeWithTag("s-a").performMouseInput { moveTo(center) }
            waitForIdle()
            onNode(hasContentDescription("Delete sticker"), useUnmergedTree = true).performClick()
            val badge = removed.single()
            assertEquals("a", badge.first)
            assertTrue(badge.second.width < tile.width / 2 && badge.second.right >= tile.right.toInt() - 1, "the badge's own bounds: ${badge.second} on $tile")

            // The choice tiles are one Tab stop: reach b with the arrows (无 → a → b; 导入 is its own stop).
            onNodeWithTag("None").onChildAt(0).performSemanticsAction(SemanticsActions.RequestFocus)
            onNode(isFocused()).performKeyInput {
                pressKey(Key.DirectionRight)
                pressKey(Key.DirectionRight)
            }
            onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
            assertEquals("b", removed.last().first)
            val tileB = onNodeWithTag("s-b").fetchSemanticsNode().boundsInWindow
            assertTrue(abs(removed.last().second.left - tileB.left) <= 1f && abs(removed.last().second.width - tileB.width) <= 1f, "the tile for the key")

            val action = onNodeWithTag("s-a").onChildAt(0).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            assertEquals(listOf("Delete sticker"), action.map { it.label })
            action.single().action()
            assertEquals("a", removed.last().first)
        }
        // Built-ins and the special tiles have no such action.
        runKitTest(KitTheme.DarkTouch, size = DpSize(400.dp, 800.dp), motion = MotionPolicy.Off, content = {
            EwmStickerGrid(
                mine = mine, builtIns = builtIns, applied = null, labels = labels,
                onApply = {}, onClear = {}, onImport = {}, modifier = Modifier.width(320.dp),
                itemTestTag = tag, onRemoveAt = { key, bounds -> removed += key to bounds },
            )
        }) {
            onNodeWithTag("s-b0").onChildAt(0).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
            // Touch screen readers still have it on the user's own (the badge is pointer-only).
            onNodeWithTag("s-a").onChildAt(0).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        }
    }

    /** Item 2: the library reports where the applied sticker's row is placed, in its own pixels. */
    @Test
    fun stickerGrid_reportsTheAppliedRow() {
        var row: Pair<Float, Float>? = null
        runKitTest(KitTheme.DarkTouch, size = DpSize(400.dp, 1200.dp), motion = MotionPolicy.Off, content = {
            EwmStickerGrid(
                mine = emptyList(), builtIns = builtIns, applied = "b9", labels = labels,
                onApply = {}, onClear = {}, onImport = {}, modifier = Modifier.width(320.dp).testTag("grid"),
                itemTestTag = { if (it is EwmStickerGridTile.Sticker) "s-${it.key}" else it.toString() },
                onAppliedRowPlaced = { top, bottom -> row = top to bottom },
            )
        }) {
            val grid = onNodeWithTag("grid").getBoundsInRoot()
            val tile = onNodeWithTag("s-b9").getBoundsInRoot()
            val (top, bottom) = assertNotNull(row)
            assertEquals((tile.top - grid.top).value, top, 1f)
            assertEquals((tile.bottom - grid.top).value, bottom, 1f)
        }
    }

    /** Item 12: a font row is 44 on Pointer and 54 on Touch whatever the sample face's own line metrics. */
    @Test
    fun fontRow_heightFollowsTheTypeTokens_notTheFont() {
        listOf(KitTheme.DarkPointer to 44f, KitTheme.DarkTouch to 54f).forEach { (theme, height) ->
            runKitTest(theme, motion = MotionPolicy.Off, content = {
                Column(Modifier.width(320.dp)) {
                    EwmFontRow("System default", "图片仅供测试 Sample", {}, Modifier.testTag("plain"))
                    EwmFontRow("Serif", "图片仅供测试 Sample", {}, Modifier.testTag("serif"), sampleFamily = FontFamily.Serif, selected = true)
                    EwmFontRow("Mono", "Sample", {}, Modifier.testTag("mono"), sampleFamily = FontFamily.Monospace, loading = true)
                }
            }) {
                listOf("plain", "serif", "mono").forEach {
                    assertEquals(height, onNodeWithTag(it).getBoundsInRoot().height.value, 0.5f, "$theme $it")
                }
            }
        }
    }
}
