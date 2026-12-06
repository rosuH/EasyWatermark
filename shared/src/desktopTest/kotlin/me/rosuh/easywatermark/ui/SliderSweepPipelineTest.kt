package me.rosuh.easywatermark.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.desktopTextRasterEnv
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Size and an Angle sweep (60 ticks, one per 16 ms frame) through the iOS host's slider path,
 * before and after splitting the store write from the overlay paint, on the desktop JVM (a proxy
 * for the phone: the real DataStore write and the real cell raster, on a fast host).
 *
 * - **Serial** (before): one conflator writes the config, then paints; the slider's thumb was the
 *   store's echo, so it moved only as often as one write + one paint finished.
 * - **Split** (after): one conflator writes, a second paints the newest committed config; the
 *   thumb follows the drag itself (`EwmSliderHold`, see `EwmSliderLaggingCallerUiTest`).
 *
 * Prints `SLIDER_PIPELINE` lines: ticks sent, store writes, paints, thumb moves during the sweep
 * and the longest thumb gap, and how long after the last tick the final paint landed.
 */
class SliderSweepPipelineTest {

    private val env = desktopTextRasterEnv()
    private val photoW = 1440

    private class Run(
        val writes: Int,
        val paints: Int,
        val thumbMoves: Int,
        val maxThumbGapMs: Long,
        val settleMs: Long,
        val lastPainted: WaterMark?,
        val writeMs: List<Double>,
        val paintMs: List<Double>,
    )

    private fun paint(wm: WaterMark, split: Boolean): OverlayCell {
        val overlay = overlayCellFrom(CommonWatermarkPipeline.composeCellRaster(photoW, wm, env), wm, 0.5f, 0.5f, photoW)
        return if (split) overlay.withPreviewRepeatTile() else overlay
    }

    /**
     * [slowdown] stretches every write and paint to that multiple of its measured desktop time
     * (the extra time is waited out where the work ran) as a rough model of a slower phone.
     */
    private fun sweep(ticks: List<WatermarkConfigChange>, split: Boolean, slowdown: Int = 1): Run = runBlocking {
        val dir = File("build/tmp-slider-pipeline-${System.nanoTime()}").apply { mkdirs() }
        val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val repo = WaterMarkRepository(
                dataStore = createWaterMarkDataStore(dir),
                defaultTextProvider = { WaterMark.default.text },
                tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
            )
            val session = WatermarkSessionViewModel(repo, UserConfigRepository(createUserConfigDataStore(dir)))
            session.applyConfigIf({ true }, WatermarkConfigChange.Text(WaterMark.default.text))
            val storeEchoes = CopyOnWriteArrayList<Long>()
            val echoJob = main.launch { repo.waterMark.drop(1).collect { storeEchoes += System.nanoTime() } }
            var writes = 0
            var paints = 0
            var lastPainted: WaterMark? = null
            var lastPaintAt = 0L
            val writeMs = CopyOnWriteArrayList<Double>()
            val paintMs = CopyOnWriteArrayList<Double>()

            suspend fun paintNewest() {
                val wm = session.launchScreenUiStateFlow.value.waterMark
                withContext(Dispatchers.Default) {
                    val t0 = System.nanoTime()
                    paint(wm, split)
                    val ms = (System.nanoTime() - t0) / 1e6
                    paintMs += ms
                    if (slowdown > 1) Thread.sleep((ms * (slowdown - 1)).toLong())
                }
                paints++
                lastPainted = wm
                lastPaintAt = System.nanoTime()
            }
            val paintsConflator = DraftRenderConflator<Unit>(main) { paintNewest() }
            val writesConflator = DraftRenderConflator<WatermarkConfigChange>(main) { change ->
                val t0 = System.nanoTime()
                val committed = session.applyConfigIf({ true }, change)
                val ms = (System.nanoTime() - t0) / 1e6
                writeMs += ms
                if (slowdown > 1) delay((ms * (slowdown - 1)).toLong())
                writes++
                if (split) {
                    if (committed != null) paintsConflator.submit(Unit)
                } else {
                    paintNewest()
                }
            }
            delay(200)
            storeEchoes.clear()
            val start = System.nanoTime()
            withContext(Dispatchers.Main) {
                for (change in ticks) {
                    writesConflator.submit(change)
                    delay(FRAME_MS)
                }
            }
            val lastTickAt = System.nanoTime()
            val expected = ticks.last()
            withTimeout(30_000) {
                while (!(lastPainted?.matches(expected) ?: false)) delay(2)
            }
            val sweepEchoes = storeEchoes.filter { it <= lastTickAt }
            val gaps = (listOf(start) + sweepEchoes + lastTickAt).zipWithNext { a, b -> (b - a) / 1_000_000 }
            echoJob.cancel()
            writesConflator.close()
            paintsConflator.close()
            Run(
                writes = writes,
                paints = paints,
                // Before: the thumb was the store echo. After: it moves with every drag frame.
                thumbMoves = if (split) ticks.size else sweepEchoes.size,
                maxThumbGapMs = if (split) FRAME_MS else gaps.max(),
                settleMs = ((lastPaintAt - lastTickAt) / 1_000_000).coerceAtLeast(0),
                lastPainted = lastPainted,
                writeMs = writeMs.toList(),
                paintMs = paintMs.toList(),
            )
        } finally {
            main.cancel()
            dir.deleteRecursively()
        }
    }

    private fun WaterMark.matches(change: WatermarkConfigChange): Boolean = when (change) {
        is WatermarkConfigChange.TextSize -> textSize == change.size
        is WatermarkConfigChange.Degree -> degree == change.degree
        else -> false
    }

    private fun med(xs: List<Double>) = xs.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
    private fun max(xs: List<Double>) = xs.maxOrNull() ?: 0.0
    private fun fmt(d: Double) = ((d * 10).roundToInt() / 10.0).toString()

    private fun report(name: String, ticks: List<WatermarkConfigChange>) {
        sweep(ticks.take(10), split = false) // warm-up, not counted
        for (slowdown in listOf(1, PHONE_MODEL_SLOWDOWN)) {
            for (split in listOf(false, true)) {
                val r = sweep(ticks, split, slowdown)
                val line = "SLIDER_PIPELINE $name x$slowdown ${if (split) "split(after)" else "serial(before)"} " +
                    "ticks=${ticks.size} writes=${r.writes} paints=${r.paints} " +
                    "writeMs[med=${fmt(med(r.writeMs))} max=${fmt(max(r.writeMs))}] " +
                    "paintMs[med=${fmt(med(r.paintMs))} max=${fmt(max(r.paintMs))}] " +
                    "thumbMoves=${r.thumbMoves} maxThumbGapMs=${r.maxThumbGapMs} " +
                    "finalPaintAfterLastTickMs=${r.settleMs}"
                println(line)
                assertEquals(true, r.lastPainted?.matches(ticks.last()), "the last tick is painted: $line")
            }
        }
    }

    @Test
    fun sizeAndAngleSweeps_writesPaintsAndThumbMoves() {
        val sizes = List(STEPS) { i -> (1f + 99f * i / (STEPS - 1)).roundToInt().toFloat() }
        val angles = List(STEPS) { i -> (360f * i / (STEPS - 1)).roundToInt().toFloat() }
        report("size_1_to_100", sizes.map { WatermarkConfigChange.TextSize(it) })
        report("angle_0_to_360_size_14", angles.map { WatermarkConfigChange.Degree(it) })
        report("angle_0_to_360_size_60", listOf(WatermarkConfigChange.TextSize(60f)) + angles.map { WatermarkConfigChange.Degree(it) })
    }

    private companion object {
        const val STEPS = 60
        const val FRAME_MS = 16L
        /** An assumed phone-to-desktop cost ratio for the model rows, not a measurement. */
        const val PHONE_MODEL_SLOWDOWN = 4
    }
}
