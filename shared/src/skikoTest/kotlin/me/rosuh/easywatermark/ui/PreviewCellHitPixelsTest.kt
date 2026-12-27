package me.rosuh.easywatermark.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [hitsVisibleCellPixel] reads a part of the cell; the answer is that of the whole pixel map. */
class PreviewCellHitPixelsTest {

    private fun cell(width: Int, height: Int, random: Random): ImageBitmap = ImageBitmap(width, height).also { out ->
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(width.toFloat(), height.toFloat())) {
            repeat(6) {
                val at = Offset(random.nextInt(width).toFloat(), random.nextInt(height).toFloat())
                drawRect(Color.Red.copy(alpha = if (it % 3 == 0) .04f else .5f), at, Size(2f, 1f))
            }
        }
    }

    private fun wholeMap(cell: ImageBitmap, x: Float, y: Float, radius: Float, scaleX: Float, scaleY: Float): Boolean {
        val map = cell.toPixelMap()
        if (x >= 0f && x < map.width && y >= 0f && y < map.height && map[x.toInt(), y.toInt()].alpha > .05f) return true
        val xs = ceil(x - radius * scaleX).toInt().coerceAtLeast(0)..floor(x + radius * scaleX).toInt().coerceAtMost(map.width - 1)
        val ys = ceil(y - radius * scaleY).toInt().coerceAtLeast(0)..floor(y + radius * scaleY).toInt().coerceAtMost(map.height - 1)
        return ys.any { py -> xs.any { px ->
            val dx = (px - x) / scaleX
            val dy = (py - y) / scaleY
            dx * dx + dy * dy <= radius * radius && map[px, py].alpha > .05f
        } }
    }

    @Test
    fun matchesTheWholePixelMap() {
        val random = Random(7)
        var hits = 0
        repeat(20) {
            val cell = cell(20 + random.nextInt(60), 15 + random.nextInt(40), random)
            repeat(200) {
                val x = random.nextFloat() * (cell.width + 20) - 10
                val y = random.nextFloat() * (cell.height + 20) - 10
                val radius = random.nextFloat() * 9
                val sx = .3f + random.nextFloat() * 1.5f
                val sy = .3f + random.nextFloat() * 1.5f
                val expected = wholeMap(cell, x, y, radius, sx, sy)
                if (expected) hits++
                assertEquals(expected, hitsVisibleCellPixel(cell, x, y, radius, sx, sy), "at $x,$y r=$radius scale=$sx,$sy")
            }
        }
        assertTrue(hits in 200..3800, "both answers are covered: $hits")
    }
}
