package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import me.rosuh.easywatermark.shared.generated.resources.preview_selection_done
import me.rosuh.easywatermark.shared.generated.resources.sticker_all_open
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_batch_confirm
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_selected
import me.rosuh.easywatermark.shared.generated.resources.sticker_deselect_all
import me.rosuh.easywatermark.shared.generated.resources.sticker_import
import me.rosuh.easywatermark.shared.generated.resources.sticker_selected_count
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_title
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorOptionItem
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.compose.BuiltInSticker
import me.rosuh.easywatermark.ui.compose.StickerPanelOnIcon
import me.rosuh.easywatermark.ui.compose.toStickerBitmap
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.iconPainter
import me.rosuh.easywatermark.ui.label
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.usesLargeScreenDialog
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import org.jetbrains.compose.resources.stringResource
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker as PhoneBuiltInSticker

/**
 * Sticker contracts outside the phone tool's own suite (UI refresh phase 4-Z).
 *
 * - C2 and the inspector (1.4): the old `StickerPanelOnIcon` and its 12-sticker catalog, which the
 *   Expanded / Wide inspector still uses until phase 5.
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

/** Live sticker state plus a recorder for every sticker callback (the old icon slot and the phone binding). */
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
    val appliedBuiltIns = mutableListOf<BuiltInSticker>()
    val appliedPhoneBuiltIns = mutableListOf<PhoneBuiltInSticker>()
    val appliedUsers = mutableListOf<Sticker>()
    val deletedSingles = mutableListOf<Sticker>()
    val deletedBatches = mutableListOf<List<Sticker>>()
    var backEnabled = false
    var onBack: () -> Unit = {}

    fun builtInRef(builtIn: BuiltInSticker) = MediaRef("/tmp/icon-builtin-${builtIn.key}.png")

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

    /** What the hosts hand the phone shell (the inspector keeps the old icon slot). */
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

@Composable
internal fun StickerPanelHost(
    harness: StickerHarness,
    useLargeDialog: Boolean,
    modifier: Modifier = Modifier,
) {
    StickerPanelOnIcon(
        waterMark = harness.mark,
        userStickers = harness.stickers,
        modifier = modifier,
        useLargeDialog = useLargeDialog,
        onAdd = { harness.adds += 1 },
        onApplyBuiltIn = { builtIn, _ ->
            harness.appliedBuiltIns += builtIn
            harness.mark = harness.mark.copy(iconUri = harness.builtInRef(builtIn))
        },
        onApplyUser = { sticker ->
            harness.appliedUsers += sticker
            harness.mark = harness.mark.copy(iconUri = sticker.icon)
        },
        onDeleteUser = { sticker ->
            harness.deletedSingles += sticker
            harness.stickers = harness.stickers - sticker
        },
        onDeleteUsers = { targets ->
            harness.deletedBatches += targets
            val ids = targets.map { it.id }.toSet()
            harness.stickers = harness.stickers.filterNot { it.id in ids }
        },
        onClear = {
            harness.clears += 1
            harness.mark = harness.mark.copy(iconUri = MediaRef.Empty)
        },
    )
}

/**
 * The real editor: the phone shell with the host's sticker binding on Compact / Medium, the old
 * inspector with the Icon option forced open on Expanded and wider (until phase 5).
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
            iconOption = { optionModifier, _, _ ->
                StickerPanelHost(
                    harness = harness,
                    useLargeDialog = usesLargeScreenDialog(layoutClass),
                    modifier = optionModifier,
                )
            },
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
            // The inspector opens on Content → Icon; the phone shell starts on Content in sticker mode.
            forcedBottomTab = 0,
            forcedOptionIndex = 1,
            onClearWatermark = harness::clear,
            overlayBackHandler = overlayBackHandler,
            // UI refresh 5-0: the inspector's sticker group is still a placeholder (its tool worker
            // replaces it next), so the inspector cases here keep running on the legacy editor's
            // dual pane, whose inline panel they pin; phone windows run the new dock.
            legacyEditor = usesLargeScreenDialog(layoutClass),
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

private fun SemanticsNodeInteractionsProvider.inInlinePanel(tag: String) =
    onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag("stickerInlinePanel")), useUnmergedTree = true)

/** The tagged node's own text, or the text of a node inside it (button label vs tagged Text). */
private fun SemanticsNodeInteractionsProvider.textIn(tag: String, text: String) =
    onNode(
        hasText(text) and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        useUnmergedTree = true,
    )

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

/** The phone editor as the product composes it: Touch, dark, motion off. */
@Composable
private fun PhoneEditor(harness: StickerHarness, size: DpSize = PhoneWindow) {
    KitTestHost(KitTheme.DarkTouch, size, MotionPolicy.Off) {
        EditorScreenUnderTest(harness = harness, photo = PhonePhoto, modifier = Modifier.width(size.width).height(size.height))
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
    // 1.4 — inspector (expanded / wide)
    // -----------------------------------------------------------------------------------------

    @Test
    fun inspectorEmbedsTheBodyWithoutTitleRowOrRemoveAction() = runComposeUiTest {
        val userOne = Sticker(id = "user-1", icon = MediaRef("/tmp/icon-user-1.png"))
        val harness = StickerHarness(stickers = listOf(userOne))
        setContent {
            AppTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    StickerPanelHost(harness = harness, useLargeDialog = true)
                }
            }
        }
        tag("stickerInlinePanel").assertIsDisplayed()
        tag("stickerInlineTitle").assertDoesNotExist()
        tag("stickerSelectedBadge").assertDoesNotExist()
        tag("stickerExpand").assertDoesNotExist()
        tag("stickerPanelSheet").assertDoesNotExist()
        // Corner delete only shows under pointer hover.
        tag("stickerDelete_user-1").assertDoesNotExist()

        tag("stickerSectionMine").assertIsDisplayed()
        tag("stickerSectionBuiltIn").assertIsDisplayed()

        // None is always present and holds the selection while nothing is applied.
        tag("stickerClear").assertIsDisplayed().assertIsSelected()
        tag("stickerBuiltIn_verified").performClick()
        runOnIdle { assertEquals(listOf(BuiltInSticker.Verified), harness.appliedBuiltIns) }
        waitForIdle()
        tag("stickerInlinePanel").assertIsDisplayed()
        tag("stickerBuiltIn_verified").assertIsSelected()
        tag("stickerClear").assertIsNotSelected()

        tag("stickerClear").performClick()
        runOnIdle { assertEquals(1, harness.clears) }
        tag("stickerClear").assertIsDisplayed().assertIsSelected()
    }

    @Test
    fun inspectorLongPressEntersSelectionModeInPlaceWithDeleteUnderTheMineGrid() = runComposeUiTest {
        val userOne = Sticker(id = "user-1", icon = MediaRef("/tmp/icon-user-1.png"))
        val userTwo = Sticker(id = "user-2", icon = MediaRef("/tmp/icon-user-2.png"))
        val harness = StickerHarness(icon = userOne.icon, stickers = listOf(userOne, userTwo))
        lateinit var selectedOne: String
        lateinit var deleteOne: String
        lateinit var deleteTitle: String
        lateinit var confirmOne: String
        lateinit var confirmLabel: String
        setContent {
            AppTheme {
                selectedOne = stringResource(Res.string.sticker_selected_count, 1)
                deleteOne = stringResource(Res.string.sticker_delete_selected, 1)
                deleteTitle = stringResource(Res.string.sticker_delete_title)
                confirmOne = stringResource(Res.string.sticker_delete_batch_confirm, 1)
                confirmLabel = stringResource(Res.string.template_delete)
                Box(modifier = Modifier.width(360.dp)) {
                    StickerPanelHost(harness = harness, useLargeDialog = true)
                }
            }
        }
        tag("stickerUser_user-2").performTouchInput { longClick() }
        waitForIdle()

        // The Mine label row becomes count / select all / done, in place.
        textIn("stickerSelectedCount", selectedOne).assertIsDisplayed()
        tag("stickerManageSelectAll").assertIsDisplayed()
        tag("stickerManageDone").assertIsDisplayed()
        tag("stickerSectionMine").assertDoesNotExist()
        textIn("stickerManageDeleteSelected", deleteOne).assertIsDisplayed()

        // The delete button sits between the Mine grid and the Built-in section.
        val mineTile = tag("stickerUser_user-2").getUnclippedBoundsInRoot()
        val builtInLabel = tag("stickerSectionBuiltIn").getUnclippedBoundsInRoot()
        val deleteButton = tag("stickerManageDeleteSelected").getUnclippedBoundsInRoot()
        assertTrue(
            deleteButton.top >= mineTile.bottom,
            "delete must sit under the Mine grid, got ${deleteButton.top.value}dp vs ${mineTile.bottom.value}dp",
        )
        assertTrue(
            deleteButton.bottom <= builtInLabel.top,
            "delete must sit above the Built-in section, got ${deleteButton.bottom.value}dp vs ${builtInLabel.top.value}dp",
        )

        tag("stickerManageDeleteSelected").performClick()
        onNodeWithText(deleteTitle, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText(confirmOne, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText(confirmLabel, useUnmergedTree = true).performClick()
        runOnIdle {
            assertEquals(listOf(listOf(userTwo)), harness.deletedBatches)
            assertEquals(listOf(userOne), harness.stickers)
        }
        waitForIdle()

        // Confirming a delete leaves selection mode (spec 1.3), even with a sticker still left:
        // the Mine label row and its Manage button come back.
        tag("stickerSelectedCount").assertDoesNotExist()
        tag("stickerManageBatchBar").assertDoesNotExist()
        tag("stickerManageSelect_user-1").assertDoesNotExist()
        tag("stickerSectionMine").assertIsDisplayed()
        tag("stickerManageToggle").assertIsDisplayed()

        // Back in via Manage: with an empty selection the one delete button is inert, and
        // emptying the list leaves selection mode too.
        tag("stickerManageToggle").performClick()
        waitForIdle()
        tag("stickerManageDeleteSelected").assertIsDisplayed().assertIsNotEnabled()
        tag("stickerManageSelectAll").assertIsDisplayed().performClick()
        tag("stickerManageDeleteSelected").performClick()
        onNodeWithText(confirmLabel, useUnmergedTree = true).performClick()
        runOnIdle { assertTrue(harness.stickers.isEmpty()) }
        waitForIdle()
        tag("stickerSelectedCount").assertDoesNotExist()
        tag("stickerManageBatchBar").assertDoesNotExist()
        tag("stickerSectionMine").assertDoesNotExist()
        tag("stickerSectionBuiltIn").assertIsDisplayed()
        tag("stickerClear").assertIsDisplayed()
    }

    /**
     * The inspector hands the panel a modifier that already carries `editorControl-Icon`, so both
     * tags only survive while `stickerInlinePanel` sits on a node of its own.
     */
    @Test
    fun expandedEditorKeepsTheInlinePanelTagReachableAndSpansImportAcrossTheRestOfTheRow() =
        runSkikoComposeUiTest(size = Size(1024f, 768f), density = Density(1f)) {
            val photo = ImageInfoUi(MediaRef("/tmp/photo.jpg"), width = 400, height = 300)
            val harness = StickerHarness()
            setContent {
                AppTheme {
                    EditorScreenUnderTest(
                        harness = harness,
                        photo = photo,
                        modifier = Modifier.width(900.dp).height(700.dp),
                        layoutClass = EditorLayoutClass.Expanded,
                    )
                }
            }
            waitForIdle()

            // Both tags survive because they now sit on two nodes: the option control the inspector
            // hands down, and the panel inside it.
            tag("editorControl-Icon").assertExists()
            tag("stickerInlinePanel").assertExists()
            onNode(
                hasTestTag("stickerInlinePanel") and
                    hasAnyAncestor(hasTestTag("editorControl-Icon")),
                useUnmergedTree = true,
            ).assertExists()
            // The tag is on the panel itself, not on some node beside the body.
            inInlinePanel("stickerSectionBuiltIn").assertExists()
            inInlinePanel("stickerBuiltIn_verified").assertExists()
            tag("stickerInlineRail").assertDoesNotExist()

            // Empty library: Import takes columns 2…4 of the first row, one cell high.
            val none = inInlinePanel("stickerClear").getUnclippedBoundsInRoot()
            val importTile = inInlinePanel("stickerAdd").getUnclippedBoundsInRoot()
            val cell = none.right - none.left
            (importTile.right - importTile.left).assertIsEqualTo(
                cell * 3f + 4.dp * 2f,
                "inspector Import spans the rest of the row (3 of 4 columns)",
                tolerance = 1.5.dp,
            )
            (importTile.bottom - importTile.top).assertIsEqualTo(
                none.bottom - none.top,
                "wide Import stays exactly one cell high",
                tolerance = 1.5.dp,
            )
        }

    /**
     * The inspector's inline selection row runs the same priority rule, at its narrowest realistic
     * width (under the 360 dp expanded inspector pane minus its padding) and font scale 2.
     */
    @Test
    fun inspectorSelectionRowKeepsDoneUsableAtItsNarrowestWidth() = runComposeUiTest {
        val users = listOf(
            Sticker(id = "user-1", icon = MediaRef("/tmp/icon-user-1.png")),
            Sticker(id = "user-2", icon = MediaRef("/tmp/icon-user-2.png")),
        )
        val harness = StickerHarness(stickers = users)
        lateinit var deselectAll: String
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                    deselectAll = stringResource(Res.string.sticker_deselect_all)
                    Column {
                        // The compact (12 sp) Done label, unsqueezed.
                        Box(modifier = Modifier.requiredWidth(400.dp)) {
                            Text(
                                text = stringResource(Res.string.preview_selection_done),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.testTag("testDoneLabelReference"),
                            )
                        }
                        Box(modifier = Modifier.width(300.dp)) {
                            StickerPanelHost(harness = harness, useLargeDialog = true)
                        }
                    }
                }
            }
        }
        tag("stickerUser_user-2").performTouchInput { longClick() }
        waitForIdle()
        tag("stickerManageSelectAll").performClick()
        waitForIdle()
        textIn("stickerManageSelectAll", deselectAll).assertExists()

        val row = tag("stickerInlinePanel").getUnclippedBoundsInRoot()
        val done = tag("stickerManageDone").assertWidthIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        val selectAll = tag("stickerManageSelectAll").getUnclippedBoundsInRoot()
        val count = tag("stickerSelectedCount").getUnclippedBoundsInRoot()
        val reference = tag("testDoneLabelReference").getUnclippedBoundsInRoot()

        assertTrue(
            done.left >= row.left && done.right <= row.right,
            "Done (${done.left.value}..${done.right.value}dp) must stay inside the inspector row " +
                "(${row.left.value}..${row.right.value}dp)",
        )
        assertTrue(
            selectAll.right <= done.left + 0.5.dp,
            "select-all (${selectAll.right.value}dp) must not overlap Done (${done.left.value}dp)",
        )
        assertTrue(
            (done.right - done.left) >= (reference.right - reference.left) + 24.dp - 1.dp,
            "Done (${(done.right - done.left).value}dp) must fit its label " +
                "(${(reference.right - reference.left).value}dp + 24dp padding)",
        )
        tag("stickerManageDone").assertHeightIsEqualTo(40.dp)
        assertTrue(
            (count.bottom - count.top) <= 40.dp,
            "the count must stay on one line, got ${(count.bottom - count.top).value}dp",
        )

        tag("stickerManageDone").performClick()
        waitForIdle()
        tag("stickerSelectedCount").assertDoesNotExist()
        tag("stickerManageToggle").assertIsDisplayed()
    }

}

private fun SemanticsNode.descriptionOrText(): String =
    (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
