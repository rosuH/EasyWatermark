@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.withPreviewTextDraft
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * Content (text) and typing in the real phone shell (UI refresh 4A, ADR-0043-D7–D10): the text row
 * opens typing, the template chips and list replace the text at once (ADR-0046-D8), the list's edit and +
 * type templates and come back to the list, delete confirms, the keyboard-area list replaces the
 * draft, the photo follows the draft and nothing is written before Done.
 */
class ContentTextToolUiTest {
    private val photo = ImageInfoUi(MediaRef("/tmp/content-photo.jpg"), width = 4000, height = 3000)
    private val phone = DpSize(390.dp, 844.dp)

    private class Host(templates: List<Template>) {
        var waterMark by mutableStateOf(WaterMark.default.copy(text = "A"))
        var templates by mutableStateOf(templates)

        /** False: the host is slow to persist; Text changes wait in [pendingText]. */
        var applyText = true
        var pendingText: String? = null
        val changes = mutableListOf<WatermarkConfigChange>()
        val used = mutableListOf<Template>()
        val added = mutableListOf<String>()
        val updated = mutableListOf<Template>()
        val deleted = mutableListOf<Template>()
        var backEnabled = false
        var onBack: () -> Unit = {}
    }

    private val twoTemplates = listOf(Template(1, "A", null, null), Template(2, "B", null, null))

    private fun runContent(
        templates: List<Template> = twoTemplates,
        theme: KitTheme = KitTheme.DarkTouch,
        host: Host = Host(templates),
        size: DpSize = phone,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runComposeUiTest {
        setContent { KitTestHost(theme, size, MotionPolicy.Off, layoutDirection) { Shell(host) } }
        waitForIdle()
        block(host)
    }

    @Composable
    private fun Shell(host: Host) {
        EditorScreen(
            imageList = listOf(photo),
            waterMark = host.waterMark,
            selectedImage = photo,
            templates = host.templates,
            // What a host's preview draws: the watermark with the typing draft, as its description.
            preview = { modifier ->
                val shown = host.waterMark.withPreviewTextDraft(LocalEditorPreviewTextDraft.current).text
                Box(modifier.testTag(PREVIEW).semantics { contentDescription = shown })
            },
            thumbnail = { _, _, modifier -> Box(modifier) },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = {},
            onImageSelected = {},
            onConfigChange = { change ->
                host.changes += change
                if (change is WatermarkConfigChange.Text) {
                    if (host.applyText) host.waterMark = host.waterMark.copy(text = change.text) else host.pendingText = change.text
                }
            },
            onUseTemplate = { template ->
                host.used += template
                host.waterMark = host.waterMark.copy(text = template.content.orEmpty())
            },
            onAddTemplate = { host.added += it },
            onUpdateTemplate = { host.updated += it },
            onDeleteTemplate = { host.deleted += it },
            layoutClass = EditorLayoutClass.Compact,
            overlayBackHandler = { enabled, onBack ->
                host.backEnabled = enabled
                host.onBack = onBack
            },
        )
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)
    private fun ComposeUiTest.control(name: String) = node(EditorTestTags.panelControl(EditorTool.Content, name))
    private fun ComposeUiTest.field() =
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(EditorTestTags.TypingInput)), useUnmergedTree = true)
    private fun ComposeUiTest.preview() = node(PREVIEW)
    private fun ComposeUiTest.click(tag: String) {
        node(tag).performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.clickText(text: String) {
        onNodeWithText(text, useUnmergedTree = true).performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.pressBack(host: Host) {
        assertTrue(host.backEnabled, "Back should have a layer to close")
        runOnIdle { host.onBack() }
        waitForIdle()
    }
    private fun ComposeUiTest.listOpen() = node(EditorTestTags.library(EditorDockList.Templates))
    private fun ComposeUiTest.typing() = node(EditorTestTags.TypingDone)

    @Test
    fun textRow_opensTypingWithTheWatermarkText_andKeepsTheOldTags() = runContent { host ->
        node("watermarkTextContent").assertExists()
        node("watermarkTextTemplateIcon").assertExists()
        control("text").assertContentDescriptionEquals("Watermark text, A")
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        typing().assertExists()
        field().assertTextEquals("A", includeEditableText = true)
        node("watermarkTextEditField").assertExists()
        assertTrue(host.changes.isEmpty())
    }

    @Test
    fun chips_selectTheMatchingTemplate_andReplaceTheTextAtOnce() = runContent { host ->
        val chip = { id: Int -> control("template-$id") }
        chip(1).assertIsSelected()
        chip(2).assertIsNotSelected()
        // The chosen chip is the text already: nothing written.
        chip(1).performClick()
        waitForIdle()
        assertTrue(host.used.isEmpty())

        chip(2).performClick()
        waitForIdle()
        assertEquals(listOf(2), host.used.map { it.id })
        chip(2).assertIsSelected()
        preview().assertContentDescriptionEquals("B")
    }

    @Test
    fun noTemplates_chipRowOffersAdd_whichTypesANewTemplate() = runContent(templates = emptyList()) { host ->
        clickText("Add")
        typing().assertExists()
        onNodeWithText("Edit template").assertExists()
        node("templateEditField").assertExists()
        field().assertTextEquals("A", includeEditableText = true)
        // The photo does not follow a template being typed.
        field().performTextReplacement("New one")
        preview().assertContentDescriptionEquals("A")
        click(EditorTestTags.TypingDone)
        assertEquals(listOf("New one"), host.added)
        assertTrue(host.changes.none { it is WatermarkConfigChange.Text })
    }

    @Test
    fun templateList_aRowUsesAtOnce_andTheListStaysOpen() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        listOpen().assertExists()
        node("templateListSheet").assertExists()
        click("templateRow-2")
        assertEquals(listOf(2), host.used.map { it.id })
        listOpen().assertExists()
        // The row equal to the text replaces nothing.
        click("templateRow-2")
        assertEquals(listOf(2), host.used.map { it.id })
    }

    /** The rows' two buttons stand in the header buttons' columns, in both reading directions. */
    @Test
    fun templateList_rowButtonsStandUnderTheHeaders() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            runContent(size = DpSize(411.dp, 844.dp), layoutDirection = direction) { _ ->
                click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
                fun centre(tag: String) = node(tag).getBoundsInRoot().let { (it.left + it.right).value / 2 }
                assertEquals(centre(EditorTestTags.LibraryClose), centre("templateDeleteButton-2"), 0.5f, "$direction: delete under close")
                assertEquals(centre("templateAddButton"), centre("templateEditButton-2"), 0.5f, "$direction: edit under +")
            }
        }
    }

    @Test
    fun templateList_editAndAdd_typeTheTemplate_andComeBackToTheList() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        click("templateEditButton-2")
        typing().assertExists()
        onNodeWithText("Edit template").assertExists()
        field().assertTextEquals("B", includeEditableText = true)
        field().performTextReplacement("B2")
        click(EditorTestTags.TypingDone)
        assertEquals(listOf(2 to "B2"), host.updated.map { it.id to it.content })
        listOpen().assertExists()

        click("templateAddButton")
        field().assertTextEquals("A", includeEditableText = true)
        click(EditorTestTags.TypingCancel)
        assertTrue(host.added.isEmpty(), "Cancel adds nothing")
        listOpen().assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "templateAdd"))
        click(EditorTestTags.TypingDone)
        assertEquals(listOf("A"), host.added)
        assertTrue(host.changes.none { it is WatermarkConfigChange.Text }, "template typing never writes the watermark text")
    }

    @Test
    fun templateList_deleteConfirmsFirst() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        click("templateDeleteButton-2")
        onNodeWithText("Delete this template?").assertExists()
        clickText("Cancel")
        assertTrue(host.deleted.isEmpty())
        click("templateDeleteButton-2")
        clickText("Delete")
        assertEquals(listOf(2), host.deleted.map { it.id })
        listOpen().assertExists()
    }

    @Test
    fun templateList_longPressOpensEditAndDelete() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        node("templateRow-1").performTouchInput { longClick() }
        waitForIdle()
        clickText("Edit")
        typing().assertExists()
        field().assertTextEquals("A", includeEditableText = true)
        click(EditorTestTags.TypingCancel)
        node("templateRow-1").performTouchInput { longClick() }
        waitForIdle()
        clickText("Delete")
        clickText("Delete")
        assertEquals(listOf(1), host.deleted.map { it.id })
    }

    @Test
    fun templateList_emptyStateAddsATemplate() = runContent(templates = emptyList()) { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        onNodeWithText("No templates yet").assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "templateEmptyAdd"))
        click(EditorTestTags.TypingDone)
        assertEquals(listOf("A"), host.added)
        listOpen().assertExists()
    }

    @Test
    fun typing_thePhotoFollowsTheDraft_nothingIsWrittenBeforeDone() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        field().performTextReplacement("Draft")
        preview().assertContentDescriptionEquals("Draft")
        assertTrue(host.changes.isEmpty(), "typing writes nothing")
        click(EditorTestTags.TypingCancel)
        preview().assertContentDescriptionEquals("A")
        assertTrue(host.changes.isEmpty(), "Cancel writes nothing")

        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        field().performTextReplacement("Done text")
        click(EditorTestTags.TypingDone)
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.Text("Done text")), host.changes)
        preview().assertContentDescriptionEquals("Done text")
    }

    @Test
    fun typing_afterDoneThePhotoKeepsTheNewTextWhileTheHostPersists() = runContent { host ->
        host.applyText = false
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        field().performTextReplacement("Slow")
        click(EditorTestTags.TypingDone)
        // The host has not stored it yet: the photo must not flash back to "A".
        preview().assertContentDescriptionEquals("Slow")
        runOnIdle { host.waterMark = host.waterMark.copy(text = host.pendingText!!) }
        waitForIdle()
        preview().assertContentDescriptionEquals("Slow")
    }

    @Test
    fun keyboardAreaList_replacesTheDraftWithoutAsking_andReturnsToTheKeyboard() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        click(EditorTestTags.TypingTemplatesToggle)
        node(EditorTestTags.TypingTemplates).assertExists()
        click(EditorTestTags.panelControl(EditorTool.Content, "typingTemplate-2"))
        node(EditorTestTags.TypingTemplates).assertDoesNotExist()
        field().assertTextEquals("B", includeEditableText = true)
        preview().assertContentDescriptionEquals("B")
        assertTrue(host.used.isEmpty() && host.changes.isEmpty(), "inside typing a pick replaces only the draft")

        // A press on the field while the list is open brings the keyboard back.
        click(EditorTestTags.TypingTemplatesToggle)
        node(EditorTestTags.TypingTemplates).assertExists()
        field().performClick()
        waitForIdle()
        node(EditorTestTags.TypingTemplates).assertDoesNotExist()

        click(EditorTestTags.TypingDone)
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.Text("B")), host.changes)
    }

    @Test
    fun back_leavesTemplateTyping_thenTheList_thenFallsThrough() = runContent { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "templateList"))
        click("templateEditButton-1")
        typing().assertExists()
        pressBack(host)
        typing().assertDoesNotExist()
        listOpen().assertExists()
        pressBack(host)
        listOpen().assertDoesNotExist()
        assertFalse(host.backEnabled, "at rest Back belongs to the host")
        assertTrue(host.updated.isEmpty())
    }

    @Test
    fun pointer_returnIsALineBreak_escCancels() = runContent(theme = KitTheme.DarkPointer) { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        field().performTextInput("x")
        field().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        val draft = field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertTrue(draft.contains('\n'), "Return inserts a line break: '$draft'")
        preview().assertContentDescriptionEquals(draft)
        field().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        typing().assertDoesNotExist()
        assertTrue(host.changes.isEmpty(), "Esc restores: nothing written")
        preview().assertContentDescriptionEquals("A")
    }

    private companion object {
        const val PREVIEW = "contentTestPreview"
    }
}
