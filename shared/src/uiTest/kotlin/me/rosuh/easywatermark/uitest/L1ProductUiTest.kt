package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_follow_wallpaper
import me.rosuh.easywatermark.shared.generated.resources.about_prefer_in_app_gallery
import me.rosuh.easywatermark.shared.generated.resources.about_show_bounds
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.about_title_open_source
import me.rosuh.easywatermark.shared.generated.resources.cd_back
import me.rosuh.easywatermark.shared.generated.resources.editor_template_use
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.LocalShellObscured
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import me.rosuh.easywatermark.ui.compose.parseArgbHexColor
import org.jetbrains.compose.resources.getString

/**
 * ADR-0032 P1 L1 cases. Drive the real shared tree via [L1ProductTree].
 *
 * Editor cases drive the phone editor shell (UI refresh phase 4-Z: tool tabs `editorTool-*`,
 * panels `editorPanel-*`, the typing state with Done in the top bar, expanded docks for the lists).
 * Method names stay the testmap's `cases[].ref` ids; where the behaviour changed by design the KDoc
 * says so. [editorDualPaneMorph]'s Expanded half is the new inspector shell (UI refresh 5-0), which
 * keeps the old dual-pane layout tags on its equivalent nodes.
 *
 * API: CMP 1.12 `androidx.compose.ui.test.v2.runComposeUiTest` (still opt-in
 * [ExperimentalTestApi] per current CMP docs).
 */
@OptIn(ExperimentalTestApi::class)
class L1ProductUiTest {

    @Test
    fun seamFeedShowsEditor() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeWatermarkPreview", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(ProductShellNav.Route.Editor, session.route)
        assertEquals(session.fixtureImage.uri, session.selected?.uri)
        captureL1Witness("seamFeedShowsEditor")
    }

    /** Tile mode moved from the old Style tab's carousel to the Tile tool (ADR-0043-D3). */
    @Test
    fun editorTabAndTileModeUpdatesConfig() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        awaitIdle()
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) {
            session.repoWaterMarkBound && session.waterMark.tileMode == WatermarkTileMode.REPEAT
        }
        assertEquals(WatermarkTileMode.REPEAT, session.waterMark.tileMode)
        openTool(EditorTool.Tile)
        waitForTag("editorControl-TileMode")
        onNodeWithTag(TileSingle, useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.waterMark.tileMode == WatermarkTileMode.CLAMP
        }
        assertEquals(WatermarkTileMode.CLAMP, session.waterMark.tileMode)
        onNodeWithTag(TileSingle, useUnmergedTree = true).assertIsSelected()
        captureL1Witness("editorTabAndTileModeUpdatesConfig")
    }

    /** The weights are the Font tool's glyph segments (ADR-0046-D7), no longer Style's TextTypeFace chips. */
    @Test
    fun editorTypefaceBoldUpdatesConfig() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        openTool(EditorTool.Font)
        waitForTag(FontWeight)
        onNodeWithTag("$FontWeight-bold", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.waterMark.textTypeface == TextTypeface.Bold
        }
        assertEquals(TextTypeface.Bold, session.waterMark.textTypeface)
        captureL1Witness("editorTypefaceBoldUpdatesConfig")
    }

    @Test
    fun editorFilmstripSwitchChangesFocus() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        session.addMoreImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitForTag("editorMainFilmstrip")
        assertEquals(2, session.images.size)
        val first = session.selected?.uri
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription("image", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .size >= 2
        }
        onAllNodesWithContentDescription("image", useUnmergedTree = true)[1].performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.selected?.uri != first }
        assertEquals(session.extraImage.uri, session.selected?.uri)
        captureL1Witness("editorFilmstripSwitchChangesFocus")
    }

    @Test
    fun aboutInAppGalleryToggle() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        assertTrue(!session.preferInAppGallery)
        val galleryLabel = l1String(Res.string.about_prefer_in_app_gallery)
        onNodeWithText(galleryLabel, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.preferInAppGallery }
        assertTrue(session.preferInAppGallery)
        captureL1Witness("aboutInAppGalleryToggle", "aboutBack")
    }

    /**
     * The template list is the Content panel's expanded dock (ADR-0043-D10), opened from the
     * template-list button at rest, not from inside a text sheet. + types the new template in the
     * typing state and Done saves it; a row asks before replacing the text (lead's ruling on
     * 0046-D8) and the list stays open afterwards; delete confirms.
     */
    @Test
    fun templateSaveApplyDelete() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        openTool(EditorTool.Content)
        waitForTag("watermarkTextTemplateIcon")
        onNodeWithTag("watermarkTextTemplateIcon", useUnmergedTree = true).performClick()
        waitForTag(TemplateList)
        waitForTag("templateAddButton")
        onNodeWithTag("templateAddButton", useUnmergedTree = true).performClick()
        waitForTag("templateEditField")
        textField("templateEditField").performTextReplacement("L1-tpl")
        onNodeWithTag(EditorTestTags.TypingDone, useUnmergedTree = true).performClick()
        waitForTag("templateRow-1")
        assertEquals(1, session.templates.size)
        assertEquals("L1-tpl", session.templates.single().content)
        assertTrue(session.waterMark.text != "L1-tpl", "typing a template never writes the watermark text")
        onNodeWithTag("templateRow-1", useUnmergedTree = true).performClick()
        val use = l1String(Res.string.editor_template_use)
        waitForText(use)
        onNodeWithText(use, useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.text == "L1-tpl" }
        assertEquals("L1-tpl", session.waterMark.text)
        // The list stays open after a use.
        waitForTag(TemplateList)
        onNodeWithTag("templateDeleteButton-1", useUnmergedTree = true).performClick()
        val delete = l1String(Res.string.template_delete)
        waitForText(delete)
        onNodeWithText(delete, useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.templates.isEmpty() }
        assertTrue(session.templates.isEmpty())
        captureL1Witness("templateSaveApplyDelete")
    }

    /** The text sheet became the typing state (ADR-0043-D7): Done in the top bar writes the text. */
    @Test
    fun textEditSheetUpdatesWatermark() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        typeWatermarkText("L1-text")
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.text == "L1-text" }
        assertEquals("L1-text", session.waterMark.text)
        waitForTag(EditorTestTags.panel(EditorTool.Content))
        captureL1Witness("textEditSheetUpdatesWatermark")
    }

    @Test
    fun exportViaFakePortShowsSuccess() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        // Status is a 0.dp a11y Spacer (never painted); assert the tag + live-region CD.
        waitForTag("sharedComposeExportStatus")
        onNodeWithTag("sharedComposeExportStatus", useUnmergedTree = true)
            .assertContentDescriptionContains("1 succeeded", substring = true)
        // The saver got the focused photo and the watermark the editor shows, nothing stale.
        assertEquals(session.fixtureImage.uri, session.exportPort.lastItem?.uri)
        assertEquals(session.waterMark, session.exportPort.lastConfig)
        assertEquals(session.outputPrefs, session.exportPort.lastPrefs)
        captureL1Witness("exportViaFakePortShowsSuccess", "sharedComposeExportSheet")
    }

    /**
     * Before an export the sheet offers Export only; after a success its commit slot is Share
     * (beside View in gallery), and Share hands off to the host's share action exactly once.
     */
    @Test
    fun exportShareAfterSuccess() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        val share = l1String(Res.string.share)
        assertTrue(onAllNodesWithText(share, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no Share before an export")
        assertTrue(tagAbsent("sharedComposeExportOpenGallery"))
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        waitForTag("sharedComposeExportOpenGallery")
        val shareButton = onNode(hasTestTag("sharedComposeExportPrimary") and hasText(share))
        shareButton.assertIsEnabled()
        shareButton.performClick()
        waitUntil(timeoutMillis = 5_000) { session.shareClicks == 1 }
        assertEquals(1, session.shareClicks)
        assertEquals(0, session.openGalleryClicks)
        // Sharing neither re-exports nor closes the sheet.
        assertEquals(1, session.exportPort.calls)
        waitForTag("sharedComposeExportSheet")
        captureL1Witness("exportShareAfterSuccess", "sharedComposeExportSheet")
    }

    /** The format chosen in the sheet is the one the saver is asked to write. */
    @Test
    fun exportWritesTheChosenFormat() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        assertEquals(ImageFormat.JPEG, session.outputPrefs.outputFormat)
        onNodeWithText("PNG", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.outputPrefs.outputFormat == ImageFormat.PNG }
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        assertEquals(ImageFormat.PNG, session.exportPort.lastPrefs?.outputFormat)
        captureL1Witness("exportWritesTheChosenFormat", "sharedComposeExportSheet")
    }

    /**
     * Font tool → the font list → a system font: the product [me.rosuh.easywatermark.ui.FontPanelSession]
     * resolves it and writes one FontSelection into the repo; the row is selected, and the next
     * export carries that font.
     */
    @Test
    fun editorFontSystemSelectThenExport() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        assertEquals(WatermarkFontRef.Default, session.waterMark.fontRef)
        openTool(EditorTool.Font)
        waitForTag("editorFontEntryRow")
        onNodeWithTag("editorFontEntryRow", useUnmergedTree = true).performClick()
        val serifRow = "editorFontEntry-${L1FontAccess.Serif.fingerprint()}"
        waitForTag(serifRow)
        onNodeWithTag(serifRow, useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.fontRef == L1FontAccess.Serif }
        assertEquals(L1FontAccess.Serif, session.waterMark.fontRef)
        assertEquals(L1FontAccess.Serif, session.fontPanel.state.selectedRef)
        onNodeWithTag(serifRow, useUnmergedTree = true).assertIsSelected()
        onNodeWithTag(EditorTestTags.LibraryClose, useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        assertEquals(L1FontAccess.Serif, session.exportPort.lastConfig?.fontRef)
        captureL1Witness("editorFontSystemSelectThenExport", "sharedComposeExportSheet")
    }

    /** The Font tool's fill / stroke control (the edge's `editorPaintStyle`) writes the repo's paint style. */
    @Test
    fun editorPaintStyleStrokeUpdatesConfig() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        assertEquals(TextPaintStyle.Fill, session.waterMark.textStyle)
        openTool(EditorTool.Font)
        waitForTag("editorPaintStyle")
        onNodeWithTag("$FontPaint-stroke", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.textStyle == TextPaintStyle.Stroke }
        assertEquals(TextPaintStyle.Stroke, session.waterMark.textStyle)
        onNodeWithTag("$FontPaint-stroke", useUnmergedTree = true).assertIsSelected()
        onNodeWithTag("$FontPaint-fill", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.textStyle == TextPaintStyle.Fill }
        assertEquals(TextPaintStyle.Fill, session.waterMark.textStyle)
        captureL1Witness("editorPaintStyleStrokeUpdatesConfig")
    }

    @Test
    fun exportFormatJpegPngSwitchesPrefs() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        assertEquals(ImageFormat.JPEG, session.outputPrefs.outputFormat)
        onNodeWithText("PNG", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.outputPrefs.outputFormat == ImageFormat.PNG
        }
        assertEquals(ImageFormat.PNG, session.outputPrefs.outputFormat)
        onNodeWithText("JPEG", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.outputPrefs.outputFormat == ImageFormat.JPEG
        }
        assertEquals(ImageFormat.JPEG, session.outputPrefs.outputFormat)
        captureL1Witness("exportFormatJpegPngSwitchesPrefs", "sharedComposeExportSheet")
    }

    @Test
    fun aboutOpenSourceRoundTrip() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val openSource = l1String(Res.string.about_title_open_source)
        onNodeWithText(openSource, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitForTag("openSourceContentMaxWidth")
        waitForTag("openSourceBack")
        assertTrue(session.showOpenSource)
        onNodeWithTag("openSourceBack", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { !session.showOpenSource }
        waitForTag("aboutBack")
        captureL1Witness("aboutOpenSourceRoundTrip", "aboutBack")
    }

    @Test
    fun aboutWallpaperToggle() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        assertTrue(!session.followWallpaperOn)
        val wallpaper = l1String(Res.string.about_follow_wallpaper)
        onNodeWithText(wallpaper, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.followWallpaperOn }
        assertTrue(session.followWallpaperOn)
        captureL1Witness("aboutWallpaperToggle", "aboutBack")
    }

    @Test
    fun aboutBoundsToggle() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        assertTrue(!session.showBounds)
        val bounds = l1String(Res.string.about_show_bounds)
        onNodeWithText(bounds, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.showBounds }
        assertTrue(session.showBounds)
        captureL1Witness("aboutBoundsToggle", "aboutBack")
    }

    @Test
    fun editorClampDragUpdatesOffset() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        openTool(EditorTool.Tile)
        onNodeWithTag(TileSingle, useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.waterMark.tileMode == WatermarkTileMode.CLAMP
        }
        val beforeX = session.selected?.offsetX
        val beforeY = session.selected?.offsetY
        waitForTag("sharedComposeWatermarkPreview")
        onNodeWithTag("sharedComposeWatermarkPreview", useUnmergedTree = true)
            .performTouchInput {
                val start = Offset(visibleSize.width * 0.5f, visibleSize.height * 0.5f)
                val end = Offset(visibleSize.width * 0.8f, visibleSize.height * 0.5f)
                down(start)
                moveTo(end)
                up()
            }
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.selected?.offsetX != beforeX || session.selected?.offsetY != beforeY
        }
        assertNotEquals(beforeX, session.selected?.offsetX)
        captureL1Witness("editorClampDragUpdatesOffset")
    }

    @Test
    fun exportCancelStopsHeldJob() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        session.holdExport = true
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { session.exportRecovery.showCancel }
        waitForTag("sharedComposeExportCancel")
        // UI refresh phase 6 (ExportPhone): while the export runs the commit slot holds Cancel export
        // alone, where Export was; the Sheet is locked (its close is disabled).
        val cancelNode = onNodeWithTag("sharedComposeExportCancel", useUnmergedTree = true)
        cancelNode.assertIsDisplayed()
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("sharedComposeExportClose", useUnmergedTree = true).assertIsNotEnabled()
        cancelNode.performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.exportCancelled && !session.exportRecovery.isExporting
        }
        assertTrue(session.exportCancelled)
        assertTrue(!session.exportRecovery.showCancel)
        captureL1Witness("exportCancelStopsHeldJob", "sharedComposeExportSheet")
    }

    @Test
    fun editorStyleThenExport() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        val sizeBefore = session.waterMark.textSize
        val alphaBefore = session.waterMark.alpha
        typeWatermarkText("L1-combo")
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.text == "L1-combo" }
        // Size and opacity are the Adjust tool's sliders (ADR-0043-D3 split Style).
        openTool(EditorTool.Adjust)
        dragSlider(EditorTestTags.panelControl(EditorTool.Adjust, "size"), from = 0.5f, to = 0.95f)
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.textSize != sizeBefore }
        dragSlider(EditorTestTags.panelControl(EditorTool.Adjust, "opacity"), from = 0.5f, to = 0.1f)
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.alpha != alphaBefore }
        openTool(EditorTool.Color)
        waitForTag("colorSwatch-FF000000")
        onNodeWithTag("colorSwatch-FF000000", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.waterMark.textColor == 0xFF000000.toInt()
        }
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        assertEquals("L1-combo", session.waterMark.text)
        assertTrue(session.waterMark.textSize > sizeBefore)
        assertEquals(0xFF000000.toInt(), session.waterMark.textColor)
        assertTrue(session.waterMark.alpha < alphaBefore)
        captureL1Witness("editorStyleThenExport", "sharedComposeExportSheet")
    }

    @Test
    fun aboutOverlayRoundTrip() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        onNodeWithTag("sharedComposeLaunchScreen", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(ProductShellNav.Route.About, session.route)
        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.route == ProductShellNav.Route.Launch
        }
        onNodeWithTag("sharedComposeLaunchScreen", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("aboutOverlayRoundTrip", "sharedComposeLaunchScreen")
    }

    @Test
    fun exportFailureRecovery() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        session.exportPort.failNext = true
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.showRetryFailed
        }
        waitForTag("sharedComposeExportRetryFailed")
        onNodeWithTag("sharedComposeExportStatus", useUnmergedTree = true)
            .assertContentDescriptionContains("1 failed", substring = true)
        onNodeWithTag("sharedComposeExportRetryFailed", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 2 && session.exportRecovery.isAllSuccess
        }
        onNodeWithTag("sharedComposeExportStatus", useUnmergedTree = true)
            .assertContentDescriptionContains("1 succeeded", substring = true)
        captureL1Witness("exportFailureRecovery", "sharedComposeExportSheet")
    }

    @Test
    fun editorDualPaneMorph() = runSkikoComposeUiTest(
        size = Size(1024f, 768f),
        density = Density(1f),
    ) {
        val session = L1Session()
        session.seamFeedImage()
        setContent {
            L1ProductTree(session, Modifier.size(L1ExpandedWidthDp.dp, L1ExpandedHeightDp.dp))
        }
        waitForTag("sharedComposeEditorScreen")
        awaitIdle()
        waitForTag("editorLayoutExpanded")
        waitForTag("editorExpandedPaneRow")
        waitUntil(timeoutMillis = 5_000) {
            !tagAbsent("editorExpandedControlsPane") || !tagAbsent("editorInspectorPanel")
        }
        assertTrue(tagAbsent("editorLayoutCompact"))
        setContent {
            L1ProductTree(session, Modifier.size(L1CompactWidthDp.dp, L1CompactHeightDp.dp))
        }
        waitForTag("sharedComposeEditorScreen")
        // Below 800 the editor is the phone shell (UI refresh phase 4), not the old Compact layout.
        waitForTag(EditorTestTags.Shell)
        assertTrue(tagAbsent("editorLayoutExpanded"))
        assertTrue(tagAbsent("editorExpandedControlsPane"))
        assertTrue(tagAbsent("editorExpandedPaneRow"))
        captureL1Witness("editorDualPaneMorph")
    }

    /**
     * The custom-colour sheet is gone (ADR-0035-A3, ADR-0046-D6): the Color panel holds the picker
     * and the hex value; a committed hex writes an opaque custom colour and the custom well holds it.
     */
    @Test
    fun customColorSheetUpdatesWatermark() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        val before = session.waterMark.textColor
        openTool(EditorTool.Color)
        waitForTag("colorSwatch-custom")
        val customHex = "00AABB"
        val hex = textField(EditorTestTags.panelControl(EditorTool.Color, "hex"))
        hex.performTextReplacement(customHex)
        hex.performImeAction()
        awaitIdle()
        val expected = parseArgbHexColor(customHex)
        waitUntil(timeoutMillis = 5_000) { session.waterMark.textColor == expected }
        assertEquals(expected, session.waterMark.textColor)
        assertNotEquals(before, session.waterMark.textColor)
        onNodeWithTag("colorSwatch-custom", useUnmergedTree = true).assertIsSelected()
        captureL1Witness("customColorSheetUpdatesWatermark")
    }

    @Test
    fun inAppGalleryPickEntersEditor() = runComposeUiTest {
        val session = L1Session()
        session.preferInAppGallery = true
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeGalleryDialog")
        waitForTag("galleryImageCard")
        onAllNodesWithTag("galleryImageCard", useUnmergedTree = true)[0].performClick()
        waitForTag("sharedComposeGalleryConfirm")
        onNodeWithTag("sharedComposeGalleryConfirm", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.route == ProductShellNav.Route.Editor && session.images.isNotEmpty()
        }
        waitForTag("sharedComposeEditorScreen")
        assertEquals(MediaRef("mem://gal-1"), session.selected?.uri)
        captureL1Witness("inAppGalleryPickEntersEditor")
    }

    @Test
    fun shareInSelectionOpensEditor() = runComposeUiTest {
        val session = L1Session()
        session.shareInSelection()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeWatermarkPreview", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(ProductShellNav.Route.Editor, session.route)
        assertEquals(session.fixtureImage.uri, session.selected?.uri)
        captureL1Witness("shareInSelectionOpensEditor")
    }

    /**
     * Sticker mode is Content's second segment (ADR-0043-D5); the import tile keeps the old
     * `sharedComposeIconWatermarkOption` tag, and an import joins the library and is applied.
     */
    @Test
    fun iconOptionPickUpdatesWatermark() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        waitUntil(timeoutMillis = 5_000) { session.repoWaterMarkBound }
        openTool(EditorTool.Content)
        onNodeWithTag("${EditorTestTags.ContentModeRow}-sticker", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.waterMark.markMode == WatermarkMode.Image }
        waitForTag("sharedComposeIconWatermarkOption")
        onNodeWithTag("sharedComposeIconWatermarkOption", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) {
            session.waterMark.iconUri == MediaRef("mem://l1-icon") &&
                session.waterMark.markMode == WatermarkMode.Image
        }
        assertEquals(MediaRef("mem://l1-icon"), session.waterMark.iconUri)
        assertEquals(WatermarkMode.Image, session.waterMark.markMode)
        assertEquals(1, session.stickerImports)
        assertEquals(1, session.stickers.size)
        captureL1Witness("iconOptionPickUpdatesWatermark")
    }

    @Test
    fun addMoreAppendsSecondImage() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        assertEquals(1, session.images.size)
        onNodeWithTag("sharedComposeAddMoreButton", useUnmergedTree = true).performClick()
        awaitIdle()
        waitUntil(timeoutMillis = 5_000) { session.images.size == 2 }
        assertEquals(session.extraImage.uri, session.images.last().uri)
        captureL1Witness("addMoreAppendsSecondImage")
    }

    @Test
    fun exportOpenGalleryAfterSuccess() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).performClick()
        waitForTag("sharedComposeExportSheet")
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.exportPort.calls == 1 && session.exportRecovery.isAllSuccess
        }
        waitForTag("sharedComposeExportOpenGallery")
        onNodeWithTag("sharedComposeExportOpenGallery", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { session.openGalleryClicks == 1 }
        assertEquals(1, session.openGalleryClicks)
        captureL1Witness("exportOpenGalleryAfterSuccess", "sharedComposeExportSheet")
    }

    @Test
    fun recoveryScreenCloseReturns() = runComposeUiTest {
        val session = L1Session()
        session.showRecovery = true
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeRecoveryScreen")
        onNodeWithTag("sharedComposeRecoveryClose", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.recoveryClosed && !session.showRecovery
        }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("recoveryScreenCloseReturns", "sharedComposeLaunchScreen")
    }

    @Test
    fun libraryReadUpsellContinueSeamsPick() = runComposeUiTest {
        val session = L1Session()
        session.libraryReadDenied = true
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).performClick()
        waitForTag("iosLibraryReadUpsellContinue")
        onNodeWithTag("iosLibraryReadUpsellContinue", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.route == ProductShellNav.Route.Editor
        }
        waitForTag("sharedComposeEditorScreen")
        assertEquals(session.fixtureImage.uri, session.selected?.uri)
        captureL1Witness("libraryReadUpsellContinueSeamsPick")
    }

    @Test
    fun editorAboutOverlayRoundTrip() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeEditorScreen")
        val aboutCd = l1String(Res.string.about_title_about)
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription(aboutCd, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        onAllNodesWithContentDescription(aboutCd, useUnmergedTree = true)[0].performClick()
        waitForTag("aboutBack")
        onNodeWithTag("sharedComposeEditorScreen", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(ProductShellNav.Route.About, session.route)
        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) {
            session.route == ProductShellNav.Route.Editor
        }
        onNodeWithTag("sharedComposeEditorScreen", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("sharedComposeSaveButton", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("editorAboutOverlayRoundTrip")
    }

    @Test
    fun aboutPage_hasSingleBackNode() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val backCd = l1String(Res.string.cd_back)
        onAllNodesWithContentDescription(backCd).assertCountEquals(1)
        onNodeWithTag("aboutBack", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("aboutPage_hasSingleBackNode", "aboutBack")
    }

    @Test
    fun aboutExit_secondBackStaysOnEditor() = runComposeUiTest {
        val session = L1Session()
        session.seamFeedImage()
        setContent { L1ProductTree(session, motionPolicy = MotionPolicy.Full) }
        waitForTag("sharedComposeEditorScreen")
        val aboutCd = l1String(Res.string.about_title_about)
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription(aboutCd, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        onAllNodesWithContentDescription(aboutCd, useUnmergedTree = true)[0].performClick()
        waitForTag("aboutBack")
        assertEquals(ProductShellNav.Route.About, session.route)
        mainClock.autoAdvance = false
        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(ProductShellNav.Route.Editor, session.route)
        assertEquals(session.fixtureImage.uri, session.selected?.uri)
        onNodeWithTag("aboutBack", useUnmergedTree = true).performTouchInput { click() }
        assertEquals(ProductShellNav.Route.Editor, session.route)
        assertEquals(session.fixtureImage.uri, session.selected?.uri)
        mainClock.autoAdvance = true
        awaitIdle()
        assertEquals(ProductShellNav.Route.Editor, session.route)
        waitForTag("sharedComposeEditorScreen")
        captureL1Witness("aboutExit_secondBackStaysOnEditor")
    }

    @Test
    fun openSource_pausesCoveredAboutDecoration() = runComposeUiTest {
        val openSourceOpen = mutableStateOf(false)
        var aboutObscured: Boolean? = null
        setContent {
            ProvideMotionPolicy(MotionPolicy.Off) {
                ProductShellHost(
                    route = ProductShellNav.Route.About,
                    openSourceOpen = openSourceOpen.value,
                ) { route ->
                    if (route == ProductShellNav.Route.About) {
                        val obscured = LocalShellObscured.current
                        SideEffect { aboutObscured = obscured }
                    }
                }
            }
        }
        awaitIdle()
        assertEquals(false, aboutObscured)
        runOnIdle { openSourceOpen.value = true }
        awaitIdle()
        assertEquals(true, aboutObscured)
        runOnIdle { openSourceOpen.value = false }
        awaitIdle()
        assertEquals(false, aboutObscured)
    }

    @Test
    fun openSource_topLeftClosesOnlyOpenSource() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val openSource = l1String(Res.string.about_title_open_source)
        onNodeWithText(openSource, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitForTag("openSourceBack")
        assertTrue(session.showOpenSource)
        val backCd = l1String(Res.string.cd_back)
        onAllNodesWithContentDescription(backCd).assertCountEquals(1)
        onNodeWithTag("openSourceBack", useUnmergedTree = true).assertIsDisplayed()
        onRoot().performTouchInput { click(Offset(2f, 2f)) }
        awaitIdle()
        assertTrue(session.showOpenSource)
        assertEquals(ProductShellNav.Route.About, session.route)
        onNodeWithTag("openSourceBack", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { !session.showOpenSource }
        assertEquals(ProductShellNav.Route.About, session.route)
        waitForTag("aboutBack")
        onNodeWithTag("sharedComposeLaunchScreen", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("openSource_topLeftClosesOnlyOpenSource", "aboutBack")
    }

    @Test
    fun openSourceExit_secondBackStaysOnAbout() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session, motionPolicy = MotionPolicy.Full) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val openSource = l1String(Res.string.about_title_open_source)
        onNodeWithText(openSource, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitForTag("openSourceBack")
        assertTrue(session.showOpenSource)
        mainClock.autoAdvance = false
        onNodeWithTag("openSourceBack", useUnmergedTree = true).performClick()
        mainClock.advanceTimeByFrame()
        assertFalse(session.showOpenSource)
        assertEquals(ProductShellNav.Route.About, session.route)
        onNodeWithTag("aboutBack", useUnmergedTree = true).performTouchInput { click() }
        assertEquals(ProductShellNav.Route.About, session.route)
        mainClock.autoAdvance = true
        awaitIdle()
        assertEquals(ProductShellNav.Route.About, session.route)
        onNodeWithTag("aboutBack", useUnmergedTree = true).assertIsEnabled()
    }

    @Test
    fun aboutEnter_midAnimationBackReturns() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session, motionPolicy = MotionPolicy.Full) }
        waitForTag("sharedComposeLaunchScreen")
        mainClock.autoAdvance = false
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        repeat(2) { mainClock.advanceTimeByFrame() }
        mainClock.advanceTimeBy(EwmTheme.motion.durView / 2L)
        assertEquals(ProductShellNav.Route.About, session.route)
        val back = onNodeWithTag("aboutBack", useUnmergedTree = true)
        back.assertIsEnabled()
        val bounds = back.fetchSemanticsNode().boundsInRoot
        onRoot().performTouchInput { click(bounds.center) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertEquals(
            ProductShellNav.Route.Launch,
            session.route,
            "mid-enter click on the visible arrow must pop About",
        )
        mainClock.autoAdvance = true
        awaitIdle()
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchPickImageButton", useUnmergedTree = true).assertIsDisplayed()
        captureL1Witness("aboutEnter_midAnimationBackReturns", "sharedComposeLaunchScreen")
    }

    @Test
    fun aboutEnter_visibleBackClickReturns() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session, motionPolicy = MotionPolicy.Full) }
        waitForTag("sharedComposeLaunchScreen")
        // Where the arrow rests once About is in place, measured on a first round trip.
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        waitForIdle()
        val restingBackLeft = onNodeWithTag("aboutBack", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(ProductShellNav.Route.Launch, session.route)
        mainClock.autoAdvance = false
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        repeat(2) { mainClock.advanceTimeByFrame() }
        mainClock.advanceTimeBy(EwmTheme.motion.durView / 8L)
        assertEquals(ProductShellNav.Route.About, session.route)
        val back = onNodeWithTag("aboutBack", useUnmergedTree = true).fetchSemanticsNode()
        // boundsInRoot includes the page's layer translation (ADR-0044-D1: About comes in from
        // space-48 on the end side). Checking it against the settled place below proves the hit
        // box is where the arrow is painted mid-move, not where it will rest.
        val bounds = back.boundsInRoot
        val step = with(back.layoutInfo.density) { EwmTheme.space.space48.toPx() }
        val shift = bounds.left - restingBackLeft
        assertTrue(shift > 0.5f && shift < step, "back must still be on its way in: shift=$shift step=$step")
        val paintedCenter = bounds.center
        assertTrue(onRoot().fetchSemanticsNode().boundsInRoot.contains(paintedCenter))
        // Keep down/up on this frozen frame. click() advances the input clock
        // and can move the arrow out from under the pointer before up.
        onRoot().performTouchInput {
            down(paintedCenter)
            up()
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertEquals(
            ProductShellNav.Route.Launch,
            session.route,
            "click on the visible arrow must pop About during enter (shift=$shift)",
        )
        mainClock.autoAdvance = true
        awaitIdle()
        captureL1Witness("aboutEnter_visibleBackClickReturns", "sharedComposeLaunchScreen")
    }

    @Test
    fun openSource_jitteredCardClickStillOpensLink() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val openSource = l1String(Res.string.about_title_open_source)
        onNodeWithText(openSource, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitForTag("openSourceBack")
        onNodeWithText("Coil", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(2f, 2f))
            up()
        }
        awaitIdle()
        assertEquals("https://github.com/coil-kt/coil", session.lastOpenSourceLink)
        assertTrue(session.showOpenSource)
        captureL1Witness("openSource_jitteredCardClickStillOpensLink", "openSourceBack")
    }

    @Test
    fun openSource_hasNoFullscreenClickableNode() = runComposeUiTest {
        val session = L1Session()
        setContent { L1ProductTree(session) }
        waitForTag("sharedComposeLaunchScreen")
        onNodeWithTag("launchAboutButton", useUnmergedTree = true).performClick()
        waitForTag("aboutBack")
        val openSource = l1String(Res.string.about_title_open_source)
        onNodeWithText(openSource, useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        awaitIdle()
        waitForTag("openSourceBack")
        val root = onRoot().fetchSemanticsNode()
        val rootArea = root.size.width.toLong() * root.size.height.toLong()
        val fullscreenClickables = onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
            .filter { node ->
                node.size.width.toLong() * node.size.height.toLong() >= (rootArea * 9 / 10)
            }
        assertTrue(
            fullscreenClickables.isEmpty(),
            "open source has fullscreen clickable nodes: " +
                fullscreenClickables.map { it.boundsInRoot },
        )
        val titleNodes = onAllNodesWithText(openSource).fetchSemanticsNodes()
        val headerTitle = titleNodes.minBy { it.boundsInRoot.top }
        assertFalse(
            headerTitle.config.contains(SemanticsActions.OnClick),
            "merged-tree open source title must not have OnClick",
        )
        val titleArea = headerTitle.size.width.toLong() * headerTitle.size.height.toLong()
        assertTrue(
            titleArea * 10 < rootArea,
            "merged-tree title area $titleArea must be far smaller than root $rootArea",
        )
        captureL1Witness("openSource_hasNoFullscreenClickableNode", "openSourceBack")
    }

    private fun ComposeUiTest.waitForTag(
        tag: String,
        timeoutMs: Long = 5_000,
    ) {
        waitUntil(timeoutMillis = timeoutMs) {
            onAllNodesWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun ComposeUiTest.tagAbsent(tag: String): Boolean =
        onAllNodesWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .isEmpty()

    /** Resolve a product string under the process locale (uiTest is common; no JVM Locale). */
    private fun l1String(resource: org.jetbrains.compose.resources.StringResource): String =
        runBlocking { getString(resource) }

    /** Selects [tool]'s tab (a no-op when it already is) and waits for its rest panel. */
    private fun ComposeUiTest.openTool(tool: EditorTool) {
        waitForTag(EditorTestTags.tool(tool))
        onNodeWithTag(EditorTestTags.tool(tool), useUnmergedTree = true).performClick()
        waitForIdle()
        waitForTag(EditorTestTags.panel(tool))
    }

    /** The editable node at or inside the node tagged [tag] (the tag may sit on the field's wrapper). */
    private fun ComposeUiTest.textField(tag: String) = onNode(
        hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        useUnmergedTree = true,
    )

    /** Content's text row → typing state → [text] → Done (the old sheet's confirm). */
    private fun ComposeUiTest.typeWatermarkText(text: String) {
        openTool(EditorTool.Content)
        waitForTag("watermarkTextContent")
        onNodeWithTag("watermarkTextContent", useUnmergedTree = true).performClick()
        waitForTag("watermarkTextEditField")
        waitForTag(EditorTestTags.TypingDone)
        textField("watermarkTextEditField").performTextReplacement(text)
        onNodeWithTag(EditorTestTags.TypingDone, useUnmergedTree = true).performClick()
        waitForIdle()
    }

    /** A real drag along the slider inside [tag], from and to fractions of its width. */
    private fun ComposeUiTest.dragSlider(tag: String, from: Float, to: Float) {
        waitForTag(tag)
        onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo) and hasAnyAncestor(hasTestTag(tag)),
            useUnmergedTree = true,
        ).performTouchInput {
            val y = visibleSize.height * 0.5f
            down(Offset(visibleSize.width * from, y))
            moveTo(Offset(visibleSize.width * (from + to) / 2f, y))
            moveTo(Offset(visibleSize.width * to, y))
            up()
        }
    }

    private fun ComposeUiTest.waitForText(text: String) = waitUntil(timeoutMillis = 5_000) {
        onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        val TileSingle = EditorTestTags.panelControl(EditorTool.Tile, "mode") + "-single"
        val FontWeight = EditorTestTags.panelControl(EditorTool.Font, "weight")
        val FontPaint = EditorTestTags.panelControl(EditorTool.Font, "paint")
        val TemplateList = EditorTestTags.library(EditorDockList.Templates)
    }
}
