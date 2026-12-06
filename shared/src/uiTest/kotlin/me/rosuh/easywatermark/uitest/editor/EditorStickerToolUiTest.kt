@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.editor.tools.sticker.StickerFamily
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The sticker tool of the phone editor (UI refresh 4D): the content row (EditorPhoneSticker), the
 * library as the expanded dock (EditorPhoneLibrary), manage mode, Back order, the 16 built-ins, and
 * the binding's writes. Hosted in the real shell through `EditorScreen`.
 */
class EditorStickerToolUiTest {
    private val photo = ImageInfoUi(MediaRef("/tmp/sticker-photo.jpg"), width = 4000, height = 3000)
    private val phone = DpSize(390.dp, 844.dp)

    /** A host: the watermark, the user's stickers and a record of every binding call, wired like the real hosts. */
    private class Host(stickers: List<Sticker> = emptyList(), icon: MediaRef = MediaRef.Empty) {
        var waterMark by mutableStateOf(WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = icon))
        var stickers by mutableStateOf(stickers)
        val calls = mutableListOf<String>()
        var lastBitmap: ImageBitmap? = null
        var backEnabled = false
        var onBack: () -> Unit = {}

        fun builtInRef(sticker: BuiltInSticker) = MediaRef("/tmp/icons/icon-builtin-${sticker.storageKey}.png")

        val binding: EditorStickerBinding
            get() = EditorStickerBinding(
                stickers = stickers,
                onApplyBuiltIn = { sticker, bitmap ->
                    calls += "builtIn:${sticker.key}"
                    lastBitmap = bitmap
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

    private fun runSticker(host: Host, size: DpSize = phone, block: ComposeUiTest.(Host) -> Unit) = runComposeUiTest {
        setContent { KitTestHost(KitTheme.DarkTouch, size, MotionPolicy.Off) { Shell(host) } }
        waitForIdle()
        block(host)
    }

    @Composable
    private fun Shell(host: Host) {
        EditorScreen(
            imageList = listOf(photo),
            waterMark = host.waterMark,
            selectedImage = photo,
            templates = emptyList(),
            preview = { modifier -> Box(modifier.testTag("testPreview")) },
            thumbnail = { _, _, modifier -> Box(modifier) },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = {},
            onImageSelected = {},
            onConfigChange = { change ->
                host.calls += "config:${change::class.simpleName}"
                if (change is WatermarkConfigChange.MarkMode) host.waterMark = host.waterMark.copy(markMode = change.mode)
            },
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = EditorLayoutClass.Compact,
            onClearWatermark = {
                host.calls += "clear"
                host.waterMark = host.waterMark.copy(iconUri = MediaRef.Empty)
            },
            overlayBackHandler = { enabled, onBack ->
                host.backEnabled = enabled
                host.onBack = onBack
            },
            stickers = host.binding,
        )
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private val library = EditorTestTags.library(EditorDockList.Stickers)
    private fun ComposeUiTest.inLibrary(name: String) =
        onNode((hasContentDescription(name) or hasText(name)) and hasAnyAncestor(hasTestTag(library)), useUnmergedTree = true)

    /** A row tile's own node (selection, toggle state) under its tagged wrapper. */
    private fun ComposeUiTest.cell(tag: String) = node(tag).onChildAt(0)
    private fun fullyIn(view: DpRect, r: DpRect) = r.top >= view.top && r.bottom <= view.bottom

    private fun ComposeUiTest.pressBack(host: Host) {
        assertTrue(host.backEnabled, "Back should have a layer to close")
        runOnIdle { host.onBack() }
        waitForIdle()
    }
    private fun ComposeUiTest.openLibrary() {
        node("stickerExpand").performClick()
        waitForIdle()
        node(library).assertExists()
    }

    // region Content row

    @Test
    fun contentRowIsNoneImportStickersAll_withTheOldTagsOnTheNewNodes() = runSticker(Host(listOf(sticker("a"), sticker("b")))) { host ->
        node(EditorTestTags.panel(EditorTool.Content)).assertExists()
        listOf("stickerInlineRail", "stickerClear", "stickerAdd", "sharedComposeIconWatermarkOption", "stickerExpand").forEach { node(it).assertExists() }
        // 390 wide: the rail (无 over 导入), three sticker wells and "+N" (全部); the user's own come
        // before the built-ins.
        node("stickerUser_a").assertExists()
        node("stickerUser_b").assertExists()
        node("stickerBuiltIn_tape_do_not_copy").assertExists()
        node("stickerBuiltIn_receipt_sample").assertDoesNotExist()
        val clear = node("stickerClear").getBoundsInRoot()
        val add = node("stickerAdd").getBoundsInRoot()
        assertTrue(clear.bottom <= add.top && clear.left == add.left, "无 over 导入: $clear, $add")
        val xs = listOf("stickerClear", "stickerUser_a", "stickerUser_b", "stickerBuiltIn_tape_do_not_copy", "stickerExpand")
            .map { node(it).getBoundsInRoot().left.value }
        assertEquals(xs.sorted(), xs, "rail · stickers · 全部, in order")
        // No sticker yet: 无 is the applied choice; 导入 and 全部 are plain buttons.
        cell("stickerClear").assertIsSelected()
        node("stickerExpand").onChildAt(0).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        assertTrue("reload" in host.calls, "the panel re-reads the catalog when it appears")
    }

    /**
     * Direction 2 at 390 (sticker-row redesign): a 48 rail of 无 over 导入, each a whole 48 × 48 target,
     * 12, then four equal square wells 8 apart (three stickers and "+N") filling the rest, the block's
     * edges on the 16 gutters and centred in the 96 double row; "+N" counts the stickers not shown.
     */
    @Test
    fun contentRowAt390_railThenSquareWells_onTheGutters_centredInTheDoubleRow() = runSticker(Host()) { _ ->
        val row = node(EditorTestTags.panelControl(EditorTool.Content, "stickerRow")).getBoundsInRoot()
        val clear = node("stickerClear").getBoundsInRoot()
        val add = node("stickerAdd").getBoundsInRoot()
        val wells = listOf("stickerBuiltIn_tape_do_not_copy", "stickerBuiltIn_receipt_sample", "stickerBuiltIn_label_private", "stickerExpand")
            .map { node(it).getBoundsInRoot() }
        node("stickerBuiltIn_film_original").assertDoesNotExist()
        assertNear(96.dp, row.height, "the double row")
        // The rail: 48 wide on the start gutter; its two targets fill the double row.
        listOf(clear, add).forEach {
            assertNear(16.dp, it.left, "rail on the start gutter")
            assertNear(48.dp, it.width, "rail width")
            assertNear(48.dp, it.height, "rail target")
        }
        assertNear(row.top, clear.top, "无's target from the row's top")
        assertNear(row.bottom, add.bottom, "导入's target to the row's bottom")
        // The wells: equal squares, 12 after the rail, 8 apart, the last on the end gutter.
        val edge = (358.dp - 48.dp - 12.dp - 8.dp * 3) / 4
        wells.forEach {
            assertNear(edge, it.width, "well width")
            assertNear(edge, it.height, "wells are square")
        }
        assertNear(clear.right + 12.dp, wells.first().left, "12 after the rail")
        wells.zipWithNext { a, b -> assertNear(a.right + 8.dp, b.left, "8 between wells") }
        assertNear(390.dp - 16.dp, wells.last().right, "全部 on the end gutter")
        assertNear(wells.first().top - row.top, row.bottom - wells.first().bottom, "centred in the double row")
        // "+N": the 16 built-ins less the three shown; it opens the library.
        onNode(hasText("+13") and hasAnyAncestor(hasTestTag("stickerExpand")), useUnmergedTree = true).assertExists()
        node("stickerClear").onChildAt(0).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("None")))
        openLibrary()
    }

    /** Within a pixel: the test window's density is 1, so a 68.5 well lays out 68 or 69 wide. */
    private fun assertNear(expected: Dp, actual: Dp, what: String) =
        assertTrue(abs((expected - actual).value) <= 1f, "$what: expected $expected, was $actual")

    @Test
    fun theAppliedStickerLeadsTheRow_andATapNeverReordersIt() = runSticker(Host(icon = MediaRef("/tmp/icons/icon-builtin-v2-poster_no_repost.png"))) { host ->
        val applied = node("stickerBuiltIn_poster_no_repost")
        cell("stickerBuiltIn_poster_no_repost").assertIsSelected()
        assertTrue(applied.getBoundsInRoot().left < node("stickerBuiltIn_tape_do_not_copy").getBoundsInRoot().left)
        val before = listOf("stickerBuiltIn_poster_no_repost", "stickerBuiltIn_tape_do_not_copy").map { node(it).getBoundsInRoot() }
        node("stickerBuiltIn_tape_do_not_copy").performClick()
        waitForIdle()
        assertEquals("builtIn:tape_do_not_copy", host.calls.last())
        cell("stickerBuiltIn_tape_do_not_copy").assertIsSelected()
        cell("stickerBuiltIn_poster_no_repost").assertIsNotSelected()
        val after = listOf("stickerBuiltIn_poster_no_repost", "stickerBuiltIn_tape_do_not_copy").map { node(it).getBoundsInRoot() }
        assertEquals(before, after, "no tile moves under the finger")
    }

    @Test
    fun rowTilesWriteThroughTheBinding() = runSticker(Host(listOf(sticker("a")))) { host ->
        node("stickerBuiltIn_tape_do_not_copy").performClick()
        waitForIdle()
        assertEquals("builtIn:tape_do_not_copy", host.calls.last())
        val bitmap = host.lastBitmap!!
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX, maxOf(bitmap.width, bitmap.height), "rasterised at the pipeline's icon edge")
        node("stickerUser_a").performClick()
        waitForIdle()
        assertEquals("user:a", host.calls.last())
        cell("stickerUser_a").assertIsSelected()
        node("stickerAdd").performClick()
        waitForIdle()
        assertEquals("import", host.calls.last())
        node("stickerClear").performClick()
        waitForIdle()
        assertEquals("clear", host.calls.last())
        cell("stickerClear").assertIsSelected()
        // Only the binding and the clear write: no WatermarkConfigChange from the sticker panels.
        assertTrue(host.calls.none { it.startsWith("config:") })
    }

    @Test
    fun anAppliedFileTheLibraryDoesNotHold_selectsNoTile() = runSticker(Host(icon = MediaRef("/tmp/icons/icon-builtin-verified.png"))) { _ ->
        // An old built-in keeps rendering from its file (lead's ruling on ADR-0041-A9); neither 无 nor a tile claims it.
        cell("stickerClear").assertIsNotSelected()
        cell("stickerBuiltIn_tape_do_not_copy").assertIsNotSelected()
        openLibrary()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and hasAnyAncestor(hasTestTag(library)), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    // endregion

    // region Library

    @Test
    fun allGrowsTheDockIntoTheLibrary_aTapKeepsItOpen_closeCollapses() = runSticker(Host()) { host ->
        openLibrary()
        node("editorMainFilmstrip").assertDoesNotExist()
        onNodeWithText("Stickers").assertExists()
        // No stickers of the user's own: no section labels, the 16 built-ins by name.
        onNodeWithText("Mine").assertDoesNotExist()
        onNodeWithText("Built-in").assertDoesNotExist()
        inLibrary("Signature").performClick()
        waitForIdle()
        assertEquals("builtIn:hand_signature", host.calls.last())
        node(library).assertExists()
        inLibrary("Signature").assertIsSelected()
        node(EditorTestTags.LibraryClose).performClick()
        waitForIdle()
        node(library).assertDoesNotExist()
        node("editorMainFilmstrip").assertExists()
        // The row re-reads its order on coming back: the applied sticker leads it now.
        cell("stickerBuiltIn_hand_signature").assertIsSelected()
    }

    @Test
    fun familiesFillOneRowEach() = runSticker(Host()) { _ ->
        openLibrary()
        node("stickerManageToggle").assertDoesNotExist()
        fun top(name: String) = inLibrary(name).getBoundsInRoot().top
        fun left(name: String) = inLibrary(name).getBoundsInRoot().left
        // Cut, then Hand starts a new row below it, at the first column.
        assertEquals(top("Do not copy"), top("Original, date stamp"))
        assertTrue(top("Mine") > top("Do not copy"))
        assertEquals(left("Do not copy"), left("Mine"))
        // 无 · 导入 sit alone above the built-ins.
        assertTrue(top("Do not copy") > inLibrary("None").getBoundsInRoot().top)
    }

    @Test
    fun theLibraryOpensOnTheAppliedRow_onlyOnOpening() = runSticker(Host(icon = MediaRef("/tmp/icons/icon-builtin-v2-poster_no_repost.png"))) { _ ->
        openLibrary()
        val view = node(library).getBoundsInRoot()
        assertTrue(fullyIn(view, inLibrary("Do not repost").getUnclippedBoundsInRoot()), "the applied row is fully visible on opening")
        // Choosing never scrolls.
        val before = inLibrary("Copyright").getBoundsInRoot()
        inLibrary("Copyright").performClick()
        waitForIdle()
        assertEquals(before, inLibrary("Copyright").getBoundsInRoot())
    }

    @Test
    fun noneAppliedOpensAtTheTop() = runSticker(Host()) { _ ->
        openLibrary()
        val view = node(library).getBoundsInRoot()
        assertTrue(fullyIn(view, inLibrary("None").getUnclippedBoundsInRoot()))
        assertTrue(inLibrary("Do not repost").getUnclippedBoundsInRoot().top >= view.bottom, "the last family is below the fold")
    }

    @Test
    fun firstImportShowsTheMineRow() = runSticker(Host(icon = MediaRef("/tmp/icons/icon-builtin-v2-poster_no_repost.png"))) { host ->
        openLibrary()
        val view = node(library).getBoundsInRoot()
        assertFalse(fullyIn(view, inLibrary("None").getUnclippedBoundsInRoot()), "opened scrolled to the last family")
        runOnIdle {
            val imported = sticker("new")
            host.stickers = listOf(imported)
            host.waterMark = host.waterMark.copy(iconUri = imported.icon)
        }
        waitForIdle()
        onNodeWithText("Mine").assertExists()
        assertTrue(fullyIn(view, onNodeWithText("Mine").getUnclippedBoundsInRoot()), "the new Mine row is in view")
        inLibrary("My sticker 1").assertIsSelected()
    }

    // endregion

    // region Manage mode

    @Test
    fun pencilManagesTheUsersStickers_deleteAsksFirst() = runSticker(Host(listOf(sticker("a"), sticker("b"), sticker("c")))) { host ->
        openLibrary()
        onNodeWithText("Mine").assertExists()
        onNodeWithText("Built-in").assertExists()
        node("stickerManageToggle").performClick()
        waitForIdle()
        onNodeWithText("0 selected").assertExists()
        node("stickerManageToggle").assertDoesNotExist()
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-selectAll")).assertIsOff()
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-delete")).assertIsNotEnabled()
        // Built-ins and 无 / 导入 are inert in manage mode.
        inLibrary("Signature").performClick()
        inLibrary("None").performClick()
        waitForIdle()
        assertTrue(host.calls.none { it.startsWith("builtIn") || it == "clear" })

        inLibrary("My sticker 1").performClick()
        inLibrary("My sticker 3").performClick()
        waitForIdle()
        onNodeWithText("2 selected").assertExists()
        inLibrary("My sticker 1").assertIsOn()
        val selectAll = node(EditorTestTags.panelControl(EditorTool.Content, "stickers-selectAll"))
        selectAll.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.Indeterminate))
        selectAll.performClick()
        waitForIdle()
        selectAll.assertIsOn()
        selectAll.performClick()
        waitForIdle()
        selectAll.assertIsOff()
        inLibrary("My sticker 2").performClick()
        waitForIdle()
        node("stickerManageDeleteSelected").assertExists()
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-delete")).assertIsEnabled().performClick()
        waitForIdle()
        onNodeWithText("Delete stickers?").assertExists()
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertTrue(host.calls.none { it.startsWith("delete") }, "cancel deletes nothing")
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-delete")).performClick()
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals("delete:b", host.calls.last())
        // Back to normal after deleting; the library stays.
        onNodeWithText("Stickers").assertExists()
        node("stickerManageToggle").assertExists()
    }

    @Test
    fun deletingTheLastStickerLeavesManageMode() = runSticker(Host(listOf(sticker("a")))) { _ ->
        openLibrary()
        node("stickerManageToggle").performClick()
        waitForIdle()
        inLibrary("My sticker 1").performClick()
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-delete")).performClick()
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        onNodeWithText("Stickers").assertExists()
        onNodeWithText("Mine").assertDoesNotExist()
        node("stickerManageToggle").assertDoesNotExist()
    }

    @Test
    fun backLeavesManageModeFirst_thenCollapsesTheLibrary() = runSticker(Host(listOf(sticker("a")))) { host ->
        openLibrary()
        node("stickerManageToggle").performClick()
        waitForIdle()
        pressBack(host)
        node(library).assertExists()
        node("stickerManageToggle").assertExists()
        // The check leaves manage mode too.
        node("stickerManageToggle").performClick()
        waitForIdle()
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-manageDone")).performClick()
        waitForIdle()
        node("stickerManageToggle").assertExists()
        pressBack(host)
        node(library).assertDoesNotExist()
        assertFalse(host.backEnabled, "at rest Back falls through to the host")
    }

    @Test
    fun longPressOnAUserStickerEntersManageModeWithItTicked() = runSticker(
        Host(listOf(sticker("a"), sticker("b")), icon = MediaRef("/tmp/icons/icon-builtin-v2-poster_no_repost.png")),
    ) { _ ->
        // The row holds the applied built-in and then "a" (390 wide: two sticker tiles).
        node("stickerUser_a").performTouchInput { longClick() }
        waitForIdle()
        node(library).assertExists()
        onNodeWithText("1 selected").assertExists()
        // Manage mode does not scroll: the library stays on 我的, not on the applied built-in's row.
        assertTrue(fullyIn(node(library).getBoundsInRoot(), inLibrary("My sticker 1").getUnclippedBoundsInRoot()))
        inLibrary("My sticker 1").assertIsOn()
        inLibrary("My sticker 2").assertIsOff()
        // A long press inside the library does the same.
        node(EditorTestTags.panelControl(EditorTool.Content, "stickers-manageDone")).performClick()
        waitForIdle()
        inLibrary("My sticker 2").performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText("1 selected").assertExists()
        inLibrary("My sticker 2").assertIsOn()
    }

    // endregion

    @Test
    fun theSixteenBuiltInsInFamilyOrder_andTheirFilesNeverNameTheOldSet() {
        assertEquals(16, BuiltInSticker.entries.size)
        assertEquals(
            listOf(StickerFamily.Cut, StickerFamily.Hand, StickerFamily.Seal, StickerFamily.Poster).flatMap { f -> List(4) { f } },
            BuiltInSticker.entries.map { it.family },
        )
        assertEquals(
            listOf(
                "tape_do_not_copy", "receipt_sample", "label_private", "film_original",
                "hand_mine", "hand_signature", "hand_no_repost", "y2k_original",
                "seal_original", "seal_no_repost", "seal_theft", "seal_rights",
                "poster_copyright", "poster_no_ai", "poster_original", "poster_no_repost",
            ),
            BuiltInSticker.entries.map { it.key },
        )
        assertEquals(16, BuiltInSticker.entries.map { it.drawable }.distinct().size)
        assertEquals(16, BuiltInSticker.entries.map { it.label }.distinct().size)
        assertEquals(listOf(0, 4, 8, 12), BuiltInSticker.entries.withIndex().filter { it.value.familyStart }.map { it.index })
        BuiltInSticker.entries.forEach { s ->
            assertEquals(s, BuiltInSticker.fromIcon(MediaRef("/data/files/watermark_icons/icon-builtin-${s.storageKey}.png")))
            assertEquals(s, BuiltInSticker.fromIcon(MediaRef("C:\\Users\\me\\AppData\\icon_builtin_${s.storageKey}.png")))
            // A file an older build wrote under the bare key (the old seal_original art) is never claimed.
            assertNull(BuiltInSticker.fromIcon(MediaRef("/tmp/icon-builtin-${s.key}.png")))
        }
        assertNull(BuiltInSticker.fromIcon(MediaRef.Empty))
        assertNull(BuiltInSticker.fromIcon(MediaRef("/tmp/icon-builtin-verified.png")))
    }
}
