@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.export

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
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
import me.rosuh.easywatermark.session.ExportPlacement
import me.rosuh.easywatermark.session.ExportRun
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.export.EditorExportAction
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.export.EditorExportStage
import me.rosuh.easywatermark.ui.export.EditorExportTags
import me.rosuh.easywatermark.ui.export.editorExportItems
import me.rosuh.easywatermark.ui.export.editorExportResultApplies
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
    private class Host(size: DpSize, val destination: EditorExportDestination, val photos: List<ImageInfoUi>) {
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

        /** ADR-0050: Android's Share beside Export; [shareOnly] marks the job as a share run. */
        var offersShareWithoutSaving = false
        var shareOnly by mutableStateOf(false)
        var shareRuns = 0
        var saveCopies = 0
        var chooses = 0
        var backEnabled = false
        var onBack: () -> Unit = {}

        /** The editor's own ‹ (leaving the editor) and Add images, as the host got them. */
        var leaves = 0
        var adds = 0

        /** Whether the stage takes watermark edits (the preview's interaction), as last composed. */
        var gestures: Boolean? = null

        /** False: Sticker mode with no sticker chosen (the hosts' `hasExportableMark`). */
        var hasMark by mutableStateOf(true)

        /** False: the quality store has not answered yet (the panel keeps showing the old value). */
        var persistQuality = true

        /** False: the format store has not answered yet (the panel keeps showing the old value). */
        var persistFormat = true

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
        val infos = host.photos.mapIndexed { i, p -> ImageInfo(p.uri, p.width, p.height, jobState = host.jobs[i]) }
        EditorExportPanel(
            recovery = host.recovery,
            items = editorExportItems(infos, running = host.recovery.isExporting, finished = host.recovery.isFinished),
            format = host.format,
            quality = host.quality,
            destination = host.destination,
            onFormatChange = { host.formats += it; if (host.persistFormat) host.format = it },
            onQualityChange = { host.qualities += it; if (host.persistQuality) host.quality = it },
            onExport = { host.exports++ },
            onCancel = { host.cancels++ },
            onRetryFailed = { host.retries++ },
            share = if (host.destination is EditorExportDestination.Folder) null else EditorExportAction(host.recovery.hasAnySuccess) { host.shares++ },
            view = if (host.destination == EditorExportDestination.Photos) null else EditorExportAction(host.recovery.hasAnySuccess) { host.views++ },
            thumbnail = { Box(Modifier.fillMaxSize().background(Color.Gray)) },
            hasMark = host.hasMark,
            shareWithoutSaving = if (host.offersShareWithoutSaving) EditorExportAction(true) { host.shareRuns++ } else null,
            shareOnly = host.shareOnly,
            saveCopy = if (host.offersShareWithoutSaving) EditorExportAction(host.recovery.hasAnySuccess) { host.saveCopies++ } else null,
        )
    }

    @Composable
    private fun Content(host: Host, theme: KitTheme, motion: MotionPolicy, layoutDirection: LayoutDirection) {
        KitTestHost(theme, host.size, motion, layoutDirection) {
            EditorScreen(
                imageList = host.photos,
                waterMark = WaterMark.default,
                selectedImage = host.photos.first(),
                templates = emptyList(),
                preview = { modifier ->
                    val interaction = LocalPreviewInteraction.current
                    SideEffect { host.gestures = interaction?.watermarkGestures }
                    Box(modifier.background(Color.White))
                },
                thumbnail = { _, _, modifier -> Box(modifier) },
                onBack = { host.leaves++ },
                onAddMoreImages = { host.adds++ },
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
        photos: List<ImageInfoUi> = this.photos,
        block: ComposeUiTest.(Host) -> Unit,
    ) = runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
        val host = Host(size, destination, photos)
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

    /** A short window (from 600 wide, under 560 high): the rail layout with the tabbed inspector. */
    private val short = DpSize(900.dp, 500.dp)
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

    /**
     * ADR-0050 share without saving (Android): Share sits beside Export before the export; a share
     * run names its destination, a cancelled one says what is ready to share, and its result offers
     * Share and Save to gallery (no View in gallery: nothing is there).
     */
    @Test
    fun sheet_shareWithoutSaving() = runExport(phone, EditorExportDestination.Album) { host ->
        host.offersShareWithoutSaving = true
        openExport()
        node(EditorExportTags.Primary).assertIsEnabled()
        rowSaying("Destination: Gallery").assertExists()
        node(EditorExportTags.ShareWithoutSaving).assertIsEnabled().performClick()
        assertEquals(1, host.shareRuns)
        assertEquals(0, host.exports)
        runOnIdle {
            host.shareOnly = true
            host.run(processed = 1, jobs = listOf(done, JobState.Ing, JobState.Ready))
        }
        waitForIdle()
        rowSaying("Destination: Share only, not saved").assertExists()
        node(EditorExportTags.ShareWithoutSaving).assertDoesNotExist()
        node(EditorExportTags.Cancel).assertExists()
        runOnIdle { host.finish(listOf(done, failure(ExportErrorCodes.CANCELLED), JobState.Ready), cancelled = true) }
        waitForIdle()
        node(EditorExportTags.OutcomeDetail).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Cancelled (1 of 3 ready to share)")),
        )
        node(EditorExportTags.OpenGallery).assertDoesNotExist()
        node(EditorExportTags.Primary).performClick()
        assertEquals(1, host.shares)
        node(EditorExportTags.SaveCopy).assertIsEnabled().performClick()
        assertEquals(1, host.saveCopies)
        assertEquals(0, host.views)
        // A gallery run's result keeps Share and View in gallery.
        runOnIdle { host.shareOnly = false }
        waitForIdle()
        node(EditorExportTags.SaveCopy).assertDoesNotExist()
        node(EditorExportTags.OpenGallery).assertExists()
        rowSaying("Destination: Gallery").assertExists()
    }

    /**
     * Share without saving follows the export's own rules: no sticker blocks Share as it blocks
     * Export, and a share run that rendered nothing offers Retry failed alone.
     */
    @Test
    fun sheet_shareWithoutSaving_withNothingToShare() = runExport(phone, EditorExportDestination.Album) { host ->
        host.offersShareWithoutSaving = true
        openExport()
        runOnIdle { host.hasMark = false }
        waitForIdle()
        node(EditorExportTags.NeedsSticker).assertExists()
        node(EditorExportTags.ShareWithoutSaving).assertIsNotEnabled().performClick()
        assertEquals(0, host.shareRuns)
        runOnIdle {
            host.hasMark = true
            host.shareOnly = true
            host.finish(List(3) { failure(ExportErrorCodes.SOURCE_DECODE) })
        }
        waitForIdle()
        rowSaying("Destination: Share only, not saved").assertExists()
        node(EditorExportTags.Primary).assertDoesNotExist()
        node(EditorExportTags.SaveCopy).assertDoesNotExist()
        node(EditorExportTags.RetryFailed).assertIsEnabled()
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
        // The heading, and the probe the Maestro journeys read, say the outcome.
        node(EditorExportTags.OutcomeDetail).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Export cancelled (1 of 3 saved)")))
        // Cancelled and never-reached photos have no mark.
        rowSaying("fuji-landscape.jpg, 1600 × 1067").assertExists()
        node(EditorExportTags.RetryFailed).performClick()
        assertEquals(1, host.retries)
    }

    /**
     * An iOS batch: working copies named `ewm_src_<UUID>` (the import keeps no original name) and
     * ImageInfo's 1 × 1 start where no header was read yet. Before the export every row reads
     * "Photo N of M", like Android's unnamed `content:` photos; a size shows only once known, never
     * as "1 × 1"; the working-copy name shows nowhere.
     */
    @Test
    fun sheet_iosWorkingCopiesReadPositionAndNoPlaceholderSize() = runExport(
        phone,
        EditorExportDestination.Photos,
        photos = listOf(
            ImageInfoUi(MediaRef("/private/var/mobile/tmp/ewm_src_77F7CFDA-0B90-4F86-B1A2-0123456789AB")),
            ImageInfoUi(MediaRef("/private/var/mobile/tmp/ewm_src_0C1D2E3F-4A5B-6C7D-8E9F-0123456789AB"), width = 4000, height = 6000),
            ImageInfoUi(MediaRef("/private/var/mobile/tmp/ewm_src_FEDCBA98-7654-3210-FEDC-BA9876543210")),
        ),
    ) {
        openExport()
        exportRowSaying("Photo 1 of 3").assertExists()
        exportRowSaying("Photo 2 of 3, 4000 × 6000").assertExists()
        exportRowSaying("Photo 3 of 3").assertExists()
        rowSaying("1 × 1").assertDoesNotExist()
        rowSaying("ewm_src_").assertDoesNotExist()
    }

    /** The iPad / Desktop toolbar: a working copy shows its size only, never its internal name. */
    @Test
    fun page_toolbarHidesWorkingCopyName() = runExport(
        desktop,
        EditorExportDestination.Photos,
        photos = List(3) { ImageInfoUi(MediaRef("/tmp/ewm_src_77F7CFDA-0B90-4F86-B1A2-01234567890$it"), width = 4000, height = 6000) },
    ) {
        rowSaying("4000 × 6000").assertExists()
        rowSaying("ewm_src_").assertDoesNotExist()
    }

    /** A row of the export list whose spoken text is exactly [text] (no-break spaces compared as spaces). */
    private fun ComposeUiTest.exportRowSaying(text: String) = onNode(
        hasAnyAncestor(hasTestTag(EditorExportTags.Content)) and SemanticsMatcher("export row saying $text") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.replace(' ', ' ') == text }
        },
        useUnmergedTree = true,
    )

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

    /**
     * An export that starts or ends moves nothing: the list is as tall before, during and after it
     * (the progress bar has its place all along), so the Sheet's content does not jump.
     */
    @Test
    fun sheet_keepsItsHeightAcrossTheExport() = runExport(phone, EditorExportDestination.Photos) { host ->
        openExport()
        assertListHeightHolds(host)
    }

    /** The same on a Pointer inspector page. */
    @Test
    fun page_keepsItsHeightAcrossTheExport() = runExport(desktop, folder) { host ->
        openExport()
        assertListHeightHolds(host)
    }

    private fun ComposeUiTest.assertListHeightHolds(host: Host) {
        fun frame() = node(EditorExportTags.Counts).getUnclippedBoundsInRoot().let { it.top to it.bottom }
        val ready = frame()
        runOnIdle { host.run(processed = 1, jobs = listOf(done, JobState.Ing, JobState.Ready)) }
        waitForIdle()
        assertEquals(EditorExportStage.Running, editorExportStage(host.recovery))
        assertEquals(ready, frame(), "running")
        runOnIdle { host.finish(listOf(done, done, done)) }
        waitForIdle()
        assertEquals(EditorExportStage.Done, editorExportStage(host.recovery))
        assertEquals(ready, frame(), "done")
    }

    /** Nothing was saved: there is nothing to share or view, so only Retry failed is offered. */
    @Test
    fun sheet_allFailedOffersRetryAlone() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.finish(List(3) { failure(ExportErrorCodes.SOURCE_DECODE) }) }
        waitForIdle()
        assertEquals(EditorExportStage.AllFailed, editorExportStage(host.recovery))
        node(EditorExportTags.Primary).assertDoesNotExist()
        node(EditorExportTags.OpenGallery).assertDoesNotExist()
        node(EditorExportTags.RetryFailed).performClick()
        assertEquals(1, host.retries)
    }

    /** After a cancel nothing need have failed: the button says "Retry"; after a failure "Retry failed". */
    @Test
    fun retryNamesWhatItRedoes() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.finish(listOf(done, failure(ExportErrorCodes.CANCELLED), JobState.Ready), cancelled = true) }
        waitForIdle()
        onNodeWithTag(EditorExportTags.RetryFailed).assert(hasText("Retry"))
        runOnIdle { host.finish(listOf(done, done, failure(ExportErrorCodes.SOURCE_DECODE))) }
        waitForIdle()
        onNodeWithTag(EditorExportTags.RetryFailed).assert(hasText("Retry failed"))
    }

    /** Sticker mode with no sticker: every photo would fail, so Export and Retry wait and the reason shows. */
    @Test
    fun noStickerBlocksTheExportAndSaysWhy() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        node(EditorExportTags.NeedsSticker).assertDoesNotExist()
        runOnIdle { host.hasMark = false }
        waitForIdle()
        node(EditorExportTags.NeedsSticker).assertExists()
        node(EditorExportTags.Primary).assertIsNotEnabled()
        node(EditorExportTags.Primary).performClick()
        assertEquals(0, host.exports)
        runOnIdle { host.finish(listOf(done, done, failure(ExportErrorCodes.SOURCE_DECODE))) }
        waitForIdle()
        node(EditorExportTags.RetryFailed).assertIsNotEnabled()
        runOnIdle { host.hasMark = true }
        waitForIdle()
        node(EditorExportTags.RetryFailed).assertIsEnabled()
    }

    /** A long folder path is cut in its middle: the folder the files go to stays, screen readers hear all of it. */
    @Test
    fun page_longFolderKeepsItsLastSegment() {
        val path = "/Users/someone/Pictures/Client deliveries/Winter campaign/Final"
        runExport(desktop, EditorExportDestination.Folder(path) {}) {
            openExport()
            onNode(
                hasAnyAncestor(hasTestTag(EditorExportTags.Destination)) and SemanticsMatcher("a path cut before its last segment") { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.endsWith("\u2026/Final") } &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(path)
                },
                useUnmergedTree = true,
            ).assertExists()
            rowSaying("Destination: $path").assertExists()
        }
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
     * On a Pointer window: Export takes the inspector over (no sheet), the toolbar's Export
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

    /**
     * 6-R item 1: while the batch exports on an inspector window, the stage takes no watermark edits,
     * Add images and the ‹ that leaves are disabled, and the export page covers the tools; all of it
     * comes back when the export ends.
     */
    @Test
    fun page_runningExportLocksTheBatch() = runExport(desktop, folder) { host ->
        node(EditorTestTags.inspectorGroup(EditorTool.Content)).assertExists()
        assertEquals(true, host.gestures)
        openExport()
        node(EditorTestTags.inspectorGroup(EditorTool.Content)).assertDoesNotExist()
        node(EditorExportTags.Primary).performClick()
        runOnIdle { host.run(processed = 1, jobs = listOf(done, JobState.Ing, JobState.Ready)) }
        waitForIdle()
        assertEquals(false, host.gestures, "no watermark edits on the stage while the batch exports")
        node("sharedComposeAddMoreButton").assertIsNotEnabled()
        node(EditorTestTags.Back).assertIsNotEnabled()
        node("sharedComposeAddMoreButton").performClick()
        node(EditorTestTags.Back).performClick()
        waitForIdle()
        assertEquals(0, host.adds)
        assertEquals(0, host.leaves)
        node(EditorTestTags.inspectorPage("export")).assertExists()
        runOnIdle { host.finish(listOf(done, done, done)) }
        waitForIdle()
        assertEquals(true, host.gestures)
        node("sharedComposeAddMoreButton").assertIsEnabled()
        node(EditorTestTags.Back).assertIsEnabled()
    }

    /** 6-R item 1, phone: the locked Sheet is modal, so a touch on the editor under it reaches nothing. */
    @Test
    fun sheet_runningExportCoversTheEditor() = runExport(phone, EditorExportDestination.Album) { host ->
        openExport()
        runOnIdle { host.run(processed = 0, jobs = listOf(JobState.Ing, JobState.Ready, JobState.Ready)) }
        waitForIdle()
        node("sharedComposeAddMoreButton").performClick()
        waitForIdle()
        assertEquals(0, host.adds, "the Sheet's scrim takes the touch")
        node(EditorExportTags.Content).assertExists()
    }

    /**
     * 6-R item 2: the toolbar's ‹ takes the export-first path of system Back and Esc: an idle export
     * page closes (the editor stays), then ‹ leaves the editor.
     */
    @Test
    fun page_toolbarBackClosesAnIdleExportFirst() = runExport(desktop, folder) { host ->
        openExport()
        node(EditorTestTags.Back).performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage("export")).assertDoesNotExist()
        assertTrue(!host.open)
        assertEquals(0, host.leaves)
        node(EditorTestTags.Back).performClick()
        assertEquals(1, host.leaves)
    }

    /** 6-R items 1 and 2 on the rail layout: its ‹ and add cell wait for a running export; an idle page closes first. */
    @Test
    fun rail_backAndAddFollowTheExport() = runExport(short, EditorExportDestination.Photos, theme = KitTheme.DarkTouch) { host ->
        node(EditorTestTags.RailLayout).assertExists()
        openExport()
        node(EditorExportTags.Primary).performClick()
        runOnIdle { host.run(processed = 0, jobs = listOf(JobState.Ing, JobState.Ready, JobState.Ready)) }
        waitForIdle()
        node(EditorTestTags.Back).assertIsNotEnabled()
        node("sharedComposeAddMoreButton").assertIsNotEnabled()
        node(EditorTestTags.Back).performClick()
        node("sharedComposeAddMoreButton").performClick()
        assertEquals(0, host.leaves)
        assertEquals(0, host.adds)
        runOnIdle { host.finish(listOf(done, done, done)) }
        waitForIdle()
        node(EditorTestTags.Back).performClick()
        waitForIdle()
        node(EditorTestTags.inspectorPage("export")).assertDoesNotExist()
        assertEquals(0, host.leaves)
        node(EditorTestTags.Back).performClick()
        assertEquals(1, host.leaves)
    }

    /**
     * 6-R item 4: a drag 80 → 60 → 80 that ends before the store has answered (the panel still says
     * 80) writes the final 80 too.
     */
    @Test
    fun quality_lastStepIsWrittenBeforeTheStoreAnswers() = runExport(phone, EditorExportDestination.Album) { host ->
        host.persistQuality = false
        openExport()
        val slider = onNode(
            hasAnyAncestor(hasTestTag(EditorExportTags.Quality)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true,
        )
        // 20…100 across the track: 80 (the thumb) at three quarters, 60 at the middle. One drag.
        slider.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            moveTo(Offset(width * 0.5f, centerY))
            moveTo(Offset(width * 0.75f, centerY))
            up()
        }
        waitForIdle()
        assertEquals(listOf(60, 80), host.qualities)
    }

    /**
     * Phase 7: JPEG → PNG → JPEG before the store has answered PNG (the panel still says JPEG) writes
     * the final JPEG too; choosing the format already stored and asked for writes nothing.
     */
    @Test
    fun format_lastChoiceIsWrittenBeforeTheStoreAnswers() = runExport(phone, EditorExportDestination.Album) { host ->
        host.persistFormat = false
        openExport()
        node(EditorExportTags.format(ImageFormat.PNG)).performClick()
        waitForIdle()
        node(EditorExportTags.format(ImageFormat.JPEG)).performClick()
        waitForIdle()
        assertEquals(listOf(ImageFormat.PNG, ImageFormat.JPEG), host.formats)
        node(EditorExportTags.format(ImageFormat.JPEG)).performClick()
        waitForIdle()
        assertEquals(listOf(ImageFormat.PNG, ImageFormat.JPEG), host.formats)
    }

    /**
     * 6-R item 6 (Desktop): Export activated from the keyboard leaves with its moment; focus goes to
     * Cancel export, so Esc still reaches the page and cancels the run.
     */
    @Test
    fun page_keyboardExportKeepsFocusForEsc() = runExport(desktop, folder) { host ->
        openExport()
        node(EditorExportTags.Primary).performSemanticsAction(SemanticsActions.RequestFocus)
        node(EditorExportTags.Primary).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, host.exports)
        runOnIdle { host.run(processed = 0, jobs = listOf(JobState.Ing, JobState.Ready, JobState.Ready)) }
        waitForIdle()
        node(EditorExportTags.Cancel).assertIsFocused()
        node(EditorExportTags.Cancel).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(1, host.cancels, "Esc cancels the run")
    }

    /**
     * 6-R item 5: a finished result shows only while the batch is what the job drew: the same photos,
     * watermark and placements. Otherwise the export is at its before-export moment (the job is left
     * as it is). Without a record, as before.
     */
    @Test
    fun resultShowsForWhatTheJobDrew() {
        val three = (0..2).map { ImageInfo(MediaRef("/p/$it.jpg"), 10, 10, jobState = done) }
        val four = three + ImageInfo(MediaRef("/p/3.jpg"), 10, 10, jobState = done)
        val mark = WaterMark.default
        fun runOf(batch: List<ImageInfo>) =
            ExportRun(mark, batch.associate { it.uri to ExportPlacement(it.offsetX, it.offsetY) })
        fun panel(batch: List<ImageInfo>, run: ExportRun?, saving: Boolean = false, now: WaterMark = mark) = EditorExportPanel(
            recovery = ExportRecoveryUi.fromJob(saving, !saving, 3, 0, 3, totalCount = 3),
            items = editorExportItems(batch, running = saving, finished = !saving),
            format = ImageFormat.JPEG,
            quality = 80,
            destination = EditorExportDestination.Album,
            onFormatChange = {},
            onQualityChange = {},
            onExport = {},
            onCancel = {},
            onRetryFailed = {},
            resultApplies = editorExportResultApplies(run, now, batch),
        )
        val run = runOf(three)
        assertEquals(EditorExportStage.Done, panel(three, run).stage)
        // The export loop writes size and state into the photos: still the same placements.
        assertEquals(EditorExportStage.Done, panel(three.map { it.copy(width = 99, jobState = JobState.Ready) }, run, now = mark.copy()).stage)
        val grown = panel(four, run)
        assertEquals(EditorExportStage.Ready, grown.stage)
        assertTrue(grown.items.all { it.state == EwmExportItemState.Idle && it.failure == null })
        assertEquals(EditorExportStage.Ready, panel(three.drop(1), run).stage)
        val moved = listOf(three[0].copy(offsetX = 0.2f)) + three.drop(1)
        assertEquals(EditorExportStage.Ready, panel(moved, run).stage)
        assertTrue(panel(moved, run).items.all { it.state == EwmExportItemState.Idle })
        assertEquals(EditorExportStage.Ready, panel(three, run, now = mark.copy(degree = 10f)).stage)
        assertEquals(EditorExportStage.Done, panel(four, null).stage)
        assertEquals(EditorExportStage.Running, panel(four, run, saving = true).stage)
        assertEquals(EditorExportStage.Running, panel(moved, run, saving = true, now = mark.copy(degree = 10f)).stage)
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
