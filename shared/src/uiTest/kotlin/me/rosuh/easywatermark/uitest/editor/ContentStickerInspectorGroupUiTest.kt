@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker
import me.rosuh.easywatermark.ui.editor.tools.sticker.ContentStickerInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.editor.tools.sticker.stickerLibraryRowSpan
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The inspector's Content group in sticker mode (UI refresh 5D; EditorDesktopSticker, EditorTablet,
 * StickerGrid, StickerTile, ADR-0041 amendment on inspector windows), driven in the real inspector
 * shell through `EditorScreen` at 1280 × 800 Pointer and 1024 × 1366 Touch: the inline library and
 * its tiles' writes, the list presentation, manage mode with the pinned foot, the confirmations
 * (Popover on Pointer, Dialog on Touch), the hover badge and the context menu, keyboard, the folded
 * header's mode control, and the reveal of the applied row on switching to sticker mode only.
 */
class ContentStickerInspectorGroupUiTest {
    private val photo = ImageInfoUi(MediaRef("/tmp/sticker-inspector-photo.jpg"), width = 4000, height = 3000)
    private val desktop = DpSize(1280.dp, 800.dp)
    private val tablet = DpSize(1024.dp, 1366.dp)

    private class Host(size: DpSize, stickers: List<Sticker> = emptyList(), icon: MediaRef = MediaRef.Empty, mode: WatermarkMode = WatermarkMode.Image) {
        var size by mutableStateOf(size)
        var waterMark by mutableStateOf(WaterMark.default.copy(markMode = mode, iconUri = icon))
        var stickers by mutableStateOf(stickers)
        val calls = mutableListOf<String>()
        var backEnabled = false
        var onBack: () -> Unit = {}

        fun builtInRef(sticker: BuiltInSticker) = MediaRef("/tmp/icons/icon-builtin-${sticker.storageKey}.png")

        val binding: EditorStickerBinding
            get() = EditorStickerBinding(
                stickers = stickers,
                onApplyBuiltIn = { sticker, _ ->
                    calls += "builtIn:${sticker.key}"
                    waterMark = waterMark.copy(iconUri = builtInRef(sticker))
                },
                onApplyUser = { sticker ->
                    calls += "user:${sticker.id}"
                    waterMark = waterMark.copy(iconUri = sticker.icon)
                },
                onImport = { calls += "import" },
                onDelete = { targets ->
                    calls += "delete:${targets.joinToString(",") { it.id }}"
                    stickers = stickers.filter { s -> targets.none { it.id == s.id } }
                },
                onReload = { calls += "reload" },
            )
    }

    private fun sticker(id: String) = Sticker(id, MediaRef("/tmp/icons/icon-$id.png"))

    @Composable
    private fun Shell(host: Host, theme: KitTheme, layoutDirection: LayoutDirection = LayoutDirection.Ltr) {
        KitTestHost(theme, host.size, MotionPolicy.Off, layoutDirection) {
            EditorScreen(
                imageList = listOf(photo),
                waterMark = host.waterMark,
                selectedImage = photo,
                templates = emptyList(),
                icons = EditorUiIcons(
                    back = SharedProductDrawables.backPainter(),
                    addMoreImages = SharedProductDrawables.pickerImagePainter(),
                    save = SharedProductDrawables.savePainter(),
                    about = SharedProductDrawables.aboutPainter(),
                    templateList = SharedProductDrawables.templateListPainter(),
                ),
                preview = { modifier -> Box(modifier.testTag("testPreview")) },
                thumbnail = { _, _, modifier -> Box(modifier) },
                optionItem = { _, _ -> },
                colorOption = { _, _, _ -> },
                iconOption = { _, _, _ -> },
                onBack = {},
                onAddMoreImages = {},
                onShowSaveDialog = {},
                onGoAboutScreen = null,
                onImageSelected = {},
                onConfigChange = { change ->
                    host.calls += "config:${change::class.simpleName}"
                    if (change is WatermarkConfigChange.MarkMode) host.waterMark = host.waterMark.copy(markMode = change.mode)
                },
                onUseTemplate = {},
                onAddTemplate = {},
                onUpdateTemplate = {},
                onDeleteTemplate = {},
                layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
                onClearWatermark = {
                    host.calls += "clear"
                    host.waterMark = host.waterMark.copy(iconUri = MediaRef.Empty)
                },
                overlayBackHandler = { enabled, onBack ->
                    host.backEnabled = enabled
                    host.onBack = onBack
                },
                legacyEditor = false,
                stickers = host.binding,
            )
        }
    }

    private fun run(
        host: Host,
        theme: KitTheme,
        window: DpSize = host.size,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(window.width.value, window.height.value), density = Density(1f)) {
        setContent { Shell(host, theme, layoutDirection) }
        waitForIdle()
        block(host)
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun control(name: String) = EditorTestTags.panelControl(EditorTool.Content, name)
    private fun builtIn(key: String) = control("sticker-$key")
    private fun user(id: String) = control("sticker-user-$id")
    private val none = control("sticker-none")
    private val import = control("sticker-import")
    private val selectAll = control("stickers-selectAll")
    private val manageDone = control("stickers-manageDone")
    private val delete = control("stickers-delete")

    /** A tile's own node (selection, toggle state) under its tagged wrapper. */
    private fun ComposeUiTest.cell(tag: String) = node(tag).onChildAt(0)
    private fun ComposeUiTest.bounds(tag: String): DpRect = node(tag).getBoundsInRoot()
    private fun ComposeUiTest.inGroup(tag: String): SemanticsNodeInteraction =
        onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Content))), useUnmergedTree = true)

    private fun ComposeUiTest.pressBack(host: Host) {
        assertTrue(host.backEnabled, "Back should have a layer to close")
        runOnIdle { host.onBack() }
        waitForIdle()
    }

    // region The library inline

    @Test
    fun theWholeLibrarySitsInTheContentGroup_fourColumnsAndAFamilyPerRow() =
        run(Host(desktop, listOf(sticker("a"), sticker("b"))), KitTheme.DarkPointer) { host ->
            // The old inspector's tag stays on the library, inside the Content group.
            inGroup("stickerInlinePanel").assertExists()
            node(EditorTestTags.inspectorGroup(EditorTool.Font)).assertDoesNotExist()
            node(EditorTestTags.inspectorGroup(EditorTool.Color)).assertDoesNotExist()
            node(EditorTestTags.inspectorPage(EditorDockList.Stickers.key)).assertDoesNotExist()
            node(control("stickerRow")).assertDoesNotExist()
            node("stickerExpand").assertDoesNotExist()
            // 我的 with the pencil at its end, then 内置.
            onNodeWithText("Mine").assertExists()
            onNodeWithText("Built-in").assertExists()
            inGroup("stickerManageToggle").assertExists()
            assertTrue(bounds(control("stickers-manage")).left > onNodeWithText("Mine").getBoundsInRoot().right)
            // 无 · 导入 · a · b on one row of four.
            val row = listOf(none, import, user("a"), user("b")).map { bounds(it) }
            assertTrue(row.all { it.top == row[0].top }, "无 · 导入 and the user's own share the first row")
            assertTrue(row.zipWithNext().all { (l, r) -> l.right < r.left }, "in order across the row")
            // Each family starts a row at the first column; its four fill it.
            listOf("tape_do_not_copy", "hand_mine", "seal_original", "poster_copyright").zipWithNext().forEach { (a, b) ->
                assertTrue(bounds(builtIn(b)).top > bounds(builtIn(a)).top)
                assertEquals(bounds(builtIn(a)).left, bounds(builtIn(b)).left)
            }
            assertEquals(bounds(builtIn("poster_copyright")).top, bounds(builtIn("poster_no_repost")).top)
            assertEquals(bounds(none).left, bounds(builtIn("tape_do_not_copy")).left)
            // The group ends with the library: only the group's own space-12 under the last row (the
            // layers' anchor probes add no row gap).
            val tail = bounds(EditorTestTags.inspectorGroup(EditorTool.Adjust)).top - bounds(builtIn("poster_copyright")).bottom
            assertEquals(12f, tail.value, 1f, "space-12 under the last row, got $tail")
            // No sticker applied: 无 holds the choice.
            cell(none).assertIsSelected()
            assertTrue("reload" in host.calls, "the group re-reads the catalog when it appears")
        }

    @Test
    fun withoutStickersOfTheirOwn_noLabelsAndNoPencil() = run(Host(tablet), KitTheme.DarkTouch) { _ ->
        onNodeWithText("Mine").assertDoesNotExist()
        onNodeWithText("Built-in").assertDoesNotExist()
        node("stickerManageToggle").assertDoesNotExist()
        // 无 · 导入 sit alone above the built-ins.
        assertTrue(bounds(builtIn("tape_do_not_copy")).top > bounds(none).bottom)
    }

    @Test
    fun tilesWriteThroughTheBinding_andTheLibraryStays_pointer() = assertTilesWrite(desktop, KitTheme.DarkPointer)

    @Test
    fun tilesWriteThroughTheBinding_andTheLibraryStays_touch() = assertTilesWrite(tablet, KitTheme.DarkTouch)

    private fun assertTilesWrite(size: DpSize, theme: KitTheme) = run(Host(size, listOf(sticker("a"))), theme) { host ->
        node(builtIn("hand_signature")).performClick()
        waitForIdle()
        assertEquals("builtIn:hand_signature", host.calls.last())
        cell(builtIn("hand_signature")).assertIsSelected()
        cell(none).assertIsNotSelected()
        node(user("a")).performClick()
        waitForIdle()
        assertEquals("user:a", host.calls.last())
        cell(user("a")).assertIsSelected()
        node(import).performClick()
        waitForIdle()
        assertEquals("import", host.calls.last())
        node(none).performClick()
        waitForIdle()
        assertEquals("clear", host.calls.last())
        cell(none).assertIsSelected()
        // Only the binding and the clear write; the library never closes.
        assertTrue(host.calls.none { it.startsWith("config:") })
        inGroup("stickerInlinePanel").assertExists()
    }

    @Test
    fun theStickerLibraryIsInline_aPhoneWindowsOpenLibraryFoldsIntoTheGroup() {
        assertEquals(EditorInspectorListPresentation.Inline, ContentStickerInspectorGroup.listPresentation(EditorDockList.Stickers, EwmDensity.Pointer))
        assertEquals(EditorInspectorListPresentation.Inline, ContentStickerInspectorGroup.listPresentation(EditorDockList.Stickers, EwmDensity.Touch))
        run(Host(DpSize(390.dp, 800.dp), listOf(sticker("a"))), KitTheme.DarkTouch, window = desktop) { host ->
            node("stickerExpand").performClick()
            waitForIdle()
            node(EditorTestTags.library(EditorDockList.Stickers)).assertExists()
            runOnIdle { host.size = DpSize(1024.dp, 800.dp) }
            waitForIdle()
            node(EditorTestTags.InspectorShell).assertExists()
            node(EditorTestTags.inspectorPage(EditorDockList.Stickers.key)).assertDoesNotExist()
            node(EditorTestTags.library(EditorDockList.Stickers)).assertDoesNotExist()
            inGroup("stickerInlinePanel").assertExists()
            assertFalse(host.backEnabled, "no list stays open behind the inline library")
        }
    }

    @Test
    fun aFoldedGroupKeepsTheModeControlInItsTitleRow() = run(Host(desktop), KitTheme.DarkPointer) { host ->
        onNode(hasText("Content") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))))
            .performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Content)).assertDoesNotExist()
        node("stickerInlinePanel").assertDoesNotExist()
        node("${EditorTestTags.ContentModeRow}-text").performClick()
        waitForIdle()
        assertEquals("config:MarkMode", host.calls.last())
        assertEquals(WatermarkMode.Text, host.waterMark.markMode)
    }

    // endregion

    // region Manage mode

    @Test
    fun pencilManages_theFootIsPinned_andDeleteAsksInAPopover_pointer() =
        run(Host(desktop, listOf(sticker("a"), sticker("b"), sticker("c"))), KitTheme.DarkPointer) { host ->
            val tilesBefore = bounds(none).top
            node("stickerManageToggle").performClick()
            waitForIdle()
            // The bar replaces the 我的 row in place: no tile moves.
            assertEquals(tilesBefore, bounds(none).top, "entering manage mode moves no tile")
            // The 我的 row is the manage bar now; nothing else in the group moved into a header.
            onNodeWithText("0 selected").assertExists()
            onNodeWithText("Mine").assertDoesNotExist()
            node("stickerManageToggle").assertDoesNotExist()
            inGroup(selectAll).assertIsOff()
            // 删除（n）is the inspector's pinned foot, not part of the group, under the scrolling groups.
            node(delete).assertIsNotEnabled()
            onNode(hasTestTag(delete) and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Content))), useUnmergedTree = true)
                .assertDoesNotExist()
            assertTrue(bounds(delete).top >= bounds(EditorTestTags.inspectorGroup(EditorTool.Tile)).bottom - 1.dp)
            // Built-ins, 无 and 导入 are inert.
            node(builtIn("hand_signature")).performClick()
            node(none).performClick()
            node(import).performClick()
            waitForIdle()
            assertTrue(host.calls.none { it.startsWith("builtIn") || it == "clear" || it == "import" })

            node(user("a")).performClick()
            node(user("c")).performClick()
            waitForIdle()
            onNodeWithText("2 selected").assertExists()
            cell(user("a")).assertIsOn()
            node(selectAll).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
            node(selectAll).performClick()
            waitForIdle()
            node(selectAll).assertIsOn()
            node(selectAll).performClick()
            waitForIdle()
            node(selectAll).assertIsOff()
            node(user("b")).performClick()
            waitForIdle()
            node(delete).assertIsEnabled().performClick()
            waitForIdle()
            // The Popover against 删除（n）: Cancel deletes nothing.
            onNodeWithText("Delete stickers").assertExists()
            onNodeWithText("1 imported sticker(s) will be removed. Your original images are not affected.").assertExists()
            val confirm = onNodeWithText("Delete stickers").getBoundsInRoot()
            assertTrue(confirm.bottom <= bounds(delete).top + 1.dp || confirm.top >= bounds(delete).bottom - 1.dp, "the Popover stands against the button")
            onNodeWithText("Cancel").performClick()
            waitForIdle()
            assertTrue(host.calls.none { it.startsWith("delete") }, "cancel deletes nothing")
            node(delete).performClick()
            waitForIdle()
            onNode(hasText("Delete") and hasClickAction() and !hasTestTag(delete) and !hasAnyAncestor(hasTestTag(delete)), useUnmergedTree = false)
                .performClick()
            waitForIdle()
            assertEquals("delete:b", host.calls.last())
            // Back to the normal library; the foot goes with manage mode.
            node("stickerManageToggle").assertExists()
            node(delete).assertDoesNotExist()
        }

    @Test
    fun theCheckBackAndEscLeaveManageMode() = run(Host(desktop, listOf(sticker("a"))), KitTheme.DarkPointer) { host ->
        node("stickerManageToggle").performClick()
        waitForIdle()
        node(manageDone).performClick()
        waitForIdle()
        node("stickerManageToggle").assertExists()
        node(delete).assertDoesNotExist()

        node("stickerManageToggle").performClick()
        waitForIdle()
        pressBack(host)
        node("stickerManageToggle").assertExists()
        assertFalse(host.backEnabled, "at rest Back falls through to the host")

        node("stickerManageToggle").performClick()
        waitForIdle()
        node(selectAll).performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        node("stickerManageToggle").assertExists()
        onNodeWithText("0 selected").assertDoesNotExist()
    }

    @Test
    fun longPressManages_andDeleteAsksInADialog_touch() =
        run(Host(tablet, listOf(sticker("a"), sticker("b"))), KitTheme.DarkTouch) { host ->
            // Touch: no hover badge.
            node(user("a")).performMouseInput { moveTo(center) }
            waitForIdle()
            onNode(hasContentDescription("Delete sticker"), useUnmergedTree = true).assertDoesNotExist()

            node(user("b")).performTouchInput { longClick() }
            waitForIdle()
            onNodeWithText("1 selected").assertExists()
            cell(user("b")).assertIsOn()
            cell(user("a")).assertIsOff()
            node(delete).assertIsEnabled().performClick()
            waitForIdle()
            onNodeWithText("Delete stickers").assertExists()
            onNodeWithText("Delete").performClick()
            waitForIdle()
            assertEquals("delete:b", host.calls.last())
            node("stickerManageToggle").assertExists()
            // Deleting the last sticker ends manage mode and the 我的 row.
            node("stickerManageToggle").performClick()
            waitForIdle()
            node(user("a")).performClick()
            node(delete).performClick()
            waitForIdle()
            onNodeWithText("Delete").performClick()
            waitForIdle()
            onNodeWithText("Mine").assertDoesNotExist()
            node(delete).assertDoesNotExist()
            node("stickerManageToggle").assertDoesNotExist()
        }

    // endregion

    // region Pointer: one sticker at a time, keyboard

    @Test
    fun theHoverBadgeAsksInAPopoverAgainstIt_withoutManageMode() = run(Host(desktop, listOf(sticker("a"), sticker("b"))), KitTheme.DarkPointer) { host ->
        node(user("a")).performMouseInput { moveTo(center) }
        waitForIdle()
        val badge = onNode(hasContentDescription("Delete sticker"), useUnmergedTree = true)
        val badgeBounds = badge.getUnclippedBoundsInRoot()
        badge.performClick()
        waitForIdle()
        onNodeWithText("Delete stickers").assertExists()
        onNodeWithText("0 selected").assertDoesNotExist()
        val popover = onNodeWithText("Delete stickers").getBoundsInRoot()
        assertTrue(popover.top >= badgeBounds.top - 1.dp && popover.top - badgeBounds.bottom < 64.dp, "the Popover opens against the badge")
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals("delete:a", host.calls.last())
        node(user("a")).assertDoesNotExist()
        node(user("b")).assertExists()
    }

    @Test
    fun theContextMenuDeletesOneAfterAsking() = run(Host(desktop, listOf(sticker("a"), sticker("b"))), KitTheme.DarkPointer) { host ->
        node(user("b")).performMouseInput { rightClick(center) }
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        onNodeWithText("Delete stickers").assertExists()
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertTrue(host.calls.none { it.startsWith("delete") })
        node(user("b")).performMouseInput { rightClick(center) }
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals("delete:b", host.calls.last())
    }

    @Test
    fun arrowsMoveTheChoiceAcrossTheGrid_pointer() = run(Host(desktop), KitTheme.DarkPointer) { host ->
        cell(none).performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals("builtIn:tape_do_not_copy", host.calls.last())
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals("builtIn:receipt_sample", host.calls.last())
        cell(builtIn("receipt_sample")).assertIsSelected()
    }

    // endregion

    // region Reveal on opening (ADR-0041-A7)

    /** 1024 × 600 Touch: with three of the user's own, the last family's row starts below the fold. */
    private val short = DpSize(1024.dp, 600.dp)

    @Test
    fun switchingToStickerRevealsTheAppliedRow_butScrollingAndChoosingNeverDo() = run(
        Host(short, listOf(sticker("a"), sticker("b"), sticker("c")), mode = WatermarkMode.Text).also {
            it.waterMark = it.waterMark.copy(iconUri = it.builtInRef(BuiltInSticker.PosterNoRepost))
        },
        KitTheme.DarkTouch,
    ) { host ->
        node("${EditorTestTags.ContentModeRow}-sticker").performClick()
        waitForIdle()
        assertEquals(WatermarkMode.Image, host.waterMark.markMode)
        val view = bounds(EditorTestTags.Inspector)
        val applied = node(builtIn("poster_no_repost")).getUnclippedBoundsInRoot()
        assertTrue(applied.top >= view.top && applied.bottom <= view.bottom, "the applied row is fully visible after the switch: $applied in $view")
        cell(builtIn("poster_no_repost")).assertIsSelected()

        // Choosing never scrolls.
        val before = bounds(builtIn("poster_copyright"))
        node(builtIn("poster_copyright")).performClick()
        waitForIdle()
        assertEquals(before, bounds(builtIn("poster_copyright")))

        // The user's own scrolling back up is never undone.
        node(EditorTestTags.Inspector).performTouchInput { swipeDown() }
        waitForIdle()
        val after = node(builtIn("poster_copyright")).getUnclippedBoundsInRoot()
        assertFalse(after.top >= view.top && after.bottom <= view.bottom, "the library stays where the user scrolled it")
    }

    /** Item 2 (5-Z): the first showing in sticker mode reveals; unfolding the group after the user scrolled never does. */
    @Test
    fun openingInStickerModeReveals_unfoldingNeverDoes() = run(
        Host(short, listOf(sticker("a"), sticker("b"), sticker("c"))).also {
            it.waterMark = it.waterMark.copy(iconUri = it.builtInRef(BuiltInSticker.PosterNoRepost))
        },
        KitTheme.DarkTouch,
    ) { _ ->
        val view = bounds(EditorTestTags.Inspector)
        fun appliedShows(): Boolean {
            val applied = node(builtIn("poster_no_repost")).getUnclippedBoundsInRoot()
            return applied.top >= view.top && applied.bottom <= view.bottom
        }
        assertTrue(appliedShows(), "the editor's first showing in sticker mode reveals the applied row")
        node(EditorTestTags.Inspector).performTouchInput { swipeDown() }
        waitForIdle()
        assertFalse(appliedShows())
        val header = onNode(hasText("Content") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))))
        header.performClick()
        waitForIdle()
        header.performClick()
        waitForIdle()
        inGroup("stickerInlinePanel").assertExists()
        assertFalse(appliedShows(), "unfolding the group is not opening the library")
    }

    /**
     * 5-R item 8: Content folded below 1440, the window widened (every group shows whatever its saved
     * fold), then the switch to Sticker: the group shows, so the applied row is revealed.
     */
    @Test
    fun aSwitchWhereEveryGroupShows_revealsDespiteASavedFold() = run(
        Host(short, listOf(sticker("a"), sticker("b"), sticker("c")), mode = WatermarkMode.Text).also {
            it.waterMark = it.waterMark.copy(iconUri = it.builtInRef(BuiltInSticker.PosterNoRepost))
        },
        KitTheme.DarkTouch,
        window = DpSize(1440.dp, 600.dp),
    ) { host ->
        val header = onNode(hasText("Content") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))))
        header.performClick()
        waitForIdle()
        runOnIdle { host.size = DpSize(1440.dp, 600.dp) }
        waitForIdle()
        node("${EditorTestTags.ContentModeRow}-sticker").performClick()
        waitForIdle()
        assertEquals(WatermarkMode.Image, host.waterMark.markMode)
        val view = bounds(EditorTestTags.Inspector)
        val applied = node(builtIn("poster_no_repost")).getUnclippedBoundsInRoot()
        assertTrue(applied.top >= view.top && applied.bottom <= view.bottom, "the applied row is revealed: $applied in $view")
        assertTrue(node(EditorTestTags.inspectorGroup(EditorTool.Content)).getUnclippedBoundsInRoot().top < view.top, "the inspector scrolled to it")
    }

    /** Item 2 (5-Z): a switch to sticker mode made with the group folded is not revealed when it unfolds later. */
    @Test
    fun aSwitchWhileFolded_isNotRevealedOnUnfolding() = run(
        Host(short, listOf(sticker("a"), sticker("b"), sticker("c")), mode = WatermarkMode.Text).also {
            it.waterMark = it.waterMark.copy(iconUri = it.builtInRef(BuiltInSticker.PosterNoRepost))
        },
        KitTheme.DarkTouch,
    ) { host ->
        val header = onNode(hasText("Content") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))))
        header.performClick()
        waitForIdle()
        node("${EditorTestTags.ContentModeRow}-sticker").performClick()
        waitForIdle()
        assertEquals(WatermarkMode.Image, host.waterMark.markMode)
        header.performClick()
        waitForIdle()
        val view = bounds(EditorTestTags.Inspector)
        val applied = node(builtIn("poster_no_repost")).getUnclippedBoundsInRoot()
        assertFalse(applied.top >= view.top && applied.bottom <= view.bottom, "no reveal on unfolding: $applied in $view")
    }

    /** Item 11 (5-Z): Delete on a focused sticker of the user's own asks first, against the tile (Pointer). */
    @Test
    fun deleteKeyOnAFocusedTileAsksAgainstIt() = run(Host(desktop, listOf(sticker("a"), sticker("b"))), KitTheme.DarkPointer) { host ->
        // The choice tiles are one Tab stop: 无 → a → b with the arrows (each applies, as the grid does).
        cell(none).performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        waitForIdle()
        assertEquals("user:b", host.calls.last())
        onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        onNodeWithText("Delete stickers").assertExists()
        val tile = node(user("b")).getUnclippedBoundsInRoot()
        val popover = onNodeWithText("Delete stickers").getBoundsInRoot()
        assertTrue(popover.top >= tile.bottom - 1.dp || popover.bottom <= tile.top + 1.dp, "against the tile: $popover vs $tile")
        assertTrue(host.calls.none { it.startsWith("delete") }, "nothing deleted before the answer")
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals("delete:b", host.calls.last())
    }

    /** Item 11 (5-Z): the screen reader's Delete on a user sticker goes through the same confirmation (Dialog on Touch). */
    @Test
    fun screenReaderDeleteAction_asksInTheDialog_touch() = run(Host(tablet, listOf(sticker("a"))), KitTheme.DarkTouch) { host ->
        val actions = cell(user("a")).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Delete sticker"), actions.map { it.label })
        runOnIdle { actions.single().action() }
        waitForIdle()
        onNodeWithText("Delete stickers").assertExists()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals("delete:a", host.calls.last())
    }

    @Test
    fun theRowSpanFollowsTheLibraryLayout() {
        // 4 columns, 300 wide, gap 8: tiles 69; mine a, b, c; labels 40 (the second 8 taller).
        val tile = 69f
        val lines = listOf(40f, tile, tile, 48f, tile, tile, tile, tile)
        val height = lines.sum() + 8f * (lines.size - 1)
        fun span(key: Any) = stickerLibraryRowSpan(key, listOf("a", "b", "c"), BuiltInSticker.entries, 300f, height, 8f, 8f, 48f)
        assertEquals(48f..(48f + tile), span("a"))
        assertEquals((48f + tile + 8f)..(48f + 2 * tile + 8f), span("c"))
        val posterTop = height - tile
        assertEquals(posterTop..height, span(BuiltInSticker.PosterNoRepost))
        assertEquals(null, span("gone"))
        // Without the user's own: 无 · 导入 alone, then the families, no labels.
        val bare = stickerLibraryRowSpan(BuiltInSticker.HandMine, emptyList(), BuiltInSticker.entries, 300f, 5 * tile + 4 * 8f, 8f, 8f, 48f)
        assertEquals((2 * (tile + 8f))..(2 * (tile + 8f) + tile), bare)
    }

    // endregion
}
