@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.compose.TEXT_CONTENT_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.LocalStageSelectionSink
import me.rosuh.easywatermark.ui.editor.isRemovePhotoKey
import me.rosuh.easywatermark.ui.editor.tools.adjust.rememberPanelSliderColumn
import me.rosuh.easywatermark.ui.editor.tools.adjust.sliderLabelColumn
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * The large-window editor's finish (UI refresh 5-Z), in the real shells through `EditorScreen`:
 * the list foot in the touch drill-in page's footer and under the phone dock's list (item 1),
 * folding a group closes the list it presents (item 3), the colour picker's open state is the
 * session's (item 4), the host's Delete and ⌘0 requests (item 5), the slider label column (item 13).
 */
class EditorInspectorFinishUiTest {
    private val desktop = DpSize(1280.dp, 800.dp)
    private val tablet = DpSize(1024.dp, 1366.dp)
    private val phone = DpSize(390.dp, 844.dp)
    private val wide = DpSize(1600.dp, 800.dp)
    private val photos = listOf(
        ImageInfoUi(MediaRef("/tmp/finish-1.jpg"), width = 4000, height = 3000),
        ImageInfoUi(MediaRef("/tmp/finish-2.jpg"), width = 3000, height = 4000),
    )
    private val fontsPage = EditorTestTags.inspectorPage(EditorDockList.Fonts.key)
    private val fontList = EditorTestTags.library(EditorDockList.Fonts)
    private val picker = EditorTestTags.panelControl(EditorTool.Color, "picker")

    private class Host(size: DpSize) {
        var size by mutableStateOf(size)
        val shell = FontColorShell()
        var resetRequest by mutableStateOf(0)
        var resets = 0
        val removed = mutableListOf<MediaRef>()
        var backEnabled = false
        var modal = false
    }

    @Composable
    private fun Content(host: Host) {
        EditorScreen(
            imageList = photos,
            waterMark = host.shell.waterMark,
            selectedImage = photos[1],
            templates = emptyList(),
            icons = EditorUiIcons(
                back = SharedProductDrawables.backPainter(),
                addMoreImages = SharedProductDrawables.pickerImagePainter(),
                save = SharedProductDrawables.savePainter(),
                about = SharedProductDrawables.aboutPainter(),
                templateList = SharedProductDrawables.templateListPainter(),
            ),
            preview = { modifier ->
                // Stands in for the live preview's part of the stage selection sink: its reset.
                val sink = LocalStageSelectionSink.current
                DisposableEffect(sink) {
                    sink?.resetView = {
                        host.resets++
                        true
                    }
                    onDispose { sink?.resetView = null }
                }
                Box(modifier.testTag("testPreview"))
            },
            thumbnail = { _, _, modifier -> Box(modifier) },
            optionItem = { _, _ -> },
            colorOption = { _, _, _ -> },
            iconOption = { _, _, _ -> },
            onBack = {},
            onAddMoreImages = {},
            onShowSaveDialog = {},
            onGoAboutScreen = null,
            onImageSelected = {},
            onConfigChange = host.shell::apply,
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
            fontPanelState = host.shell.fonts,
            onFontPanelEvent = host.shell::onFontEvent,
            overlayBackHandler = { enabled, _ -> host.backEnabled = enabled },
            legacyEditor = false,
            resetViewRequest = host.resetRequest,
            // The host's live selection: the second photo.
            onRemoveCurrentPhoto = { host.removed += photos[1].uri },
            onModalLayerChange = { host.modal = it },
        )
    }

    private fun run(size: DpSize, theme: KitTheme, window: DpSize = size, block: ComposeUiTest.(Host) -> Unit) =
        runSkikoComposeUiTest(size = Size(window.width.value, window.height.value), density = Density(1f)) {
            val host = Host(size)
            setContent { KitTestHost(theme, host.size, MotionPolicy.Off) { Content(host) } }
            waitForIdle()
            block(host)
        }

    private fun ComposeUiTest.header(tool: EditorTool, title: String): SemanticsNodeInteraction =
        onNode(hasText(title) and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(tool))))

    private fun ComposeUiTest.chip() = onNode(
        hasContentDescription("Color picker") and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.panelControl(EditorTool.Color, "hex"))),
        useUnmergedTree = true,
    )

    // region Item 1: the list foot

    @Test
    fun touch_fontPage_importSitsInThePageFooter_underTheList() = run(tablet, KitTheme.DarkTouch) { _ ->
        tagged("editorFontEntryRow").performScrollTo().performClick()
        waitForIdle()
        tagged(fontsPage).assertExists()
        // The foot is the page's, not the scrolling body's.
        onNode(hasTestTag("editorFontImport") and hasAnyAncestor(hasTestTag(fontList)), useUnmergedTree = true).assertDoesNotExist()
        onNode(hasTestTag("editorFontImport") and hasAnyAncestor(hasTestTag(fontsPage)), useUnmergedTree = true).assertExists()
        val body = tagged(fontList).getBoundsInRoot()
        val import = tagged("editorFontImport").getBoundsInRoot()
        val page = tagged(fontsPage).getBoundsInRoot()
        // Under the body: the footer's line, its space-12 top, then the button; the gutter (16) below
        // it. The button's node is its 48 target, 4 beyond its 40 box above and below.
        assertTrue(import.top >= body.bottom + 12.dp - 4.dp - 1.dp, "under the list with the footer's space-12: $import vs $body")
        assertEquals(16f - 4f, (page.bottom - import.bottom).value, 1.5f, "the gutter under the button")
    }

    @Test
    fun phone_fontList_importStaysPinnedUnderTheList() = run(phone, KitTheme.DarkTouch) { _ ->
        tagged(EditorTestTags.tool(EditorTool.Font)).performClick()
        waitForIdle()
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        onNode(hasTestTag("editorFontImport") and hasAnyAncestor(hasTestTag(fontList)), useUnmergedTree = true).assertExists()
        val list = tagged("editorFontSystemList").getBoundsInRoot()
        val import = tagged("editorFontImport").getBoundsInRoot()
        // space-16 between the list and the button's 40 box, as before (its 48 target reaches 4 higher).
        assertEquals(16f - 4f, (import.top - list.bottom).value, 1.5f, "space-16 between the list and the foot, as before")
    }

    // endregion

    // region Item 3: folding closes the group's own list

    @Test
    fun pointer_foldingTheFontGroupClosesItsPopover_aPageWouldStay() = run(desktop, KitTheme.DarkPointer) { host ->
        tagged("editorFontEntryRow").performScrollTo().performClick()
        waitForIdle()
        tagged(fontList).assertExists()
        assertTrue(host.backEnabled)
        // Folded through the header's action (a press outside would also dismiss the Popover itself).
        header(EditorTool.Font, "Font").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        tagged(fontList).assertDoesNotExist()
        assertFalse(host.backEnabled, "no list stays expanded behind the folded group")
        header(EditorTool.Font, "Font").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        tagged(EditorTestTags.panel(EditorTool.Font)).assertExists()
        tagged(fontList).assertDoesNotExist()
    }

    @Test
    fun aWindowCrossingToThePhoneKeepsAnOpenList() = run(tablet, KitTheme.DarkTouch) { host ->
        tagged("editorFontEntryRow").performScrollTo().performClick()
        waitForIdle()
        tagged(fontsPage).assertExists()
        runOnIdle { host.size = phone }
        waitForIdle()
        tagged(fontList).assertExists()
        assertTrue(host.backEnabled)
    }

    // endregion

    // region Item 4: the picker's open state is the session's

    @Test
    fun thePickerStaysOpenAcrossAFoldAndABreakpoint() = run(desktop, KitTheme.DarkPointer) { host ->
        chip().performScrollTo().performClick()
        waitForIdle()
        tagged(picker).assertExists()
        header(EditorTool.Color, "Color").performScrollTo().performClick()
        waitForIdle()
        tagged(picker).assertDoesNotExist()
        header(EditorTool.Color, "Color").performClick()
        waitForIdle()
        tagged(picker).assertExists()
        runOnIdle { host.size = phone }
        waitForIdle()
        tagged(EditorTestTags.Dock).assertExists()
        runOnIdle { host.size = desktop }
        waitForIdle()
        tagged(picker).performScrollTo().assertExists()
        chip().performClick()
        waitForIdle()
        tagged(picker).assertDoesNotExist()
    }

    // endregion

    // region Item 5: the host's Delete and ⌘0

    @Test
    fun deleteRemovesTheCurrentPhoto_neverFromATextField() = run(desktop, KitTheme.DarkPointer) { host ->
        header(EditorTool.Font, "Font").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(listOf(photos[1].uri), host.removed)
        onNode(isFocused()).performKeyInput { pressKey(Key.Backspace) }
        waitForIdle()
        assertEquals(2, host.removed.size, "Backspace (macOS delete) too")
        // The inspector's text field keeps both keys.
        tagged(TEXT_CONTENT_EDIT_FIELD_TAG).performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Delete)
        }
        waitForIdle()
        assertEquals(2, host.removed.size, "a text field's keys never remove the photo")
    }

    @Test
    fun deleteDoesNothingWhileTyping() = run(phone, KitTheme.DarkPointer) { host ->
        tagged(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        tagged(EditorTestTags.TypingCancel).performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertTrue(host.removed.isEmpty(), "typing: Delete removes nothing")
    }

    @Test
    fun theResetRequestReachesTheStage() = run(desktop, KitTheme.DarkPointer) { host ->
        assertEquals(0, host.resets, "0 asks nothing")
        runOnIdle { host.resetRequest++ }
        waitForIdle()
        assertEquals(1, host.resets)
        runOnIdle { host.resetRequest++ }
        waitForIdle()
        assertEquals(2, host.resets)
    }

    @Test
    fun removePhotoKey_bareDeleteOrBackspaceOnly() {
        assertTrue(isRemovePhotoKey(Key.Delete, modified = false))
        assertTrue(isRemovePhotoKey(Key.Backspace, modified = false))
        assertFalse(isRemovePhotoKey(Key.Delete, modified = true))
        assertFalse(isRemovePhotoKey(Key.A, modified = false))
    }

    // endregion

    // region 5-R: the modal-layer signal (item 5), a breakpoint that folds a Popover's group (item 6)

    /** A popover, a dialog or the typing state tells the host the keyboard is the layer's; closing tells it again. */
    @Test
    fun theHostHearsWhileALayerHoldsTheKeyboard() = run(desktop, KitTheme.DarkPointer) { host ->
        assertFalse(host.modal, "nothing open")
        tagged("editorFontEntryRow").performScrollTo().performClick()
        waitForIdle()
        tagged(fontList).assertExists()
        assertTrue(host.modal, "the font Popover holds the keyboard")
        tagged("editorFontSearch").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        tagged(fontList).assertDoesNotExist()
        assertFalse(host.modal, "closed again")
    }

    @Test
    fun theTypingStateHoldsTheKeyboard() = run(phone, KitTheme.DarkPointer) { host ->
        assertFalse(host.modal)
        tagged(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        tagged(EditorTestTags.TypingCancel).assertExists()
        assertTrue(host.modal, "typing")
        tagged(EditorTestTags.TypingCancel).performClick()
        waitForIdle()
        assertFalse(host.modal)
    }

    /**
     * Font folded below 1440, the window widened (every group shows), the Popover opened, the window
     * narrowed again: the saved fold hides the group, and its Popover goes with it, not left expanded
     * with nothing drawn.
     */
    @Test
    fun narrowingBelowWideHidesAFoldedGroup_itsPopoverCloses() = run(desktop, KitTheme.DarkPointer, window = wide) { host ->
        header(EditorTool.Font, "Font").performScrollTo().performClick()
        waitForIdle()
        tagged(EditorTestTags.panel(EditorTool.Font)).assertDoesNotExist()
        runOnIdle { host.size = wide }
        waitForIdle()
        tagged("editorFontEntryRow").performScrollTo().performClick()
        waitForIdle()
        tagged(fontList).assertExists()
        assertTrue(host.backEnabled)
        runOnIdle { host.size = desktop }
        waitForIdle()
        tagged(EditorTestTags.panel(EditorTool.Font)).assertDoesNotExist()
        tagged(fontList).assertDoesNotExist()
        assertFalse(host.backEnabled, "no list stays expanded behind the hidden group")
        assertFalse(host.modal)
        header(EditorTool.Font, "Font").performScrollTo().performClick()
        waitForIdle()
        tagged(EditorTestTags.panel(EditorTool.Font)).assertExists()
        tagged(fontList).assertDoesNotExist()
    }

    // endregion

    /** Item 13: a long translation still leaves the column gap after itself, in both densities. */
    @Test
    fun sliderLabelColumn_aLongTranslationKeepsTheGap() {
        val long = "Horizontaler Abstand der Wasserzeichen"
        listOf(KitTheme.DarkTouch to 12.dp, KitTheme.DarkPointer to 8.dp).forEach { (theme, gap) ->
            var column: Dp? = null
            var width = 0.dp
            runKitTest(theme, content = {
                column = rememberPanelSliderColumn(listOf(long))
                val style = if (theme.density == EwmDensity.Pointer) EwmTheme.type.labelSm else EwmTheme.type.label
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                width = with(density) { measurer.measure(long, style, softWrap = false, maxLines = 1).size.width.toDp() }
            })
            val c = column
            assertTrue(c != null && c >= width + gap - 0.5.dp, "$theme: column $c for a $width label")
        }
    }

    /** Item 13: the shared slider label column holds the widest label and the Slider page's column gap. */
    @Test
    fun sliderLabelColumn_isTheWidestLabelPlusTheColumnGap() {
        assertEquals(82.dp, sliderLabelColumn(70.dp, EwmDensity.Touch))
        assertEquals(78.dp, sliderLabelColumn(70.dp, EwmDensity.Pointer))
        // The defaults are four CJK characters and that gap: 4 × 13 + 12, 4 × 12 + 8.
        assertEquals(64.dp, sliderLabelColumn(52.dp, EwmDensity.Touch))
        assertEquals(56.dp, sliderLabelColumn(48.dp, EwmDensity.Pointer))
    }
}
