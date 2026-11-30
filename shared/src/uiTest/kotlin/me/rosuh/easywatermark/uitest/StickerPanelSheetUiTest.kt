package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.sticker_all_open
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_batch_confirm
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_selected
import me.rosuh.easywatermark.shared.generated.resources.sticker_import
import me.rosuh.easywatermark.shared.generated.resources.sticker_selected_count
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_title
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorOptionItem
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.compose.BuiltInSticker
import me.rosuh.easywatermark.ui.compose.toStickerBitmap
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.iconPainter
import me.rosuh.easywatermark.ui.label
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import org.jetbrains.compose.resources.stringResource
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker as PhoneBuiltInSticker

/**
 * Sticker contracts outside the phone tool's own suite (UI refresh phase 4-Z).
 *
 * - C2: the old 12-sticker catalog and `toStickerBitmap` (the old editor still ships them until phase 7).
 * - The inspector (1.4): the old inline inspector's intents, moved to the five-group inspector's
 *   sticker group (UI refresh 5D) and run through `EditorScreen` without the legacy routing; the
 *   group's own suite is `ContentStickerInspectorGroupUiTest`.
 * - Phone editor: the intents the old rail and docked sheet proved that `EditorStickerToolUiTest`
 *   (the phone tool's suite) does not, rewritten for the content row and the library dock.
 *
 * Old phone cases and where their intent lives now (`EditorStickerToolUiTest` unless named):
 * rail order None · Import · applied · built-ins · All → `contentRowIsNoneImportStickersAll_…`,
 * `theAppliedStickerLeadsTheRow_…`; None selected and kept after clearing → `contentRowIs…`,
 * `rowTilesWriteThroughTheBinding`; a tap never reorders → `theAppliedStickerLeadsTheRow_…`; All
 * opens the panel over the live photo → `allGrowsTheDockIntoTheLibrary_…` (the sheet is the
 * expanded dock now); rail long press → `longPressOnAUserStickerEntersManageModeWithItTicked`;
 * panel header and None in the grid → `familiesFillOneRowEach`, `allGrowsTheDock…`; first import
 * shows Mine → `firstImportShowsTheMineRow`; apply keeps the panel open → `allGrowsTheDock…`;
 * selection mode ignores None / Import / built-ins, select all, one confirm, ends with the list →
 * `pencilManagesTheUsersStickers_deleteAsksFirst`, `deletingTheLastStickerLeavesManageMode`.
 * Gone by design (ADR-0041 amendment, EditorPhoneSticker): the wide Import tile while the user has
 * no stickers and the scrolling rail's end region and fade (the row is a fixed set of tiles).
 *
 * Written against the contracts, not against an implementation: tiles are addressed by the C4 tags,
 * "applied" state by `selected` semantics, and "ignores input" by the absence of the host callback.
 */

// ---------------------------------------------------------------------------------------------
// Harness
// ---------------------------------------------------------------------------------------------

/** Live sticker state plus a recorder for every sticker callback of the binding the hosts hand the editor. */
internal class StickerHarness(
    icon: MediaRef = MediaRef.Empty,
    stickers: List<Sticker> = emptyList(),
) {
    var mark by mutableStateOf(
        WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = icon),
    )
    var stickers by mutableStateOf(stickers)
    var adds = 0
    var clears = 0
    val appliedPhoneBuiltIns = mutableListOf<PhoneBuiltInSticker>()
    val appliedUsers = mutableListOf<Sticker>()
    val deletedBatches = mutableListOf<List<Sticker>>()
    var backEnabled = false
    var onBack: () -> Unit = {}

    /** The file the hosts write a phone built-in to (the name its `storageKey` gives). */
    fun phoneBuiltInRef(builtIn: PhoneBuiltInSticker) = MediaRef("/tmp/icon-builtin-${builtIn.storageKey}.png")

    fun deleteUsers(targets: List<Sticker>) {
        deletedBatches += targets
        val ids = targets.map { it.id }.toSet()
        stickers = stickers.filterNot { it.id in ids }
    }

    fun clear() {
        clears += 1
        mark = mark.copy(iconUri = MediaRef.Empty)
    }

    /** What the hosts hand the editor (the phone dock and the inspector alike). */
    val binding: EditorStickerBinding
        get() = EditorStickerBinding(
            stickers = stickers,
            onApplyBuiltIn = { builtIn, _ ->
                appliedPhoneBuiltIns += builtIn
                mark = mark.copy(iconUri = phoneBuiltInRef(builtIn))
            },
            onApplyUser = { sticker ->
                appliedUsers += sticker
                mark = mark.copy(iconUri = sticker.icon)
            },
            onImport = { adds += 1 },
            onDelete = ::deleteUsers,
            onReload = {},
        )
}

/**
 * The real editor with the host's sticker binding: the phone shell on Compact / Medium, the
 * five-group inspector on Expanded and wider (UI refresh 5D: no legacy routing any more).
 */
@Composable
internal fun EditorScreenUnderTest(
    harness: StickerHarness,
    photo: ImageInfoUi,
    modifier: Modifier = Modifier,
    onCanvasClick: () -> Unit = {},
    /** Witness frames swap in a photo-like fill so the refit is visible. */
    preview: @Composable (Modifier) -> Unit = { previewModifier ->
        Box(
            modifier = previewModifier
                .clickable { onCanvasClick() }
                .testTag("testEditorCanvas"),
        )
    },
    layoutClass: EditorLayoutClass = EditorLayoutClass.Compact,
    overlayBackHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { enabled, onBack ->
        harness.backEnabled = enabled
        harness.onBack = onBack
    },
) {
    Box(modifier = modifier) {
        EditorScreen(
            imageList = listOf(photo),
            waterMark = harness.mark,
            selectedImage = photo,
            templates = emptyList(),
            icons = EditorUiIcons(
                back = SharedProductDrawables.backPainter(),
                addMoreImages = SharedProductDrawables.pickerImagePainter(),
                save = SharedProductDrawables.savePainter(),
                about = SharedProductDrawables.aboutPainter(),
                templateList = SharedProductDrawables.templateListPainter(),
            ),
            preview = preview,
            thumbnail = { _, _, thumbModifier -> Box(modifier = thumbModifier) },
            optionItem = { spec, selected ->
                val label = spec.type.label()
                EditorOptionItem(
                    icon = spec.type.iconPainter(),
                    contentDescription = label,
                    label = label,
                    selected = selected,
                )
            },
            colorOption = { _, _, _ -> },
            iconOption = { _, _, _ -> },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = {},
            onImageSelected = {},
            onConfigChange = { change ->
                if (change is WatermarkConfigChange.MarkMode) harness.mark = harness.mark.copy(markMode = change.mode)
            },
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = layoutClass,
            // Both shells start on Content in sticker mode.
            forcedBottomTab = 0,
            forcedOptionIndex = 1,
            onClearWatermark = harness::clear,
            overlayBackHandler = overlayBackHandler,
            legacyEditor = false,
            stickers = harness.binding,
        )
    }
}


// ---------------------------------------------------------------------------------------------
// Test helpers
// ---------------------------------------------------------------------------------------------

internal fun SemanticsNodeInteractionsProvider.tag(tag: String) =
    onNodeWithTag(tag, useUnmergedTree = true)

/** The phone library's body (the sticker list as the expanded dock). */
internal val StickerLibraryTag = EditorTestTags.library(EditorDockList.Stickers)

/** A tile or label inside the phone library, by its name (the library's tiles carry no per-tile tag). */
internal fun SemanticsNodeInteractionsProvider.inLibrary(name: String) =
    onNode(
        (hasContentDescription(name) or hasText(name)) and hasAnyAncestor(hasTestTag(StickerLibraryTag)),
        useUnmergedTree = true,
    )

internal val StickerManageSelectAllTag = EditorTestTags.panelControl(EditorTool.Content, "stickers-selectAll")
internal val StickerManageDoneTag = EditorTestTags.panelControl(EditorTool.Content, "stickers-manageDone")

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.awaitLibrary() = waitUntil(timeoutMillis = 5_000) {
    onAllNodesWithTag(StickerLibraryTag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.awaitNoLibrary() = waitUntil(timeoutMillis = 5_000) {
    onAllNodesWithTag(StickerLibraryTag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
}

internal val StickerManageDeleteTag = EditorTestTags.panelControl(EditorTool.Content, "stickers-delete")

/** The inspector library's tiles (the grid tags each tile once, with the panel name). */
private val InspectorNone = EditorTestTags.panelControl(EditorTool.Content, "sticker-none")
private val InspectorImport = EditorTestTags.panelControl(EditorTool.Content, "sticker-import")
private fun inspectorBuiltIn(key: String) = EditorTestTags.panelControl(EditorTool.Content, "sticker-$key")
private fun inspectorUser(sticker: Sticker) = EditorTestTags.panelControl(EditorTool.Content, "sticker-user-${sticker.id}")

/** The inspector's library inside the Content group, under the old inspector's tag. */
private fun SemanticsNodeInteractionsProvider.inspectorLibrary() =
    onNode(hasTestTag("stickerInlinePanel") and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Content))), useUnmergedTree = true)

/** A grid tile's own node (selection, toggle state) under its tagged wrapper. */
private fun SemanticsNodeInteractionsProvider.tileCell(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).onChildAt(0)

/** The tagged node and everything inside it (a kit tile's semantics may sit under its tagged wrapper). */
private fun SemanticsNodeInteractionsProvider.atOrUnder(tag: String): List<SemanticsNode> =
    onAllNodes(hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()

private fun SemanticsNodeInteractionsProvider.reportsSelected(tag: String): Boolean =
    atOrUnder(tag).any { it.config.contains(SemanticsProperties.Selected) }

private fun SemanticsNodeInteractionsProvider.roleAtOrUnder(tag: String): Role? =
    atOrUnder(tag).firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.Role) }

/** How far a scrollable node has scrolled — survives lazy items being disposed. */
private fun SemanticsNodeInteraction.verticalScrollOffset(): Float =
    fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

private val PhonePhoto = ImageInfoUi(MediaRef("/tmp/photo.jpg"), width = 400, height = 300)
private val PhoneWindow = DpSize(390.dp, 844.dp)

private fun user(n: Int) = Sticker(id = "user-$n", icon = MediaRef("/tmp/icon-user-$n.png"))

/** The inspector editor in a 1024 × 768 window (Expanded, `inspector-s`), Touch unless [theme] says otherwise. */
@Composable
private fun InspectorEditor(harness: StickerHarness, theme: KitTheme = KitTheme.DarkTouch, size: DpSize = InspectorWindow) {
    KitTestHost(theme, size, MotionPolicy.Off) {
        EditorScreenUnderTest(
            harness = harness,
            photo = PhonePhoto,
            modifier = Modifier.width(size.width).height(size.height),
            layoutClass = editorLayoutClass(size.width.value, size.height.value),
        )
    }
}

private val InspectorWindow = DpSize(1024.dp, 768.dp)

@OptIn(ExperimentalTestApi::class)
private fun runInspector(block: ComposeUiTest.() -> Unit) =
    runSkikoComposeUiTest(size = Size(InspectorWindow.width.value, InspectorWindow.height.value), density = Density(1f)) { block() }

/** The phone editor as the product composes it: Touch, dark, motion off. */
@Composable
private fun PhoneEditor(harness: StickerHarness, size: DpSize = PhoneWindow) {
    KitTestHost(KitTheme.DarkTouch, size, MotionPolicy.Off) {
        EditorScreenUnderTest(
            harness = harness,
            photo = PhonePhoto,
            modifier = Modifier.width(size.width).height(size.height),
            layoutClass = editorLayoutClass(size.width.value, size.height.value),
        )
    }
}

private fun DpRectLike.holdsCentreOf(other: DpRectLike): Boolean {
    val x = (other.left + other.right) / 2f
    val y = (other.top + other.bottom) / 2f
    return x > left && x < right && y > top && y < bottom
}

/** Plain-number bounds, so overlap checks read without the Dp arithmetic. */
private data class DpRectLike(val left: Float, val top: Float, val right: Float, val bottom: Float)

private fun SemanticsNodeInteraction.box(): DpRectLike =
    getUnclippedBoundsInRoot().let { DpRectLike(it.left.value, it.top.value, it.right.value, it.bottom.value) }

/** Painter with a known intrinsic aspect ratio and a known colour (C2 `toStickerBitmap`). */
private class SolidPainter(
    override val intrinsicSize: Size,
    private val color: Color,
) : Painter() {
    override fun DrawScope.onDraw() {
        drawRect(color = color)
    }
}

@OptIn(ExperimentalTestApi::class)
class StickerPanelSheetUiTest {

    // -----------------------------------------------------------------------------------------
    // C2 — built-in catalog and sticker bitmap
    // -----------------------------------------------------------------------------------------

    @Test
    fun builtInCatalogFollowsContractOrderAndBothFileNameForms() {
        assertEquals(
            listOf(
                "verified",
                "original",
                "no_ai",
                "no_repost",
                "do_not_copy",
                "rights_reserved",
                "sample",
                "private",
                "smiley",
                "seal_original",
                "no_reprint",
                "anti_theft",
            ),
            BuiltInSticker.entries.map { it.key },
        )
        // One distinct drawable and one distinct label per entry — no copy-paste collisions.
        assertEquals(12, BuiltInSticker.entries.map { it.drawable }.distinct().size)
        assertEquals(12, BuiltInSticker.entries.map { it.label }.distinct().size)

        BuiltInSticker.entries.forEach { builtIn ->
            assertEquals(
                builtIn,
                BuiltInSticker.fromIcon(MediaRef("/tmp/stickers/icon-builtin-${builtIn.key}.png")),
            )
            assertEquals(
                builtIn,
                BuiltInSticker.fromIcon(MediaRef("C:\\Users\\rosu\\AppData\\icon_builtin_${builtIn.key}.png")),
            )
            assertTrue(builtIn.matches(MediaRef("C:\\mixed/dir\\icon-builtin-${builtIn.key}.png")))
        }
        assertNull(BuiltInSticker.fromIcon(MediaRef("C:\\Users\\rosu\\icon-user-1.png")))
        // `copyright` was renamed to `rights_reserved` on purpose (C2) — stale files stop matching.
        assertNull(BuiltInSticker.fromIcon(MediaRef("/tmp/icon-builtin-copyright.png")))
        assertNull(BuiltInSticker.fromIcon(MediaRef.Empty))
    }

    @Test
    fun stickerBitmapKeepsAspectRatioAtIconMaxEdgeAndAppliesNoTint() {
        assertEquals(256, WatermarkIconCache.ICON_MAX_EDGE_PX)

        val wide = SolidPainter(Size(120f, 60f), Color.Red).toStickerBitmap()
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX, wide.width)
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX / 2, wide.height)

        val tall = SolidPainter(Size(60f, 120f), Color.Red).toStickerBitmap()
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX / 2, tall.width)
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX, tall.height)

        val square = SolidPainter(Size(10f, 10f), Color.Red).toStickerBitmap()
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX, square.width)
        assertEquals(WatermarkIconCache.ICON_MAX_EDGE_PX, square.height)

        val bounded = SolidPainter(Size(120f, 60f), Color.Red).toStickerBitmap(64)
        assertEquals(64, bounded.width)
        assertEquals(32, bounded.height)

        // No tint: a red painter stays red (the pre-v3 path forced every mark to white).
        val center = wide.toPixelMap()[wide.width / 2, wide.height / 2]
        assertTrue(
            center.red > 0.9f && center.green < 0.1f && center.blue < 0.1f && center.alpha > 0.9f,
            "toStickerBitmap must not tint the painter, got $center",
        )
    }


    // -----------------------------------------------------------------------------------------
    // Phone editor — the old rail / docked sheet intents not covered by EditorStickerToolUiTest
    // -----------------------------------------------------------------------------------------

    /**
     * `Import` and `All` are plain buttons: a `selected` property on a non-tab node is reported as
     * checkable on Android, which announced both as "unchecked". Only the choice tiles keep it.
     */
    @Test
    fun importAndAllCarryNoSelectedSemantics() = runComposeUiTest {
        val harness = StickerHarness(stickers = listOf(user(1)))
        lateinit var importLabel: String
        lateinit var allLabel: String
        setContent {
            importLabel = stringResource(Res.string.sticker_import)
            allLabel = stringResource(Res.string.sticker_all_open)
            PhoneEditor(harness)
        }
        waitForIdle()
        assertFalse(reportsSelected("stickerAdd"), "Import must expose no `selected` property")
        assertFalse(reportsSelected("stickerExpand"), "All must expose no `selected` property")
        // The choice tiles keep reporting what is applied.
        assertTrue(reportsSelected("stickerClear"), "None is a choice tile")
        assertTrue(reportsSelected("stickerUser_user-1"), "sticker tiles are choice tiles")
        assertEquals(Role.Button, roleAtOrUnder("stickerAdd"))
        assertEquals(Role.Button, roleAtOrUnder("stickerExpand"))
        assertTrue(atOrUnder("stickerAdd").any { importLabel in it.descriptionOrText() }, "Import keeps its label")
        assertTrue(atOrUnder("stickerExpand").any { allLabel in it.descriptionOrText() }, "All keeps its label")
    }

    /** Entering and leaving manage mode moves no tile of the library (StickerGrid "管理"). */
    @Test
    fun enteringManageModeInTheLibraryMovesNoTile() = runComposeUiTest {
        val harness = StickerHarness(stickers = listOf(user(1)))
        setContent { PhoneEditor(harness) }
        waitForIdle()
        tag("stickerExpand").performClick()
        awaitLibrary()
        waitForIdle()
        val before = inLibrary("My sticker 1").getUnclippedBoundsInRoot().top

        tag("stickerManageToggle").performClick()
        waitForIdle()
        inLibrary("My sticker 1").getUnclippedBoundsInRoot().top.assertIsEqualTo(
            before,
            "Manage must not move the grid",
            tolerance = 0.5.dp,
        )

        tag(StickerManageDoneTag).performClick()
        waitForIdle()
        inLibrary("My sticker 1").getUnclippedBoundsInRoot().top.assertIsEqualTo(
            before,
            "Done must not move the grid",
            tolerance = 0.5.dp,
        )
    }

    /**
     * Leaving manage mode never strands it (the old "closing the panel leaves selection mode"). The
     * manage header replaces the whole row with select-all, the count and the check (ADR-0041-A6), so
     * it has no close: the check returns to the normal header with the library still open; Back leaves
     * manage mode first; a tool tab closes the library, and manage mode with it, so the next opening
     * is a plain library.
     */
    @Test
    fun closingTheLibraryLeavesManageMode() = runComposeUiTest {
        val harness = StickerHarness(stickers = listOf(user(1)))
        setContent { PhoneEditor(harness) }
        waitForIdle()
        tag("stickerExpand").performClick()
        awaitLibrary()

        // The check: back to the normal header, library open.
        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag(EditorTestTags.LibraryClose).assertDoesNotExist()
        tag(StickerManageDoneTag).performClick()
        waitForIdle()
        tag(StickerLibraryTag).assertExists()
        tag("stickerManageToggle").assertIsDisplayed()
        tag(EditorTestTags.LibraryClose).assertIsDisplayed()
        tag("stickerManageDeleteSelected").assertDoesNotExist()

        // Back: manage mode goes first, the library stays.
        tag("stickerManageToggle").performClick()
        waitForIdle()
        assertTrue(harness.backEnabled)
        runOnIdle { harness.onBack() }
        waitForIdle()
        tag(StickerLibraryTag).assertExists()
        tag("stickerManageToggle").assertIsDisplayed()

        // A tool tab: the library and manage mode close together.
        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag("stickerManageDeleteSelected").assertExists()
        tag(EditorTestTags.tool(EditorTool.Adjust)).performClick()
        awaitNoLibrary()
        tag(EditorTestTags.tool(EditorTool.Content)).performClick()
        waitForIdle()

        tag("stickerExpand").performClick()
        awaitLibrary()
        waitForIdle()
        tag("stickerManageToggle").assertIsDisplayed()
        tag("stickerManageDeleteSelected").assertDoesNotExist()
        tag(StickerManageSelectAllTag).assertDoesNotExist()
        onNodeWithText("0 selected", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun manageHeaderKeepsDoneUsableAtFontScale15() = assertManageHeaderKeepsDone(1.5f)

    @Test
    fun manageHeaderKeepsDoneUsableAtFontScale20() = assertManageHeaderKeepsDone(2f)

    /**
     * Width pressure on the manage header (320 dp phone, large font scale, everything ticked): the
     * check that leaves manage mode, the select-all box and the count stay inside the window, apart
     * and at full target size, so Done is never pushed out or clipped.
     */
    private fun assertManageHeaderKeepsDone(fontScale: Float) = runComposeUiTest {
        val harness = StickerHarness(stickers = listOf(user(1), user(2)))
        lateinit var countAll: String
        setContent {
            countAll = stringResource(Res.string.sticker_selected_count, 2)
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                PhoneEditor(harness, DpSize(320.dp, 640.dp))
            }
        }
        waitForIdle()
        tag("stickerExpand").performClick()
        awaitLibrary()
        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag(StickerManageSelectAllTag).performClick()
        waitForIdle()

        val window = tag("sharedComposeEditorScreen").box()
        val done = tag(StickerManageDoneTag).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).box()
        val selectAll = tag(StickerManageSelectAllTag).box()
        val count = onNodeWithText(countAll, useUnmergedTree = true).box()
        for ((name, r) in listOf("Done" to done, "select-all" to selectAll, "count" to count)) {
            assertTrue(
                r.left >= window.left - 0.5f && r.right <= window.right + 0.5f,
                "$name (${r.left}..${r.right}) must stay inside the window (${window.left}..${window.right}) at font scale $fontScale",
            )
        }
        // Hit areas may overhang their neighbours by design (kit `ewmTargetOverhang`, CSS `::after`);
        // what must hold is that no control sits on another's centre.
        assertFalse(done.holdsCentreOf(selectAll) || selectAll.holdsCentreOf(done), "select-all $selectAll must not sit on Done $done")
        assertFalse(done.holdsCentreOf(count) || count.holdsCentreOf(done), "the count $count must not sit on Done $done")
        assertFalse(selectAll.holdsCentreOf(count) || count.holdsCentreOf(selectAll), "the count $count must not sit on select-all $selectAll")

        tag(StickerManageDoneTag).performClick()
        waitForIdle()
        onNodeWithText(countAll, useUnmergedTree = true).assertDoesNotExist()
        tag("stickerManageToggle").assertIsDisplayed()
    }

    /**
     * The library grows the dock and the photo refits above it, back and forth (the old C1 overlay
     * contract; the height is now the expanded dock's, ADR-0043-D6).
     */
    @Test
    fun libraryRefitsThePreviewBackAndForth() = runComposeUiTest {
        val harness = StickerHarness(icon = MediaRef("/tmp/icon-builtin-verified.png"))
        setContent { PhoneEditor(harness) }
        waitForIdle()
        val previewBefore = tag("sharedComposeWatermarkPreview").getUnclippedBoundsInRoot()

        tag("stickerExpand").performClick()
        awaitLibrary()
        waitForIdle()
        val library = tag(StickerLibraryTag).getUnclippedBoundsInRoot()
        val previewOpen = tag("sharedComposeWatermarkPreview").getUnclippedBoundsInRoot()
        assertTrue(
            previewOpen.bottom <= library.top,
            "preview must refit above the library, got ${previewOpen.bottom.value}dp vs ${library.top.value}dp",
        )
        assertTrue(previewOpen.bottom < previewBefore.bottom, "preview must shrink while the library is up")

        tag(EditorTestTags.LibraryClose).performClick()
        awaitNoLibrary()
        waitForIdle()
        tag("sharedComposeWatermarkPreview").getUnclippedBoundsInRoot().bottom.assertIsEqualTo(
            previewBefore.bottom,
            "preview returns when the library goes away",
            tolerance = 1.dp,
        )
    }

    /**
     * A short window (360 × 360, compact and short): the library still opens above a refitted photo,
     * 12 stickers scroll under the pinned delete foot in manage mode, and Back leaves manage mode,
     * then the library.
     */
    @Test
    fun shortWindowLibraryScrollsUnderThePinnedFoot() = runComposeUiTest {
        val stickers = (1..12).map(::user)
        val harness = StickerHarness(icon = stickers.first().icon, stickers = stickers)
        setContent { PhoneEditor(harness, DpSize(360.dp, 360.dp)) }
        waitForIdle()
        // Compact and short: the panel floats and opens from its tab.
        tag(EditorTestTags.tool(EditorTool.Content)).performClick()
        waitForIdle()
        tag("stickerExpand").performClick()
        awaitLibrary()
        waitForIdle()
        assertTrue(
            tag("sharedComposeWatermarkPreview").getUnclippedBoundsInRoot().bottom <= tag(StickerLibraryTag).getUnclippedBoundsInRoot().top,
            "preview must refit above the library in a short window too",
        )

        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag("stickerManageDeleteSelected").assertIsDisplayed()
        tag(StickerManageSelectAllTag).assertIsDisplayed()

        val body = onNode(hasScrollAction() and hasAnyAncestor(hasTestTag(StickerLibraryTag)), useUnmergedTree = true)
        val scrolledBefore = body.verticalScrollOffset()
        body.performTouchInput { swipeUp() }
        waitForIdle()
        assertTrue(body.verticalScrollOffset() > scrolledBefore, "the library body must scroll")
        tag("stickerManageDeleteSelected").assertIsDisplayed()

        assertTrue(harness.backEnabled)
        runOnIdle { harness.onBack() }
        waitForIdle()
        tag(StickerLibraryTag).assertExists()
        tag("stickerManageToggle").assertIsDisplayed()
        runOnIdle { harness.onBack() }
        awaitNoLibrary()
        // The floating panel the library grew from is the next layer, then Back is the host's.
        tag(EditorTestTags.panel(EditorTool.Content)).assertExists()
        assertTrue(harness.backEnabled)
        runOnIdle { harness.onBack() }
        waitForIdle()
        runOnIdle { assertFalse(harness.backEnabled) }
    }

    // -----------------------------------------------------------------------------------------
    // 1.4 — inspector (expanded / wide): the old inline inspector's intents on the five-group
    // inspector's sticker group (UI refresh 5D; its own suite is ContentStickerInspectorGroupUiTest)
    // -----------------------------------------------------------------------------------------

    /**
     * The library sits inline in the Content group (ADR-0041 "the inspector's inline body"): no
     * title row, no 全部, no page, no hover badge without a pointer; 我的 and 内置 label their
     * sections; 无 holds the choice while nothing is applied; a built-in applies and the library
     * stays; 无 clears.
     */
    @Test
    fun inspectorEmbedsTheLibraryWithoutTitleRowOrExpand() = runInspector {
        val harness = StickerHarness(stickers = listOf(user(1)))
        setContent { InspectorEditor(harness) }
        waitForIdle()
        inspectorLibrary().assertIsDisplayed()
        onNodeWithText("Stickers", useUnmergedTree = true).assertDoesNotExist()
        tag("stickerExpand").assertDoesNotExist()
        tag(EditorTestTags.inspectorPage(EditorDockList.Stickers.key)).assertDoesNotExist()
        onNode(hasContentDescription("Delete sticker"), useUnmergedTree = true).assertDoesNotExist()

        onNodeWithText("Mine", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Built-in", useUnmergedTree = true).assertIsDisplayed()

        tileCell(InspectorNone).assertIsDisplayed().assertIsSelected()
        tag(inspectorBuiltIn("hand_signature")).performClick()
        runOnIdle { assertEquals(listOf(PhoneBuiltInSticker.HandSignature), harness.appliedPhoneBuiltIns) }
        waitForIdle()
        inspectorLibrary().assertIsDisplayed()
        tileCell(inspectorBuiltIn("hand_signature")).assertIsSelected()
        tileCell(InspectorNone).assertIsNotSelected()

        tag(InspectorNone).performClick()
        runOnIdle { assertEquals(1, harness.clears) }
        tileCell(InspectorNone).assertIsDisplayed().assertIsSelected()
    }

    /**
     * A long press enters manage mode in place (the 我的 row becomes the manage bar) with that
     * sticker ticked; 删除（n）is pinned at the inspector's bottom, under every group (EditorDesktopSticker,
     * ADR-0041-A6), and asks once (Dialog on touch). Confirming leaves manage mode with a sticker
     * still left; back in through the pencil the button is inert until something is ticked, and
     * emptying the list leaves manage mode and the 我的 section.
     */
    @Test
    fun inspectorLongPressEntersManageModeInPlaceWithDeletePinnedUnderTheGroups() = runInspector {
        val userOne = user(1)
        val userTwo = user(2)
        val harness = StickerHarness(icon = userOne.icon, stickers = listOf(userOne, userTwo))
        lateinit var selectedOne: String
        lateinit var deleteOne: String
        lateinit var deleteTitle: String
        lateinit var confirmOne: String
        lateinit var confirmLabel: String
        setContent {
            selectedOne = stringResource(Res.string.sticker_selected_count, 1)
            deleteOne = stringResource(Res.string.sticker_delete_selected, 1)
            deleteTitle = stringResource(Res.string.sticker_delete_title)
            confirmOne = stringResource(Res.string.sticker_delete_batch_confirm, 1)
            confirmLabel = stringResource(Res.string.template_delete)
            InspectorEditor(harness)
        }
        waitForIdle()
        tag(inspectorUser(userTwo)).performTouchInput { longClick() }
        waitForIdle()

        onNodeWithText(selectedOne, useUnmergedTree = true).assertIsDisplayed()
        tag(StickerManageSelectAllTag).assertIsDisplayed()
        tag(StickerManageDoneTag).assertIsDisplayed()
        onNodeWithText("Mine", useUnmergedTree = true).assertDoesNotExist()
        tag("stickerManageDeleteSelected").assertIsDisplayed()
        onNode(hasText(deleteOne) and hasAnyAncestor(hasTestTag("stickerManageDeleteSelected")), useUnmergedTree = true).assertIsDisplayed()

        // Pinned under the groups, outside the Content group.
        val deleteButton = tag("stickerManageDeleteSelected").getUnclippedBoundsInRoot()
        assertTrue(
            deleteButton.top >= tag(EditorTestTags.inspectorGroup(EditorTool.Tile)).getBoundsInRoot().bottom - 1.dp,
            "delete must be pinned under the groups, got ${deleteButton.top.value}dp",
        )
        onNode(hasTestTag("stickerManageDeleteSelected") and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Content))), useUnmergedTree = true)
            .assertDoesNotExist()

        tag("stickerManageDeleteSelected").performClick()
        waitForIdle()
        onNodeWithText(deleteTitle, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText(confirmOne, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText(confirmLabel, useUnmergedTree = true).performClick()
        runOnIdle {
            assertEquals(listOf(listOf(userTwo)), harness.deletedBatches)
            assertEquals(listOf(userOne), harness.stickers)
        }
        waitForIdle()

        onNodeWithText(selectedOne, useUnmergedTree = true).assertDoesNotExist()
        tag("stickerManageDeleteSelected").assertDoesNotExist()
        onNodeWithText("Mine", useUnmergedTree = true).assertIsDisplayed()
        tag("stickerManageToggle").assertIsDisplayed()

        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag(StickerManageDeleteTag).assertIsDisplayed().assertIsNotEnabled()
        tag(StickerManageSelectAllTag).assertIsDisplayed().performClick()
        waitForIdle()
        tag("stickerManageDeleteSelected").performClick()
        waitForIdle()
        onNodeWithText(confirmLabel, useUnmergedTree = true).performClick()
        runOnIdle { assertTrue(harness.stickers.isEmpty()) }
        waitForIdle()
        tag(StickerManageSelectAllTag).assertDoesNotExist()
        tag("stickerManageDeleteSelected").assertDoesNotExist()
        onNodeWithText("Mine", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("Built-in", useUnmergedTree = true).assertDoesNotExist()
        tag(InspectorNone).assertIsDisplayed()
    }

    /**
     * The expanded editor reaches the inspector's library through `EditorScreen` (no legacy
     * routing): `stickerInlinePanel` stays on it inside the Content group, and 导入 is one cell like
     * 无, the built-ins starting on the next row (ADR-0041-A4: the wide Import is gone).
     */
    @Test
    fun expandedEditorKeepsTheInlinePanelTagReachable_andImportIsOneCell() = runInspector {
        val harness = StickerHarness()
        setContent { InspectorEditor(harness, KitTheme.DarkPointer) }
        waitForIdle()
        tag("editorLayoutExpanded").assertExists()
        inspectorLibrary().assertExists()
        onNode(hasTestTag(InspectorNone) and hasAnyAncestor(hasTestTag("stickerInlinePanel")), useUnmergedTree = true).assertExists()
        onNode(hasTestTag(inspectorBuiltIn("tape_do_not_copy")) and hasAnyAncestor(hasTestTag("stickerInlinePanel")), useUnmergedTree = true)
            .assertExists()
        tag("stickerInlineRail").assertDoesNotExist()

        val none = tag(InspectorNone).getUnclippedBoundsInRoot()
        val importTile = tag(InspectorImport).getUnclippedBoundsInRoot()
        (importTile.right - importTile.left).assertIsEqualTo(none.right - none.left, "Import is one cell wide", tolerance = 1.5.dp)
        (importTile.bottom - importTile.top).assertIsEqualTo(none.bottom - none.top, "Import is one cell high", tolerance = 1.5.dp)
        importTile.top.assertIsEqualTo(none.top, "Import sits beside None", tolerance = 0.5.dp)
        assertTrue(tag(inspectorBuiltIn("tape_do_not_copy")).getUnclippedBoundsInRoot().top > none.bottom, "the built-ins start on the next row")
    }

    /**
     * The manage bar at the inspector's narrowest width (`inspector-s` 320) and font scale 2, all
     * ticked: the check that leaves manage mode, the select-all box and the count stay inside the
     * inspector, the check at full target size, no control on another's centre; the check still works.
     */
    @Test
    fun inspectorManageBarKeepsDoneUsableAtItsNarrowestWidth() = runInspector {
        val harness = StickerHarness(stickers = listOf(user(1), user(2)))
        lateinit var countAll: String
        setContent {
            countAll = stringResource(Res.string.sticker_selected_count, 2)
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) { InspectorEditor(harness) }
        }
        waitForIdle()
        tag(inspectorUser(user(2))).performTouchInput { longClick() }
        waitForIdle()
        tag(StickerManageSelectAllTag).performClick()
        waitForIdle()

        val inspector = tag(EditorTestTags.Inspector).box()
        assertEquals(320f, inspector.right - inspector.left, 0.5f)
        val done = tag(StickerManageDoneTag).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).box()
        val selectAll = tag(StickerManageSelectAllTag).box()
        val count = onNodeWithText(countAll, useUnmergedTree = true).box()
        for ((name, r) in listOf("Done" to done, "select-all" to selectAll, "count" to count)) {
            assertTrue(
                r.left >= inspector.left - 0.5f && r.right <= inspector.right + 0.5f,
                "$name (${r.left}..${r.right}) must stay inside the inspector (${inspector.left}..${inspector.right})",
            )
        }
        assertFalse(done.holdsCentreOf(selectAll) || selectAll.holdsCentreOf(done), "select-all $selectAll must not sit on Done $done")
        assertFalse(done.holdsCentreOf(count) || count.holdsCentreOf(done), "the count $count must not sit on Done $done")
        assertFalse(selectAll.holdsCentreOf(count) || count.holdsCentreOf(selectAll), "the count $count must not sit on select-all $selectAll")

        tag(StickerManageDoneTag).performClick()
        waitForIdle()
        onNodeWithText(countAll, useUnmergedTree = true).assertDoesNotExist()
        tag("stickerManageToggle").assertIsDisplayed()
    }

}

private fun SemanticsNode.descriptionOrText(): String =
    (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
