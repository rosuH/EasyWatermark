package me.rosuh.easywatermark.perf

import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.DesktopRenderRequest
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * L4 probe for `scripts/verify.sh` (e2e/perf/verify_perf.py, metric `jvm_pipeline_ms`).
 *
 * Times the production real-image path (decode -> [me.rosuh.easywatermark.render.CommonWatermarkPipeline]
 * -> encode) on the e2e fixture, `EWM_PERF_SAMPLES` times (default 7, the first is the gate's warm-up),
 * and writes the raw samples to `build/verify/perf/pipeline.json` at the repository root. It asserts
 * only that it ran: the gate compares the median with the recorded baseline.
 */
class PipelinePerfProbeTest {

    @Test
    fun pipeline_compose_samples_are_written_for_the_gate() {
        val root = repoRoot()
        val fixture = File(root, "e2e/fixtures/ewm-e2e-fixture.jpg")
        val bytes = if (fixture.isFile) fixture.readBytes() else DesktopWatermarkComposer.sampleBackgroundPng(1200, 900)
        val request = DesktopRenderRequest(
            WaterMark.default.copy(tileMode = WatermarkTileMode.REPEAT),
            UserPreferences(ImageFormat.JPEG, 80),
            0.5f,
            0.5f,
        )
        val n = System.getenv("EWM_PERF_SAMPLES")?.toIntOrNull()?.coerceIn(1, 50) ?: 7
        val samples = (1..n).map {
            val t0 = System.nanoTime()
            val out = DesktopWatermarkComposer.composeRealImage(bytes, request)
            check(out.width > 0 && out.png.isNotEmpty())
            (System.nanoTime() - t0) / 1_000_000.0
        }
        val out = File(root, "build/verify/perf/pipeline.json")
        out.parentFile.mkdirs()
        val values = samples.joinToString(",") { "%.1f".format(java.util.Locale.ROOT, it) }
        out.writeText(
            "{\"metric\":\"jvm_pipeline_ms\",\"fixture\":\"${fixture.name}\",\"fixtureFound\":${fixture.isFile}," +
                "\"samplesMs\":[$values]}\n",
        )
        assertTrue(samples.size == n, "probe ran $n samples")
    }

    /** The checkout root: the nearest ancestor of the test's working directory with settings.gradle.kts. */
    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: File(System.getProperty("user.dir"))
    }
}
