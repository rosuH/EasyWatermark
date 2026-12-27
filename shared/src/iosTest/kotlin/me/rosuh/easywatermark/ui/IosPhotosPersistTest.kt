@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package me.rosuh.easywatermark.ui

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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

    /** Everything is rendered already, as after an export without a save. */
    private suspend fun persist(
        images: List<ImageInfo>,
        photosSave: IosPhotosSaveEdge,
        fileExists: (String) -> Boolean = { true },
        shouldStop: () -> Boolean = { false },
        alreadyPersistedPaths: Set<String> = emptySet(),
        onPersisted: (Set<String>) -> Unit = {},
    ) = renderAndPersistToPhotos(
        images = images,
        photosSave = photosSave,
        renderTicks = emptyFlow<Unit>(),
        shouldStop = shouldStop,
        alreadyPersistedPaths = alreadyPersistedPaths,
        fileExists = fileExists,
        onPersisted = onPersisted,
        render = {},
    )

    /** Lets the save beside the render take its turn on this thread. */
    private suspend fun settle() = repeat(20) { yield() }

    private fun ImageInfo.succeed() {
        val done = Result.success(uri)
        result = done
        jobState = JobState.Success(done)
    }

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
        val edge = IosPhotosSaveEdge { _, _, onComplete -> onComplete(false, "denied") }
        val result = persist(
            images = items,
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
        val edge = IosPhotosSaveEdge { _, _, onComplete ->
            calls++
            onComplete(true, null)
        }
        val result = persist(
            images = items,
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
        val edge = IosPhotosSaveEdge { _, _, onComplete ->
            call++
            if (call == 1) onComplete(true, null) else onComplete(false, "write failed")
        }
        val result = persist(
            images = items,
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
        val edge = IosPhotosSaveEdge { _, _, onComplete ->
            photosCalls++
            onComplete(true, null)
        }
        val result = persist(
            images = items,
            fileExists = { path -> !path.contains("missing") },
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
        val first = persist(
            images = items,
            photosSave = IosPhotosSaveEdge { path, _, complete ->
                complete(path == a, "write failed")
            },
        )
        assertEquals(1, first.persistedCount)
        assertEquals(setOf(a), first.persistedPaths)
        assertEquals(1, first.photosFailureMessages.size)
        val retried = mutableListOf<String>()
        val second = persist(
            images = items,
            photosSave = IosPhotosSaveEdge { path, _, complete -> retried += path; complete(true, null) },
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
            persist(
                images = items,
                photosSave = IosPhotosSaveEdge { _, _, onComplete ->
                    calls++
                    complete = onComplete
                },
                shouldStop = { cancelRequested },
            )
        }
        settle()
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

    @Test
    fun cancelBeforeTheRender_startsNothing() = runBlocking {
        var rendered = false
        val images = listOf(readyItem("/tmp/early-cancel.png"))
        val result = renderAndPersistToPhotos(
            images = images,
            photosSave = IosPhotosSaveEdge { _, _, _ -> error("nothing to save") },
            renderTicks = emptyFlow<Unit>(),
            shouldStop = { true },
        ) { rendered = true }
        assertFalse(rendered)
        assertEquals(0, result.persistedCount)
        assertTrue(images.single().jobState is JobState.Ready)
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
                persist(
                    images = images,
                    photosSave = IosPhotosSaveEdge { path, _, complete ->
                        saved += path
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
        val result = persist(
            images = listOf(successItem("/tmp/new.png")),
            photosSave = IosPhotosSaveEdge { _, _, complete -> complete(false, "write failed") },
            alreadyPersistedPaths = setOf("/tmp/old.png"),
        )
        assertEquals(0, result.persistedCount)
        assertEquals(1, result.photosFailureMessages.size)
    }

    /** The host's record must not grow with every export, nor forget an output a photo still has. */
    @Test
    fun theRecordOfSavedOutputs_dropsThoseNoPhotoHasAnyMore() = runBlocking {
        val images = listOf(successItem("/tmp/kept.png"), successItem("/tmp/new.png"))
        var record = setOf("/tmp/replaced.png", "/tmp/kept.png")
        val submitted = mutableListOf<String>()
        val edge = IosPhotosSaveEdge { path, _, complete -> submitted += path; complete(true, null) }
        persist(images, edge, alreadyPersistedPaths = record, onPersisted = { record = it })
        assertEquals(setOf("/tmp/kept.png", "/tmp/new.png"), record)

        val retried = persist(images, edge, alreadyPersistedPaths = record, onPersisted = { record = it })
        assertEquals(listOf("/tmp/new.png"), submitted, "nothing is saved twice")
        assertEquals(2, retried.persistedCount)
    }

    /**
     * The run finds a newer watermark and renders again what an earlier one had left: neither the old
     * output that Photos refused nor the one it took is this picture.
     */
    @Test
    fun outputsTheRunRendersAgain_areNeitherSavedNorCounted() = runBlocking {
        val images = listOf(successItem("/tmp/old-refused.png"), successItem("/tmp/old-saved.png"))
        val ticks = MutableStateFlow(0)
        val submitted = mutableListOf<String>()
        val result = renderAndPersistToPhotos(
            images,
            IosPhotosSaveEdge { path, _, complete -> submitted += path; complete(true, null) },
            ticks,
            alreadyPersistedPaths = setOf("/tmp/old-saved.png"),
            fileExists = { true },
        ) {
            ticks.value += 1
            settle()
            assertEquals(emptyList(), submitted, "the run has not decided about the old outputs yet")
            images.forEach { it.jobState = JobState.Ready }
            images.forEachIndexed { index, info ->
                info.jobState = JobState.Ing
                ticks.value += 1
                settle()
                val done = Result.success(MediaRef("/tmp/new-$index.png"))
                info.result = done
                info.jobState = JobState.Success(done)
                ticks.value += 1
                settle()
            }
        }
        assertEquals(listOf("/tmp/new-0.png", "/tmp/new-1.png"), submitted)
        assertEquals(submitted.toSet(), result.persistedPaths)
        assertEquals(2, result.persistedCount)
    }

    /** The permission reason only when the edge refused for want of access; any other failure is the storage one. */
    @Test
    fun accessDenied_isThePermissionReason_otherFailuresAreStorage() = runBlocking {
        val denied = "/tmp/reason-denied.png"
        val failed = "/tmp/reason-failed.png"
        val missing = "/tmp/reason-missing.png"
        val result = persist(
            images = listOf(successItem(missing), successItem(failed), successItem(denied)),
            fileExists = { it != missing },
            photosSave = IosPhotosSaveEdge { path, _, complete ->
                if (path == denied) {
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

    @Test
    fun access_isCheckedOncePerBatch_andARefusalCountsForEveryPhoto() = runBlocking {
        val images = listOf(successItem("/tmp/once-a.png"), successItem("/tmp/once-b.png"), successItem("/tmp/once-c.png"))
        val checks = mutableListOf<Boolean>()
        persist(images, IosPhotosSaveEdge { _, checkAccess, complete -> checks += checkAccess; complete(true, null) })
        assertEquals(listOf(true, false, false), checks)

        checks.clear()
        val refused = persist(
            images,
            IosPhotosSaveEdge { _, checkAccess, complete ->
                checks += checkAccess
                complete(false, IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE)
            },
        )
        assertEquals(listOf(true), checks)
        assertEquals(0, refused.persistedCount)
        assertEquals(images.map { it.uri.value }.toSet(), refused.accessDeniedPaths)
        assertEquals(3, refused.photosFailureMessages.size)
    }

    /** The first photo is in Photos while the second still renders; one save at a time, in batch order. */
    @Test
    fun savesRunBesideTheRender_oneAtATime_inBatchOrder() = runBlocking {
        val images = List(3) { readyItem("/tmp/beside-$it.png") }
        val ticks = MutableStateFlow(0)
        val submitted = mutableListOf<String>()
        var pending: ((Boolean, String?) -> Unit)? = null
        var saving = 0
        val edge = IosPhotosSaveEdge { path, _, complete ->
            submitted += path
            assertEquals(1, ++saving, "two saves at once")
            pending = { ok, message -> saving--; complete(ok, message) }
        }
        val renderNext = Channel<Unit>()
        val batch = async(start = CoroutineStart.UNDISPATCHED) {
            renderAndPersistToPhotos(images, edge, ticks, fileExists = { true }) {
                // Several at once: the second photo ends before the first.
                for (index in listOf(1, 0, 2)) {
                    renderNext.receive()
                    images[index].succeed()
                    ticks.value += 1
                }
            }
        }
        renderNext.send(Unit)
        settle()
        assertEquals(emptyList(), submitted, "a later photo waits for the earlier one")
        renderNext.send(Unit)
        settle()
        assertEquals(listOf(images[0].uri.value), submitted, "saved before the batch is rendered")
        pending!!(true, null)
        settle()
        assertEquals(images.take(2).map { it.uri.value }, submitted)
        pending!!(true, null)
        settle()
        renderNext.send(Unit)
        settle()
        pending!!(true, null)
        assertEquals(images.map { it.uri.value }.toSet(), batch.await().persistedPaths)
        assertEquals(images.map { it.uri.value }, submitted)
    }

    @Test
    fun aFailedRenderDoesNotHoldBackTheOnesAfterIt() = runBlocking {
        val images = List(2) { readyItem("/tmp/skip-$it.png") }
        val ticks = MutableStateFlow(0)
        val submitted = mutableListOf<String>()
        renderAndPersistToPhotos(
            images,
            IosPhotosSaveEdge { path, _, complete -> submitted += path; complete(true, null) },
            ticks,
            fileExists = { true },
        ) {
            images[0].jobState = JobState.Failure(Result.failure<MediaRef>(code = "render"))
            images[1].succeed()
            ticks.value += 1
            settle()
            assertEquals(listOf(images[1].uri.value), submitted)
        }
        assertEquals(1, submitted.size)
    }

    /** What Photos already has must be known to the retry, or it would be saved twice. */
    @Test
    fun aThrowingRenderStillReportsWhatWasSaved() = runBlocking {
        val images = List(2) { readyItem("/tmp/throws-$it.png") }
        val ticks = MutableStateFlow(0)
        var saved = emptySet<String>()
        var pending: ((Boolean, String?) -> Unit)? = null
        val thrown = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                renderAndPersistToPhotos(
                    images,
                    IosPhotosSaveEdge { _, _, complete -> pending = complete },
                    ticks,
                    fileExists = { true },
                    onPersisted = { saved = it },
                ) {
                    images[0].succeed()
                    ticks.value += 1
                    settle()
                    error("render")
                }
            }
        }
        repeat(40) { yield() }
        assertFalse(thrown.isCompleted, "the submitted save is awaited")
        pending!!(true, null)
        assertEquals("render", thrown.await().exceptionOrNull()?.message)
        assertEquals(setOf(images[0].uri.value), saved)
    }
}
