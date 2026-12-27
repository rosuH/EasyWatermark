package me.rosuh.easywatermark.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A large sticker file is drawn many times smaller than it is. Android filters between neighbouring
 * pixels only, so a reduction in one go passes over some of them, and thin lines are gone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeStickerReductionTest {

    private class Case(val edge: Int, val line: Int, val pitch: Int, val photoWidth: Int, val textSize: Float = 14f)

    private val cases = listOf(
        Case(edge = 2000, line = 8, pitch = 50, photoWidth = 1080),
        Case(edge = 4000, line = 4, pitch = 43, photoWidth = 3024),
        Case(edge = 1000, line = 2, pitch = 19, photoWidth = 1512),
        // Less than twice as large as it is drawn, and just above that.
        Case(edge = 1000, line = 2, pitch = 19, photoWidth = 3024),
        Case(edge = 1100, line = 3, pitch = 19, photoWidth = 3024),
        // The slider at its far ends.
        Case(edge = 4000, line = 40, pitch = 400, photoWidth = 1080, textSize = 5f),
        Case(edge = 4000, line = 4, pitch = 43, photoWidth = 4032, textSize = 30f),
    )

    private fun lines(case: Case, upright: Boolean): Bitmap =
        Bitmap.createBitmap(case.edge, case.edge, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            val paint = Paint().apply { color = Color.RED }
            val far = case.edge.toFloat()
            for (at in 0..case.edge - case.line step case.pitch) {
                val start = at.toFloat()
                val end = start + case.line
                if (upright) canvas.drawRect(start, 0f, end, far, paint) else canvas.drawRect(0f, start, far, end, paint)
            }
        }

    @Test
    fun everyThinLineOfALargeSticker_isStillThere() {
        val lost = cases.flatMap { case ->
            listOf(true, false).mapNotNull { upright ->
                val icon = lines(case, upright)
                val config = WaterMark.default.copy(
                    markMode = WatermarkMode.Image, textSize = case.textSize, degree = 0f, hGap = 0, vGap = 0,
                )
                val raster = AndroidCommonRaster.composeCellRaster(RuntimeEnvironment.getApplication(), config, case.photoWidth, icon)
                val cell = raster.bitmap.asAndroidBitmap()
                val scale = raster.contentWidth / case.edge
                val start = (cell.width - raster.contentWidth) / 2f
                val middle = cell.width / 2
                // What an even average leaves of a line that is thinner than a pixel.
                val even = 255 * minOf(1f, case.line * scale)
                val seen = (0..case.edge - case.line step case.pitch).map { at ->
                    val center = (start + (at + case.line / 2f) * scale).toInt()
                    (center - 1..center + 1).maxOf { Color.alpha(if (upright) cell.getPixel(it, middle) else cell.getPixel(middle, it)) }
                }
                val faint = seen.count { it < .4f * even }
                icon.recycle()
                "${case.edge} to ${raster.contentWidth} px, ${case.line} px lines, upright $upright: $faint of ${seen.size}, weakest ${seen.min()} of $even"
                    .takeIf { faint > 0 }
            }
        }
        assertEquals("lines lost", emptyList<String>(), lost)
    }
}
