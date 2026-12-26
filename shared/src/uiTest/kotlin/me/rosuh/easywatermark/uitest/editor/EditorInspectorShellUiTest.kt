@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.EditorInspectorScreen
import me.rosuh.easywatermark.ui.editor.EditorInspectorToolSet
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.rememberEditorInspectorMemory
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The inspector shell (UI refresh 5-0) with the placeholder groups or the test's own: five groups
 * in catalog order with the old layout tags kept, widths per window, folding below 1440 without
 * moving the stage, the short window's rail and tabs, pages and Back, the morph between shells
 * keeping tool, folds, list and draft, and the stage's arrow keys and screen-reader moves for a
 * selected Single watermark (ADR-0040-A3 / A4) and the second tap's focus (A5).
 */
class EditorInspectorShellUiTest {
    private val photoInfo = ImageInfoUi(MediaRef("/tmp/inspector-photo.jpg"), width = 300, height = 300)
    private val secondInfo = ImageInfoUi(MediaRef("/tmp/second.jpg"), width = 300, height = 300)

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
        return bitmap
    }

    private val photo by lazy { bitmap(300, 300, Color.White) }
    private val cell by lazy { bitmap(60, 30, Color.Red) }

    private class Host(size: DpSize) {
        var size by mutableStateOf(size)
        var waterMark by mutableStateOf(WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP))
        var offset by mutableStateOf(Offset(.4f, .4f))
        var selected by mutableStateOf<ImageInfoUi?>(null)
        val changes = mutableListOf<WatermarkConfigChange>()
        val commits = mutableListOf<Offset>()
        val picked = mutableListOf<ImageInfoUi>()
        var exports = 0
        var backEnabled = false
        var onBack: () -> Unit = {}
    }

    private fun Host.apply(change: WatermarkConfigChange) {
        changes += change
        when (change) {
            is WatermarkConfigChange.MarkMode -> waterMark = waterMark.copy(markMode = change.mode)
            is WatermarkConfigChange.Text -> waterMark = waterMark.copy(text = change.text)
            else -> Unit
        }
    }

    @Composable
    private fun Preview(host: Host, modifier: Modifier) {
        LiveOverlayPreview(
            OverlayPreviewChrome.LiveLayers,
            photo,
            overlayCellFrom(cell, host.waterMark, host.offset.x, host.offset.y, 300),
            null,
            modifier = modifier,
            onOffsetCommit = { x, y ->
                host.commits += Offset(x, y)
                host.offset = Offset(x, y)
            },
            renderGestureCell = { cell },
        )
    }

    /** The product path: `EditorScreen` picks the shell from the host's window size. */
    @Composable
    private fun ProductContent(host: Host, theme: KitTheme) {
        KitTestHost(theme, host.size, MotionPolicy.Off) {
            val images = listOf(photoInfo, secondInfo)
            EditorScreen(
                imageList = images,
                waterMark = host.waterMark,
                selectedImage = host.selected ?: photoInfo,
                templates = emptyList(),
                preview = { modifier -> Preview(host, modifier) },
                thumbnail = { _, _, modifier -> Box(modifier) },
                onBack = {},
                onAddMoreImages = {},
                onShowSaveDialog = { host.exports++ },
                onGoAboutScreen = null,
                onImageSelected = { host.picked += it; host.selected = it },
                onConfigChange = { host.apply(it) },
                onUseTemplate = {},
                onAddTemplate = {},
                onUpdateTemplate = {},
                onDeleteTemplate = {},
                layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
                overlayBackHandler = { enabled, onBack ->
                    host.backEnabled = enabled
                    host.onBack = onBack
                },
            )
        }
    }

    /** The shell itself with the test's [groups] (and an optional export page). */
    @Composable
    private fun ShellContent(host: Host, theme: KitTheme, groups: EditorInspectorToolSet, exportPage: EditorInspectorExportPage? = null) {
        KitTestHost(theme, host.size, MotionPolicy.Off) {
            EditorInspectorScreen(
                imageList = listOf(photoInfo),
                waterMark = host.waterMark,
                selectedImage = photoInfo,
                templates = emptyList(),
                fontPanelState = FontPanelUiState(),
                dock = rememberEditorDockController(),
                memory = rememberEditorInspectorMemory(),
                events = EditorToolEvents({ host.apply(it) }, {}, {}, {}, {}, {}, {}),
                preview = { modifier -> Preview(host, modifier) },
                thumbnail = { _, _, modifier -> Box(modifier) },
                onBack = {},
                onAddMoreImages = {},
                onShowSaveDialog = { host.exports++ },
                onGoAboutScreen = null,
                onImageSelected = {},
                onTemplatesWanted = {},
                overlayBackHandler = { enabled, onBack ->
                    host.backEnabled = enabled
                    host.onBack = onBack
                },
                layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
                groups = groups,
                exportPage = exportPage,
            )
        }
    }

    /** A test window of [window]; the editor stands in its top start corner at the host's size (which may change). */
    private fun run(window: DpSize, block: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(window.width.value, window.height.value), density = Density(1f)) { block() }

    private fun runProduct(
        size: DpSize,
        theme: KitTheme = KitTheme.DarkPointer,
        window: DpSize = size,
        block: ComposeUiTest.(Host) -> Unit,
    ) = run(window) {
        val host = Host(size)
        setContent { ProductContent(host, theme) }
        waitForIdle()
        block(host)
    }

    private fun runShell(
        size: DpSize,
        theme: KitTheme = KitTheme.DarkPointer,
        groups: EditorInspectorToolSet = TestGroups.set,
        exportPage: (Host) -> EditorInspectorExportPage? = { null },
        block: ComposeUiTest.(Host) -> Unit,
    ) = run(size) {
        val host = Host(size)
        setContent { ShellContent(host, theme, groups, exportPage(host)) }
        waitForIdle()
        block(host)
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun ComposeUiTest.bounds(tag: String): DpRect = node(tag).getBoundsInRoot()
    private fun ComposeUiTest.stage(): DpRect = bounds("sharedComposeWatermarkPreview")

    private fun ComposeUiTest.pressBack(host: Host) {
        assertTrue(host.backEnabled, "Back should have something to close")
        runOnIdle { host.onBack() }
        waitForIdle()
    }

    /** A click on the watermark cell (photo 300 × 300 fitted in the gesture surface; the cell's centre is at 50 % × 45 %). */
    private fun ComposeUiTest.clickWatermark() {
        node("previewGestureSurface").performTouchInput {
            val side = minOf(width, height).toFloat()
            val left = (width - side) / 2f
            val top = (height - side) / 2f
            click(Offset(left + side * .5f, top + side * .45f))
        }
        waitForIdle()
    }

    /** The header toggle of [tool]'s group (its title, merged into the toggle). */
    private fun ComposeUiTest.groupHeader(tool: EditorTool, title: String): SemanticsNodeInteraction =
        onNode(hasText(title) and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(tool))))

    @Test
    fun fiveGroupsInCatalogOrder_withTheToolbarAndTheOldLayoutTags() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        val tops = EditorTool.entries.map { tool -> bounds(EditorTestTags.inspectorGroup(tool)).top.value }
        assertEquals(tops.sorted(), tops, "groups run Content · Font · Color · Adjust · Tile")
        listOf(
            "sharedComposeEditorScreen",
            EditorTestTags.InspectorShell,
            EditorTestTags.Toolbar,
            EditorTestTags.Inspector,
            "editorLayoutExpanded",
            "editorExpandedPaneRow",
            "editorPrimaryPreviewPane",
            "editorExpandedControlsPane",
            "editorInspectorPanel",
            "sharedComposeSaveButton",
            "sharedComposeAddMoreButton",
            "sharedComposeWatermarkPreview",
            "editorMainFilmstrip",
            "editorPhotoStrip",
            EditorTestTags.ContentModeRow,
        ).forEach { node(it).assertExists() }
        // No tool tabs and no dock on this window.
        node(EditorTestTags.Dock).assertDoesNotExist()
        node(EditorTestTags.tool(EditorTool.Content)).assertDoesNotExist()
        // The stage sits on the start side, the inspector on the end side.
        assertTrue(stage().right <= bounds(EditorTestTags.Inspector).left)
        // Export without a page from the host: the host's export presentation.
        node("sharedComposeSaveButton").performClick()
        runOnIdle { assertEquals(1, host.exports) }
    }

    @Test
    fun inspectorWidthFollowsTheWindow() {
        listOf(
            DpSize(1024.dp, 768.dp) to 320f,
            DpSize(1280.dp, 800.dp) to 360f,
            DpSize(1920.dp, 1080.dp) to 400f,
        ).forEach { (size, expected) ->
            runProduct(size) {
                val inspector = bounds(EditorTestTags.Inspector)
                assertEquals(expected, (inspector.right - inspector.left).value, 0.5f, "inspector at ${size.width}")
            }
        }
    }

    @Test
    fun groupsFoldBelow1440_theStageNeverMoves_andTheFoldsOutliveAMorph() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        // The phone size below fits the same 1280 × 800 test window.
        val before = stage()
        node(EditorTestTags.panel(EditorTool.Font)).assertExists()
        groupHeader(EditorTool.Font, "Font").performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Font)).assertDoesNotExist()
        node(EditorTestTags.inspectorGroup(EditorTool.Font)).assertExists()
        assertEquals(before, stage(), "folding a group never moves the stage")
        // Phone window and back: the fold is kept for the session.
        runOnIdle { host.size = DpSize(390.dp, 760.dp) }
        waitForIdle()
        node(EditorTestTags.Shell).assertExists()
        runOnIdle { host.size = DpSize(1280.dp, 800.dp) }
        waitForIdle()
        node(EditorTestTags.InspectorShell).assertExists()
        node(EditorTestTags.panel(EditorTool.Font)).assertDoesNotExist()
        groupHeader(EditorTool.Font, "Font").performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Font)).assertExists()
    }

    @Test
    fun wideWindowsNeverFold() = runProduct(DpSize(1440.dp, 900.dp)) {
        node("editorLayoutWide").assertExists()
        node("editorWidePaneRow").assertExists()
        onAllNodes(hasText("Font") and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Font))))
            .onFirst()
            .assert(androidx.compose.ui.test.SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        node(EditorTestTags.panel(EditorTool.Font)).assertExists()
    }

    @Test
    fun stickerModeHidesFontAndColor_theModeSitsInTheContentTitleRow() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        onNode(hasTestTag(EditorTestTags.ContentModeRow) and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))), useUnmergedTree = true)
            .assertExists()
        node("${EditorTestTags.ContentModeRow}-sticker").performClick()
        waitForIdle()
        assertEquals(WatermarkMode.Image, (host.changes.last() as WatermarkConfigChange.MarkMode).mode)
        node(EditorTestTags.inspectorGroup(EditorTool.Font)).assertDoesNotExist()
        node(EditorTestTags.inspectorGroup(EditorTool.Color)).assertDoesNotExist()
        listOf(EditorTool.Content, EditorTool.Adjust, EditorTool.Tile).forEach { node(EditorTestTags.inspectorGroup(it)).assertExists() }
    }

    @Test
    fun shortWindowsGetTheRailAndTheTabbedInspector() = runProduct(DpSize(900.dp, 480.dp)) {
        node(EditorTestTags.RailLayout).assertExists()
        node(EditorTestTags.Toolbar).assertDoesNotExist()
        onNode(hasTestTag("editorPhotoStrip") and hasAnyAncestor(hasTestTag(EditorTestTags.Rail)), useUnmergedTree = true).assertExists()
        onNode(hasTestTag("sharedComposeAddMoreButton") and hasAnyAncestor(hasTestTag(EditorTestTags.Rail)), useUnmergedTree = true).assertExists()
        node("sharedComposeSaveButton").assertExists()
        // The rail stands before the stage, the inspector after it, both full height.
        assertTrue(bounds(EditorTestTags.Rail).right <= stage().left)
        assertTrue(stage().right <= bounds(EditorTestTags.Inspector).left)
        assertEquals(320f, (bounds(EditorTestTags.Inspector).right - bounds(EditorTestTags.Inspector).left).value, 0.5f)
        val before = stage()
        EditorTool.entries.forEach { tool ->
            node(EditorTestTags.tool(tool)).performClick()
            waitForIdle()
            node(EditorTestTags.panel(tool)).assertExists()
            assertEquals(before, stage(), "a tab switch never moves the stage")
        }
    }

    /** A dock list on the tabbed inspector is a page over the whole column; Back closes it, then falls through. */
    @Test
    fun shortWindowListsArePages_andBackClosesThem() = runProduct(DpSize(900.dp, 480.dp), KitTheme.DarkTouch) { host ->
        assertFalse(host.backEnabled)
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Templates.key)).assertExists()
        node(EditorTestTags.tool(EditorTool.Content)).assertDoesNotExist()
        pressBack(host)
        node(EditorTestTags.inspectorPage(EditorDockList.Templates.key)).assertDoesNotExist()
        node(EditorTestTags.tool(EditorTool.Content)).assertExists()
        assertFalse(host.backEnabled, "at rest Back belongs to the host")
    }

    @Test
    fun touchListsDrillIn_popoverAndInlineListsAreTheGroups() = runShell(DpSize(834.dp, 1194.dp), KitTheme.DarkTouch) { host ->
        node("open-fonts").performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Fonts.key)).assertExists()
        node(EditorTestTags.library(EditorDockList.Fonts)).assertExists()
        node(EditorTestTags.InspectorPageBack).performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Fonts.key)).assertDoesNotExist()
        node(EditorTestTags.inspectorGroup(EditorTool.Font)).assertExists()
        // Templates are inline in the test's Content group: expanding them never leaves a page or a Back layer.
        node("open-templates").performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Templates.key)).assertDoesNotExist()
        assertFalse(host.backEnabled)
    }

    @Test
    fun pointerFontListIsTheGroupsPopover_escClosesIt() = runShell(DpSize(1280.dp, 800.dp)) { host ->
        node("open-fonts").performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Fonts.key)).assertDoesNotExist()
        node("test-font-popover").assertExists()
        pressBack(host)
        node("test-font-popover").assertDoesNotExist()
    }

    @Test
    fun typingIsAPage_cancelWritesNothing_doneWritesOnce() = runShell(DpSize(1280.dp, 800.dp)) { host ->
        node("type").performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage("typing")).assertExists()
        val field = androidx.compose.ui.test.hasSetTextAction() and hasAnyAncestor(hasTestTag(EditorTestTags.TypingInput))
        onNode(field, useUnmergedTree = true).performTextReplacement("Draft")
        node(EditorTestTags.TypingCancel).performClick()
        waitForIdle()
        assertTrue(host.changes.none { it is WatermarkConfigChange.Text })
        node(EditorTestTags.inspectorPage("typing")).assertDoesNotExist()
        node("type").performClick()
        waitForIdle()
        onNode(field, useUnmergedTree = true).performTextReplacement("© EasyWatermark")
        node(EditorTestTags.TypingDone).performClick()
        waitForIdle()
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.Text("© EasyWatermark")), host.changes.filterIsInstance<WatermarkConfigChange.Text>())
        node(EditorTestTags.inspectorPage("typing")).assertDoesNotExist()
    }

    @Test
    fun exportPageTakesTheInspectorOver_whileRunningBackIsDisabledAndEscCancels() {
        var running by mutableStateOf(false)
        var cancels = 0
        runShell(
            DpSize(1280.dp, 800.dp),
            exportPage = {
                EditorInspectorExportPage("Export", running, onCancelExport = { cancels++ }) {
                    Box(Modifier.testTag("test-export-body"))
                }
            },
        ) { host ->
            node("sharedComposeSaveButton").performClick()
            waitForIdle()
            node(EditorTestTags.inspectorPage("export")).assertExists()
            node("test-export-body").assertExists()
            assertEquals(0, host.exports, "with a page the toolbar's Export never opens the old presentation")
            runOnIdle { running = true }
            waitForIdle()
            pressBack(host)
            node(EditorTestTags.inspectorPage("export")).assertExists()
            node("sharedComposeWatermarkPreview").performSemanticsAction(SemanticsActions.RequestFocus)
            onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
            runOnIdle { assertEquals(1, cancels) }
            runOnIdle { running = false }
            waitForIdle()
            node("sharedComposeSaveButton").performClick()
            waitForIdle()
            node(EditorTestTags.inspectorPage("export")).assertDoesNotExist()
        }
    }

    /** The phone dock's tool, its expanded list and an unfinished draft survive the window growing into an inspector window and back. */
    @Test
    fun morphKeepsTheToolTheListAndTheDraft() = runProduct(DpSize(390.dp, 760.dp), KitTheme.DarkTouch, window = DpSize(834.dp, 1194.dp)) { host ->
        node(EditorTestTags.tool(EditorTool.Adjust)).performClick()
        waitForIdle()
        runOnIdle { host.size = DpSize(834.dp, 1194.dp) }
        waitForIdle()
        node(EditorTestTags.InspectorShell).assertExists()
        runOnIdle { host.size = DpSize(390.dp, 760.dp) }
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Adjust)).assertExists()
        // A draft typed on the phone continues on the inspector's typing page and commits there.
        node(EditorTestTags.tool(EditorTool.Content)).performClick()
        waitForIdle()
        node(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        val field = androidx.compose.ui.test.hasSetTextAction() and hasAnyAncestor(hasTestTag(EditorTestTags.TypingInput))
        onNode(field, useUnmergedTree = true).performTextReplacement("Kept draft")
        runOnIdle { host.size = DpSize(834.dp, 1194.dp) }
        waitForIdle()
        node(EditorTestTags.inspectorPage("typing")).assertExists()
        onNode(field, useUnmergedTree = true).assert(hasText("Kept draft"))
        node(EditorTestTags.TypingDone).performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Text("Kept draft"), host.changes.filterIsInstance<WatermarkConfigChange.Text>().single())
        // The template list open on the phone becomes the Content group's inline list (ADR-0026-A7, UI refresh 5A).
        runOnIdle { host.size = DpSize(390.dp, 760.dp) }
        waitForIdle()
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        runOnIdle { host.size = DpSize(834.dp, 1194.dp) }
        waitForIdle()
        node(EditorTestTags.inspectorPage(EditorDockList.Templates.key)).assertDoesNotExist()
        node(EditorTestTags.panelControl(EditorTool.Content, "templateAdd")).assertExists()
        assertFalse(host.backEnabled, "an inline list leaves no Back layer")
    }

    /** The live preview moves between the shells rather than being recreated: the watermark selection survives a morph. */
    @Test
    fun morphKeepsTheWatermarkSelection() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        clickWatermark()
        node("previewWatermarkTarget").assertExists()
        runOnIdle { host.size = DpSize(390.dp, 760.dp) }
        waitForIdle()
        node(EditorTestTags.Shell).assertExists()
        node("previewWatermarkTarget").assertExists()
        node("previewSelectionDone").assertExists()
        runOnIdle { host.size = DpSize(1280.dp, 800.dp) }
        waitForIdle()
        node(EditorTestTags.InspectorShell).assertExists()
        node("previewWatermarkTarget").assertExists()
    }

    /** ADR-0040-A3: on Pointer the arrows move a selected Single watermark 1 % (⇧ 10 %), also from the filmstrip; without a selection the filmstrip keeps them. */
    @Test
    fun arrowKeysMoveASelectedSingleWatermark() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        clickWatermark()
        node("previewWatermarkTarget").assertExists()
        node("sharedComposeWatermarkPreview").assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        runOnIdle { assertNear(Offset(.41f, .4f), host.commits.single()) }
        onNode(isFocused()).performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionDown) } }
        waitForIdle()
        runOnIdle { assertNear(Offset(.41f, .5f), host.commits.last()) }
        // From the focused filmstrip the arrows still move the watermark, not the photo.
        node("editorPhotoStrip").performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        runOnIdle {
            assertEquals(3, host.commits.size)
            assertTrue(host.picked.isEmpty(), "← must not switch photos while a Single watermark is selected")
        }
        node("previewSelectionDone").performClick()
        waitForIdle()
        node("editorPhotoStrip").performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        runOnIdle {
            assertEquals(3, host.commits.size)
            assertEquals(listOf(secondInfo), host.picked)
        }
    }

    /** Guide 10: on Pointer the filmstrip is one Tab stop; a click on a photo focuses the strip, so the arrows go on from it. */
    @Test
    fun theFilmstripIsOneTabStop() = runProduct(DpSize(1280.dp, 800.dp)) { host ->
        val strip = hasTestTag("editorPhotoStrip")
        node("editorPhotoStrip").performSemanticsAction(SemanticsActions.RequestFocus)
        node("editorPhotoStrip").assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        onNode(isFocused() and !strip and !hasAnyAncestor(strip), useUnmergedTree = true).assertExists()
        onNode(isFocused()).performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        waitForIdle()
        node("editorPhotoStrip").assertIsFocused()

        onAllNodes(hasContentDescription("Photo 2 of 2")).onFirst().performClick()
        waitForIdle()
        node("editorPhotoStrip").assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        runOnIdle { assertEquals(listOf(secondInfo, photoInfo), host.picked) }
    }

    /** A focused text field keeps its arrows (caret), even with a Single watermark selected. */
    @Test
    fun arrowKeysStayWithAFocusedTextField() = runShell(DpSize(1280.dp, 800.dp)) { host ->
        clickWatermark()
        node("previewWatermarkTarget").assertExists()
        node("test-text-field").performSemanticsAction(SemanticsActions.RequestFocus)
        node("test-text-field").assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        runOnIdle { assertTrue(host.commits.isEmpty(), "the caret moved, the watermark did not") }
    }

    /** ADR-0040-A4: a selected Single watermark is one screen-reader node with four moves, on Touch too. */
    @Test
    fun screenReadersCanMoveASelectedSingleWatermark() = runProduct(DpSize(834.dp, 1194.dp), KitTheme.DarkTouch) { host ->
        node(EditorTestTags.SelectedWatermark).assertDoesNotExist()
        clickWatermark()
        val selected = node(EditorTestTags.SelectedWatermark).assertExists().fetchSemanticsNode()
        assertEquals("Watermark, selected", selected.config.getOrNull(SemanticsProperties.ContentDescription)?.single())
        val actions = selected.config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Move up", "Move down", "Move left", "Move right"), actions.map { it.label })
        runOnIdle { actions.first { it.label == "Move right" }.action() }
        waitForIdle()
        runOnIdle { assertNear(Offset(.41f, .4f), host.commits.single()) }
        // Repeat selections have no moves.
        runOnIdle { host.waterMark = host.waterMark.copy(tileMode = WatermarkTileMode.REPEAT) }
        waitForIdle()
        clickWatermark()
        node(EditorTestTags.SelectedWatermark).assertDoesNotExist()
    }

    /** ADR-0040-A5: the second tap on the selected text watermark focuses the Content group's field. */
    @Test
    fun secondTapFocusesTheContentTextField() = runShell(DpSize(1280.dp, 800.dp)) {
        clickWatermark()
        clickWatermark()
        node("test-text-field").assertIsFocused()
        node(EditorTestTags.inspectorPage("typing")).assertDoesNotExist()
    }

    /**
     * Without a Content group field to focus, the second tap opens the typing page: the short
     * window's tabbed inspector has none (the product's five-group Content group has one since 5A;
     * `ContentTextInspectorGroupUiTest` covers that).
     */
    @Test
    fun secondTapWithoutAFieldOpensTheTypingPage() = runProduct(DpSize(900.dp, 480.dp)) {
        clickWatermark()
        clickWatermark()
        node(EditorTestTags.inspectorPage("typing")).assertExists()
    }

    private fun assertNear(expected: Offset, actual: Offset) {
        assertTrue(abs(expected.x - actual.x) < 1e-3f && abs(expected.y - actual.y) < 1e-3f, "expected $expected, was $actual")
    }

    /** Test groups: buttons that move the dock, a field for the second tap, the Font group's Popover on Pointer, inline templates. */
    private object TestGroups {
        private class Group(private val tool: EditorTool) : EditorInspectorGroup {
            @Composable
            override fun ColumnScope.Rows(context: EditorToolPanelContext) {
                EwmInspectorRow {
                    when (tool) {
                        EditorTool.Content -> {
                            EwmTextField(
                                value = context.waterMark.text,
                                onValueChange = {},
                                contentDescription = "text",
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(assertNotNull(context.inspector).textFieldFocus)
                                    .testTag("test-text-field"),
                            )
                            EwmButton("templates", { context.dock.expand(EditorDockList.Templates) }, Modifier.testTag("open-templates"))
                            EwmButton("type", { context.dock.enterTyping(EditorTypingKind.EditWatermark, context.waterMark.text) }, Modifier.testTag("type"))
                        }
                        EditorTool.Font -> {
                            EwmButton("fonts", { context.dock.expand(EditorDockList.Fonts) }, Modifier.testTag("open-fonts"))
                            if (context.density == EwmDensity.Pointer && context.dock.expandedList == EditorDockList.Fonts) {
                                Box(Modifier.fillMaxWidth().testTag("test-font-popover"))
                            }
                        }
                        else -> Box(Modifier.weight(1f).testTag("test-group-${tool.key}"))
                    }
                }
            }

            override fun listPresentation(list: EditorDockList, density: EwmDensity): EditorInspectorListPresentation = when {
                list == EditorDockList.Templates -> EditorInspectorListPresentation.Inline
                list == EditorDockList.Fonts && density == EwmDensity.Pointer -> EditorInspectorListPresentation.Popover
                else -> EditorInspectorListPresentation.Page
            }
        }

        val set = EditorInspectorToolSet(
            contentText = Group(EditorTool.Content),
            contentSticker = Group(EditorTool.Content),
            font = Group(EditorTool.Font),
            color = Group(EditorTool.Color),
            adjust = Group(EditorTool.Adjust),
            tile = Group(EditorTool.Tile),
        )
    }
}
