@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.export

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.session.ExportErrorCodes
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.export.EditorExportAction
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.export.EditorExportStage
import me.rosuh.easywatermark.ui.export.EditorExportTags
import me.rosuh.easywatermark.ui.export.editorExportItems
import me.rosuh.easywatermark.ui.export.editorExportStage
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.save.ExportFailureUserKind
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.save.ExportRecoveryUiState
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The new editors' export (UI refresh phase 6) on the product path, `EditorScreen` with a fake host:
 * the phone shell's Sheet and the inspector shell's export page, one content in two frames. Every
 * control writes the value the old sheet wrote; the list shows each moment; cancel, failure and
 * retry, the result actions per platform; back / Esc ordering; the window key gate; Reduced motion.
 */
class EditorExportUiTest {
    private val photos = listOf(
        ImageInfoUi(MediaRef("/tmp/tower-portrait.jpg"), width = 1067, height = 1600),
        ImageInfoUi(MediaRef("/tmp/fuji-landscape.jpg"), width = 1600, height = 1067),
        ImageInfoUi(MediaRef("/tmp/ID_scan.png"), width = 1200, height = 1200),
    )

    /** The host's export state and what each control asked of it. */
    private class Host(size: DpSize, val destination: EditorExportDestination) {
        var size by mutableStateOf(size)
        var open by mutableStateOf(false)
        var recovery by mutableStateOf(state(saving = false, finished = false, ok = 0, failed = 0, processed = 0))
        var jobs by mutableStateOf(listOf<JobState>(JobState.Ready, JobState.Ready, JobState.Ready))
        var format by mutableStateOf(ImageFormat.JPEG)
        var quality by mutableStateOf(80)
        var modal = false
        val formats = mutableListOf<ImageFormat>()
        val qualities = mutableListOf<Int>()
        var opens = 0
        var exports = 0
        var cancels = 0
        var retries = 0
        var shares = 0
        var views = 0
        var chooses = 0
        var backEnabled = false
        var onBack: () -> Unit = {}

        fun run(processed: Int, jobs: List<JobState>) {
            recovery = state(saving = true, finished = false, ok = jobs.count { it is JobState.Success }, failed = 0, processed = processed)
            this.jobs = jobs
        }

        fun finish(jobs: List<JobState>, cancelled: Boolean = false) {
            val ok = jobs.count { it is JobState.Success }
            val failed = jobs.count { it is JobState.Failure && (it.result.code != ExportErrorCodes.CANCELLED) }
            recovery = state(saving = false, finished = true, ok = ok, failed = failed, processed = if (cancelled) ok + failed else 3)
            this.jobs = jobs
        }

        companion object {
            fun state(saving: Boolean, finished: Boolean, ok: Int, failed: Int, processed: Int): ExportRecoveryUiState =
                ExportRecoveryUi.fromJob(saving, finished, ok, failed, processed, totalCount = 3)
        }
    }

    private fun failure(code: String) = JobState.Failure(Result.failure<MediaRef>(code = code))
    private val done = JobState.Success(Result.success(MediaRef("/out/x.jpg")))

    private fun binding(host: Host) = EditorExportBinding(
        open = host.open,
        running = host.recovery.isExporting,
        onDismiss = { if (!host.recovery.isExporting) host.open = false },
        onCancel = { host.cancels++ },
    ) {
        val infos = photos.mapIndexed { i, p -> ImageInfo(p.uri, p.width, p.height, jobState = host.jobs[i]) }
        EditorExportPanel(
            recovery = host.recovery,
            items = editorExportItems(infos, running = host.recovery.isExporting, finished = host.recovery.isFinished),
            format = host.format,
            quality = host.quality,
            destination = host.destination,
            onFormatChange = { host.formats += it; host.format = it },
            onQualityChange = { host.qualities += it; host.quality = it },
            onExport = { host.exports++ },
            onCancel = { host.cancels++ },
            onRetryFailed = { host.retries++ },
            share = if (host.destination is EditorExportDestination.Folder) null else EditorExportAction(host.recovery.hasAnySuccess) { host.shares++ },
            view = if (host.destination == EditorExportDestination.Photos) null else EditorExportAction(host.recovery.hasAnySuccess) { host.views++ },
            thumbnail = { Box(Modifier.fillMaxSize().background(Color.Gray)) },
        )
    }

    @Composable
    private fun Content(host: Host, theme: KitTheme, motion: MotionPolicy, layoutDirection: LayoutDirection) {
        KitTestHost(theme, host.size, motion, layoutDirection) {
            EditorScreen(
                imageList = photos,
                waterMark = WaterMark.default,
                selectedImage = photos.first(),
                templates = emptyList(),
                icons = EditorUiIcons(
                    back = SharedProductDrawables.backPainter(),
                    addMoreImages = SharedProductDrawables.pickerImagePainter(),
                    save = SharedProductDrawables.savePainter(),
                    about = SharedProductDrawables.aboutPainter(),
                    templateList = SharedProductDrawables.templateListPainter(),
                ),
                preview = { modifier -> Box(modifier.background(Color.White)) },
                thumbnail = { _, _, modifier -> Box(modifier) },
                optionItem = { _, _ -> },
                colorOption = { _, _, _ -> },
                iconOption = { _, _, _ -> },
                onBack = {},
                onAddMoreImages = {},
                onShowSaveDialog = { host.opens++; host.open = true },
                onGoAboutScreen = null,
                onImageSelected = {},
                onConfigChange = {},
                onUseTemplate = {},
                onAddTemplate = {},
                onUpdateTemplate = {},
                onDeleteTemplate = {},
                layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
                overlayBackHandler = { enabled, onBack ->
                    host.backEnabled = enabled
                    host.onBack = onBack
                },
                legacyEditor = false,
                onModalLayerChange = { host.modal = it },
                export = binding(host),
            )
        }
    }

    private fun runExport(
        size: DpSize,
        destination: EditorExportDestination,
        theme: KitTheme = if (size.width >= 800.dp) KitTheme.DarkPointer else KitTheme.DarkTouch,
        motion: MotionPolicy = MotionPolicy.Off,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
        val host = Host(size, destination)
        setContent { Content(host, theme, motion, layoutDirection) }
        waitForIdle()
        block(host)
    }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)

    private fun ComposeUiTest.openExport() {
        node("sharedComposeSaveButton").performClick()
        waitForIdle()
        node(EditorExportTags.Content).assertExists()
    }

    /** A node whose text or description holds [text] (pixel sizes use no-break spaces: compared as spaces). */
    private fun ComposeUiTest.rowSaying(text: String) = onNode(
        SemanticsMatcher("row saying $text") { node ->
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            said.any { it.replace('\u00A0', ' ').contains(text) }
        },
        useUnmergedTree = true,
    )

    /** Esc on [tag], focused first (the Sheet is a layer of its own: the editor keeps a focused node too). */
    private fun ComposeUiTest.esc(tag: String) {
        node(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        node(tag).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
    }

    private val phone = DpSize(390.dp, 844.dp)
    private val desktop = DpSize(1280.dp, 800.dp)
    private val folder = EditorExportDestination.Folder("~/Pictures") {}

    /** Format and quality write what the old sheet wrote: the format on a choice, quality at each step; PNG disables quality. */
    @Test
    fun sheet_controlsWriteTheOldValues() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        assertEquals(1, host.opens)
        assertTrue(host.modal, "the open Sheet is a layer for the window's key gate")
        node(EditorExportTags.format(ImageFormat.PNG)).performClick()
        waitForIdle()
        assertEquals(listOf(ImageFormat.PNG), host.formats)
        val slider = onNode(
            hasAnyAncestor(hasTestTag(EditorExportTags.Quality)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true,
        )
        slider.assertIsNotEnabled()
        node(EditorExportTags.format(ImageFormat.JPEG)).performClick()
        waitForIdle()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        waitForIdle()
        assertEquals(listOf(ImageFormat.PNG, ImageFormat.JPEG), host.formats)
        assertEquals(listOf(60), host.qualities)
        node(EditorExportTags.Destination).assertExists()
        node(EditorExportTags.Primary).performClick()
        assertEquals(1, host.exports)
    }

    /** The list: waiting rows read "Waiting to export", the turning one "Exporting", done ones "Exported"; progress counts photos. */
    @Test
    fun sheet_listStatesAndCancelMidRun() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.run(processed = 1, jobs = listOf(done, JobState.Ing, JobState.Ready)) }
        waitForIdle()
        rowSaying("tower-portrait.jpg, 1067 × 1600, Exported").assertExists()
        rowSaying("fuji-landscape.jpg, 1600 × 1067, Exporting").assertExists()
        rowSaying("ID_scan.png, 1200 × 1200, Waiting to export").assertExists()
        rowSaying("Exporting 1 of 3").assertExists()
        // Locked: no close, no back, no Esc; only Cancel export.
        node(EditorExportTags.Close).assertIsNotEnabled()
        node(EditorExportTags.Primary).assertDoesNotExist()
        node(EditorExportTags.Cancel).performClick()
        assertEquals(1, host.cancels)
        runOnIdle { host.finish(listOf(done, failure(ExportErrorCodes.CANCELLED), JobState.Ready), cancelled = true) }
        waitForIdle()
        assertEquals(EditorExportStage.Cancelled, editorExportStage(host.recovery))
        // The heading, and the probe the agent scripts read, say the outcome.
        node(EditorExportTags.OutcomeDetail).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Export cancelled (1 of 3 saved)")))
        // Cancelled and never-reached photos have no mark.
        rowSaying("fuji-landscape.jpg, 1600 × 1067").assertExists()
        node(EditorExportTags.RetryFailed).performClick()
        assertEquals(1, host.retries)
    }

    /** A failure shows its reason (never the exception), Retry failed in the summary, then the result actions (Android). */
    @Test
    fun sheet_failureRetryAndAndroidResult() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.finish(listOf(done, done, failure(ExportErrorCodes.SOURCE_DECODE))) }
        waitForIdle()
        rowSaying("Exported 2 of 3 (1 failed)").assertExists()
        rowSaying("ID_scan.png, Could not read the image. Try another photo., Export failed").assertExists()
        node(EditorExportTags.Status).assertExists()
        node(EditorExportTags.RetryFailed).performClick()
        assertEquals(1, host.retries)
        node(EditorExportTags.Primary).performClick()
        node(EditorExportTags.OpenGallery).performClick()
        assertEquals(1, host.shares)
        assertEquals(1, host.views)
        // Unlocked again: back closes the Sheet.
        node(EditorExportTags.Close).assertIsEnabled()
        node(EditorExportTags.Close).performClick()
        waitForIdle()
        node(EditorExportTags.Content).assertDoesNotExist()
        assertTrue(!host.modal)
    }

    /** iOS: Share alone, in the commit slot. */
    @Test
    fun sheet_iosResultIsShareOnly() = runExport(phone, EditorExportDestination.Photos) { host ->
        openExport()
        runOnIdle { host.finish(listOf(done, done, done)) }
        waitForIdle()
        rowSaying("Exported 3 of 3").assertExists()
        node(EditorExportTags.OpenGallery).assertDoesNotExist()
        node(EditorExportTags.RetryFailed).assertDoesNotExist()
        node(EditorExportTags.Primary).performClick()
        assertEquals(1, host.shares)
    }

    /** Esc closes the open Sheet (the top layer) and not the editor; while locked it does nothing. */
    @Test
    fun sheet_escClosesTheSheetFirst() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.run(processed = 0, jobs = listOf(JobState.Ing, JobState.Ready, JobState.Ready)) }
        waitForIdle()
        esc(EditorExportTags.Cancel)
        node(EditorExportTags.Content).assertExists()
        runOnIdle { host.finish(listOf(done, done, done)) }
        waitForIdle()
        esc(EditorExportTags.Primary)
        node(EditorExportTags.Content).assertDoesNotExist()
        assertTrue(!host.open)
    }

    /**
     * ADR-0026-A6 on a Pointer window: Export takes the inspector over (no sheet), the toolbar's Export
     * shows pressed and toggles it, the folder row chooses a folder; while running ‹ is disabled, back
     * does nothing and Esc cancels; the page is a layer for the window's key gate.
     */
    @Test
    fun page_takesTheInspectorOver() {
        var chooses = 0
        runExport(desktop, EditorExportDestination.Folder("~/Pictures") { chooses++ }) { host ->
            openExport()
            node(EditorTestTags.inspectorPage("export")).assertExists()
            assertTrue(host.modal)
            node(EditorExportTags.ChooseFolder).performClick()
            assertEquals(1, chooses)
            rowSaying("Destination: ~/Pictures").assertExists()
            node(EditorExportTags.format(ImageFormat.PNG)).performClick()
            waitForIdle()
            assertEquals(listOf(ImageFormat.PNG), host.formats)
            node(EditorExportTags.Primary).performClick()
            assertEquals(1, host.exports)
            runOnIdle { host.run(processed = 1, jobs = listOf(done, JobState.Ing, JobState.Ready)) }
            waitForIdle()
            node(EditorTestTags.InspectorPageBack).assertIsNotEnabled()
            node(EditorExportTags.ChooseFolder).assertIsNotEnabled()
            runOnIdle { host.onBack() }
            waitForIdle()
            node(EditorTestTags.inspectorPage("export")).assertExists()
            esc(EditorExportTags.Cancel)
            assertEquals(1, host.cancels, "Esc cancels a running export")
            runOnIdle { host.finish(listOf(done, done, done)) }
            waitForIdle()
            // Desktop: View in folder in the commit slot, no Share.
            node(EditorExportTags.Primary).performClick()
            assertEquals(1, host.views)
            assertEquals(0, host.shares)
            // The toolbar's Export closes the page again.
            node("sharedComposeSaveButton").performClick()
            waitForIdle()
            node(EditorTestTags.inspectorPage("export")).assertDoesNotExist()
            assertTrue(!host.open && !host.modal)
        }
    }

    /** The page survives the window shrinking to a phone: it becomes the Sheet, still open, still the same export. */
    @Test
    fun morphKeepsTheExportOpen() = runExport(desktop, folder, theme = KitTheme.DarkTouch) { host ->
        openExport()
        runOnIdle { host.size = phone }
        waitForIdle()
        node(EditorTestTags.inspectorPage("export")).assertDoesNotExist()
        node(EditorExportTags.Content).assertExists()
        node(EditorExportTags.Close).assertExists()
    }

    /** Reduced motion: the Sheet does not travel; its panel stands where it ends from the first frame. */
    @Test
    fun reducedMotion_sheetDoesNotTravel() = runExport(phone, EditorExportDestination.Album, motion = MotionPolicy.Reduced) { host ->
        val settled = run {
            openExport()
            node(EditorExportTags.Content).getBoundsInRoot()
        }
        node(EditorExportTags.Close).performClick()
        waitForIdle()
        mainClock.autoAdvance = false
        node("sharedComposeSaveButton").performClick()
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(settled.top, node(EditorExportTags.Content).getBoundsInRoot().top, "no slide under Reduced")
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(host.open)
    }

    /** RTL: the content is the same; the Sheet still opens and the format still writes. */
    @Test
    fun rtl_sheetWorks() = runExport(phone, EditorExportDestination.Album, layoutDirection = LayoutDirection.Rtl) { host ->
        openExport()
        node(EditorExportTags.format(ImageFormat.PNG)).performClick()
        waitForIdle()
        assertEquals(listOf(ImageFormat.PNG), host.formats)
    }

    /** The pure mapping of the Session's jobs to rows: running order, failures this run, cancel. */
    @Test
    fun itemStatesFollowTheSession() {
        fun infos(vararg jobs: JobState) = jobs.mapIndexed { i, j -> ImageInfo(MediaRef("/p/$i.jpg"), 10, 10, jobState = j) }
        val decode = failure(ExportErrorCodes.SOURCE_DECODE)
        val running = editorExportItems(infos(done, decode, JobState.Ing, decode), running = true, finished = false)
        assertEquals(
            listOf(EwmExportItemState.Done, EwmExportItemState.Failed, EwmExportItemState.Busy, EwmExportItemState.Waiting),
            running.map { it.state },
        )
        assertEquals(ExportFailureUserKind.SourceDecode, running[1].failure)
        val after = editorExportItems(infos(done, failure(ExportErrorCodes.CANCELLED), JobState.Ready, failure(ExportErrorCodes.SAVE_OOM)), running = false, finished = true)
        assertEquals(
            listOf(EwmExportItemState.Done, EwmExportItemState.Idle, EwmExportItemState.Idle, EwmExportItemState.Failed),
            after.map { it.state },
        )
        assertEquals(ExportFailureUserKind.OutOfMemory, after[3].failure)
        val before = editorExportItems(infos(JobState.Ready), running = false, finished = false)
        assertEquals(EwmExportItemState.Idle, before.single().state)
        assertEquals("0" to ".jpg", before.single().stem to before.single().extension)
    }
}
