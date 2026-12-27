package me.rosuh.easywatermark.render.png

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class PngChecksumTest {
    private val check = "123456789".encodeToByteArray()

    @Test
    fun checksumsMatchTheirPublishedCheckValues() {
        assertEquals(0xCBF43926.toInt(), crc32(check, 0, check.size))
        assertEquals(0x091E01DE, adler32(check, check.size))
    }

    @Test
    fun combinedAdlerEqualsAdlerOfTheWhole() {
        // 0xFF bytes and more than 65521 of them: both sums wrap.
        val inputs = listOf(Random(1).nextBytes(200_000), ByteArray(200_000) { -1 }, ByteArray(200_000))
        for (bytes in inputs) {
            for (cut in listOf(1, 2, 65_520, 65_521, 65_522, 131_042, 199_999)) {
                val second = bytes.copyOfRange(cut, bytes.size)
                val combined = combineAdler32(adler32(bytes, cut), adler32(second, second.size), second.size)
                assertEquals(adler32(bytes, bytes.size), combined, "cut at $cut")
            }
        }
        assertEquals(adler32(check, check.size), combineAdler32(1, adler32(check, check.size), check.size))
    }

    @Test
    fun deflateBoundHoldsForIncompressibleData() {
        for (level in listOf(0, 1, PngEncoder.DEFAULT_LEVEL, 9)) {
            val deflater = RawDeflater(level)
            try {
                for (size in listOf(1, 7, 1000, 70_000, 300_000)) {
                    val input = Random(size).nextBytes(size)
                    for (last in listOf(false, true)) {
                        // Throws when the output does not fit.
                        deflater.deflate(input, size, ByteArray(deflateBound(size)), 0, last)
                    }
                }
            } finally {
                deflater.close()
            }
        }
    }
}
