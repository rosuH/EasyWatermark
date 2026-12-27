@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.cinterop.BetaInteropApi::class,
    kotlin.native.runtime.NativeRuntimeApi::class,
)

package me.rosuh.easywatermark.perf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.cinterop.autoreleasepool
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import kotlin.math.round
import kotlin.native.runtime.GC
import kotlin.time.TimeSource

/**
 * Opt-in timing harness for the iOS core path. Everything here is inert unless `EWM_PERF=1` is in
 * the process environment (simulator child processes: `SIMCTL_CHILD_EWM_PERF=1`), so a normal
 * `:shared:iosSimulatorArm64Test` run pays nothing. Durations are printed, never asserted.
 */
internal object IosPerf {
    private fun env(name: String): String? =
        NSProcessInfo.processInfo.environment[name]?.toString()?.takeIf { it.isNotBlank() }

    val enabled: Boolean get() = env("EWM_PERF") == "1"

    /** Absolute path of a fixture, or null (with a printed reason) when it is not available. */
    fun fixture(name: String): String? {
        val dir = env("EWM_PERF_FIXTURES")
        if (dir == null) {
            println("EWM_PERF platform=ios SKIP fixture=$name reason=EWM_PERF_FIXTURES_unset")
            return null
        }
        val path = dir.trimEnd('/') + "/" + name
        if (!NSFileManager.defaultManager.isReadableFileAtPath(path)) {
            println("EWM_PERF platform=ios SKIP fixture=$name reason=unreadable")
            return null
        }
        return path
    }

    /** Folded into by every timed body so neither the compiler nor lazy Skia images can drop work. */
    var sink: Long = 0L

    fun consume(bitmap: ImageBitmap) {
        sink = sink * 31 + bitmap.asSkiaBitmap().getColor(bitmap.width / 2, bitmap.height / 2)
    }

    fun consume(value: Int) {
        sink = sink * 31 + value
    }

    fun collectGarbage() = GC.collect()

    fun report(stage: String, input: String, samplesMs: List<Double>, note: String = "") {
        if (samplesMs.isEmpty()) return
        val sorted = samplesMs.sorted()
        println(
            "EWM_PERF platform=ios-sim stage=$stage input=$input minMs=${fmt(sorted.first())} " +
                "medMs=${fmt(sorted[sorted.size / 2])} n=${sorted.size}" +
                if (note.isEmpty()) "" else " note=$note",
        )
    }

    fun fmt(ms: Double): String = (round(ms * 1000.0) / 1000.0).toString()

    inline fun timeMs(block: () -> Unit): Double {
        val mark = TimeSource.Monotonic.markNow()
        block()
        return mark.elapsedNow().inWholeNanoseconds / 1e6
    }
}

/**
 * One interleaved arm. [before] runs untimed ahead of each sample (previous tick, clearing a
 * target…); [body] is timed; the round index lets an arm use a fresh value every round so a glyph
 * strike cached by the previous round is not reused by accident.
 */
internal class PerfArm(
    val stage: String,
    val input: String,
    val note: String = "",
    val before: (Int) -> Unit = {},
    val body: (Int) -> Unit,
)

/**
 * Runs [arms] round-robin: [warmup] untimed rounds, then [n] timed ones. GC runs between samples,
 * outside the clock, so an arm never pays for another arm's garbage (nor for its own: the batch
 * stage is the one that keeps production's GC behaviour).
 */
internal fun runInterleaved(arms: List<PerfArm>, n: Int, warmup: Int, gcEverySample: Boolean = false) {
    val samples = arms.map { ArrayList<Double>(n) }
    for (round in 0 until warmup + n) {
        arms.forEachIndexed { index, arm ->
            autoreleasepool {
                arm.before(round)
                val ms = IosPerf.timeMs { arm.body(round) }
                if (round >= warmup) samples[index] += ms
            }
            if (gcEverySample) IosPerf.collectGarbage()
        }
        if (!gcEverySample) IosPerf.collectGarbage()
    }
    arms.forEachIndexed { index, arm -> IosPerf.report(arm.stage, arm.input, samples[index], arm.note) }
}
