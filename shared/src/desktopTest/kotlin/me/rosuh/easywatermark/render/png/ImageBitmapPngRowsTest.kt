package me.rosuh.easywatermark.render.png

import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.impl.use

/** Desktop reads the rows past Compose: every pixel must be the one `readPixels` gives. */
class ImageBitmapPngRowsTest {

    @Test
    fun rowsAreWhatReadPixelsGives() {
        val formats = listOf(
            ImageInfo(WIDTH, HEIGHT, ColorType.BGRA_8888, ColorAlphaType.PREMUL, null),
            ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB),
            ImageInfo(WIDTH, HEIGHT, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.displayP3),
            ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_F16, ColorAlphaType.PREMUL, ColorSpace.sRGB),
            ImageInfo(WIDTH, HEIGHT, ColorType.RGB_565, ColorAlphaType.OPAQUE, null),
        )
        for (format in formats) {
            val image = translucentCircles(format).asComposeImageBitmap()
            for ((firstRow, rowCount) in listOf(0 to HEIGHT, 0 to 1, 17 to 40, HEIGHT - 1 to 1)) {
                fun rowsOf(source: PngRowSource) =
                    IntArray(WIDTH * (rowCount + 2)).also { source.read(firstRow, rowCount, it, WIDTH) }
                assertContentEquals(
                    rowsOf(image.readPixelsAsPngRows()),
                    rowsOf(image.asPngRows()),
                    "$format, $rowCount rows from $firstRow",
                )
            }
        }
    }

    private fun translucentCircles(format: ImageInfo): Bitmap {
        val bitmap = Bitmap().apply { allocPixels(format) }
        val random = Random(5)
        Canvas(bitmap).use { canvas ->
            canvas.clear(Color.TRANSPARENT)
            Paint().use { paint ->
                repeat(200) {
                    paint.color = random.nextInt()
                    canvas.drawCircle(random.nextInt(WIDTH).toFloat(), random.nextInt(HEIGHT).toFloat(), 20f, paint)
                }
            }
        }
        return bitmap
    }

    private companion object {
        const val WIDTH = 211
        const val HEIGHT = 97
    }
}
