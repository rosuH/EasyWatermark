package me.rosuh.easywatermark.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.desktopTextRasterEnv
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Per-tick cost of a Size / Angle slider sweep on the live overlay preview (ADR-0033), measured on
 * the desktop JVM as a **proxy for the phone** (owner, 2026-12-06: large Size / Angle sweeps drop
 * frames on iPhone). One tick of either slider builds a new overlay cell
 * ([CommonWatermarkPipeline.composeCellRaster], off the main thread on every host) and redraws the
 * overlay layer ([drawLiveOverlayLayer], on the UI thread every frame the layer is invalidated).
 *
 * Prints one `SLIDER_SWEEP` line per sweep with: cell compose ms, cell bitmap MiB, tiles drawn,
 * UI-thread record ms (draw ops into a Skia picture: what the UI thread pays to record the layer)
 * and raster ms (the same ops rasterised on the CPU). Assertions are loose sanity bounds only.
 */
class SliderSweepPreviewCostTest {

    private val env = desktopTextRasterEnv()

    /** A portrait iPhone photo at the 1440 preview bucket, in a ~393×500 pt (×3) preview box. */
    private val photoW = 1440
    private val photoH = 1920
    private val boxW = 1179
    private val boxH = 1500

    private class Tick(
        val cellMs: Double,
        val stitchMs: Double,
        val cellMiB: Double,
        val tilesLoop: Int,
        val tilesStitched: Int,
        val recordLoopMs: Double,
        val recordStitchedMs: Double,
        val rasterLoopMs: Double,
        val rasterStitchedMs: Double,
    )

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1e6

    private fun measureTick(wm: WaterMark): Tick {
        var t0 = System.nanoTime()
        val raster = CommonWatermarkPipeline.composeCellRaster(photoW, wm, env)
        val cellMs = ms(t0)
        val loop = overlayCellFrom(raster, wm, 0.5f, 0.5f, photoW)
        t0 = System.nanoTime()
        val stitched = loop.withPreviewRepeatTile()
        val stitchMs = ms(t0)
        return Tick(
            cellMs = cellMs,
            stitchMs = stitchMs,
            cellMiB = raster.bitmap.width * raster.bitmap.height * 4 / 1048576.0,
            tilesLoop = repeatTileDrawCount(loop),
            tilesStitched = repeatTileDrawCount(stitched),
            recordLoopMs = recordMs(loop),
            recordStitchedMs = recordMs(stitched),
            rasterLoopMs = rasterMs(loop),
            rasterStitchedMs = rasterMs(stitched),
        )
    }

    /** UI-thread cost proxy: record the layer's draw ops into a Skia picture. */
    private fun recordMs(overlay: OverlayCell): Double {
        val recorder = PictureRecorder()
        val recCanvas = recorder.beginRecording(Rect.makeWH(boxW.toFloat(), boxH.toFloat()))
        val t0 = System.nanoTime()
        drawOverlay(recCanvas.asComposeCanvas(), overlay)
        val elapsed = ms(t0)
        recorder.finishRecordingAsPicture().close()
        return elapsed
    }

    private fun rasterMs(overlay: OverlayCell): Double {
        val target = ImageBitmap(boxW, boxH, ImageBitmapConfig.Argb8888)
        val t0 = System.nanoTime()
        drawOverlay(Canvas(target), overlay)
        return ms(t0)
    }

    private fun drawOverlay(canvas: Canvas, overlay: OverlayCell) {
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(boxW.toFloat(), boxH.toFloat())) {
            drawLiveOverlayLayer(photoW, photoH, overlay)
        }
    }

    /** Images the REPEAT layer draws for [overlay] over the photo (the draw loop's own count). */
    private fun repeatTileDrawCount(overlay: OverlayCell): Int {
        val tile = overlay.previewRepeatTile?.bitmap
        val w = (tile?.width ?: overlay.logicalWidth).coerceAtLeast(1)
        val h = (tile?.height ?: overlay.logicalHeight).coerceAtLeast(1)
        return (photoW / w + 2) * (photoH / h + 2)
    }

    private fun sweep(name: String, values: List<WaterMark>): String {
        // Warm the JIT and the font caches once (not counted).
        values.take(5).forEach { measureTick(it) }
        val ticks = values.map { measureTick(it) }
        fun List<Double>.p(q: Double) = sorted()[((size - 1) * q).roundToInt()]
        fun fmt(d: Double) = ((d * 100).roundToInt() / 100.0).toString()
        fun stats(label: String, xs: List<Double>) =
            "$label[med=${fmt(xs.p(0.5))} p90=${fmt(xs.p(0.9))} max=${fmt(xs.max())}]"
        val line = "SLIDER_SWEEP $name ticks=${ticks.size} " +
            stats("cellMs", ticks.map { it.cellMs }) + " " +
            stats("stitchMs", ticks.map { it.stitchMs }) + " " +
            "cellMiB[max=${fmt(ticks.maxOf { it.cellMiB })}] " +
            "tilesBefore[max=${ticks.maxOf { it.tilesLoop }}] tilesAfter[max=${ticks.maxOf { it.tilesStitched }}] " +
            stats("uiRecordMsBefore", ticks.map { it.recordLoopMs }) + " " +
            stats("uiRecordMsAfter", ticks.map { it.recordStitchedMs }) + " " +
            stats("rasterMsBefore", ticks.map { it.rasterLoopMs }) + " " +
            stats("rasterMsAfter", ticks.map { it.rasterStitchedMs })
        println(line)
        assertTrue(ticks.all { it.cellMs < 5_000 && it.recordLoopMs < 5_000 }, "pathologically slow tick: $line")
        return line
    }

    @Test
    fun sizeAndAngleSweeps_recordPerTickCost() {
        val base = WaterMark.default
        val sizes = List(SWEEP_STEPS) { i -> (1f + 99f * i / (SWEEP_STEPS - 1)).roundToInt().toFloat() }
        val angles = List(SWEEP_STEPS) { i -> (360f * i / (SWEEP_STEPS - 1)).roundToInt().toFloat() }
        sweep("size_1_to_100_angle_315", sizes.map { base.copy(textSize = it) })
        sweep("size_1_to_20_angle_315", sizes.filter { it <= 20f }.map { base.copy(textSize = it) })
        sweep("angle_0_to_360_size_14", angles.map { base.copy(degree = it) })
        sweep("angle_0_to_360_size_60", angles.map { base.copy(degree = it, textSize = 60f) })
    }

    private companion object {
        const val SWEEP_STEPS = 60
    }
}
