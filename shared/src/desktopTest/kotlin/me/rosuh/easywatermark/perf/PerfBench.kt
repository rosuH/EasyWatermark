package me.rosuh.easywatermark.perf

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import java.util.Locale

/**
 * Opt-in timing harness for the core-path benches in this package.
 *
 * Nothing runs unless `EWM_PERF=1`; fixtures come from `EWM_PERF_FIXTURES`. One line per stage:
 * `EWM_PERF platform=<p> stage=<s> input=<i> minMs=<x> medMs=<y> n=<n>`. Durations are never asserted.
 */
internal object PerfBench {
    const val PLATFORM = "desktop"

    /** Results are folded in here so neither the JIT nor a lazy image can drop the work. */
    @Volatile
    var sink: Long = 0

    /** Fixture directory when the bench is on, else null (the test returns at once and passes). */
    fun fixturesOrNull(): File? {
        if (System.getenv("EWM_PERF") != "1") return null
        val dir = System.getenv("EWM_PERF_FIXTURES")?.let(::File)?.takeIf(File::isDirectory)
        if (dir == null) println("EWM_PERF_SKIP platform=$PLATFORM reason=EWM_PERF_FIXTURES is not a directory")
        return dir
    }

    fun note(text: String) = println("EWM_PERF_NOTE platform=$PLATFORM $text")

    fun report(stage: String, input: String, ms: List<Double>) {
        val sorted = ms.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        fun f(v: Double) = String.format(Locale.ROOT, "%.3f", v)
        println(
            "EWM_PERF platform=$PLATFORM stage=$stage input=$input " +
                "minMs=${f(sorted.first())} medMs=${f(median)} n=${sorted.size}",
        )
    }

    inline fun ms(block: () -> Unit): Double {
        val t0 = System.nanoTime()
        block()
        return (System.nanoTime() - t0) / 1e6
    }

    /** Reads one pixel, so the pixels must exist. */
    fun consume(bitmap: ImageBitmap) {
        val px = IntArray(1)
        bitmap.readPixels(px, startX = bitmap.width / 2, startY = bitmap.height / 2, width = 1, height = 1)
        sink += px[0]
    }

    /**
     * One timed variant. [before] is untimed (e.g. the previous tick); [run] gets the iteration
     * index, so a variant can use a new value every time as a moving slider does.
     */
    class Variant(
        val stage: String,
        val input: String,
        val before: () -> Unit = {},
        val run: (Int) -> Unit,
    )

    /** Times [variants] round-robin, so machine noise hits all of them alike. */
    fun interleaved(n: Int, warmup: Int, variants: List<Variant>, gcEachRound: Boolean = false) {
        val samples = variants.map { ArrayList<Double>(n) }
        for (i in 0 until warmup + n) {
            if (gcEachRound) System.gc()
            variants.forEachIndexed { v, variant ->
                variant.before()
                val t = ms { variant.run(i) }
                if (i >= warmup) samples[v] += t
            }
        }
        variants.forEachIndexed { v, variant -> report(variant.stage, variant.input, samples[v]) }
    }

    /** Laps of one multi-stage pass; stages are reported in first-seen order over all passes. */
    class Laps {
        private val samples = LinkedHashMap<String, ArrayList<Double>>()
        var recording = false

        inline fun <T> lap(stage: String, block: () -> T): T {
            val t0 = System.nanoTime()
            val result = block()
            add(stage, (System.nanoTime() - t0) / 1e6)
            return result
        }

        fun add(stage: String, ms: Double) {
            if (recording) samples.getOrPut(stage) { ArrayList() } += ms
        }

        fun report(input: String) = samples.forEach { (stage, ms) -> PerfBench.report(stage, input, ms) }
    }

    fun laps(input: String, n: Int, warmup: Int, pass: (Laps) -> Unit) {
        val laps = Laps()
        for (i in 0 until warmup + n) {
            System.gc() // Skiko bitmaps free their native pixels on GC; keep that out of the timings.
            laps.recording = i >= warmup
            pass(laps)
        }
        laps.report(input)
    }
}
