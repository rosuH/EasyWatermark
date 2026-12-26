@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontImportFailure
import me.rosuh.easywatermark.font.FontImportFailureReason
import me.rosuh.easywatermark.font.FontImportProgress
import me.rosuh.easywatermark.font.FontImportResult
import me.rosuh.easywatermark.font.FontImportStopReason
import me.rosuh.easywatermark.font.FontSourceTab
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget

/**
 * The Font panel and the font list inside the real phone shell (UI refresh 4B; EditorPhoneStyle,
 * EditorPhoneLists, ADR-0035-A3, ADR-0046-D7): every control writes the old Style option's change,
 * the list opens upward, sends `Open` once per opening, applies picks without closing, and the
 * "style was reset" notice goes to the stage band, never into the panel.
 */
class FontToolPanelUiTest {
    private val fontRow = EditorTestTags.panelControl(EditorTool.Font, "fontRow")
    private val paint = EditorTestTags.panelControl(EditorTool.Font, "paint")
    private val weight = EditorTestTags.panelControl(EditorTool.Font, "weight")
    private val fontsList = EditorTestTags.library(EditorDockList.Fonts)

    private fun weightTag(key: String) = EditorTestTags.panelControl(EditorTool.Font, "weight-$key")

    private fun ComposeUiTest.openFont() {
        tagged(EditorTestTags.tool(EditorTool.Font)).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.openList() {
        openFont()
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
    }

    @Test
    fun threeRowsInOrder_withTheOldTagsOnTheirNodes() = runFontColorShell { _ ->
        openFont()
        val tops = listOf(fontRow, paint, weight).map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "font · fill/stroke · weights")
        tagged("editorFontEntryRow").assertExists()
        tagged("editorPaintStyle").assertExists()
        tagged(EditorTestTags.panelControl(EditorTool.Font, "paint-fill")).assertIsSelected()
        tagged(weightTag("normal")).assertIsSelected()
        // The trigger names the font (System default) for screen readers.
        val described = tagged("editorFontEntryRow").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
        assertEquals(listOf("Choose watermark font: System default"), described)
    }

    /**
     * ADR-0043-A1 (方案 A): the panel keeps `dock-panel` 160 (three 48 rows, 0 apart, `space-8`
     * above and below); its three bodies — the 40 trigger and the two 32 tracks — stand 12 / 12 /
     * 16 / 16 apart. Read from the pixels of one column through all three (clear of their text):
     * not `surface` = a body. The trigger's hit area is the full 48 target (as the text field's).
     */
    @Test
    fun panelKeeps160_bodiesStand12_12_16_16Apart_triggerIsATarget() = runFontColorShell { _ ->
        openFont()
        val row = EwmSize.Default.rowTouch
        val pad = EwmSpace.Default.space8
        val panel = tagged(EditorTestTags.panel(EditorTool.Font)).getBoundsInRoot()
        assertEquals((row * 3).value, (panel.bottom - panel.top).value, 0.5f, "three 48 rows")
        listOf(fontRow, paint, weight).map { tagged(it).getBoundsInRoot() }.let { rows ->
            rows.forEach { assertEquals(row.value, (it.bottom - it.top).value, 0.5f, "a 48 row: $it") }
            rows.zipWithNext().forEach { (a, b) -> assertEquals(a.bottom.value, b.top.value, 0.5f, "rows 0 apart") }
        }
        val dock = tagged(EditorTestTags.Dock).getBoundsInRoot()
        // The dock's 1 px line, then the frame: space-8, the rows, space-8, then the tool tabs.
        assertEquals((dock.top + 1.dp + pad).value, panel.top.value, 0.5f, "space-8 above the rows")
        val tabs = tagged(EditorTestTags.tool(EditorTool.Font)).getBoundsInRoot()
        assertTrue(tabs.top >= panel.bottom + pad - 0.5.dp, "space-8 under the rows: rows end ${panel.bottom}, tabs start ${tabs.top}")
        assertEquals(EwmSize.Default.dockPanel.value, (panel.bottom + pad - (panel.top - pad)).value, 0.5f, "dock-panel 160")

        val node = tagged(EditorTestTags.Dock).fetchSemanticsNode()
        val px = node.layoutInfo.density.density
        val map = tagged(EditorTestTags.Dock).captureToImage().toPixelMap()
        val stroke = tagged(EditorTestTags.panelControl(EditorTool.Font, "paint-stroke")).getBoundsInRoot()
        val x = ((stroke.left + 12.dp - dock.left).value * px).toInt()
        val from = ((panel.top - pad - dock.top).value * px).toInt()
        val to = ((panel.bottom + pad - dock.top).value * px).toInt()
        val surface = KitTheme.DarkTouch.colors.surface
        // Alternating runs from the frame's top: gap, body, gap, body, gap, body, gap.
        val runs = mutableListOf<Int>()
        var last: Boolean? = null
        for (y in from until to) {
            val body = map[x, y] != surface
            if (body == last) runs[runs.lastIndex]++ else runs += 1
            last = body
        }
        val dp = runs.map { (it / px).roundToInt() }
        assertEquals(listOf(12, 40, 12, 32, 16, 32, 16), dp, "gap / trigger / gap / fill-stroke track / gap / weights track / gap at x=$x")

        tagged("editorFontEntryRow").assertMinimumTarget(EwmDensity.Touch)
    }

    @Test
    fun fillStrokeAndWeightsWriteTheOldChanges() = runFontColorShell { shell ->
        openFont()
        tagged(EditorTestTags.panelControl(EditorTool.Font, "paint-stroke")).performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.TextStyle(TextPaintStyle.Stroke), shell.changes.last())
        listOf("bold" to TextTypeface.Bold, "italic" to TextTypeface.Italic, "boldItalic" to TextTypeface.BoldItalic, "normal" to TextTypeface.Normal)
            .forEach { (key, typeface) ->
                tagged(weightTag(key)).performClick()
                waitForIdle()
                assertEquals(WatermarkConfigChange.Typeface(typeface), shell.changes.last())
                tagged(weightTag(key)).assertIsSelected()
            }
        // Tapping the chosen segment again writes nothing.
        val count = shell.changes.size
        tagged(weightTag("normal")).performClick()
        waitForIdle()
        assertEquals(count, shell.changes.size)
    }

    /**
     * The owner's iPhone ("the italic and the other weights cannot be tapped"): a finger anywhere in
     * an enabled weight's 48 target, on the 28 block or above / below it, chooses that weight. With
     * every weight enabled (System default) none is lost to the track, a neighbour or a tooltip.
     */
    @Test
    fun enabledWeights_takeAFingerTapAnywhereInTheirTarget() = runFontColorShell { shell ->
        openFont()
        val order = listOf("bold" to TextTypeface.Bold, "italic" to TextTypeface.Italic, "boldItalic" to TextTypeface.BoldItalic, "normal" to TextTypeface.Normal)
        for (spot in listOf("centre", "top", "bottom")) {
            order.forEach { (key, typeface) ->
                tagged(weightTag(key)).performTouchInput {
                    val at = when (spot) {
                        "top" -> Offset(centerX, 2f)
                        "bottom" -> Offset(centerX, height - 2f)
                        else -> center
                    }
                    down(at)
                    up()
                }
                waitForIdle()
                assertEquals(WatermarkConfigChange.Typeface(typeface), shell.changes.last(), "a tap at the $spot of $key")
                tagged(weightTag(key)).assertIsSelected()
            }
        }
    }

    @Test
    fun weightsTheFontLacksAreDisabled() = runFontColorShell { shell ->
        shell.fonts = shell.fonts.copy(supportedStyles = me.rosuh.easywatermark.font.FontStyleCapability(setOf(TextTypeface.Normal, TextTypeface.Bold)))
        openFont()
        tagged(weightTag("normal")).assertIsEnabled()
        tagged(weightTag("bold")).assertIsEnabled()
        tagged(weightTag("italic")).assertIsNotEnabled()
        tagged(weightTag("boldItalic")).assertIsNotEnabled()
    }

    @Test
    fun fontRowGrowsTheDockIntoTheList_openSentOncePerOpening() = runFontColorShell { shell ->
        openList()
        tagged(fontsList).assertExists()
        tagged("editorMainFilmstrip").assertDoesNotExist()
        assertEquals(1, shell.fontEvents.count { it == FontPanelEvent.Open })
        // Search, System / Imported, System default first, the import button pinned under the list.
        listOf("editorFontPanel", "editorFontSearch", "editorFontSourceTabs", "editorFontDefault", "editorFontImport").forEach { tagged(it).assertExists() }
        val tops = listOf("editorFontSearch", "editorFontSourceTabs", "editorFontDefault", "editorFontImport").map { tagged(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        tagged("editorFontDefault").assertIsSelected()
        // Close, then open again: one more Open, and a Dismiss for the closed opening.
        tagged(EditorTestTags.LibraryClose).performClick()
        waitForIdle()
        tagged(fontsList).assertDoesNotExist()
        assertEquals(1, shell.fontEvents.count { it == FontPanelEvent.Dismiss })
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        assertEquals(2, shell.fontEvents.count { it == FontPanelEvent.Open })
    }

    @Test
    fun pickingAFontAppliesAndKeepsTheListOpen() = runFontColorShell { shell ->
        openList()
        tagged("editorFontEntry-system:test:Georgia").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Georgia), shell.lastFontIntent())
        tagged(fontsList).assertExists()
        tagged("editorFontEntry-system:test:Georgia").assertIsSelected()
        tagged("editorFontDefault").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.Select(WatermarkFontRef.Default), shell.lastFontIntent())
    }

    @Test
    fun aPendingFontShowsBusyAndIsNotYetSelected() = runFontColorShell { shell ->
        openList()
        shell.fonts = shell.fonts.copy(pendingRef = FontColorShell.Georgia)
        waitForIdle()
        val state = tagged("editorFontEntry-system:test:Georgia").stateText()
        assertEquals("Loading font…", state)
    }

    @Test
    fun searchFiltersAsYouType_andClearRestores() = runFontColorShell { shell ->
        openList()
        onNode(hasSetTextAction() and (hasTestTag("editorFontSearch") or hasAnyAncestor(hasTestTag("editorFontSearch"))), useUnmergedTree = true).performTextReplacement("geo")
        waitForIdle()
        assertEquals(FontPanelEvent.SearchQuery("geo"), shell.lastFontIntent())
        tagged("editorFontEntry-system:test:Georgia").assertExists()
        tagged("editorFontEntry-system:test:Symbols").assertDoesNotExist()
        tagged("editorFontDefault").assertDoesNotExist()
        onNode(hasSetTextAction() and (hasTestTag("editorFontSearch") or hasAnyAncestor(hasTestTag("editorFontSearch"))), useUnmergedTree = true).performTextReplacement("zzz")
        waitForIdle()
        tagged("editorFontSearchNoMatches").assertExists()
        tagged("editorFontSearchClear").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.ClearSearch, shell.lastFontIntent())
        tagged("editorFontDefault").assertExists()
        tagged("editorFontEntry-system:test:Symbols").assertExists()
    }

    @Test
    fun importedSource_emptyStateThenImportFolderAndCancel() = runFontColorShell { shell ->
        openList()
        tagged("editorFontSource-imported").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.SourceTab(FontSourceTab.Imported), shell.lastFontIntent())
        tagged("editorFontImportedEmpty").assertExists()
        tagged("editorFontImport").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.ImportFolder, shell.lastFontIntent())
        shell.fonts = shell.fonts.copy(importProgress = FontImportProgress.Running)
        waitForIdle()
        tagged("editorFontImportCancel").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.CancelImport, shell.lastFontIntent())
        // The result: the summary note, failed files behind a toggle; the list shows the new font.
        shell.fonts = shell.fonts.copy(
            importProgress = FontImportProgress.Done(FontImportResult(added = 1, duplicates = 0, failed = listOf(FontImportFailure("bad.ttf", FontImportFailureReason.Unreadable)))),
        )
        shell.showImported(listOf(FontEntry(WatermarkFontRef.Imported("abc"), "My Font"), FontEntry(WatermarkFontRef.Imported("gone"), "Gone", available = false)))
        waitForIdle()
        tagged("editorFontImportSummary").assertExists()
        tagged("editorFontImportFailuresToggle").performClick()
        waitForIdle()
        assertEquals(FontPanelEvent.ToggleImportFailures, shell.lastFontIntent())
        tagged("editorFontEntry-imported:abc").assertExists()
        // An imported file that is gone stays listed and cannot be chosen.
        tagged("editorFontEntry-imported:gone").assertIsNotEnabled()
    }

    @Test
    fun anImportThatStopped_wordsItsReasons() = runFontColorShell { shell ->
        openList()
        shell.fonts = shell.fonts.copy(
            importProgress = FontImportProgress.Done(
                FontImportResult(
                    added = 1,
                    duplicates = 0,
                    failed = listOf(
                        FontImportFailure("bad.ttf", FontImportFailureReason.UnsupportedType),
                        FontImportFailure("content://tree/primary%3AFonts", FontImportFailureReason.Unreadable),
                    ),
                    truncated = true,
                    truncateReason = FontImportStopReason.TotalLimit,
                ),
            ),
            showImportFailures = true,
        )
        waitForIdle()
        onNodeWithText("Import stopped: size limit reached", substring = true).assertExists()
        onNodeWithText("bad.ttf: Not a supported font file").assertExists()
        onNodeWithText("Import: The file could not be read").assertExists()
    }

    /** Guide 11: a failed list says so in our words and offers one action, which loads the lists again. */
    @Test
    fun aListThatFailedToLoad_offersRetry() = runFontColorShell { shell ->
        shell.fonts = shell.fonts.copy(systemFonts = emptyList(), systemFailed = true, importedFailed = true)
        openList()
        // System default is always there; the failure follows it.
        tagged("editorFontDefault").assertExists()
        tagged("editorFontSystemError").assertExists()
        tagged("editorFontSystemEmpty").assertDoesNotExist()
        onNodeWithText("Could not load the fonts. Try again.").assertExists()
        val opens = shell.fontEvents.count { it == FontPanelEvent.Open }
        tagged("editorFontRetry").performClick()
        waitForIdle()
        assertEquals(opens + 1, shell.fontEvents.count { it == FontPanelEvent.Open })
        tagged("editorFontSource-imported").performClick()
        waitForIdle()
        tagged("editorFontImportedError").assertExists()
        tagged("editorFontImportedEmpty").assertDoesNotExist()
        // Loaded: the failure is gone.
        shell.fonts = shell.fonts.copy(importedFailed = false)
        waitForIdle()
        tagged("editorFontImportedError").assertDoesNotExist()
        tagged("editorFontImportedEmpty").assertExists()
    }

    @Test
    fun aPickThatResetsTheWeight_showsTheNoticeOnTheStage_andAWeightChangeClearsIt() = runFontColorShell { shell ->
        openFont()
        tagged(weightTag("italic")).performClick()
        waitForIdle()
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        tagged("editorFontEntry-system:test:Symbols").performClick()
        waitForIdle()
        assertEquals(TextTypeface.Normal, shell.waterMark.textTypeface)
        tagged(EditorTestTags.StageNotice).assertExists()
        onNode(hasText("Style was set to Normal", substring = true) and hasAnyAncestor(hasTestTag(EditorTestTags.StageNotice)), useUnmergedTree = true).assertExists()
        // Not inside the dock.
        onAllNodesWithTag(EditorTestTags.StageNotice, useUnmergedTree = true).assertCountEquals(1)
        assertTrue(tagged(EditorTestTags.StageNotice).getBoundsInRoot().bottom <= tagged(EditorTestTags.Dock).getBoundsInRoot().top)
        // A font that keeps the weight: no notice.
        tagged("editorFontEntry-system:test:Georgia").performClick()
        waitForIdle()
        tagged(EditorTestTags.StageNotice).assertDoesNotExist()
        tagged(EditorTestTags.LibraryClose).performClick()
        waitForIdle()
        tagged(weightTag("bold")).performClick()
        waitForIdle()
        tagged("editorFontEntryRow").performClick()
        waitForIdle()
        tagged("editorFontEntry-system:test:Symbols").performClick()
        waitForIdle()
        tagged(EditorTestTags.StageNotice).assertExists()
        tagged(EditorTestTags.LibraryClose).performClick()
        waitForIdle()
        tagged(weightTag("normal")).performClick()
        waitForIdle()
        tagged(EditorTestTags.StageNotice).assertDoesNotExist()
    }

    @Test
    fun backClosesTheListThenFallsThrough() = runFontColorShell { shell ->
        openList()
        assertTrue(shell.backEnabled)
        runOnIdle { shell.onBack() }
        waitForIdle()
        tagged(fontsList).assertDoesNotExist()
        tagged(fontRow).assertExists()
        assertEquals(false, shell.backEnabled)
    }

    @Test
    fun pointer_arrowsMoveThroughTheListAndPick() = runFontColorShell(theme = KitTheme.DarkPointer) { shell ->
        openList()
        tagged("editorFontDefault").requestFocus()
        tagged("editorFontDefault").performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        assertEquals(FontPanelEvent.Select(FontColorShell.Georgia), shell.lastFontIntent())
        tagged("editorFontEntry-system:test:Georgia").assert(isFocused())
        tagged("editorFontEntry-system:test:Georgia").performKeyInput { pressKey(Key.MoveEnd) }
        waitForIdle()
        assertEquals(FontPanelEvent.Select(WatermarkFontRef.System("test", "Times New Roman")), shell.lastFontIntent())
    }
}
