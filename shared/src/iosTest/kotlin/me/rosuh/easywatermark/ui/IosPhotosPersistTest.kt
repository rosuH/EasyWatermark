@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package me.rosuh.easywatermark.ui

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D4 P1–P4: Photos persistence is awaited; saved count only after fake Photos success.
 * Pure Kotlin helper — no real Photos UI.
 */
class IosPhotosPersistTest {

    private fun successItem(path: String): ImageInfo {
        val info = ImageInfo(MediaRef(path))
        val result = Result.success(MediaRef(path))
        info.result = result
        info.jobState = JobState.Success(result)
        return info
    }

    private fun readyItem(path: String): ImageInfo = ImageInfo(MediaRef(path))

    /** P1 — Fake Photos fails → persistedCount 0 despite Session Success. */
    @Test
    fun p1_photosFail_afterRenderSuccess_persistedZero() = runBlocking {
        val path = "/tmp/d4-p1.png"
        val items = listOf(successItem(path))
        val edge = IosPhotosSaveEdge { _, onComplete -> onComplete(false, "denied") }
        val result = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { byteArrayOf(1, 2, 3) },
            photosSave = edge,
        )
        assertEquals(1, result.renderSuccessCount)
        assertEquals(0, result.persistedCount)
        assertEquals(1, result.photosFailureMessages.size)
        assertTrue(items[0].jobState is JobState.Success, "Photos fail must not rewrite Session Success")
    }

    /** P2 — Fake Photos succeeds → persisted matches render successes. */
    @Test
    fun p2_photosSuccess_persistedMatchesRenderSuccess() = runBlocking {
        val items = listOf(
            successItem("/tmp/d4-p2-a.png"),
            successItem("/tmp/d4-p2-b.png"),
        )
        var calls = 0
        val edge = IosPhotosSaveEdge { _, onComplete ->
            calls++
            onComplete(true, null)
        }
        val result = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { byteArrayOf(9) },
            photosSave = edge,
        )
        assertEquals(2, result.renderSuccessCount)
        assertEquals(2, result.persistedCount)
        assertEquals(2, calls)
        assertTrue(result.photosFailureMessages.isEmpty())
    }

    /**
     * P3 — First Photos OK, second fails → partial count 1; first stays Success.
     */
    @Test
    fun p3_partialPhotosFailure_preservesEarlierSuccessCount() = runBlocking {
        val a = successItem("/tmp/d4-p3-a.png")
        val b = successItem("/tmp/d4-p3-b.png")
        val items = listOf(a, b)
        var call = 0
        val edge = IosPhotosSaveEdge { _, onComplete ->
            call++
            if (call == 1) onComplete(true, null) else onComplete(false, "write failed")
        }
        val result = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { byteArrayOf(7) },
            photosSave = edge,
        )
        assertEquals(2, result.renderSuccessCount)
        assertEquals(1, result.persistedCount)
        assertEquals(1, result.photosFailureMessages.size)
        assertTrue(a.jobState is JobState.Success)
        assertTrue(b.jobState is JobState.Success)
        val status = photosPersistStatusLine(batchSize = 2, result = result)
        assertTrue(status.contains("Saved 1/2"), status)
        assertTrue(status.contains("Photos failed") || status.contains("failed"), status)
    }

    /**
     * P4 — Production loop helper never counts without await: missing bytes and Ready items
     * do not inflate persistedCount; only post-await success does.
     */
    @Test
    fun p4_onlyAwaitSuccessIncrements_andReadySkipped() = runBlocking {
        val ok = successItem("/tmp/d4-p4-ok.png")
        val missingBytes = successItem("/tmp/d4-p4-missing.png")
        val notRendered = readyItem("/tmp/d4-p4-ready.png")
        val items = listOf(ok, missingBytes, notRendered)
        var photosCalls = 0
        val edge = IosPhotosSaveEdge { _, onComplete ->
            photosCalls++
            onComplete(true, null)
        }
        val result = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { path ->
                if (path.contains("missing")) null else byteArrayOf(1)
            },
            photosSave = edge,
        )
        // Two Success items, one load fails before Photos, one Ready skipped.
        assertEquals(2, result.renderSuccessCount)
        assertEquals(1, result.persistedCount)
        assertEquals(1, photosCalls)
        assertEquals(1, result.photosFailureMessages.size)
    }

    @Test
    fun retryPhotosFailure_skipsPreviouslySaved_andAccumulatesSuccess() = runBlocking {
        val a = "/tmp/retry-a.png"
        val b = "/tmp/retry-b.png"
        val items = listOf(successItem(a), successItem(b))
        val first = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { if (it == a) byteArrayOf(1) else byteArrayOf(2) },
            photosSave = IosPhotosSaveEdge { bytes, complete ->
                complete(bytes[0] == 1.toByte(), "write failed")
            },
        )
        assertEquals(1, first.persistedCount)
        assertEquals(setOf(a), first.persistedPaths)
        assertEquals(1, first.photosFailureMessages.size)
        val retried = mutableListOf<String>()
        val second = persistRenderSuccessesToPhotos(
            images = items,
            loadBytes = { retried += it; byteArrayOf(2) },
            photosSave = IosPhotosSaveEdge { _, complete -> complete(true, null) },
            alreadyPersistedPaths = first.persistedPaths,
        )
        assertEquals(listOf(b), retried)
        assertEquals(2, second.persistedCount)
        assertEquals(setOf(a, b), second.persistedPaths)
        assertTrue(second.photosFailureMessages.isEmpty())
    }

    @Test
    fun cancelDuringPhotosSave_awaitsSubmittedWrite_andStopsBeforeNext() = runBlocking {
        val items = listOf(successItem("/tmp/cancel-a.png"), successItem("/tmp/cancel-b.png"))
        var cancelRequested = false
        var calls = 0
        var complete: ((Boolean, String?) -> Unit)? = null
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            persistRenderSuccessesToPhotos(
                images = items,
                loadBytes = { byteArrayOf(1) },
                photosSave = IosPhotosSaveEdge { _, onComplete ->
                    calls++
                    complete = onComplete
                },
                shouldStop = { cancelRequested },
            )
        }
        assertEquals(1, calls)
        cancelRequested = true
        assertFalse(pending.isCompleted, "Submitted Photos save must still be awaited")
        complete!!(true, null)
        val result = pending.await()
        assertEquals(2, result.renderSuccessCount)
        assertEquals(1, result.persistedCount)
        assertEquals(1, calls, "Cancellation must prevent the next Photos submission")
        assertTrue(result.photosFailureMessages.isEmpty())
    }

    /** iPad: the mark moves beside the export page while Photos takes the first file; the rest is saved too. */
    @Test
    fun watermarkChangedBetweenTwoSaves_savesEveryPhoto() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val id = NSUUID().UUIDString()
        val watermarks = WaterMarkRepository(
            createWaterMarkDataStore(name = "photos_persist_wm_$id"),
            defaultTextProvider = { "first" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val session = WatermarkSessionViewModel(
            waterMarkRepo = watermarks,
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(name = "photos_persist_uc_$id")),
            exportPipeline = ExportPipelinePort { info, _, _ ->
                ExportOutcome.success(
                    ExportedMedia(MediaRef("${info.uri.value}.out"), 8, 6, ImageFormat.JPEG, byteCount = 1L),
                )
            },
        )
        val store = ViewModelStore().also { it.put(id, session) }
        suspend fun awaitText(text: String) = withTimeout(5_000) {
            session.launchScreenUiStateFlow.first { it.waterMark.text == text }
        }
        try {
            awaitText("first")
            session.dispatchAndAwait(AppIntent.EnterEditor(selected = List(3) { ImageInfo(MediaRef("/p/$it")) }))
            val images = session.launchScreenUiStateFlow.value.selectedImageList
            session.exportAndAwait(images)
            val saved = mutableListOf<String>()
            val firstSave = CompletableDeferred<() -> Unit>()
            val persisting = async {
                persistRenderSuccessesToPhotos(
                    images = images,
                    loadBytes = { it.encodeToByteArray() },
                    photosSave = IosPhotosSaveEdge { bytes, complete ->
                        saved += bytes.decodeToString()
                        if (saved.size == 1) firstSave.complete { complete(true, null) } else complete(true, null)
                    },
                )
            }
            val finishFirstSave = firstSave.await()
            session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.Text("second")))
            awaitText("second")
            finishFirstSave()

            assertEquals(3, persisting.await().persistedCount)
            assertEquals(List(3) { "/p/$it.out" }, saved)
            assertTrue(images.all { it.jobState is JobState.Success }, "the rows still show what was saved")
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    /** Retry as the watermark changed: the photo was drawn again, so its old save neither skips nor counts. */
    @Test
    fun retryAfterANewRender_ignoresTheOldSave() = runBlocking {
        val result = persistRenderSuccessesToPhotos(
            images = listOf(successItem("/tmp/new.png")),
            loadBytes = { byteArrayOf(1) },
            photosSave = IosPhotosSaveEdge { _, complete -> complete(false, "write failed") },
            alreadyPersistedPaths = setOf("/tmp/old.png"),
        )
        assertEquals(0, result.persistedCount)
        assertEquals(1, result.photosFailureMessages.size)
    }

    /** The permission reason only for the photo the edge refused for want of access; any other failure is the storage one. */
    @Test
    fun accessDenied_isThePermissionReason_otherFailuresAreStorage() = runBlocking {
        val denied = "/tmp/reason-denied.png"
        val failed = "/tmp/reason-failed.png"
        val missing = "/tmp/reason-missing.png"
        val result = persistRenderSuccessesToPhotos(
            images = listOf(successItem(denied), successItem(failed), successItem(missing)),
            loadBytes = { path -> if (path == missing) null else path.encodeToByteArray() },
            photosSave = IosPhotosSaveEdge { bytes, complete ->
                if (bytes.decodeToString() == denied) {
                    complete(false, IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE)
                } else {
                    complete(false, "The operation couldn't be completed.")
                }
            },
        )
        assertEquals(setOf(denied), result.accessDeniedPaths)
        assertEquals(me.rosuh.easywatermark.session.ExportErrorCodes.PERMISSION, photosPersistFailureCode(denied, result))
        assertEquals(me.rosuh.easywatermark.session.ExportErrorCodes.PERSISTENCE, photosPersistFailureCode(failed, result))
        assertEquals(me.rosuh.easywatermark.session.ExportErrorCodes.PERSISTENCE, photosPersistFailureCode(missing, result))
    }

}
