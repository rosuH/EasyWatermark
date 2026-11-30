@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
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
import androidx.compose.ui.unit.width
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The inspector's Font and Color groups in the real five-group inspector (UI refresh 5B;
 * EditorDesktopFonts, EditorDesktopColor, EditorTablet, Inspector, FontRow, Popover, ColorSwatches,
 * ColorPicker, ValueField; ADR-0035-A1/A2, ADR-0026-A8): every control writes the dock panel's
 * change with the dock panel's tags; the pointer font list is a Popover on the trigger (search
 * focused, Esc clears then closes, a pick keeps it open, the trigger closes it, arrows pick), the
 * touch one the shell's drill-in page; the colour row wraps where it does not fit and its chip opens
 * the picker in the group.
 */
class FontColorInspectorGroupUiTest {
    private val fontRow = EditorTestTags.panelControl(EditorTool.Font, "fontRow")
    private val paint = EditorTestTags.panelControl(EditorTool.Font, "paint")
    private val weight = EditorTestTags.panelControl(EditorTool.Font, "weight")
    private val swatches = EditorTestTags.panelControl(EditorTool.Color, "swatches")
    private val hex = EditorTestTags.panelControl(EditorTool.Color, "hex")
    private val picker = EditorTestTags.panelControl(EditorTool.Color, "picker")
    private val popover = EditorTestTags.library(EditorDockList.Fonts)
    private val fontsPage = EditorTestTags.inspectorPage(EditorDockList.Fonts.key)

    private val desktop = DpSize(1280.dp, 800.dp)
    private val desktopS = DpSize(1000.dp, 800.dp)
    private val tablet = DpSize(1024.dp, 1366.dp)
    private val photo = ImageInfoUi(MediaRef("/tmp/font-color-inspector.jpg"), width = 4000, height = 3000)

    private class Back {
        var enabled = false
        var onBack: () -> Unit = {}
    }

    @Composable
    private fun Content(shell: FontColorShell, size: DpSize, back: Back) {
        EditorScreen(
            imageList = listOf(photo),
            waterMark = shell.waterMark,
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
            onConfigChange = shell::apply,
            onUseTemplate = {},
            onAddTemplate = {},
            onUpdateTemplate = {},
            onDeleteTemplate = {},
            layoutClass = editorLayoutClass(size.width.value, size.height.value),
            fontPanelState = shell.fonts,
            onFontPanelEvent = shell::onFontEvent,
            overlayBackHandler = { enabled, onBack ->
                back.enabled = enabled
                back.onBack = onBack
            },
            legacyEditor = false,
        )
    }

    private fun run(
        size: DpSize = desktop,
        theme: KitTheme = KitTheme.DarkPointer,
        shell: FontColorShell = FontColorShell(),
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        block: ComposeUiTest.(FontColorShell, Back) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
        val back = Back()
        setContent { KitTestHost(theme, size, MotionPolicy.Off, layoutDirection) { Content(shell, size, back) } }
        waitForIdle()
        block(shell, back)
    }

    private fun ComposeUiTest.inGroup(tool: EditorTool, tag: String): SemanticsNodeInteraction =
        onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(tool))), useUnmergedTree = true)

    private fun ComposeUiTest.open(tag: String) {
        tagged(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.hexInput() = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(hex)), useUnmergedTree = true)

    /** The hex value's colour chip (the picker's toggle inside the field). */
    private fun ComposeUiTest.chip() =
        onNode(hasContentDescription("Color picker") and hasClickAction() and hasAnyAncestor(hasTestTag(hex)), useUnmergedTree = true)

    private fun ComposeUiTest.typeHex(text: String) {
        hexInput().performTextReplacement(text)
        hexInput().performImeAction()
        waitForIdle()
    }

    // region Font

    @Test
    fun pointer_fontGroup_triggerThenFillStrokeBesideTheWeights_withTheDockPanelsTags() = run { shell, _ ->
        listOf(fontRow, "editorFontEntryRow", "editorPaintStyle", paint, weight).forEach { inGroup(EditorTool.Font, it).assertExists() }
        val trigger = tagged(fontRow).getBoundsInRoot()
        val p = tagged(paint).getBoundsInRoot()
        val w = tagged(weight).getBoundsInRoot()
        assertTrue(p.top >= trigger.bottom, "the style row under the trigger")
        assertTrue(abs((p.top - w.top).value) < 1f && w.left > p.right, "Fill / Stroke beside the weights where both fit (inspector-m)")
        assertTrue(abs((w.right - trigger.right).value) < 1f, "the pair fills the row")
        tagged("$paint-stroke").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TextStyle(TextPaintStyle.Stroke), shell.changes.last())
        tagged("$weight-boldItalic").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Typeface(TextTypeface.BoldItalic), shell.changes.last())
        tagged("$weight-boldItalic").assertIsSelected()
    }

    @Test
    fun touch_fontGroup_fillStrokeAndWeightsStackInInspectorS() = run(tablet, KitTheme.DarkTouch) { _, _ ->
        val p = tagged(paint).getBoundsInRoot()
        val w = tagged(weight).getBoundsInRoot()
        assertTrue(w.top >= p.bottom, "each on its own line where they do not fit")
        assertTrue(abs((w.left - p.left).value) < 1f && abs((w.right - p.right).value) < 1f, "both full width")
    }

    @Test
    fun pointer_fontList_isAPopoverOnTheTrigger_searchFocused_escClearsThenCloses() = run { shell, _ ->
        open("editorFontEntryRow")
        tagged(popover).assertExists()
        tagged(fontsPage).assertDoesNotExist()
        assertEquals(FontPanelEvent.Open, shell.fontEvents.first { it !is FontPanelEvent.VisibleEntries })
        // As wide as the trigger, just below it.
        val trigger = tagged(fontRow).getBoundsInRoot()
        val pop = tagged(popover).getBoundsInRoot()
        assertTrue(abs((pop.width - trigger.width).value) <= 1f, "as wide as the trigger: ${pop.width} vs ${trigger.width}")
        assertTrue(pop.top >= trigger.bottom, "below the trigger")
        // Focus is in the search; typing filters, Esc clears, Esc again closes.
        tagged("editorFontSearch").assertIsFocused()
        tagged("editorFontSearch").performTextInput("Geo")
        waitForIdle()
        assertEquals(FontPanelEvent.SearchQuery("Geo"), shell.lastFontIntent())
        tagged("editorFontEntry-system:test:Georgia").assertExists()
        tagged("editorFontEntry-system:test:Symbols").assertDoesNotExist()
        tagged("editorFontSearch").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(FontPanelEvent.ClearSearch, shell.lastFontIntent())
        tagged(popover).assertExists()
        tagged("editorFontSearch").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        tagged(popover).assertDoesNotExist()
        assertEquals(FontPanelEvent.Dismiss, shell.lastFontIntent())
    }

    /** 5-R item 8: the Popover opened while the first list loads (search disabled); the search takes focus once it is enabled. */
    @Test
    fun pointer_fontList_aSlowFirstLoad_focusesTheSearchWhenReady() = run(
        shell = FontColorShell().apply { fonts = fonts.copy(systemFonts = emptyList(), systemLoading = true) },
    ) { shell, _ ->
        open("editorFontEntryRow")
        tagged(popover).assertExists()
        runOnIdle { shell.fonts = shell.fonts.copy(systemFonts = listOf(FontEntry(FontColorShell.Georgia, "Georgia")), systemLoading = false) }
        waitForIdle()
        tagged("editorFontSearch").assertIsFocused()
        tagged("editorFontSearch").performTextInput("Geo")
        waitForIdle()
        assertEquals(FontPanelEvent.SearchQuery("Geo"), shell.lastFontIntent())
    }

    @Test
    fun pointer_pickingAFontAppliesAndKeepsThePopoverOpen_theTriggerClosesIt() = run { shell, _ ->
        open("editorFontEntryRow")
        tagged("editorFontEntry-system:test:Georgia").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Georgia), shell.lastFontIntent())
        assertEquals(FontColorShell.Georgia, shell.waterMark.fontRef)
        tagged(popover).assertExists()
        tagged("editorFontEntry-system:test:Georgia").assertIsSelected()
        // The trigger now names the font; a click on it closes the list.
        onNode(hasText("Georgia") and hasAnyAncestor(hasTestTag(fontRow)), useUnmergedTree = true).assertExists()
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        tagged(popover).assertDoesNotExist()
        // And opens it again.
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        tagged(popover).assertExists()
    }

    @Test
    fun pointer_fontList_arrowsPickTheNextFont_andAWeightTheFontLacksIsDisabled() = run { shell, _ ->
        open("editorFontEntryRow")
        // System default is selected; ↓ moves to and picks Georgia, ↓ again Symbols.
        // The trigger keeps the main window's focus; the popover has its own.
        val focusedRow = { onNode(isFocused() and hasAnyAncestor(hasTestTag(popover)), useUnmergedTree = true) }
        tagged("editorFontDefault").performSemanticsAction(SemanticsActions.RequestFocus)
        focusedRow().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Georgia), shell.lastFontIntent())
        tagged("editorFontEntry-system:test:Georgia").assertIsFocused()
        focusedRow().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Symbols), shell.lastFontIntent())
        // Symbols has only Normal: the other weights are disabled in the group.
        tagged("editorFontSearch").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        tagged(popover).assertDoesNotExist()
        tagged("$weight-normal").assertIsEnabled()
        tagged("$weight-bold").assertIsNotEnabled()
    }

    @Test
    fun pointer_importFromFolderInThePopoversFoot() = run { shell, _ ->
        open("editorFontEntryRow")
        tagged("editorFontImport").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.ImportFolder, shell.lastFontIntent())
        tagged("editorFontSource-imported").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.SourceTab(me.rosuh.easywatermark.font.FontSourceTab.Imported), shell.lastFontIntent())
        tagged("editorFontImportedEmpty").assertExists()
        tagged(popover).assertExists()
    }

    @Test
    fun touch_fontList_isTheShellsDrillInPage_backReturnsToTheGroups() = run(tablet, KitTheme.DarkTouch) { shell, back ->
        open("editorFontEntryRow")
        tagged(fontsPage).assertExists()
        tagged(popover).assertExists() // the page's body keeps the list's tag
        onNode(hasTestTag(popover) and hasAnyAncestor(hasTestTag(fontsPage)), useUnmergedTree = true).assertExists()
        tagged("editorFontImport").assertExists()
        tagged("editorFontEntry-system:test:Georgia").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Georgia), shell.lastFontIntent())
        tagged(fontsPage).assertExists()
        assertTrue(back.enabled)
        runOnIdle { back.onBack() }
        waitForIdle()
        tagged(fontsPage).assertDoesNotExist()
        inGroup(EditorTool.Font, fontRow).assertExists()
    }

    // endregion

    // region Color

    @Test
    fun pointer_colorRow_sevenPresetsThenTheHexAtTheRowsEnd_noCustomWell() = run { shell, _ ->
        listOf("FFFFFFFF", "FF000000", "FFFFB800", "FFFF3535", "FFFF008A", "FF00D1FF", "FF1BFF3F").forEach {
            inGroup(EditorTool.Color, "colorSwatch-$it").assertExists()
        }
        // No custom well among the swatches: the old entry's tag is the hex value's chip (the picker toggle).
        onNode(hasTestTag("colorSwatch-custom") and hasAnyAncestor(hasTestTag(swatches)), useUnmergedTree = true).assertDoesNotExist()
        onNode(hasTestTag("colorSwatch-custom") and hasContentDescription("Color picker") and hasAnyAncestor(hasTestTag(hex)), useUnmergedTree = true)
            .assertExists()
        tagged("colorSwatch-FFFFB800").assertIsSelected()
        val s = tagged(swatches).getBoundsInRoot()
        val h = tagged(hex).getBoundsInRoot()
        val group = tagged(EditorTestTags.panel(EditorTool.Color)).getBoundsInRoot()
        assertTrue(h.left > s.right && h.top < s.bottom && h.bottom > s.top, "one line in inspector-m")
        assertTrue(abs((h.right - group.right).value) < 1f, "the hex value at the row's end")
        tagged(picker).assertDoesNotExist()
        tagged("colorSwatch-FFFF3535").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFFFF3535.toInt()), shell.changes.last())
        tagged("colorSwatch-FFFF3535").assertIsSelected()
        tagged("colorSwatch-FFFFB800").assertIsNotSelected()
        assertEquals("FF3535", hexInput().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun pointer_inspectorS_theHexValueWrapsToTheStartOfTheNextLine() = run(desktopS) { _, _ ->
        val s = tagged(swatches).getBoundsInRoot()
        val h = tagged(hex).getBoundsInRoot()
        assertTrue(h.top >= s.bottom, "its own line in inspector-s")
        assertTrue(abs((h.left - s.left).value) < 1f, "from the start edge")
    }

    @Test
    fun theChipOpensThePickerInTheGroup_dragAndHexWriteOpaqueCustomColours() = run { shell, _ ->
        chip().performClick()
        waitForIdle()
        inGroup(EditorTool.Color, picker).assertExists()
        assertTrue(tagged(picker).getBoundsInRoot().top >= tagged(hex).getBoundsInRoot().bottom, "under the colour row")
        // A press on the field writes an opaque colour, no preset selected any more.
        tagged(picker).performTouchInput { click(center.copy(y = top + height * .2f)) }
        waitForIdle()
        val dragged = (shell.changes.last() as WatermarkConfigChange.Color).color
        assertEquals(0xFF, dragged ushr 24, "opaque")
        listOf("FFFFFFFF", "FF000000", "FFFFB800", "FFFF3535", "FFFF008A", "FF00D1FF", "FF1BFF3F").forEach {
            tagged("colorSwatch-$it").assertIsNotSelected()
        }
        typeHex("3a7")
        assertEquals(WatermarkConfigChange.Color(0xFF33AA77.toInt()), shell.changes.last())
        assertEquals(0xFF33AA77.toInt(), shell.waterMark.textColor)
        tagged(picker).assertExists()
        chip().performClick()
        waitForIdle()
        tagged(picker).assertDoesNotExist()
        // Invalid input restores, writes nothing.
        val count = shell.changes.size
        typeHex("zz")
        assertEquals(count, shell.changes.size)
        assertEquals("33AA77", hexInput().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun aStoredColourWithAlphaIsShownOpaque_andNotRewrittenUntilChanged() =
        run(shell = FontColorShell(WaterMark.default.copy(textColor = 0x80FF3535.toInt()))) { shell, _ ->
            tagged("colorSwatch-FFFF3535").assertIsSelected()
            assertEquals("FF3535", hexInput().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertFalse(shell.changes.any { it is WatermarkConfigChange.Color })
            tagged("colorSwatch-FF000000").performClick()
            waitForIdle()
            assertEquals(WatermarkConfigChange.Color(0xFF000000.toInt()), shell.changes.last())
        }

    @Test
    fun pointer_keyboard_arrowsMoveAndSelectThePresets() = run { shell, _ ->
        tagged("colorSwatch-FFFFB800").performSemanticsAction(SemanticsActions.RequestFocus)
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFFFF3535.toInt()), shell.changes.last())
        onNode(isFocused()).performKeyInput { pressKey(Key.MoveEnd) }
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFF1BFF3F.toInt()), shell.changes.last())
        tagged("colorSwatch-FF1BFF3F").assertIsFocused()
    }

    @Test
    fun touch_presetsFourByTwo_hexOnItsOwnLine_andThePickerOpensInTheGroup() = run(tablet, KitTheme.DarkTouch) { shell, _ ->
        val first = tagged("colorSwatch-FFFFFFFF").getBoundsInRoot()
        val fifth = tagged("colorSwatch-FFFF008A").getBoundsInRoot()
        assertTrue(fifth.top >= first.bottom && abs((fifth.left - first.left).value) < 1f, "four to a row")
        assertTrue(tagged(hex).getBoundsInRoot().top >= tagged(swatches).getBoundsInRoot().bottom)
        tagged("colorSwatch-FF00D1FF").performScrollTo().performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFF00D1FF.toInt()), shell.changes.last())
        chip().performScrollTo().performClick()
        waitForIdle()
        inGroup(EditorTool.Color, picker).assertExists()
    }

    // endregion

    @Test
    fun foldingTheGroupsKeepsTheirHeaders_andUnfoldingBringsTheRowsBack() = run { _, _ ->
        listOf(EditorTool.Font to "Font", EditorTool.Color to "Color").forEach { (tool, title) ->
            val header = onNode(hasText(title) and hasClickAction() and hasAnyAncestor(hasTestTag(EditorTestTags.inspectorGroup(tool))))
            header.performScrollTo().performClick()
            waitForIdle()
            tagged(EditorTestTags.inspectorGroup(tool)).assertExists()
            tagged(EditorTestTags.panel(tool)).assertDoesNotExist()
            header.performClick()
            waitForIdle()
            tagged(EditorTestTags.panel(tool)).assertExists()
        }
    }

    @Test
    fun rtl_theHexValueStandsAtTheRowsStart_mirrored() = run(layoutDirection = LayoutDirection.Rtl) { _, _ ->
        val s = tagged(swatches).getBoundsInRoot()
        val h = tagged(hex).getBoundsInRoot()
        assertTrue(h.right < s.left, "mirrored: the value at the left end")
    }
}
