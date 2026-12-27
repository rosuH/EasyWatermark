package me.rosuh.easywatermark.render.png

import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo

/** Round trips through Skia's own PNG codec; `PngEncoderInteropTest` adds the JDK's reader. */
class PngEncoderTest {

    private class Picture(val width: Int, val height: Int, val pixels: IntArray) : PngRowSource {
        override fun read(firstRow: Int, rowCount: Int, out: IntArray, outOffset: Int) {
            pixels.copyInto(out, outOffset, firstRow * width, (firstRow + rowCount) * width)
        }
    }

    private fun picture(width: Int, height: Int, pixel: (Int, Int) -> Int) =
        Picture(width, height, IntArray(width * height) { pixel(it % width, it / width) })

    private fun noise(width: Int, height: Int, opaque: Boolean): Picture {
        val random = Random(width * 31 + height)
        return picture(width, height) { _, _ ->
            if (opaque) random.nextInt() or OPAQUE else random.nextInt()
        }
    }

    private fun gradient(width: Int, height: Int) = picture(width, height) { x, y ->
        OPAQUE or ((x * 255 / width) shl 16) or ((y * 255 / height) shl 8) or ((x + y) and 0xFF)
    }

    private fun Picture.encode(knownOpaque: Boolean = false): ByteArray = PngBytes().also { out ->
        runBlocking { PngEncoder.encode(width, height, this@encode, out, knownOpaque) }
    }.toByteArray()

    private fun decode(png: ByteArray): Picture {
        val codec = Codec.makeFromData(Data.makeFromBytes(png))
        val info = ImageInfo(codec.width, codec.height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
        val bitmap = Bitmap().apply { allocPixels(info) }
        codec.readPixels(bitmap)
        val bytes = checkNotNull(bitmap.readPixels(info, info.minRowBytes, 0, 0))
        fun byte(i: Int) = bytes[i].toInt() and 0xFF
        return Picture(
            info.width,
            info.height,
            IntArray(info.width * info.height) {
                (byte(it * 4 + 3) shl 24) or (byte(it * 4 + 2) shl 16) or (byte(it * 4 + 1) shl 8) or byte(it * 4)
            },
        )
    }

    private fun assertRoundTrip(name: String, picture: Picture, colorType: Int) {
        val png = picture.encode()
        assertEquals(colorType, png[COLOR_TYPE_INDEX].toInt(), "$name colour type")
        val decoded = decode(png)
        assertEquals(picture.width to picture.height, decoded.width to decoded.height, name)
        assertContentEquals(picture.pixels, decoded.pixels, name)
    }

    @Test
    fun everySizeSurvivesUnchanged() {
        val bandRows = PngEncoder.bandRows(64)
        val sizes = listOf(
            1 to 1, 1 to 7, 1 to 70_000, 7 to 1, 70_000 to 1, 70_001 to 3, 3 to 5, 257 to 129, 641 to 479,
            64 to bandRows - 1, 64 to bandRows, 64 to bandRows + 1, 64 to bandRows * 2,
            // More bands than slots, so slots are reused.
            64 to bandRows * PngEncoder.MAX_BANDS_IN_FLIGHT + 1,
        )
        for ((width, height) in sizes) {
            assertRoundTrip("opaque noise ${width}x$height", noise(width, height, opaque = true), RGB)
            assertRoundTrip("alpha noise ${width}x$height", noise(width, height, opaque = false), RGBA)
            assertRoundTrip("gradient ${width}x$height", gradient(width, height), RGB)
        }
    }

    @Test
    fun alphaSurvivesUnchanged() {
        assertRoundTrip("clear", picture(300, 700) { _, _ -> 0 }, RGBA)
        assertRoundTrip("clear with colour", picture(300, 700) { x, y -> (x * y) and 0xFFFFFF }, RGBA)
        assertRoundTrip("partial", picture(300, 700) { x, y -> ((x and 0xFF) shl 24) or (y * 977 and 0xFFFFFF) }, RGBA)
        assertRoundTrip(
            "last pixel only",
            picture(300, 700) { x, y -> if (x == 299 && y == 699) 0xFE123456.toInt() else 0xFF123456.toInt() },
            RGBA,
        )
    }

    @Test
    fun flatAndExtremeRowsSurviveUnchanged() {
        assertRoundTrip("black", picture(640, 480) { _, _ -> OPAQUE }, RGB)
        assertRoundTrip("white", picture(640, 480) { _, _ -> -1 }, RGB)
        assertRoundTrip("checker", picture(640, 480) { x, y -> if ((x + y) and 1 == 0) -1 else OPAQUE }, RGB)
        assertRoundTrip("stripes", picture(640, 480) { _, y -> if (y and 1 == 0) -1 else OPAQUE }, RGB)
    }

    @Test
    fun knownOpaqueWritesTheSameFile() {
        val picture = gradient(700, 500)
        assertContentEquals(picture.encode(), picture.encode(knownOpaque = true))
    }

    @Test
    fun threadTimingDoesNotChangeTheBytes() {
        val picture = noise(500, 3000, opaque = false)
        val expected = PngBytes().also { out ->
            runBlocking {
                PngEncoder.encode(500, 3000, picture, out, false, Dispatchers.Default.limitedParallelism(1))
            }
        }.toByteArray()
        repeat(5) { assertContentEquals(expected, picture.encode()) }
        val blocking = PngBytes().also { PngEncoder.encodeBlocking(500, 3000, picture, it) }
        assertContentEquals(expected, blocking.toByteArray())
    }

    @Test
    fun blockingCallFinishesWithoutAnyWorker() {
        val stalled = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
        }
        val picture = gradient(500, 3000)
        val out = PngBytes()
        runBlocking {
            PngEncoder.encode(500, 3000, picture, out, false, stalled, callerHelps = true)
        }
        assertContentEquals(picture.encode(), out.toByteArray())
    }

    @Test
    fun cancellationStopsBetweenBands() {
        val picture = gradient(1000, 6000)
        var writes = 0
        var returned = false
        var readAfterReturn = false
        val source = PngRowSource { firstRow, rowCount, out, outOffset ->
            if (returned) readAfterReturn = true
            picture.read(firstRow, rowCount, out, outOffset)
        }
        assertFailsWith<CancellationException> {
            runBlocking {
                coroutineScope {
                    PngEncoder.encode(1000, 6000, source, { _, _, _ -> if (++writes == 3) cancel() })
                }
            }
        }
        returned = true
        runBlocking { kotlinx.coroutines.delay(50) }
        assertEquals(3, writes)
        assertTrue(!readAfterReturn, "source read after encode returned")
    }

    @Test
    fun sinkAndSourceFailuresReachTheCaller() {
        val picture = gradient(1000, 3000)
        val failure = IllegalStateException("disk full")
        val fromSink = assertFailsWith<IllegalStateException> {
            var writes = 0
            runBlocking {
                PngEncoder.encode(1000, 3000, picture, { _, _, _ -> if (++writes == 4) throw failure })
            }
        }
        assertSame(failure, fromSink)
        val fromSource = assertFailsWith<IllegalStateException> {
            PngEncoder.encodeBlocking(
                1000,
                3000,
                { firstRow, rowCount, out, outOffset ->
                    if (firstRow > 1000) throw failure
                    picture.read(firstRow, rowCount, out, outOffset)
                },
                PngBytes(),
                knownOpaque = true,
            )
        }
        assertSame(failure, fromSource)
        // Nothing is left behind that would disturb the next call.
        assertContentEquals(picture.pixels, decode(picture.encode()).pixels)
    }

    @Test
    fun emptyImageIsRejected() {
        val none = PngRowSource { _, _, _, _ -> }
        assertFailsWith<IllegalArgumentException> { PngEncoder.encodeBlocking(0, 5, none, PngBytes()) }
        assertFailsWith<IllegalArgumentException> { PngEncoder.encodeBlocking(5, 0, none, PngBytes()) }
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val RGB = 2
        const val RGBA = 6
        const val COLOR_TYPE_INDEX = 25
    }
}
