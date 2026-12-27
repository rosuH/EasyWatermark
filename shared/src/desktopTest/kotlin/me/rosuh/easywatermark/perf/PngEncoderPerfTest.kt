package me.rosuh.easywatermark.perf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.render.png.PngBytes
import me.rosuh.easywatermark.render.png.PngEncoder
import me.rosuh.easywatermark.render.png.asPngRows
import me.rosuh.easywatermark.render.png.encodeToPngBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Test

/** Opt-in: the shared PNG encoder against ImageIO (Desktop today) and Skia (iOS / Android today). */
class PngEncoderPerfTest {

    @Test
    fun encoders() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        compare("photo_3mp", decode(File(fixtures, "photo_3mp.png")), n = 9)
        compare("ui_3mp", screenshot(1290, 2400).toComposeImageBitmap(), n = 9)
        compare("photo_12mp", decode(File(fixtures, "photo_12mp.jpg")), n = 3)
    }

    private fun decode(file: File): ImageBitmap =
        Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()

    private fun compare(input: String, bitmap: ImageBitmap, n: Int) {
        val sizes = LinkedHashMap<String, Int>()
        fun variant(stage: String, encode: () -> ByteArray) = PerfBench.Variant(stage, input) {
            sizes[stage] = encode().size
        }
        fun shared(level: Int, parallelism: Int? = null) = PngBytes().also { out ->
            val workers = parallelism?.let { Dispatchers.Default.limitedParallelism(it) } ?: Dispatchers.Default
            runBlocking {
                PngEncoder.encode(bitmap.width, bitmap.height, bitmap.asPngRows(), out, false, workers, level = level)
            }
        }.toByteArray()

        val variants = buildList {
            add(
                variant("png.imageio") {
                    ByteArrayOutputStream().also { ImageIO.write(bitmap.toAwtImage(), "png", it) }.toByteArray()
                },
            )
            add(
                variant("png.skia") {
                    Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
                },
            )
            add(variant("png.shared") { bitmap.encodeToPngBlocking() })
            for (level in listOf(1, 2, 3, 4, 6)) add(variant("png.shared.L$level") { shared(level) })
            for (level in listOf(2, 4)) {
                for (threads in listOf(1, 4)) add(variant("png.shared.L$level.threads$threads") { shared(level, threads) })
            }
        }
        PerfBench.interleaved(n, warmup = 3, variants, gcEachRound = true)
        val skia = sizes.getValue("png.skia")
        val imageIo = sizes.getValue("png.imageio")
        for ((stage, size) in sizes) {
            PerfBench.note("size input=$input stage=$stage bytes=$size vsSkia=${ratio(size, skia)} vsImageIO=${ratio(size, imageIo)}")
        }
    }

    private fun ratio(a: Int, b: Int) = String.format(java.util.Locale.ROOT, "%.3f", a.toDouble() / b)

    /** A list screen: flat panels, antialiased text, round avatars and one gradient header. */
    private fun screenshot(width: Int, height: Int): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0xF7F8FA)
        g.fillRect(0, 0, width, height)
        g.paint = GradientPaint(0f, 0f, Color(0x3366DD), width.toFloat(), height / 6f, Color(0x8844CC))
        g.fillRect(0, 0, width, height / 6)
        val random = Random(7)
        val words = "watermark export photo share settings album today message battery network preview offline".split(" ")
        fun phrase(count: Int) = List(count) { words[random.nextInt(words.size)] }.joinToString(" ")
        for (y in height / 6 + 20 until height - 150 step 160) {
            g.color = Color.WHITE
            g.fillRoundRect(24, y, width - 48, 140, 28, 28)
            g.color = Color(Color.HSBtoRGB(random.nextFloat(), 0.6f, 0.85f))
            g.fillOval(48, y + 22, 96, 96)
            g.color = Color(0x202124)
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 34)
            g.drawString(phrase(3), 170, y + 58)
            g.color = Color(0x5F6368)
            g.font = Font(Font.SANS_SERIF, Font.PLAIN, 26)
            g.drawString(phrase(9), 170, y + 104)
        }
        g.dispose()
        return image
    }
}
