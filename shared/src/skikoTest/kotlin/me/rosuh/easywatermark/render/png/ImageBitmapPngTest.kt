package me.rosuh.easywatermark.render.png

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

class ImageBitmapPngTest {

    private fun drawn(background: Color): ImageBitmap = ImageBitmap(333, 777).also { bitmap ->
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, 333f, 777f, Paint().apply { color = background })
        for (i in 0 until 40) {
            canvas.drawCircle(
                Offset(i * 9f, i * 19f),
                30f,
                Paint().apply { color = Color(red = i * 6, green = 255 - i * 6, blue = 128, alpha = 60 + i * 4) },
            )
        }
        canvas.drawRect(androidx.compose.ui.geometry.Rect(Offset(50f, 60f), Size(70f, 80f)), Paint())
    }

    private fun ImageBitmap.argb() = IntArray(width * height).also { readPixels(it) }

    private fun decoded(png: ByteArray) = Image.makeFromEncoded(png).toComposeImageBitmap().argb()

    @Test
    fun matchesWhatSkiaWritesForTheSameBitmap() {
        for (background in listOf(Color.White, Color.Transparent, Color(0x8033AA55))) {
            val bitmap = drawn(background)
            val skia = checkNotNull(
                Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG),
            ).bytes
            assertContentEquals(decoded(skia), decoded(bitmap.encodeToPngBlocking()), "$background")
            assertContentEquals(bitmap.encodeToPngBlocking(), runBlocking { bitmap.encodeToPng() })
        }
    }
}
