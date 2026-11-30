@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.editor.EditorDockController
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorInspectorScreen
import me.rosuh.easywatermark.ui.editor.EditorInspectorToolSet
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.rememberEditorInspectorMemory
import me.rosuh.easywatermark.ui.editor.tools.EditorHostOptionSlots
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.content.ContentTextInspectorGroup
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The Content group in text mode (UI refresh 5A: EditorDesktop, EditorTablet, TemplateRow,
 * TextField; ADR-0026-A7, ADR-0040-A5) inside the real five-group inspector at 1280 × 800 Pointer and
 * 1024 × 1366 Touch. The other groups are empty stand-ins so only this group is under test.
 */
class ContentTextInspectorGroupUiTest {
    private val photoInfo = ImageInfoUi(MediaRef("/tmp/content-inspector.jpg"), width = 300, height = 300)
    private val desktop = DpSize(1280.dp, 800.dp)
    private val tablet = DpSize(1024.dp, 1366.dp)

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
        return bitmap
    }

    private val photo by lazy { bitmap(300, 300, Color.White) }
    private val cell by lazy { bitmap(60, 30, Color.Red) }

    private class Host(templates: List<Template>) {
        var waterMark by mutableStateOf(WaterMark.default.copy(text = "A", tileMode = WatermarkTileMode.CLAMP))
        var templates by mutableStateOf(templates)

        /** False: the host is slow; sent texts wait in [pending] until the test applies them. */
        var applyText = true
        val pending = mutableListOf<String>()
        val changes = mutableListOf<WatermarkConfigChange>()
        val used = mutableListOf<Template>()
        val added = mutableListOf<String>()
        val updated = mutableListOf<Template>()
        val deleted = mutableListOf<Template>()
        var backEnabled = false
        var onBack: () -> Unit = {}
        lateinit var dock: EditorDockController
    }

    private val threeTemplates = listOf(
        Template(1, "A", null, null),
        Template(2, "B", null, null),
        Template(3, "Sample copy, do not forward to anyone else", null, null),
    )

    @Composable
    private fun Shell(host: Host, theme: KitTheme, size: DpSize, layoutDirection: LayoutDirection) {
        KitTestHost(theme, size, MotionPolicy.Off, layoutDirection) {
            val dock = rememberEditorDockController()
            host.dock = dock
            EditorInspectorScreen(
                imageList = listOf(photoInfo),
                waterMark = host.waterMark,
                selectedImage = photoInfo,
                templates = host.templates,
                fontPanelState = FontPanelUiState(),
                dock = dock,
                memory = rememberEditorInspectorMemory(),
                events = EditorToolEvents(
                    onConfigChange = { change ->
                        host.changes += change
                        if (change is WatermarkConfigChange.Text) {
                            if (host.applyText) host.waterMark = host.waterMark.copy(text = change.text) else host.pending += change.text
                        }
                    },
                    onUseTemplate = { template ->
                        host.used += template
                        host.waterMark = host.waterMark.copy(text = template.content.orEmpty())
                    },
                    onAddTemplate = { host.added += it },
                    onUpdateTemplate = { host.updated += it },
                    onDeleteTemplate = { host.deleted += it },
                    onFontPanelEvent = {},
                    onClearWatermark = {},
                ),
                hostSlots = EditorHostOptionSlots({ _, _, _ -> }, { _, _, _ -> }),
                preview = { modifier ->
                    LiveOverlayPreview(
                        OverlayPreviewChrome.LiveLayers,
                        photo,
                        overlayCellFrom(cell, host.waterMark, .4f, .4f, 300),
                        null,
                        modifier = modifier,
                        onOffsetCommit = { _, _ -> },
                        renderGestureCell = { cell },
                    )
                },
                thumbnail = { _, _, modifier -> Box(modifier) },
                onBack = {},
                onAddMoreImages = {},
                onShowSaveDialog = {},
                onGoAboutScreen = null,
                onImageSelected = {},
                onTemplatesWanted = {},
                overlayBackHandler = { enabled, onBack ->
                    host.backEnabled = enabled
                    host.onBack = onBack
                },
                layoutClass = editorLayoutClass(size.width.value, size.height.value),
                groups = Groups,
            )
        }
    }

    private fun run(
        size: DpSize = desktop,
        theme: KitTheme = KitTheme.DarkPointer,
        templates: List<Template> = threeTemplates,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
        val host = Host(templates)
        setContent { Shell(host, theme, size, layoutDirection) }
        waitForIdle()
        block(host)
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun ComposeUiTest.control(name: String) = node(EditorTestTags.panelControl(EditorTool.Content, name))
    private fun ComposeUiTest.click(tag: String) {
        node(tag).performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.clickText(text: String) {
        onNodeWithText(text, useUnmergedTree = true).performClick()
        waitForIdle()
    }

    /** The editable node of the watermark text field. */
    private fun ComposeUiTest.textField(): SemanticsNodeInteraction =
        onNode(hasSetTextAction() and (hasTestTag("watermarkTextEditField") or hasAnyAncestor(hasTestTag("watermarkTextEditField"))), useUnmergedTree = true)

    /** The editable node of the inline template editor. */
    private fun ComposeUiTest.editorField(): SemanticsNodeInteraction =
        onNode(hasSetTextAction() and (hasTestTag("templateEditField") or hasAnyAncestor(hasTestTag("templateEditField"))), useUnmergedTree = true)

    /** The pressable text of template row [id] (named by the whole template). */
    private fun ComposeUiTest.apply(id: Int, text: String): SemanticsNodeInteraction =
        onNode(hasClickAction() and hasContentDescription(text) and hasAnyAncestor(hasTestTag("templateRow-$id")), useUnmergedTree = true)

    private fun ComposeUiTest.pressBack(host: Host) {
        assertTrue(host.backEnabled, "Back should have a layer to close")
        runOnIdle { host.onBack() }
        waitForIdle()
    }

    // region The text field

    @Test
    fun theFieldWritesTheTextOnEveryChange_andFollowsTheHost() = run { host ->
        textField().assertTextEquals("A", includeEditableText = true)
        textField().performTextInput("B")
        waitForIdle()
        textField().performTextInput("C")
        waitForIdle()
        assertEquals(
            listOf<WatermarkConfigChange>(WatermarkConfigChange.Text("AB"), WatermarkConfigChange.Text("ABC")),
            host.changes.filterIsInstance<WatermarkConfigChange.Text>(),
        )
        // The typing state is not involved.
        node(EditorTestTags.inspectorPage("typing")).assertDoesNotExist()
        // A change from elsewhere (the stage's remove target, a template) replaces the field's text.
        runOnIdle { host.waterMark = host.waterMark.copy(text = "From the stage") }
        waitForIdle()
        textField().assertTextEquals("From the stage", includeEditableText = true)
        control("text").assertExists()
    }

    /** A host that persists later never drops keys typed meanwhile. */
    @Test
    fun aSlowHostsEchoKeepsTheKeysTypedSince() = run { host ->
        host.applyText = false
        textField().performTextInput("1")
        waitForIdle()
        textField().performTextInput("2")
        waitForIdle()
        assertEquals(listOf("A1", "A12"), host.pending)
        runOnIdle { host.waterMark = host.waterMark.copy(text = "A1") }
        waitForIdle()
        textField().assertTextEquals("A12", includeEditableText = true)
        runOnIdle { host.waterMark = host.waterMark.copy(text = "A12") }
        waitForIdle()
        textField().assertTextEquals("A12", includeEditableText = true)
        textField().performTextInput("3")
        waitForIdle()
        assertEquals("A123", host.pending.last())
    }

    /**
     * 5-R item 3: a host that conflates never showed "AB" typed and taken back, so the field still
     * waits for it; a template "AB" applied later is not that echo: the template wins.
     */
    @Test
    fun aTemplateWinsOverEditsTheHostNeverShowed() = run(templates = listOf(Template(7, "AB", null, null))) { host ->
        host.applyText = false
        textField().performTextInput("B")
        waitForIdle()
        textField().performTextReplacement("A")
        waitForIdle()
        assertEquals(listOf("AB", "A"), host.pending)
        apply(7, "AB").performClick()
        waitForIdle()
        click("templateUseConfirm")
        runOnIdle { assertEquals("AB", host.waterMark.text) }
        textField().assertTextEquals("AB", includeEditableText = true)
        // The next key builds on the template's text.
        textField().performTextInput("C")
        waitForIdle()
        assertEquals("ABC", host.pending.last())
    }

    /** ADR-0040-A5: the second tap on the selected text watermark puts the caret in this field. */
    @Test
    fun secondTapOnTheWatermarkFocusesTheField() = run {
        repeat(2) {
            node("previewGestureSurface").performTouchInput {
                val side = minOf(width, height).toFloat()
                click(Offset((width - side) / 2f + side * .5f, (height - side) / 2f + side * .45f))
            }
            waitForIdle()
        }
        textField().assertIsFocused()
        node(EditorTestTags.inspectorPage("typing")).assertDoesNotExist()
    }

    // endregion

    // region The template list

    @Test
    fun templatesAreInline_anExpandedListCollapsesIntoTheGroup() = run { host ->
        assertEquals(EditorInspectorListPresentation.Inline, ContentTextInspectorGroup.listPresentation(EditorDockList.Templates, EwmDensity.Pointer))
        assertEquals(EditorInspectorListPresentation.Inline, ContentTextInspectorGroup.listPresentation(EditorDockList.Templates, EwmDensity.Touch))
        node("templateListSheet").assertExists()
        onNode(hasText("Template List") and hasAnyAncestor(hasTestTag(EditorTestTags.panel(EditorTool.Content))), useUnmergedTree = true).assertExists()
        runOnIdle { host.dock.expand(EditorDockList.Templates) }
        waitForIdle()
        runOnIdle { assertNull(host.dock.expandedList) }
        node(EditorTestTags.inspectorPage(EditorDockList.Templates.key)).assertDoesNotExist()
        node("templateRow-1").assertExists()
        assertFalse(host.backEnabled)
    }

    /**
     * 5-Z item 10: the group ends with its list. The row menu's overlay (closed) adds no node to the
     * group's spaced column, so no stray `space-4` gap sits under the last row.
     */
    @Test
    fun theGroupEndsWithItsList_noStrayGapUnderIt() = run { _ ->
        val list = node("templateListSheet").getBoundsInRoot()
        val panel = node(EditorTestTags.panel(EditorTool.Content)).getBoundsInRoot()
        assertEquals(0f, (panel.bottom - list.bottom).value, 0.5f, "nothing under the list inside the group")
    }

    /** ADR-0026-A7: five rows show, the rest scroll inside the list. */
    @Test
    fun theListShowsFiveRows_thenScrolls() = run(templates = (1..8).map { Template(it, "Template $it", null, null) }) {
        val list = node("templateListSheet").getBoundsInRoot()
        val first = node("templateRow-1").getBoundsInRoot()
        val fifth = node("templateRow-5").getBoundsInRoot()
        assertEquals(first.top.value, list.top.value, 0.5f)
        assertEquals(fifth.bottom.value, list.bottom.value, 0.5f, "the list ends with the fifth row")
        node("templateRow-8").assertIsNotDisplayed()
    }

    @Test
    fun pointer_aRowAsksInAPopover_thenUses() = run { host ->
        apply(2, "B").performClick()
        waitForIdle()
        node("templateUseConfirm").assertExists()
        onNodeWithText("Use this template?").assertExists()
        clickText("Cancel")
        node("templateUseConfirm").assertDoesNotExist()
        assertTrue(host.used.isEmpty())
        apply(2, "B").performClick()
        waitForIdle()
        click("templateUseConfirm")
        assertEquals(listOf(2), host.used.map { it.id })
        textField().assertTextEquals("B", includeEditableText = true)
        // The row equal to the text asks nothing.
        apply(2, "B").performClick()
        waitForIdle()
        node("templateUseConfirm").assertDoesNotExist()
    }

    @Test
    fun pointer_deleteConfirmsInAPopover() = run { host ->
        click("templateDeleteButton-2")
        onNodeWithText("Delete this template?").assertExists()
        clickText("Cancel")
        assertTrue(host.deleted.isEmpty())
        click("templateDeleteButton-2")
        click("templateDeleteConfirm")
        assertEquals(listOf(2), host.deleted.map { it.id })
    }

    @Test
    fun pointer_rightClickOpensEditAndDelete() = run { host ->
        node("templateRow-1").performMouseInput {
            moveTo(center)
            press(MouseButton.Secondary)
            release(MouseButton.Secondary)
        }
        waitForIdle()
        clickText("Delete")
        node("templateDeleteConfirm").assertExists()
        click("templateDeleteConfirm")
        assertEquals(listOf(1), host.deleted.map { it.id })
        node("templateRow-2").performMouseInput {
            moveTo(center)
            press(MouseButton.Secondary)
            release(MouseButton.Secondary)
        }
        waitForIdle()
        clickText("Edit")
        editorField().assertTextEquals("B", includeEditableText = true)
    }

    @Test
    fun editHappensInTheRow_doneSaves_cancelAndBackRestore() = run { host ->
        click("templateEditButton-2")
        node("templateRow-2").assertDoesNotExist()
        editorField().assertTextEquals("B", includeEditableText = true)
        editorField().assertIsFocused()
        editorField().performTextReplacement("B2")
        click("templateEditConfirm")
        assertEquals(listOf(2 to "B2"), host.updated.map { it.id to it.content })
        assertTrue(host.updated.single().lastModifiedDate != null, "an edit stamps the modification time")
        node("templateEditField").assertDoesNotExist()
        // Cancel and Back write nothing.
        click("templateEditButton-1")
        editorField().performTextReplacement("Gone")
        click(EditorTestTags.panelControl(EditorTool.Content, "templateEditCancel"))
        click("templateEditButton-1")
        pressBack(host)
        node("templateEditField").assertDoesNotExist()
        assertEquals(1, host.updated.size)
        assertFalse(host.backEnabled)
        // Nothing went through the typing state or the watermark text.
        assertTrue(host.changes.none { it is WatermarkConfigChange.Text })
    }

    @Test
    fun plusAddsInPlace_firstInTheList_prefilledWithTheText() = run { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateAdd"))
        node("templateAddButton").assertExists()
        val editor = node(EditorTestTags.panelControl(EditorTool.Content, "templateEditor")).getBoundsInRoot()
        assertTrue(editor.bottom <= node("templateRow-1").getBoundsInRoot().top, "the new template's editor stands first")
        editorField().assertTextEquals("A", includeEditableText = true)
        editorField().performTextReplacement("")
        node("templateEditConfirm").assertIsNotEnabled()
        editorField().performTextReplacement("New one")
        node("templateEditConfirm").assertIsEnabled()
        click("templateEditConfirm")
        assertEquals(listOf("New one"), host.added)
    }

    @Test
    fun emptyList_offersAdd() = run(templates = emptyList()) { host ->
        onNodeWithText("No templates yet").assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "templateEmptyAdd"))
        editorField().assertTextEquals("A", includeEditableText = true)
        click("templateEditConfirm")
        assertEquals(listOf("A"), host.added)
    }

    // endregion

    // region Keyboard (Pointer)

    @Test
    fun pointer_enterAsksOnARow_escClosesThePopover_thenTheEditor() = run { host ->
        apply(2, "B").performSemanticsAction(SemanticsActions.RequestFocus)
        apply(2, "B").assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        node("templateUseConfirm").assertExists()
        // Focus went into the Popover, to its Cancel.
        onNode(isFocused() and hasText("Cancel")).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        node("templateUseConfirm").assertDoesNotExist()
        assertTrue(host.used.isEmpty())
        // Esc in the editor restores the row.
        click("templateEditButton-1")
        editorField().assertIsFocused()
        editorField().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        node("templateEditField").assertDoesNotExist()
        node("templateRow-1").assertExists()
    }

    // endregion

    // region Touch

    @Test
    fun touch_aRowAsksInTheDialog_deleteToo_longPressOpensTheMenu() = run(tablet, KitTheme.DarkTouch) { host ->
        node(EditorTestTags.InspectorShell).assertExists()
        apply(2, "B").performClick()
        waitForIdle()
        onNodeWithText("Use this template?").assertExists()
        click("templateUseConfirm")
        assertEquals(listOf(2), host.used.map { it.id })
        click("templateDeleteButton-1")
        onNodeWithText("Delete this template?").assertExists()
        click("templateDeleteConfirm")
        assertEquals(listOf(1), host.deleted.map { it.id })
        node("templateRow-3").performTouchInput { longClick() }
        waitForIdle()
        clickText("Edit")
        editorField().assertTextEquals("Sample copy, do not forward to anyone else", includeEditableText = true)
    }

    // endregion

    /** The group can fold below 1440; the Text / Sticker control stays usable in the folded title row. */
    @Test
    fun foldedGroupKeepsItsModeControl() = run {
        onNode(hasText("Content") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(EditorTool.Content))))
            .performClick()
        waitForIdle()
        node(EditorTestTags.panel(EditorTool.Content)).assertDoesNotExist()
        node("watermarkTextEditField").assertDoesNotExist()
        node("${EditorTestTags.ContentModeRow}-sticker").assertExists()
    }

    /** Stand-ins for the other four groups. */
    private object Empty : EditorInspectorGroup {
        @Composable
        override fun ColumnScope.Rows(context: EditorToolPanelContext) = Unit
    }

    private val Groups = EditorInspectorToolSet(
        contentText = ContentTextInspectorGroup,
        contentSticker = Empty,
        font = Empty,
        color = Empty,
        adjust = Empty,
        tile = Empty,
    )
}
