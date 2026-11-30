@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.font.FontStyleCapability
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.PreviewInteraction
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.compose.BuiltInSticker as OldBuiltInSticker
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorPhoneScreen
import me.rosuh.easywatermark.ui.editor.EditorPhoneToolSet
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.tools.EditorHostOptionSlots
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.withPreviewTextDraft
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * Phase 4-Z (Z1) fixes in the phone shell and its tools, each pinned by the behaviour it restores:
 * typing opens with the caret at the end, Done's text survives a slow host, typing never edits the
 * watermark and never changes the preview's layout, lists need a ready photo, Esc reaches a list
 * opened with Enter, the sticker manage bar replaces the header row, a two-line stage notice fits,
 * the custom colour outlives its panel, colour requests dedupe against the last request, template
 * chips choose only on Enter / Space, the store-capture hooks drive the new dock, an unfinished
 * draft survives recreation, and the font notice names the style applied.
 */
class EditorShellFixesUiTest {
    private val photo = ImageInfoUi(MediaRef("/tmp/z1-photo.jpg"), width = 4000, height = 3000)
    private val phone = DpSize(390.dp, 844.dp)

    private class Host {
        var waterMark by mutableStateOf(WaterMark.default.copy(text = "A"))
        var images by mutableStateOf<List<ImageInfoUi>>(emptyList())
        var templates by mutableStateOf(listOf(Template(1, "A", null, null), Template(2, "B", null, null)))
        var stickers by mutableStateOf<List<Sticker>>(emptyList())
        var forcedTab by mutableIntStateOf(0)
        var forcedOption by mutableIntStateOf(0)
        var openTemplates by mutableIntStateOf(0)

        /** False: the host is slow; changes are recorded but the watermark does not move yet. */
        var publish = true
        val changes = mutableListOf<WatermarkConfigChange>()
        val used = mutableListOf<Template>()

        /** Every size the host's preview slot was laid out at. */
        val previewSizes = mutableListOf<IntSize>()

        /** Whether the preview may edit the watermark (the shell's `PreviewInteraction`). */
        var watermarkGestures: Boolean? = null
        var backEnabled = false
        var onBack: () -> Unit = {}

        fun apply(change: WatermarkConfigChange) {
            changes += change
            if (!publish) return
            waterMark = when (change) {
                is WatermarkConfigChange.Text -> waterMark.copy(text = change.text)
                is WatermarkConfigChange.Color -> waterMark.copy(textColor = change.color)
                is WatermarkConfigChange.MarkMode -> waterMark.copy(markMode = change.mode)
                is WatermarkConfigChange.TextSize -> waterMark.copy(textSize = change.size)
                else -> waterMark
            }
        }
    }

    private fun host(block: Host.() -> Unit = {}) = Host().apply { images = listOf(photo) }.apply(block)

    private fun run(
        host: Host = host(),
        theme: KitTheme = KitTheme.DarkTouch,
        size: DpSize = phone,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runComposeUiTest {
        setContent { KitTestHost(theme, size, MotionPolicy.Off) { Shell(host) } }
        waitForIdle()
        block(host)
    }

    @Composable
    private fun Shell(host: Host) {
        EditorScreen(
            imageList = host.images,
            waterMark = host.waterMark,
            selectedImage = host.images.firstOrNull(),
            templates = host.templates,
            icons = EditorUiIcons(
                back = SharedProductDrawables.backPainter(),
                addMoreImages = SharedProductDrawables.pickerImagePainter(),
                save = SharedProductDrawables.savePainter(),
                about = SharedProductDrawables.aboutPainter(),
                templateList = SharedProductDrawables.templateListPainter(),
            ),
            preview = { modifier ->
                val shown = host.waterMark.withPreviewTextDraft(LocalEditorPreviewTextDraft.current).text
                val gestures = LocalPreviewInteraction.current?.watermarkGestures
                SideEffect { host.watermarkGestures = gestures }
                Box(
                    modifier
                        .onSizeChanged { host.previewSizes += it }
                        .testTag(PREVIEW)
                        .semantics { contentDescription = shown },
                )
            },
            thumbnail = { _, _, modifier -> Box(modifier) },
            optionItem = { _, _ -> },
            colorOption = { _, _, _ -> },
            iconOption = { _, _, _ -> },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = {},
            onImageSelected = {},
            onConfigChange = host::apply,
            onUseTemplate = { template ->
                host.used += template
                host.waterMark = host.waterMark.copy(text = template.content.orEmpty())
            },
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = EditorLayoutClass.Compact,
            forcedBottomTab = host.forcedTab,
            forcedOptionIndex = host.forcedOption,
            openTemplateSheetRequest = host.openTemplates,
            overlayBackHandler = { enabled, onBack ->
                host.backEnabled = enabled
                host.onBack = onBack
            },
            legacyEditor = false,
            stickers = EditorStickerBinding(host.stickers, { _, _ -> }, {}, {}, {}, {}),
        )
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun ComposeUiTest.control(tool: EditorTool, name: String) = node(EditorTestTags.panelControl(tool, name))
    private fun ComposeUiTest.click(tag: String) {
        node(tag).performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.field() =
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(EditorTestTags.TypingInput)), useUnmergedTree = true)
    private fun ComposeUiTest.startTyping() = click(EditorTestTags.panelControl(EditorTool.Content, "text"))

    // region Typing

    /** Item 2: the field opens with the caret after the text; typing appends instead of prepending. */
    @Test
    fun typingOpensWithTheCaretAtTheEnd() = run { host ->
        startTyping()
        field().performTextInput("Z")
        waitForIdle()
        field().assertTextEquals("AZ", includeEditableText = true)
        click(EditorTestTags.TypingDone)
        assertEquals(WatermarkConfigChange.Text("AZ"), host.changes.last())
    }

    /** Item 10: after Done the photo keeps the committed text until the slow host has it, and no longer once another write wins. */
    @Test
    fun doneKeepsTheCommittedTextOnThePhoto_onlyUntilTheHostHasIt() = run { host ->
        host.publish = false
        startTyping()
        field().performTextInput("Z")
        click(EditorTestTags.TypingDone)
        node(PREVIEW).assertContentDescriptionEquals("AZ")
        // The host persists the committed text: it draws it itself.
        runOnIdle { host.waterMark = host.waterMark.copy(text = "AZ") }
        waitForIdle()
        node(PREVIEW).assertContentDescriptionEquals("AZ")
        // A later write (a template) is shown as it is, not covered by an old override.
        runOnIdle { host.waterMark = host.waterMark.copy(text = "Q") }
        waitForIdle()
        node(PREVIEW).assertContentDescriptionEquals("Q")

        startTyping()
        field().performTextInput("R")
        click(EditorTestTags.TypingDone)
        node(PREVIEW).assertContentDescriptionEquals("QR")
        runOnIdle { host.waterMark = host.waterMark.copy(text = "B") }
        waitForIdle()
        node(PREVIEW).assertContentDescriptionEquals("B")
    }

    /** Item 15: no watermark edits from the stage in any typing state; they come back on Cancel and Done. */
    @Test
    fun typingTurnsOffWatermarkGestures() = run { host ->
        assertEquals(true, host.watermarkGestures)
        startTyping()
        assertEquals(false, host.watermarkGestures)
        click(EditorTestTags.TypingCancel)
        assertEquals(true, host.watermarkGestures)
        // Template typing too (from the list's +).
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        click(EditorTestTags.panelControl(EditorTool.Content, "templateAdd"))
        assertEquals(false, host.watermarkGestures)
        click(EditorTestTags.TypingDone)
        assertEquals(true, host.watermarkGestures)
    }

    /**
     * Items 1 and 13: entering typing and keystrokes that grow the input bar never lay the preview
     * out again (so no host can pick another preview bucket or decode the source), and the stage only
     * shrinks: the photo is shown scaled inside the room left, never moved down.
     */
    @Test
    fun typingNeverRelaysThePreview_andTheStageOnlyShrinks() = run { host ->
        val atRest = host.previewSizes.last()
        val countAtRest = host.previewSizes.size
        val stageTop = node("sharedComposeWatermarkPreview").getBoundsInRoot().top
        startTyping()
        val stageHeights = mutableListOf(node("sharedComposeWatermarkPreview").getBoundsInRoot().height)
        listOf("\nsecond", "\nthird", "\nfourth").forEach { line ->
            field().performTextInput(line)
            waitForIdle()
            stageHeights += node("sharedComposeWatermarkPreview").getBoundsInRoot().height
        }
        assertEquals(countAtRest, host.previewSizes.size, "the preview was laid out again while typing: ${host.previewSizes}")
        assertEquals(atRest, host.previewSizes.last())
        assertEquals(stageTop, node("sharedComposeWatermarkPreview").getBoundsInRoot().top, "the top bar stays")
        assertTrue(stageHeights.zipWithNext().all { (a, b) -> b <= a }, "the stage only shrinks: $stageHeights")
        assertTrue(node(PREVIEW).getBoundsInRoot().bottom <= node("sharedComposeWatermarkPreview").getBoundsInRoot().bottom)
        click(EditorTestTags.TypingCancel)
        // Released: laid out at the stage's size again.
        assertEquals(atRest, host.previewSizes.last())
    }

    /** Item 13: a slider frame at rest does not lay the preview out either. */
    @Test
    fun aSliderFrameDoesNotRelayThePreview() = run { host ->
        click(EditorTestTags.tool(EditorTool.Adjust))
        val count = host.previewSizes.size
        control(EditorTool.Adjust, "size").performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(count, host.previewSizes.size)
    }

    // endregion

    // region Lists

    /** Item 19: with no ready photo (only pending import slots) no list grows over the import strip. */
    @Test
    fun aListNeedsAReadyPhoto() = run(host { images = emptyList() }) { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        node(EditorTestTags.library(EditorDockList.Templates)).assertDoesNotExist()
        host.images = listOf(photo)
        waitForIdle()
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        node(EditorTestTags.library(EditorDockList.Templates)).assertExists()
        // The photo going away collapses it.
        host.images = emptyList()
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertDoesNotExist()
    }

    /** Item 20: a list opened with Enter takes the focus into itself, so one Esc closes it. */
    @Test
    fun escClosesAListOpenedWithTheKeyboard() = run(theme = KitTheme.DarkPointer, size = DpSize(560.dp, 800.dp)) { _ ->
        val button = control(EditorTool.Content, "templateList")
        button.requestFocus()
        button.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertExists()
        node(EditorTestTags.library(EditorDockList.Templates)).assertIsFocused()
        node(EditorTestTags.library(EditorDockList.Templates)).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertDoesNotExist()
    }

    /** Item 4 (ADR-0041-A6): manage mode replaces the whole header row (title, pencil, close) with the manage bar. */
    @Test
    fun stickerManageBarReplacesTheHeaderRow() = run(
        host {
            waterMark = waterMark.copy(markMode = WatermarkMode.Image)
            stickers = listOf(Sticker("a", MediaRef("/tmp/icons/icon-a.png")))
        },
    ) { _ ->
        click("stickerExpand")
        node(EditorTestTags.LibraryClose).assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "stickers-manage"))
        node(EditorTestTags.LibraryClose).assertDoesNotExist()
        onNodeWithText("Stickers").assertDoesNotExist()
        val selectAll = node(EditorTestTags.panelControl(EditorTool.Content, "stickers-selectAll")).getBoundsInRoot()
        val done = node(EditorTestTags.panelControl(EditorTool.Content, "stickers-manageDone")).getBoundsInRoot()
        val body = node(EditorTestTags.library(EditorDockList.Stickers)).getBoundsInRoot()
        assertTrue(selectAll.bottom <= body.top && done.bottom <= body.top, "the bar is the header row")
        assertTrue(selectAll.left < done.left)
        onNodeWithText("0 selected").assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "stickers-manageDone"))
        node(EditorTestTags.LibraryClose).assertExists()
    }

    // endregion

    // region Color

    private fun presetTag(index: Int) =
        "colorSwatch-" + (EwmSwatchPresets.color(KitTheme.DarkTouch.colors, index).toArgb().toLong() and 0xFFFFFFFFL)
            .toString(16).uppercase().padStart(8, '0')

    /** Item 6: the custom well keeps its colour when the panel leaves composition (preset → another tool → back). */
    @Test
    fun theCustomColourOutlivesThePanel() = run(host { waterMark = waterMark.copy(textColor = 0xFF123456.toInt()) }) { _ ->
        click(EditorTestTags.tool(EditorTool.Color))
        val custom = { node("colorSwatch-custom").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString() }
        assertTrue("123456" in custom(), custom())
        click(presetTag(0))
        click(EditorTestTags.tool(EditorTool.Adjust))
        click(EditorTestTags.tool(EditorTool.Color))
        assertTrue("123456" in custom(), "the well forgot the custom colour: ${custom()}")
    }

    /** Item 17: A → B → A before B is published still sends the final A. */
    @Test
    fun colourRequestsDedupeAgainstTheLastRequest() = run { host ->
        click(EditorTestTags.tool(EditorTool.Color))
        val a = EwmSwatchPresets.color(KitTheme.DarkTouch.colors, EwmSwatchPresets.DefaultIndex).toArgb()
        val bIndex = (EwmSwatchPresets.DefaultIndex + 1) % EwmSwatchPresets.Count
        val b = EwmSwatchPresets.color(KitTheme.DarkTouch.colors, bIndex).toArgb()
        runOnIdle { host.waterMark = host.waterMark.copy(textColor = a) }
        waitForIdle()
        host.publish = false
        click(presetTag(bIndex))
        click(presetTag(EwmSwatchPresets.DefaultIndex))
        assertEquals(listOf(b, a), host.changes.filterIsInstance<WatermarkConfigChange.Color>().map { it.color })
        // A repeat of the last request is still dropped.
        click(presetTag(EwmSwatchPresets.DefaultIndex))
        assertEquals(2, host.changes.filterIsInstance<WatermarkConfigChange.Color>().size)
    }

    // endregion

    /** Item 7: arrows on the template chips move focus only; Enter asks once. */
    @Test
    fun templateChipArrowsMoveFocus_enterAsks() = run(theme = KitTheme.DarkPointer, size = DpSize(560.dp, 800.dp)) { host ->
        val chip = { id: Int -> control(EditorTool.Content, "template-$id") }
        chip(1).requestFocus()
        chip(1).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithText("Use this template?").assertDoesNotExist()
        chip(2).assertIsFocused()
        assertTrue(host.used.isEmpty())
        chip(2).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithText("Use this template?").assertExists()
    }

    // region Store capture

    /** Item 9: the old editor's store-capture hooks drive the new dock (tool, then the template list). */
    @Test
    fun storeCaptureHooksDriveTheDock() = run { host ->
        host.forcedTab = 1
        host.forcedOption = 3
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Color)).assertExists()
        host.forcedTab = 1
        host.forcedOption = 2
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Font)).assertExists()
        host.forcedTab = 2
        host.forcedOption = 0
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Tile)).assertExists()
        host.openTemplates += 1
        waitForIdle()
        node(EditorTestTags.library(EditorDockList.Templates)).assertExists()
    }

    // endregion

    /** Item 5: a notice that wraps to two lines fits the stage band (the photo gives way), also with a list open. */
    @Test
    fun aTwoLineStageNoticeFits() = runComposeUiTest {
        val long = "This font does not support the previous style. Style was set to Bold Italic."
        val noticePanel = object : EditorToolPanel {
            @Composable
            override fun ColumnScope.Rows(context: EditorToolPanelContext) {
                Box(Modifier.testTag("testNotice").size(48.dp).clickable { context.stageNotices.show(long) })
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
                    imageList = listOf(photo),
                    waterMark = WaterMark.default,
                    selectedImage = photo,
                    templates = emptyList(),
                    fontPanelState = FontPanelUiState(),
                    dock = rememberEditorDockController(),
                    events = EditorToolEvents({}, {}, {}, {}, {}, {}, {}),
                    hostSlots = EditorHostOptionSlots({ _, _, _ -> }, { _, _, _ -> }),
                    preview = { modifier -> Box(modifier.testTag(PREVIEW)) },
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
        node(EditorTestTags.tool(EditorTool.Font)).performClick()
        waitForIdle()
        node("testNotice").performClick()
        waitForIdle()
        node(EditorTestTags.tool(EditorTool.Content)).performClick()
        waitForIdle()
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        val notice = node(EditorTestTags.StageNotice).getBoundsInRoot()
        val stage = node("sharedComposeWatermarkPreview").getBoundsInRoot()
        val text = onNode(hasText(long) and hasAnyAncestor(hasTestTag(EditorTestTags.StageNotice)), useUnmergedTree = true).getBoundsInRoot()
        // Two caption lines (16 each, the first and last half-leading trimmed), not one clipped to the band.
        assertTrue(text.height >= 24.dp, "two caption lines: ${text.height}")
        assertTrue(text.bottom <= stage.bottom && notice.bottom <= stage.bottom, "inside the stage: $notice in $stage")
        assertTrue(node(PREVIEW).getBoundsInRoot().bottom <= text.top, "never on the photo")
    }

    /** Item 21: the notice names the style the fallback applied, not always Normal. */
    @Test
    fun theStyleResetNoticeNamesTheStyleApplied() = runFontColorShell(
        shell = FontColorShell().apply {
            styles = { if (it == FontColorShell.Symbols) setOf(TextTypeface.Normal, TextTypeface.Bold) else FontStyleCapability.All.styles }
        },
    ) { shell ->
        onNodeWithTag(EditorTestTags.tool(EditorTool.Font), useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag(EditorTestTags.panelControl(EditorTool.Font, "weight-boldItalic"), useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontEntryRow", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontEntry-system:test:Symbols", useUnmergedTree = true).performClick()
        waitForIdle()
        val applied = shell.waterMark.textTypeface
        assertNotEquals<TextTypeface>(TextTypeface.BoldItalic, applied)
        val name = when (applied) {
            TextTypeface.Bold -> "Bold"
            TextTypeface.Italic -> "Italic"
            TextTypeface.BoldItalic -> "Bold Italic"
            else -> "Normal"
        }
        onNode(
            hasText("Style was set to $name.", substring = true) and hasAnyAncestor(hasTestTag(EditorTestTags.StageNotice)),
            useUnmergedTree = true,
        ).assertExists()
    }

    /** Item 12: in a short window search and source scroll with the rows, so a font row is reachable. */
    @Test
    fun shortWindow_fontRowsStayReachable() = runFontColorShell(size = DpSize(500.dp, 360.dp)) { _ ->
        onNodeWithTag(EditorTestTags.tool(EditorTool.Font), useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontEntryRow", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontScrollingControls", useUnmergedTree = true).assertExists()
        // Search and source scroll away with the list: the rows under them can be brought into view.
        onNodeWithTag("editorFontSystemList", useUnmergedTree = true).performScrollToNode(hasTestTag("editorFontEntry-system:test:Times New Roman"))
        waitForIdle()
        val list = onNodeWithTag(EditorTestTags.library(EditorDockList.Fonts), useUnmergedTree = true).getBoundsInRoot()
        val row = onNodeWithTag("editorFontEntry-system:test:Times New Roman", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        assertTrue(row.top >= list.top && row.top < list.bottom, "a font row shows inside the list: $row in $list")
        onNodeWithTag("editorFontEntry-system:test:Times New Roman", useUnmergedTree = true).performClick()
        waitForIdle()
    }

    /** Item 12: a phone-tall window keeps search and source fixed above the list (EditorPhoneLists). */
    @Test
    fun tallWindow_searchAndSourceStayFixed() = runFontColorShell { _ ->
        onNodeWithTag(EditorTestTags.tool(EditorTool.Font), useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontEntryRow", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontScrollingControls", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("editorFontSearch", useUnmergedTree = true).assertExists()
    }

    /** Coordinator's addition: the template dialogs' confirm buttons carry the old tags again. */
    @Test
    fun templateDialogConfirmsKeepTheirOldTags() = run { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "template-2"))
        click("templateUseConfirm")
        assertEquals(listOf(2), host.used.map { it.id })
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        click("templateDeleteButton-1")
        node("templateDeleteConfirm").assertExists()
    }

    /** Coordinator's addition: font rows have a tag by place, whatever the font is called. */
    @Test
    fun fontRowsHaveATagByPlace() = runFontColorShell { shell ->
        onNodeWithTag(EditorTestTags.tool(EditorTool.Font), useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontEntryRow", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("editorFontRow-0", useUnmergedTree = true).assertExists()
        onNodeWithTag("editorFontRow-1", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(FontColorShell.Georgia, shell.waterMark.fontRef)
    }

    /** Item 16: the new `seal_original` art has its own drawable; the old editor keeps drawing the old art. */
    @Test
    fun theNewSealArtHasItsOwnDrawable() {
        val old = OldBuiltInSticker.entries.first { it.key == "seal_original" }
        assertNotEquals(old.drawable, BuiltInSticker.SealOriginal.drawable)
        assertFalse(OldBuiltInSticker.entries.any { o -> BuiltInSticker.entries.any { it.drawable == o.drawable } })
    }

    /** Item 15 at the gesture level: with watermark gestures off a drag on the watermark pans nothing and commits nothing. */
    @Test
    fun watermarkGesturesOff_aDragOnTheWatermarkCommitsNothing() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 30, Color.Red)
        val config = WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP)
        var commits = 0
        var cleared = 0
        var edits = 0
        setContent {
            AppTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalPreviewInteraction provides PreviewInteraction(
                        "photo", config, { error("no watermark change while typing") }, { edits++ }, { cleared++ },
                        watermarkGestures = false,
                    ),
                ) {
                    LiveOverlayPreview(
                        OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, config, .4f, .4f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> commits++ }, renderGestureCell = { cell },
                    )
                }
            }
        }
        val surface = onNodeWithTag("previewGestureSurface")
        surface.performTouchInput { click(Offset(width * .5f, height * .45f)) }
        onNodeWithTag("previewWatermarkTarget").assertDoesNotExist()
        surface.performTouchInput { click(Offset(width * .5f, height * .45f)) }
        surface.performTouchInput { swipe(Offset(width * .5f, height * .45f), Offset(width * .5f, height * .95f)) }
        waitForIdle()
        assertEquals(0, commits)
        assertEquals(0, cleared)
        assertEquals(0, edits)
    }

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat())) {
            drawRect(color)
        }
        return bitmap
    }

    private companion object {
        const val PREVIEW = "z1Preview"
    }
}
