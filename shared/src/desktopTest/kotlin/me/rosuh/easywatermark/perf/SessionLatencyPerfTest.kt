package me.rosuh.easywatermark.perf

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.DesktopExportPipelinePort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel

/** Slider-to-state latency and batch export time through the session. Opt-in, see [PerfBench]. */
class SessionLatencyPerfTest {

    private class Fixture(val dir: File) {
        val session = WatermarkSessionViewModel(
            waterMarkRepo = WaterMarkRepository(
                dataStore = createWaterMarkDataStore(File(dir, "store")),
                defaultTextProvider = { "EasyWatermark" },
                tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
            ),
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(File(dir, "store"))),
            exportPipeline = DesktopExportPipelinePort({ File(dir, "out") }),
        )

        /** False when [size] never shows: a session may apply unawaited edits out of call order. */
        suspend fun awaitSize(size: Float): Boolean = withTimeoutOrNull(5_000) {
            session.launchScreenUiStateFlow.first { it.waterMark.textSize == size }
        } != null
    }

    private fun withFixture(body: suspend (Fixture) -> Unit) {
        val dir = File("build/tmp-perf-session-${System.nanoTime()}").apply { mkdirs() }
        try {
            runBlocking { body(Fixture(dir)) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun configEditLatency() {
        PerfBench.fixturesOrNull() ?: return
        PerfBench.note("Dispatchers.Main is the Swing EDT (kotlinx-coroutines-swing), as in the Desktop app; edits are made on it")
        withFixture { fixture ->
            fixture.session.applyConfig(WatermarkConfigChange.TextSize(15f))
            assertTrue(fixture.awaitSize(15f))

            val single = ArrayList<Double>()
            var size = 15f
            repeat(20 + 100) { i ->
                size = if (size >= 90f) 16f else size + 1f
                // The collector is on the main thread, like the preview's.
                val ms = withContext(Dispatchers.Main) {
                    PerfBench.ms {
                        fixture.session.applyConfig(WatermarkConfigChange.TextSize(size))
                        assertTrue(fixture.awaitSize(size))
                    }
                }
                if (i >= 20) single += ms
                delay(8)
            }
            PerfBench.report("config.singleTick", "textSize", single)

            val settle = ArrayList<Double>()
            val total = ArrayList<Double>()
            var lost = 0
            repeat(3 + 10) { round ->
                val base = 20f + round
                withContext(Dispatchers.Main) {
                    val t0 = System.nanoTime()
                    for (tick in 1..TICKS) {
                        fixture.session.applyConfig(WatermarkConfigChange.TextSize(base + tick * .25f))
                    }
                    val t1 = System.nanoTime()
                    val arrived = fixture.awaitSize(base + TICKS * .25f)
                    val t2 = System.nanoTime()
                    if (!arrived) {
                        lost++
                    } else if (round >= 3) {
                        settle += (t2 - t1) / 1e6
                        total += (t2 - t0) / 1e6
                    }
                }
                delay(200)
            }
            PerfBench.note("config.burst: the last tick was not the final value in $lost of 13 bursts (left out below)")
            if (total.isNotEmpty()) {
                PerfBench.report("config.burst.lastVisibleAfterEnd", "${TICKS}ticks", settle)
                PerfBench.report("config.burst.total", "${TICKS}ticks", total)
            }

            // Paced like a drag at 120 Hz: how far the shown value lags behind each tick.
            val lag = ArrayList<Double>()
            repeat(3) { round ->
                val base = 25f + round
                val scope = CoroutineScope(Dispatchers.Main + Job())
                val done = CompletableDeferred<Unit>()
                val sentAt = LongArray(TICKS + 1)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    var next = 1
                    fixture.session.launchScreenUiStateFlow.first { state ->
                        val tick = ((state.waterMark.textSize - base) / .25f).toInt()
                        val now = System.nanoTime()
                        while (next in 1..TICKS && next <= tick && sentAt[next] != 0L) {
                            if (round > 0) lag += (now - sentAt[next]) / 1e6
                            next++
                        }
                        next > TICKS
                    }
                    done.complete(Unit)
                }
                withContext(Dispatchers.Main) {
                    for (tick in 1..TICKS) {
                        sentAt[tick] = System.nanoTime()
                        fixture.session.applyConfig(WatermarkConfigChange.TextSize(base + tick * .25f))
                        delay(8)
                    }
                }
                if (withTimeoutOrNull(5_000) { done.await() } == null) {
                    PerfBench.note("config.drag120Hz: round $round did not end on its last tick")
                }
                scope.cancel()
                delay(200)
            }
            PerfBench.report("config.drag120Hz.lag", "${TICKS}ticks", lag)
        }
    }

    @Test
    fun batchExportWallTime() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        val names = listOf("photo_12mp.jpg", "photo_12mp_exif6.jpg", "photo_12mp_portrait.jpg", "photo_3mp.png")
        val sources = names.map { File(fixtures, it) }.filter { it.isFile }
        assertTrue(sources.isNotEmpty(), "no fixtures in $fixtures")
        PerfBench.note("batch export runs as many photos at once as DesktopExportPipelinePort allows")
        withFixture { fixture ->
            // Distinct paths: the session identifies a photo by its path.
            val photos = List(10) { i ->
                val source = sources[i % sources.size]
                source.copyTo(File(fixture.dir, "in$i.${source.extension}")).absolutePath
            }
            val times = ArrayList<Double>()
            repeat(1 + 3) { round ->
                File(fixture.dir, "out").deleteRecursively()
                fixture.session.dispatchAndAwait(
                    AppIntent.EnterEditor(
                        photos.map { ImageInfo(MediaRef(it)) },
                        waterMark = fixture.session.launchScreenUiStateFlow.value.waterMark,
                    ),
                )
                System.gc()
                val list = fixture.session.launchScreenUiStateFlow.value.selectedImageList
                val ms = PerfBench.ms { fixture.session.exportAndAwait(list) }
                assertEquals(10, fixture.session.exportJobState.value.successCount)
                if (round >= 1) times += ms
            }
            PerfBench.report("export.batch", "10photos", times)
        }
    }

    private companion object {
        const val TICKS = 120
    }
}
