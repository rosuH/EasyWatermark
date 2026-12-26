package me.rosuh.easywatermark.ui.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.session.ExportPlacement
import me.rosuh.easywatermark.session.ExportRun
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.save.ExportRecoveryUiState

/** ADR-0050: when the export shows a share-without-saving run, and when it shows the before-export moment. */
class EditorExportShareOnlyTest {
    private val refs = listOf(MediaRef("content://a/1"), MediaRef("content://a/2"))

    private fun items() = refs.map {
        EditorExportItem(it.value, it, stem = null, extension = "", widthPx = 0, heightPx = 0, state = EwmExportItemState.Idle)
    }

    private fun runOn(photos: List<MediaRef>, waterMark: WaterMark = WaterMark.default) =
        ExportRun(waterMark, photos.map { ImageInfo(it) }.associate { it.uri to ExportPlacement(it.offsetX, it.offsetY) })

    private fun panel(recovery: ExportRecoveryUiState, shareOnly: Boolean, run: ExportRun? = runOn(refs)) = EditorExportPanel(
        recovery = recovery,
        items = items(),
        format = ImageFormat.JPEG,
        quality = 80,
        destination = EditorExportDestination.Album,
        onFormatChange = {},
        onQualityChange = {},
        onExport = {},
        onCancel = {},
        onRetryFailed = {},
        resultApplies = editorExportResultApplies(run, WaterMark.default, refs.map { ImageInfo(it) }),
        shareWithoutSaving = EditorExportAction(true) {},
        shareOnly = shareOnly,
        saveCopy = EditorExportAction(true) {},
    )

    private val ready = ExportRecoveryUi.fromJob(false, false, 0, 0, 0, 2)
    private val running = ExportRecoveryUi.fromJob(true, false, 1, 0, 1, 2)
    private val done = ExportRecoveryUi.fromJob(false, true, 2, 0, 2, 2)
    private val partial = ExportRecoveryUi.fromJob(false, true, 1, 1, 2, 2)
    private val cancelled = ExportRecoveryUi.fromJob(false, true, 1, 0, 1, 2)

    @Test
    fun stageRule() {
        EditorExportStage.entries.forEach { stage ->
            assertFalse(editorExportShowsShareOnly(false, stage), "gallery run at $stage")
            assertEquals(stage != EditorExportStage.Ready, editorExportShowsShareOnly(true, stage), "share run at $stage")
        }
    }

    @Test
    fun shareRun_showsFromTheRunOn() {
        assertFalse(panel(ready, shareOnly = true).showsShareOnly, "before the export: Export and Share, gallery destination")
        assertTrue(panel(running, shareOnly = true).showsShareOnly)
        assertTrue(panel(done, shareOnly = true).showsShareOnly)
        assertTrue(panel(partial, shareOnly = true).showsShareOnly)
        assertTrue(panel(cancelled, shareOnly = true).showsShareOnly)
        assertEquals(EditorExportStage.Cancelled, panel(cancelled, shareOnly = true).stage)
    }

    @Test
    fun galleryRun_neverShowsShareOnly() {
        listOf(ready, running, done, partial, cancelled).forEach {
            assertFalse(panel(it, shareOnly = false).showsShareOnly)
        }
    }

    @Test
    fun shareResultOfAnotherBatch_showsTheBeforeExportMoment() {
        val other = panel(done, shareOnly = true, run = runOn(listOf(MediaRef("content://b/9"))))
        assertEquals(EditorExportStage.Ready, other.stage)
        assertFalse(other.showsShareOnly)
    }

    /** The shared pictures have the old watermark: Export and Share are offered again, not Save to gallery. */
    @Test
    fun shareResultOfAnotherWatermark_showsTheBeforeExportMoment() {
        val drawn = runOn(refs, WaterMark.default.copy(degree = WaterMark.default.degree + 10f))
        val stale = panel(done, shareOnly = true, run = drawn)
        assertEquals(EditorExportStage.Ready, stale.stage)
        assertFalse(stale.showsShareOnly)
        assertTrue(panel(running, shareOnly = true, run = drawn).showsShareOnly, "a running share run shows as it runs")
    }
}
