package me.rosuh.easywatermark.session

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.ui.export.editorExportResultApplies

/**
 * A finished export applies to what its job drew ([WatermarkSessionViewModel.exportRun]): after a
 * change to the watermark or a photo's placement the next export writes every photo again, and with
 * no change the result stays and Retry keeps what succeeded.
 */
class ExportRunSessionTest {

    /** What each export call drew: photo, text, horizontal offset. The [holdAt]th call waits for [gate]. */
    private class Port(private val holdAt: Int = -1, private val failAt: Int = -1) : ExportPipelinePort {
        val drawn = CopyOnWriteArrayList<Triple<MediaRef, String, Float>>()
        val gate = CompletableDeferred<Unit>()

        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome {
            val call = drawn.size
            drawn += Triple(imageInfo.uri, config.text, imageInfo.offsetX)
            if (call == holdAt) gate.await()
            if (call == failAt) return ExportOutcome.failure(ExportFailure.Encode(message = "no"))
            return ExportOutcome.success(
                ExportedMedia(MediaRef("/out/$call.jpg"), width = 80, height = 60, format = ImageFormat.JPEG, byteCount = 1L),
            )
        }
    }

    private class Fixture(val dir: File, port: Port) {
        val repo = WaterMarkRepository(
            dataStore = createWaterMarkDataStore(File(dir, "wm")),
            defaultTextProvider = { "first" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val session = WatermarkSessionViewModel(
            waterMarkRepo = repo,
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(File(dir, "user"))),
            exportPipeline = port,
        )
        val images get() = session.launchScreenUiStateFlow.value.selectedImageList

        suspend fun applies() = editorExportResultApplies(session.exportRun.value, repo.currentConfig(), images)

        /** Waits until the Session has taken in the stored watermark [text]. */
        suspend fun awaitText(text: String) = withTimeout(5_000) {
            while (session.launchScreenUiStateFlow.value.waterMark.text != text) delay(5)
        }
    }

    private val dirs = mutableListOf<File>()

    private suspend fun fixture(port: Port): Fixture {
        val dir = File(System.getProperty("java.io.tmpdir"), "export-run-${System.nanoTime()}").apply { mkdirs() }
        dirs += dir
        return Fixture(dir, port).apply {
            awaitText("first")
            session.dispatchAndAwait(AppIntent.EnterEditor(selected = (0..2).map { ImageInfo(MediaRef("/p/$it.jpg")) }))
        }
    }

    @AfterTest
    fun cleanUp() = dirs.forEach { it.deleteRecursively() }

    @Test
    fun movingTheMark_makesTheResultStale_andExportWritesEveryPhotoAgain() = runBlocking {
        val port = Port()
        val f = fixture(port)
        f.session.exportAndAwait(f.images)
        assertEquals(3, f.session.exportJobState.value.successCount)
        assertTrue(f.applies(), "the loop's own writes to the photos do not make the result stale")

        // One photo's own placement (it is not the current one): the other two did not move.
        f.session.dispatchAndAwait(AppIntent.SelectCurrent(MediaRef("/p/1.jpg")))
        f.session.applyOffset(f.images[0].copy(offsetX = 0.1f))
        assertEquals(listOf(0.1f, 0.5f, 0.5f), f.images.map { it.offsetX })
        assertFalse(f.applies())

        f.session.exportAndAwait(f.images)
        assertEquals(6, port.drawn.size, "every photo again, none skipped as already done")
        assertEquals(f.images.map { it.uri to it.offsetX }, port.drawn.drop(3).map { it.first to it.third })
        assertEquals(3, f.session.exportJobState.value.successCount)
        assertTrue(f.applies())
    }

    @Test
    fun changingTheWatermark_exportsEveryPhotoAgain() = runBlocking {
        val port = Port(holdAt = 3)
        val f = fixture(port)
        f.session.exportAndAwait(f.images)
        val outputs = f.images.map { it.result?.data }
        f.session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.Text("second")))
        f.awaitText("second")
        assertFalse(f.applies())
        // The finished job is left alone: iOS may still be saving its outputs to Photos.
        assertTrue(f.images.all { it.jobState is JobState.Success })
        assertEquals(outputs, f.images.map { it.result?.data })
        assertEquals(3, f.session.exportJobState.value.successCount)

        f.session.requestExport(f.images)
        assertEquals(0, f.session.exportJobState.value.successCount, "no photo starts as already done")
        port.gate.complete(Unit)
        withTimeout(5_000) { while (!f.session.exportJobState.value.isFinished) delay(5) }
        assertEquals(List(3) { "first" } + List(3) { "second" }, port.drawn.map { it.second })
        assertTrue(f.applies())
    }

    /** A commit during the run (or just after the job read its config): the job goes on, its result is stale. */
    @Test
    fun aChangeDuringTheRun_leavesTheJobAlone_thenExportsAgain() = runBlocking {
        coroutineScope {
            val port = Port(holdAt = 1)
            val f = fixture(port)
            val export = async { f.session.exportAndAwait(f.images) }
            withTimeout(5_000) { while (port.drawn.size < 2) delay(5) }
            f.session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.Text("second")))
            f.awaitText("second")
            assertTrue(f.session.exportJobState.value.isSaving, "the running job is not reset")
            port.gate.complete(Unit)
            export.await()

            assertEquals(List(3) { "first" }, port.drawn.map { it.second })
            assertEquals(3, f.session.exportJobState.value.successCount, "no finished photo is forgotten")
            assertFalse(f.applies(), "it drew the old text")
            f.session.exportAndAwait(f.images)
            assertEquals(List(3) { "second" }, port.drawn.drop(3).map { it.second })
            assertTrue(f.applies())
        }
    }

    /** A store write that leaves the watermark as it was: the repository does not pass it on as a change. */
    @Test
    fun anEqualWatermark_keepsTheResult() = runBlocking {
        val f = fixture(Port())
        f.session.exportAndAwait(f.images)
        val emissions = AtomicInteger()
        f.session.beforeWaterMarkSyncLock = { emissions.incrementAndGet() }
        f.repo.updateTextSize(f.repo.currentConfig().textSize)
        f.repo.flush()
        delay(100)
        assertEquals(0, emissions.get())
        assertTrue(f.session.exportJobState.value.isFinished)
        assertTrue(f.images.all { it.jobState is JobState.Success })
        assertTrue(f.applies())
    }

    /**
     * ADR-0050: a run to the other target (Save to gallery after a share run) resets the batch first.
     * The last run still matches, but its outputs went elsewhere, so every photo is written again.
     */
    @Test
    fun aResetBatch_isExportedInFull_thoughTheLastRunMatches() = runBlocking {
        val port = Port()
        val f = fixture(port)
        f.session.exportAndAwait(f.images)
        f.session.resetJobStatus()
        assertTrue(f.applies())
        f.session.exportAndAwait(f.images)
        assertEquals(6, port.drawn.size)
        assertEquals(3, f.session.exportJobState.value.successCount)
        assertTrue(f.applies())
    }

    @Test
    fun retryWithNothingChanged_stillSkipsWhatSucceeded() = runBlocking {
        val port = Port(failAt = 1)
        val f = fixture(port)
        f.session.exportAndAwait(f.images)
        assertEquals(1, f.session.exportJobState.value.failureCount)
        f.session.exportAndAwait(f.images)
        assertEquals(listOf(MediaRef("/p/1.jpg")), port.drawn.drop(3).map { it.first })
        assertEquals(3, f.session.exportJobState.value.successCount)
    }
}
