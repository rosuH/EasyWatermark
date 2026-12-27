package me.rosuh.easywatermark.session

import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository

/** Several photos at once keep every rule of the serial export run. */
class ParallelExportSessionTest {

    private val dir = File("build/tmp-parallel-export-${System.nanoTime()}").apply { mkdirs() }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private inner class Port(
        private val parallel: Int?,
        private val prepare: () -> Unit = {},
        private val body: suspend (index: Int) -> ExportOutcome,
    ) : ExportPipelinePort {
        val started = CopyOnWriteArrayList<Int>()
        val asked = CopyOnWriteArrayList<Int>()
        val configs = CopyOnWriteArrayList<WaterMark>()
        val offsets = CopyOnWriteArrayList<Float>()
        val formats = CopyOnWriteArrayList<ImageFormat>()
        val peak = AtomicInteger()
        private val running = AtomicInteger()

        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome {
            val index = imageInfo.uri.value.removePrefix("/p/").toInt()
            started += index
            configs += config
            offsets += imageInfo.offsetX
            formats += prefs.outputFormat
            val now = running.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            try {
                return body(index)
            } finally {
                running.decrementAndGet()
            }
        }

        override fun maxParallelExports(images: List<ImageInfo>): Int {
            asked += images.size
            prepare()
            return parallel ?: super.maxParallelExports(images)
        }
    }

    private fun success(index: Int) =
        ExportOutcome.success(ExportedMedia(MediaRef("/out/$index"), 10 + index, 20 + index, ImageFormat.JPEG, 1L))

    private suspend fun sessionOf(
        port: ExportPipelinePort?,
        count: Int,
        users: UserConfigRepository = UserConfigRepository(createUserConfigDataStore(File(dir, "user-${System.nanoTime()}"))),
    ): Pair<WatermarkSessionViewModel, List<ImageInfo>> {
        val session = WatermarkSessionViewModel(
            waterMarkRepo = GatedPreferencesStore().repository(),
            userConfigRepo = users,
            exportPipeline = port,
        )
        session.dispatchAndAwait(AppIntent.EnterEditor(List(count) { ImageInfo(MediaRef("/p/$it")) }))
        return session to session.launchScreenUiStateFlow.value.selectedImageList
    }

    private suspend fun eventually(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(2) }

    /** The port blocks its thread, as a decode does: the run must still have three at work. */
    @Test
    fun blockingPort_runsThatManyAtOnce_andCountsEveryPhoto() = runBlocking {
        val allThree = CountDownLatch(3)
        val port = Port(3) { index ->
            allThree.countDown()
            check(allThree.await(5, TimeUnit.SECONDS)) { "three photos never ran together" }
            Thread.sleep(5)
            success(index)
        }
        val (session, photos) = sessionOf(port, 12)
        val states = CopyOnWriteArrayList<ExportJobState>()
        val collector = launch(Dispatchers.Default) { session.exportJobState.collect { states += it } }
        session.exportAndAwait(photos)
        collector.cancel()

        assertEquals(3, port.peak.get())
        assertEquals(listOf(12), port.asked.toList())
        assertEquals((0 until 12).toSet(), port.started.toSet())
        assertEquals(12, port.started.size)
        photos.forEachIndexed { i, photo ->
            assertEquals(MediaRef("/out/$i"), photo.result?.data)
            assertEquals(10 + i to 20 + i, photo.width to photo.height)
        }
        assertEquals(
            ExportJobState(isFinished = true, completedCount = 12, totalCount = 12, successCount = 12, processedCount = 12),
            session.exportJobState.value,
        )
        val processed = states.filter { it.isSaving }.map { it.processedCount }
        assertEquals(processed.sorted(), processed)
    }

    @Test
    fun photosStartInBatchOrder_asSlotsFree() = runBlocking {
        val gates = List(5) { CompletableDeferred<Unit>() }
        val port = Port(2) { index -> gates[index].await(); success(index) }
        val (session, photos) = sessionOf(port, 5)
        val export = async { session.exportAndAwait(photos) }
        eventually { port.started.size == 2 }
        delay(20)
        assertEquals(setOf(0, 1), port.started.toSet())
        assertEquals(listOf(0, 1), photos.indices.filter { photos[it].jobState is JobState.Ing })
        gates[1].complete(Unit)
        eventually { port.started.size == 3 }
        assertEquals(2, port.started.last())
        gates[2].complete(Unit)
        eventually { port.started.size == 4 }
        assertEquals(3, port.started.last())
        assertIs<JobState.Ing>(photos[0].jobState)
        gates.forEach { it.complete(Unit) }
        export.await()
        assertEquals(5, session.exportJobState.value.successCount)
    }

    @Test
    fun configIsFrozenForTheWholeRun() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val port = Port(2) { index -> gate.await(); success(index) }
        val (session, photos) = sessionOf(port, 6)
        val export = async { session.exportAndAwait(photos) }
        eventually { port.started.size == 2 }
        session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.TextSize(66f)))
        gate.complete(Unit)
        export.await()
        assertEquals(6, port.configs.size)
        assertEquals(1, port.configs.toSet().size)
        assertEquals(66f, session.launchScreenUiStateFlow.value.waterMark.textSize)
    }

    @Test
    fun failingPhotos_doNotStopTheOthers() = runBlocking {
        val port = Port(4) { index ->
            delay(2)
            when (index) {
                1 -> error("boom")
                4 -> ExportOutcome.failure(ExportFailure.Io.outOfMemory("oom"))
                else -> success(index)
            }
        }
        val (session, photos) = sessionOf(port, 8)
        session.exportAndAwait(photos)
        assertEquals(ExportErrorCodes.FILE_NOT_FOUND, photos[1].result?.code)
        assertEquals("boom", photos[1].result?.message)
        assertEquals(ExportErrorCodes.SAVE_OOM, photos[4].result?.code)
        assertEquals(6, photos.count { it.jobState is JobState.Success })
        val job = session.exportJobState.value
        assertEquals(Triple(6, 2, 8), Triple(job.successCount, job.failureCount, job.processedCount))
        assertFalse(job.isSaving)
    }

    @Test
    fun cancel_leavesNoBusyPhoto_andRetryDoesOnlyTheRest() = runBlocking {
        val hold = CompletableDeferred<Unit>()
        val port = Port(3) { index -> if (index != 1) hold.await(); success(index) }
        val (session, photos) = sessionOf(port, 6)
        val export = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success && port.started.size == 4 }
        session.cancelExport()
        withTimeout(5_000) { export.await() }

        val cancelled = session.exportJobState.value
        assertFalse(cancelled.isSaving)
        assertTrue(cancelled.isFinished)
        assertEquals(Triple(1, 0, 4), Triple(cancelled.successCount, cancelled.failureCount, cancelled.processedCount))
        assertEquals(
            listOf(0, 2, 3),
            photos.indices.filter { photos[it].result?.code == ExportErrorCodes.CANCELLED },
        )
        assertTrue(photos.drop(4).all { it.jobState is JobState.Ready })

        hold.complete(Unit)
        port.started.clear()
        session.exportAndAwait(photos)
        assertEquals(setOf(0, 2, 3, 4, 5), port.started.toSet())
        assertEquals(6, session.exportJobState.value.successCount)
        assertEquals(listOf(6, 5), port.asked.toList())
    }

    @Test
    fun aCancelFromThePort_endsTheWholeRun() = runBlocking {
        val port = Port(2) { index ->
            if (index == 1) throw CancellationException("port cancel")
            CompletableDeferred<Unit>().await()
            success(index)
        }
        val (session, photos) = sessionOf(port, 4)
        withTimeout(5_000) { session.exportAndAwait(photos) }
        assertEquals(ExportErrorCodes.CANCELLED, photos[0].result?.code)
        assertEquals(ExportErrorCodes.CANCELLED, photos[1].result?.code)
        assertTrue(photos.drop(2).all { it.jobState is JobState.Ready })
        assertFalse(session.exportJobState.value.isSaving)
    }

    /** The rows are read again only when the state changes, so the first photos must change it when they start. */
    @Test
    fun theFirstPhotosShowAsRunning_alsoAfterASlowPreparation() = runBlocking {
        for (eagerTick in listOf(false, true)) {
            val savingSeen = CountDownLatch(1)
            val hold = CompletableDeferred<Unit>()
            val port = Port(3, prepare = { check(savingSeen.await(5, TimeUnit.SECONDS)) }) { index -> hold.await(); success(index) }
            val (session, photos) = sessionOf(port, 6)
            val busyAtTick = CopyOnWriteArrayList<Int>()
            val collector = launch(Dispatchers.Default) {
                session.exportJobState.collect { job ->
                    if (!job.isSaving) return@collect
                    busyAtTick += photos.count { it.jobState is JobState.Ing }
                    savingSeen.countDown()
                }
            }
            if (eagerTick) session.requestExport(photos) else launch { session.exportAndAwait(photos) }
            eventually { port.started.size == 3 }
            eventually { busyAtTick.lastOrNull() == 3 }
            assertEquals(0, busyAtTick.first())
            hold.complete(Unit)
            eventually { session.exportJobState.value.isFinished }
            collector.cancel()
            assertEquals(6 to 0, session.exportJobState.value.let { it.successCount to it.inFlightCount })
        }
    }

    /** Desktop locks the folder and the panel on `isSaving`: the run may not have read its preferences yet. */
    @Test
    fun exportAndAwait_showsItsProgressInTheCall() = runBlocking {
        val port = Port(2) { success(it) }
        val userStore = GatedPreferencesStore()
        val (session, photos) = sessionOf(port, 2, UserConfigRepository(userStore))
        session.exportAndAwait(photos)
        assertTrue(session.exportJobState.value.isFinished)

        userStore.readsOpen.value = false
        val next = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
        assertEquals(
            ExportJobState(isSaving = true, completedCount = 2, totalCount = 2, successCount = 2, processedCount = 2),
            session.exportJobState.value,
        )
        userStore.readsOpen.value = true
        withTimeout(5_000) { next.await() }
        assertFalse(session.exportJobState.value.isSaving)

        session.exportAndAwait(emptyList())
        assertEquals(ExportJobState(), session.exportJobState.value)
    }

    @Test
    fun withoutAPipeline_noProgressIsLeftBehind() = runBlocking {
        val (session, photos) = sessionOf(null, 2)
        session.requestExport(photos)
        assertEquals(ExportJobState(), session.exportJobState.value)
        session.exportAndAwait(photos)
        assertEquals(ExportJobState(), session.exportJobState.value)
    }

    @Test
    fun cancelDuringThePreparation_exportsNothing_andRetryDoesAll() = runBlocking {
        val preparing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val port = Port(3, prepare = { preparing.countDown(); release.await(5, TimeUnit.SECONDS) }) { index -> success(index) }
        val (session, photos) = sessionOf(port, 4)
        val export = async(Dispatchers.Default) { session.exportAndAwait(photos) }
        eventually { preparing.count == 0L }
        session.cancelExport()
        release.countDown()
        withTimeout(5_000) { export.await() }
        assertEquals(emptyList(), port.started.toList())
        assertTrue(photos.all { it.jobState is JobState.Ready })
        assertEquals(ExportJobState(isFinished = true, totalCount = 4), session.exportJobState.value)
        session.exportAndAwait(photos)
        assertEquals(4, session.exportJobState.value.successCount)
    }

    /** A photo that ignores the cancel and finishes was exported: the retry must neither race it nor redo it. */
    @Test
    fun retryDuringAnUncooperativePhoto_waitsForIt_andDoesNotExportItTwice() = runBlocking {
        val release = CountDownLatch(1)
        val port = Port(2) { index ->
            if (index == 0) release.await(5, TimeUnit.SECONDS)
            success(index)
        }
        val (session, photos) = sessionOf(port, 2)
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        val retry = async { session.exportAndAwait(photos) }
        delay(50)
        assertFalse(retry.isCompleted)
        release.countDown()
        withTimeout(5_000) { first.await(); retry.await() }
        assertEquals(1, port.started.count { it == 0 })
        assertEquals(2, session.exportJobState.value.successCount)
        assertFalse(session.exportJobState.value.isSaving)
    }

    /** Photo 0 of the first run ignores the cancel until [release]; every call has an output of its own. */
    private class LatePhoto {
        private val release = CountDownLatch(1)
        private val calls = AtomicInteger()

        fun release() = release.countDown()

        fun export(index: Int): ExportOutcome {
            val call = calls.getAndIncrement()
            if (index == 0 && call < 2) release.await(5, TimeUnit.SECONDS)
            return ExportOutcome.success(ExportedMedia(MediaRef("/out/$index-$call"), 10, 20, ImageFormat.JPEG, 1L))
        }
    }

    private val ImageInfo.output: String? get() = (result?.data as MediaRef?)?.value

    /** The retry was asked for with nothing changed; the edit comes while it waits for the late photo. */
    @Test
    fun editWhileTheRetryWaits_exportsTheLatePhotoAndTheDoneOnesAgain() = runBlocking {
        val late = LatePhoto()
        lateinit var session: WatermarkSessionViewModel
        val doneAtStart = CopyOnWriteArrayList<Int>()
        val port = Port(2, prepare = { doneAtStart += session.exportJobState.value.successCount }) { late.export(it) }
        val (opened, photos) = sessionOf(port, 2)
        session = opened
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        val retry = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
        session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.TextSize(66f)))
        late.release()
        withTimeout(5_000) { first.await(); retry.await() }

        assertEquals(4, port.started.size, "both photos again, also the one that succeeded after the edit")
        assertEquals(listOf(66f, 66f), port.configs.drop(2).map { it.textSize })
        assertEquals(listOf(0, 0), doneAtStart.toList(), "no old success counts in the new progress")
        assertTrue(photos.all { it.output!!.last() in "23" }, photos.map { it.output }.toString())
        val job = session.exportJobState.value
        assertEquals(Triple(2, 0, 2), Triple(job.successCount, job.failureCount, job.processedCount))
        assertTrue(session.exportRun.value!!.matches(session.launchScreenUiStateFlow.value.waterMark, photos))
    }

    /** The export after an edit has queued the photo that the cancelled run still draws. */
    @Test
    fun latePhotoOfACancelledRun_doesNotWriteOverThePhotoTheNextRunQueued() = runBlocking {
        val late = LatePhoto()
        val port = Port(2) { late.export(it) }
        val userStore = GatedPreferencesStore()
        val (session, photos) = sessionOf(port, 2, UserConfigRepository(userStore))
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.TextSize(66f)))

        // Keeps the next run before its first photo, so that only the late one can write.
        userStore.readsOpen.value = false
        val next = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
        late.release()
        withTimeout(5_000) { first.await() }
        delay(50)
        assertTrue(photos.all { it.jobState is JobState.Ready && it.result == null }, photos.map { it.output }.toString())
        assertTrue(session.exportJobState.value.isSaving)

        userStore.readsOpen.value = true
        withTimeout(5_000) { next.await() }
        assertEquals(4, port.started.size)
        assertEquals(2, session.exportJobState.value.successCount)
    }

    @Test
    fun aPhotoMovedWhileItIsDrawn_isExportedAgainWhereItIsNow() = runBlocking {
        val late = LatePhoto()
        val port = Port(2) { late.export(it) }
        val (session, photos) = sessionOf(port, 2)
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        session.applyOffset(photos[0].copy(offsetX = 0.1f))
        val moved = session.launchScreenUiStateFlow.value.selectedImageList
        val next = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(moved) }
        late.release()
        withTimeout(5_000) { first.await(); next.await() }
        assertEquals(4, port.started.size)
        assertEquals(moved.map { it.offsetX }.sorted(), port.offsets.drop(2).sorted())
        assertEquals(2, session.exportJobState.value.successCount)
        assertTrue(session.exportRun.value!!.matches(session.launchScreenUiStateFlow.value.waterMark, moved))
    }

    /** The new format is stored while the retry waits: the Session sees it without a reset from the host. */
    @Test
    fun aNewFormat_exportsAPhotoOfTheOldFormatAgain() = runBlocking {
        val late = LatePhoto()
        val port = Port(2) { late.export(it) }
        val users = UserConfigRepository(GatedPreferencesStore())
        val (session, photos) = sessionOf(port, 2, users)
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        val retry = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
        users.updateFormat(ImageFormat.PNG)
        late.release()
        withTimeout(5_000) { first.await(); retry.await() }
        assertEquals(List(2) { ImageFormat.JPEG } + List(2) { ImageFormat.PNG }, port.formats.toList())
        assertEquals(2, session.exportJobState.value.successCount)

        users.updateCompressLevel(60)
        session.exportAndAwait(photos)
        assertEquals(6, port.started.size, "another quality writes other files")
        session.exportAndAwait(photos)
        assertEquals(6, port.started.size, "nothing changed: nothing is written twice")
    }

    /** A new folder: the Session only sees the host's reset. */
    @Test
    fun aResetWhileAPhotoIsDrawn_exportsItAgain() = runBlocking {
        val late = LatePhoto()
        val port = Port(2) { late.export(it) }
        val (session, photos) = sessionOf(port, 2)
        val first = async { session.exportAndAwait(photos) }
        eventually { photos[1].jobState is JobState.Success }
        session.cancelExport()
        session.resetJobStatus()
        late.release()
        withTimeout(5_000) { first.await() }
        assertTrue(photos.none { it.jobState is JobState.Success })
        session.exportAndAwait(photos)
        assertEquals(4, port.started.size)
        assertEquals(2, session.exportJobState.value.successCount)
    }

    /** A run cancelled at once may not have begun: the one after it still waits for the photo before both. */
    @Test
    fun aRunCancelledBeforeItBegan_doesNotLetTheNextOneOvertakeALatePhoto() = runBlocking {
        repeat(20) {
            val late = LatePhoto()
            val port = Port(1) { late.export(it) }
            val (session, photos) = sessionOf(port, 1)
            val first = async { session.exportAndAwait(photos) }
            eventually { port.started.size == 1 }
            session.cancelExport()
            val second = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
            session.cancelExport()
            val third = async(start = CoroutineStart.UNDISPATCHED) { session.exportAndAwait(photos) }
            delay(5)
            assertEquals(1, port.started.size)
            late.release()
            withTimeout(5_000) { first.await(); second.await(); third.await() }
            assertEquals(1, port.started.size, "the late photo was exported: nothing is left to do")
            assertEquals(ExportJobState(isFinished = true, completedCount = 1, totalCount = 1, successCount = 1, processedCount = 1), session.exportJobState.value)
        }
    }

    /** The real render and encode, several at a time, write the bytes the serial run writes. */
    @Test
    fun realExports_areByteIdenticalToTheSerialRun() = runBlocking {
        val sources = List(6) { i ->
            val image = BufferedImage(600 + 40 * i, 500, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until image.height) for (x in 0 until image.width) image.setRGB(x, y, x * 7 + y * 13 * (i + 1))
            File(dir, "in$i.png").also { ImageIO.write(image, "png", it) }
        }
        suspend fun exportAll(parallel: Int): List<ByteArray> {
            val real = object : ExportPipelinePort {
                // A folder per photo: the unique output name is checked before it is written.
                override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences) =
                    DesktopExportPipelinePort({ File(dir, "out$parallel/${File(imageInfo.uri.value).name}") })
                        .exportOne(imageInfo, config, prefs)

                override fun maxParallelExports(images: List<ImageInfo>) = parallel
            }
            val session = sessionOf(real, 0).first
            session.dispatchAndAwait(AppIntent.EnterEditor(sources.map { ImageInfo(MediaRef(it.absolutePath)) }))
            val photos = session.launchScreenUiStateFlow.value.selectedImageList
            session.exportAndAwait(photos)
            assertEquals(6, session.exportJobState.value.successCount, photos.map { it.result?.message }.toString())
            return photos.map { File((it.result!!.data as MediaRef).value).readBytes() }
        }
        val serial = exportAll(1)
        val parallel = exportAll(6)
        serial.forEachIndexed { i, bytes -> assertContentEquals(bytes, parallel[i], "photo $i") }
        assertFalse(serial[0].contentEquals(serial[1]))
    }

    @Test
    fun byDefault_onePhotoAtATime() = runBlocking {
        val port = Port(null) { index -> delay(1); success(index) }
        val (session, photos) = sessionOf(port, 5)
        session.exportAndAwait(photos)
        assertEquals(1, port.peak.get())
        assertEquals((0 until 5).toList(), port.started.toList())
    }
}
