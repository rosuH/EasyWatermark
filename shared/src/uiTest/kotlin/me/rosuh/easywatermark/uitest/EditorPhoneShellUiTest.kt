@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.EditorMediaSlot
import me.rosuh.easywatermark.ui.EditorMediaSlotState
import me.rosuh.easywatermark.ui.EditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.LocalEditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorPhoneScreen
import me.rosuh.easywatermark.ui.editor.EditorPhoneToolSet
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import androidx.compose.ui.test.v2.runComposeUiTest

/**
 * The phone editor shell with the phase 4-0 placeholder panels (UI refresh 4-0): five tabs, the
 * stage never moves on a tool switch, an expanded dock hides the filmstrip, typing commits on Done
 * only, Back closes the top layer, sticker mode hides Font and Color, short windows float the panel.
 */
class EditorPhoneShellUiTest {
    private val photo = ImageInfoUi(MediaRef("/tmp/shell-photo.jpg"), width = 4000, height = 3000)
    private val phone = DpSize(390.dp, 844.dp)

    private class BackCapture {
        var enabled = false
        var onBack: () -> Unit = {}
    }

    private class Shell {
        var waterMark by mutableStateOf(WaterMark.default)
        val changes = mutableListOf<WatermarkConfigChange>()
        val back = BackCapture()
    }

    private fun runShell(
        size: DpSize = phone,
        shell: Shell = Shell(),
        layoutClass: EditorLayoutClass = editorLayoutClass(size.width.value, size.height.value),
        block: ComposeUiTest.(Shell) -> Unit,
    ) = runComposeUiTest {
        setContent {
            KitTestHost(KitTheme.DarkTouch, size, MotionPolicy.Off) { ShellContent(shell, layoutClass) }
        }
        waitForIdle()
        block(shell)
    }

    @Composable
    private fun ShellContent(shell: Shell, layoutClass: EditorLayoutClass) {
        EditorScreen(
            imageList = listOf(photo),
            waterMark = shell.waterMark,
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
                shell.changes += change
                if (change is WatermarkConfigChange.MarkMode) shell.waterMark = shell.waterMark.copy(markMode = change.mode)
                if (change is WatermarkConfigChange.Text) shell.waterMark = shell.waterMark.copy(text = change.text)
            },
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = layoutClass,
            overlayBackHandler = { enabled, onBack ->
                shell.back.enabled = enabled
                shell.back.onBack = onBack
            },
        )
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun ComposeUiTest.stage(): DpRect = node("sharedComposeWatermarkPreview").getBoundsInRoot()
    private fun ComposeUiTest.pressBack(shell: Shell) {
        assertTrue(shell.back.enabled, "Back should have a dock layer to close")
        runOnIdle { shell.back.onBack() }
        waitForIdle()
    }

    @Test
    fun fiveToolTabsInOrder_newShellKeepsTheProductTags() = runShell { _ ->
        EditorTool.entries.forEach { node(EditorTestTags.tool(it)).assertExists() }
        val xs = EditorTool.entries.map { node(EditorTestTags.tool(it)).getBoundsInRoot().left.value }
        assertEquals(xs.sorted(), xs, "tabs run Content · Font · Color · Adjust · Tile")
        listOf(
            "sharedComposeEditorScreen",
            EditorTestTags.Shell,
            "sharedComposeSaveButton",
            "sharedComposeAddMoreButton",
            "sharedComposeWatermarkPreview",
            "editorMainFilmstrip",
            "editorPhotoStrip",
            "testPreview",
            EditorTestTags.panel(EditorTool.Content),
            EditorTestTags.ContentModeRow,
        ).forEach { node(it).assertExists() }
        // The old three-tab chrome is not composed.
        onAllNodesWithTag("editorTab-0", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun switchingToolsNeverMovesTheStage() = runShell { _ ->
        val before = stage()
        EditorTool.entries.forEach { tool ->
            node(EditorTestTags.tool(tool)).performClick()
            waitForIdle()
            node(EditorTestTags.panel(tool)).assertExists()
            assertEquals(before, stage(), "stage moved on switching to $tool")
        }
    }

    @Test
    fun expandedDockHidesTheFilmstrip_andCloseBringsItBack() = runShell { _ ->
        val rest = stage()
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertExists()
        node("editorMainFilmstrip").assertDoesNotExist()
        assertTrue(stage().bottom < rest.bottom, "the photo shrinks above the grown dock")
        assertEquals(rest.top, stage().top)
        node(EditorTestTags.LibraryClose).performClick()
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertDoesNotExist()
        node("editorMainFilmstrip").assertExists()
        assertEquals(rest, stage())
    }

    /**
     * 7-R: closing the list (Full motion) fades the filmstrip in once the dock has settled. Until it
     * draws it keeps its room but is not there for input: no cell in the tree, a tap where a cell
     * will be picks nothing. Once drawn it works as before.
     */
    @Test
    fun theDelayedFilmstripTakesNoInputUntilItDraws() = runComposeUiTest {
        val photos = listOf(photo, ImageInfoUi(MediaRef("/tmp/shell-photo-2.jpg"), width = 3000, height = 4000))
        val picked = mutableListOf<MediaRef>()
        setContent {
            KitTestHost(KitTheme.DarkTouch, phone, MotionPolicy.Full) {
                EditorScreen(
                    imageList = photos,
                    waterMark = WaterMark.default,
                    selectedImage = photos.last(),
                    templates = emptyList(),
                    preview = { modifier -> Box(modifier.testTag("testPreview")) },
                    thumbnail = { _, _, modifier -> Box(modifier) },
                    onBack = {},
                    onAddMoreImages = {},
                    onShowSaveDialog = {},
                    onGoAboutScreen = {},
                    onImageSelected = { picked += it.uri },
                    onConfigChange = {},
                    onUseTemplate = {},
                    onAddTemplate = {},
                    onUpdateTemplate = {},
                    onDeleteTemplate = {},
                    layoutClass = editorLayoutClass(phone.width.value, phone.height.value),
                )
            }
        }
        waitForIdle()
        val firstCell = hasContentDescription("Photo 1 of 2")
        // The strip sits right under the stage whatever the dock's height: keep the cell's offset from it.
        val cell = onAllNodes(firstCell)[0].getBoundsInRoot()
        val belowStage = (cell.top + cell.bottom) / 2 - stage().bottom
        val cellX = (cell.left + cell.right) / 2
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        node("editorMainFilmstrip").assertDoesNotExist()

        mainClock.autoAdvance = false
        node(EditorTestTags.LibraryClose).performClick()
        mainClock.advanceTimeBy(96)
        onAllNodes(firstCell).assertCountEquals(0)
        val shell = node(EditorTestTags.Shell).getBoundsInRoot()
        val at = with(density) { Offset((cellX - shell.left).toPx(), (stage().bottom + belowStage - shell.top).toPx()) }
        node(EditorTestTags.Shell).performTouchInput { click(at) }
        mainClock.advanceTimeBy(32)
        assertTrue(picked.isEmpty(), "a tap on the strip before it draws picks nothing")

        mainClock.autoAdvance = true
        waitForIdle()
        onAllNodes(firstCell)[0].performClick()
        waitForIdle()
        assertEquals(listOf(photos[0].uri), picked)
    }

    @Test
    fun backClosesTypingThenTheListThenFallsThrough() = runShell { shell ->
        assertFalse(shell.back.enabled, "at rest Back belongs to the host (exit confirm)")
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        pressBack(shell)
        node(EditorTestTags.library(EditorDockList.Templates)).assertDoesNotExist()
        node("editorMainFilmstrip").assertExists()
        node(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        node(EditorTestTags.TypingCancel).assertExists()
        node("editorMainFilmstrip").assertDoesNotExist()
        pressBack(shell)
        node(EditorTestTags.TypingCancel).assertDoesNotExist()
        node(EditorTestTags.tool(EditorTool.Content)).assertExists()
        assertFalse(shell.back.enabled)
        assertTrue(shell.changes.none { it is WatermarkConfigChange.Text }, "Back never writes the text")
    }

    @Test
    fun typingWritesTheTextOnlyOnDone_andDoneIsDisabledWhileEmpty() = runShell { shell ->
        val field = hasSetTextAction() and hasAnyAncestor(hasTestTag(EditorTestTags.TypingInput))
        node(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        onNode(field, useUnmergedTree = true).performTextReplacement("Draft")
        node(EditorTestTags.TypingCancel).performClick()
        waitForIdle()
        assertTrue(shell.changes.none { it is WatermarkConfigChange.Text }, "Cancel restores: nothing written")

        node(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        onNode(field, useUnmergedTree = true).performTextReplacement("")
        node(EditorTestTags.TypingDone).assertIsNotEnabled()
        onNode(field, useUnmergedTree = true).performTextReplacement("© EasyWatermark")
        node(EditorTestTags.TypingDone).performClick()
        waitForIdle()
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.Text("© EasyWatermark")), shell.changes.filterIsInstance<WatermarkConfigChange.Text>())
        node(EditorTestTags.TypingDone).assertDoesNotExist()
    }

    /**
     * Content panel: text mode's 40 field sits 12 under the 32 mode track; the sticker row (sticker-row
     * redesign, direction 2) fills the double row right under the mode row, its wells centred in it;
     * the panel keeps its three rows (48 + 96).
     */
    @Test
    fun contentBodiesSitTheSameDistanceUnderTheModeTrack() = runShell { shell ->
        val size = EwmSize.Default
        fun ComposeUiTest.trackBottom() = node(EditorTestTags.ContentModeRow).getBoundsInRoot().bottom - (size.targetTouch - size.controlSmTouch) / 2
        val field = node(EditorTestTags.panelControl(EditorTool.Content, "text")).getBoundsInRoot()
        val textGap = field.top + (size.targetTouch - size.controlMdTouch) / 2 - trackBottom()
        assertEquals(12f, textGap.value, 0.5f, "text field under the track")
        runOnIdle { shell.waterMark = shell.waterMark.copy(markMode = WatermarkMode.Image) }
        waitForIdle()
        val row = node(EditorTestTags.panelControl(EditorTool.Content, "stickerRow")).getBoundsInRoot()
        assertEquals(node(EditorTestTags.ContentModeRow).getBoundsInRoot().bottom.value, row.top.value, 0.5f, "sticker row right under the mode row")
        assertEquals((size.rowTouch * 2).value, (row.bottom - row.top).value, 0.5f, "the sticker row is the double row")
        val well = node("stickerExpand").getBoundsInRoot()
        assertEquals((well.top - row.top).value, (row.bottom - well.bottom).value, 1f, "the wells centred in the double row")
        val panel = node(EditorTestTags.panel(EditorTool.Content)).getBoundsInRoot()
        assertEquals((size.rowTouch * 3).value, (panel.bottom - panel.top).value, 0.5f, "the mode row and a double row")
    }

    @Test
    fun stickerModeHidesFontAndColor_andLeavesThemForContent() = runShell { shell ->
        node(EditorTestTags.tool(EditorTool.Font)).performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Font)).assertExists()
        runOnIdle { shell.waterMark = shell.waterMark.copy(markMode = WatermarkMode.Image) }
        waitForIdle()
        node(EditorTestTags.tool(EditorTool.Font)).assertDoesNotExist()
        node(EditorTestTags.tool(EditorTool.Color)).assertDoesNotExist()
        node(EditorTestTags.panel(EditorTool.Content)).assertExists()
        // Back to text through the shell's own mode row.
        node("${EditorTestTags.ContentModeRow}-text").performClick()
        waitForIdle()
        assertEquals(WatermarkMode.Text, (shell.changes.last() as WatermarkConfigChange.MarkMode).mode)
        node(EditorTestTags.tool(EditorTool.Font)).assertExists()
    }

    @Test
    fun progressiveFilmstrip_keepsTodaysSlotLogicOnKitCells() = runComposeUiTest {
        val ready = EditorMediaSlot.Ready("a", ImageInfo(MediaRef("/tmp/a.jpg"), 4000, 3000))
        val ready2 = EditorMediaSlot.Ready("d", ImageInfo(MediaRef("/tmp/d.jpg"), 4000, 3000))
        val calls = mutableListOf<String>()
        val presentation = EditorProgressiveSlotPresentation(
            state = EditorMediaSlotState(
                slots = listOf(ready, EditorMediaSlot.Pending("b"), EditorMediaSlot.Failed("c", "boom"), ready2),
                focusedImportId = "a",
            ),
            importInProgress = true,
            onSelectReady = { calls += "select:$it" },
            onRetry = { calls += "retry:$it" },
            onRemove = { calls += "remove:$it" },
            onPrioritize = { calls += "prioritize:$it" },
        )
        val shell = Shell()
        setContent {
            KitTestHost(KitTheme.DarkTouch, phone, MotionPolicy.Off) {
                CompositionLocalProvider(LocalEditorProgressiveSlotPresentation provides presentation) { ShellContent(shell, EditorLayoutClass.Compact) }
            }
        }
        waitForIdle()
        node("progressiveImportFilmstrip").assertExists()
        // The kit cell carries the selection on its own node, inside the tagged slot.
        onNode(isSelected() and hasAnyAncestor(hasTestTag("progressiveImportSlot:a")), useUnmergedTree = true).assertExists()
        // Whatever its state, a photo is one named element that also carries Remove.
        listOf("Photo 1 of 4" to null, "Photo 2 of 4" to "Preparing", "Photo 3 of 4" to "Import failed").forEach { (name, state) ->
            val config = onNode(hasContentDescription(name) and hasAnyAncestor(hasTestTag("progressiveImportFilmstrip"))).fetchSemanticsNode().config
            assertEquals(state, config.getOrNull(SemanticsProperties.StateDescription), name)
            assertTrue(config.getOrNull(SemanticsActions.CustomActions).orEmpty().any { it.label == "Remove" }, "$name offers Remove")
            assertFalse(SemanticsProperties.Disabled in config, "$name: a disabled element's actions are not run")
        }
        node("progressiveImportSlot:b").performClick()
        node("progressiveImportSlot:c").performClick()
        waitForIdle()
        node("progressiveImportRetry:c").performClick()
        waitForIdle()
        node("progressiveImportSlot:d").performClick()
        waitForIdle()
        assertEquals(listOf("prioritize:b", "retry:c", "select:d"), calls)
    }

    @Test
    fun panelNoticesGoToTheStageBand_inTheLowResolutionHintsPlace() = runComposeUiTest {
        val lowRes = ImageInfoUi(MediaRef("/tmp/small.jpg"), width = 320, height = 213)
        val noticePanel = object : EditorToolPanel {
            @Composable
            override fun ColumnScope.Rows(context: EditorToolPanelContext) {
                Box(Modifier.testTag("testNotice").size(48.dp).clickable { context.stageNotices.show("Style was set to Normal.") })
            }
        }
        val base = EditorPhoneToolSet.Default
        val tools = EditorPhoneToolSet(
            base.contentText, base.contentSticker, noticePanel, base.color, base.adjust, base.tile,
            base.stickerLibrary, base.fontLibrary, base.templateLibrary, base.typing,
        )
        setContent {
            KitTestHost(KitTheme.DarkTouch, phone, MotionPolicy.Off) {
                EditorPhoneScreen(
                    imageList = listOf(lowRes),
                    waterMark = WaterMark.default,
                    selectedImage = lowRes,
                    templates = emptyList(),
                    fontPanelState = FontPanelUiState(),
                    dock = rememberEditorDockController(),
                    events = EditorToolEvents({}, {}, {}, {}, {}, {}, {}),
                    preview = { modifier -> Box(modifier) },
                    thumbnail = { _, _, modifier -> Box(modifier) },
                    onBack = {},
                    onAddMoreImages = {},
                    onShowSaveDialog = {},
                    onGoAboutScreen = null,
                    onImageSelected = {},
                    onTemplatesWanted = {},
                    overlayBackHandler = { _, _ -> },
                    layoutClass = EditorLayoutClass.Compact,
                    tools = tools,
                )
            }
        }
        waitForIdle()
        node("editorLowResolutionHint").assertExists()
        node(EditorTestTags.tool(EditorTool.Font)).performClick()
        waitForIdle()
        node("testNotice").performClick()
        waitForIdle()
        node(EditorTestTags.StageNotice).assertExists()
        node("editorLowResolutionHint").assertDoesNotExist()
        // The panel never grows for it: the notice lives in the stage band.
        assertTrue(node(EditorTestTags.StageNotice).getBoundsInRoot().bottom <= node("sharedComposeWatermarkPreview").getBoundsInRoot().bottom)
    }

    /**
     * 5-R item 1: the shell takes the host's class of the window (sized without the soft keyboard),
     * not its own box: a phone whose box the keyboard shortened keeps the fixed dock and filmstrip.
     */
    @Test
    fun theHostsClassDecides_aBoxTheKeyboardShortenedKeepsTheFixedDock() =
        runShell(size = DpSize(390.dp, 520.dp), layoutClass = EditorLayoutClass.Compact) { _ ->
            node(EditorTestTags.FilmstripCounter).assertDoesNotExist()
            node("editorMainFilmstrip").assertExists()
        }

    @Test
    fun shortWindowFloatsThePanel_andFoldsTheFilmstripIntoTheTopBar() = runShell(size = DpSize(390.dp, 520.dp)) { shell ->
        node(EditorTestTags.FilmstripCounter).assertExists()
        node("editorMainFilmstrip").assertDoesNotExist()
        node(EditorTestTags.panel(EditorTool.Content)).assertDoesNotExist()
        val closed = stage()
        node(EditorTestTags.tool(EditorTool.Adjust)).performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Adjust)).assertExists()
        assertEquals(closed, stage(), "the floating panel covers the stage; it does not shrink it")
        pressBack(shell)
        node(EditorTestTags.panel(EditorTool.Adjust)).assertDoesNotExist()
    }
}
