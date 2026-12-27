package me.rosuh.easywatermark.render.png

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.util.zip.CRC32
import java.util.zip.Inflater
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the file against the JDK: container and CRCs by hand, Adler-32 by `Inflater`, pixels by ImageIO. */
class PngEncoderInteropTest {

    private class Parsed(val types: List<String>, val zlib: ByteArray)

    private fun parse(png: ByteArray): Parsed {
        val input = DataInputStream(ByteArrayInputStream(png))
        assertContentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            ByteArray(8).also(input::readFully),
        )
        val types = ArrayList<String>()
        val zlib = ByteArrayOutputStream()
        while (input.available() > 0) {
            val data = ByteArray(input.readInt() + 4).also(input::readFully)
            val type = String(data, 0, 4, Charsets.US_ASCII)
            assertEquals(CRC32().apply { update(data) }.value.toInt(), input.readInt(), "CRC of $type")
            types += type
            if (type == "IDAT") zlib.write(data, 4, data.size - 4)
        }
        return Parsed(types, zlib.toByteArray())
    }

    private fun check(width: Int, height: Int, pixels: IntArray, bytesPerPixel: Int, bands: Int) {
        val out = PngBytes()
        PngEncoder.encodeBlocking(
            width,
            height,
            { firstRow, rowCount, target, offset ->
                pixels.copyInto(target, offset, firstRow * width, (firstRow + rowCount) * width)
            },
            out,
        )
        val png = out.toByteArray()

        val parsed = parse(png)
        assertEquals(listOf("IHDR", "sRGB") + List(bands) { "IDAT" } + "IEND", parsed.types)

        val inflater = Inflater()
        try {
            inflater.setInput(parsed.zlib)
            val raw = ByteArray((width * bytesPerPixel + 1) * height)
            // The second call reads the trailer: Inflater throws there when the Adler-32 is wrong.
            assertEquals(raw.size, inflater.inflate(raw))
            assertEquals(0, inflater.inflate(ByteArray(1)))
            assertTrue(inflater.finished())
            assertEquals(0, inflater.remaining)
        } finally {
            inflater.end()
        }

        val image = ImageIO.read(ByteArrayInputStream(png))
        assertEquals(bytesPerPixel == 4, image.colorModel.hasAlpha())
        assertContentEquals(pixels, image.getRGB(0, 0, width, height, null, 0, width))
    }

    @Test
    fun jdkReadsEveryBandLayout() {
        val bandRows = PngEncoder.bandRows(128)
        val many = PngEncoder.MAX_BANDS_IN_FLIGHT * 2 + 1
        for ((height, bands) in listOf(1 to 1, bandRows to 1, bandRows + 1 to 2, bandRows * many to many)) {
            val random = Random(height)
            val alphaNoise = IntArray(128 * height) { random.nextInt() }
            check(128, height, alphaNoise, bytesPerPixel = 4, bands = bands)
            check(128, height, IntArray(alphaNoise.size) { alphaNoise[it] or (0xFF shl 24) }, 3, bands)
            check(128, height, IntArray(alphaNoise.size) { (0xFF shl 24) or it / 5 }, 3, bands)
        }
    }
}
