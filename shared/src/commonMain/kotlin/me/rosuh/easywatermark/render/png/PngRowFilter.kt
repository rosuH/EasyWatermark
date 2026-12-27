package me.rosuh.easywatermark.render.png

/**
 * Picks and applies one PNG row filter: Sub, Up or Average, whichever leaves the smallest sum of
 * absolute differences. None and Paeth are left out: on photos and on screenshots the three alone
 * compress as well as all five do, and Paeth is the one that needs branches per byte.
 *
 * Works on whole ARGB pixels, four channels at a time, because every channel is filtered alike.
 */
internal class PngRowFilter(private val width: Int, private val opaque: Boolean) {
    // Alpha is not written for opaque images; an opaque surround keeps it out of the row scores too.
    val outside: Int = if (opaque) 0xFF000000.toInt() else 0

    /**
     * Filters the row at [row] in [pixels]; the row above it starts at [row] - width.
     * Writes the filter type and the row to [out] at [outOffset] and returns the next free index.
     */
    fun filter(pixels: IntArray, row: Int, out: ByteArray, outOffset: Int): Int {
        var subScore = 0
        var upScore = 0
        var averageScore = 0
        // Every third pixel is enough to choose by (files grow by 0-2 %) and saves most of the time
        // spent here. The start shifts from row to row so that thin vertical lines are not missed.
        var i = row + 1 + row / width % SCORE_STEP
        val end = row + width
        while (i < end) {
            val pixel = pixels[i]
            val left = pixels[i - 1]
            val above = pixels[i - width]
            subScore += sumOfMagnitudes(minusBytes(pixel, left))
            upScore += sumOfMagnitudes(minusBytes(pixel, above))
            averageScore += sumOfMagnitudes(minusBytes(pixel, averageBytes(left, above)))
            i += SCORE_STEP
        }
        return when {
            subScore <= upScore && subScore <= averageScore ->
                write(FILTER_SUB, pixels, row, out, outOffset) { left, _ -> left }
            upScore <= averageScore ->
                write(FILTER_UP, pixels, row, out, outOffset) { _, above -> above }
            else ->
                write(FILTER_AVERAGE, pixels, row, out, outOffset) { left, above -> averageBytes(left, above) }
        }
    }

    private inline fun write(
        type: Int,
        pixels: IntArray,
        row: Int,
        out: ByteArray,
        outOffset: Int,
        predict: (left: Int, above: Int) -> Int,
    ): Int {
        val width = width
        var o = outOffset
        out[o++] = type.toByte()
        var left = outside
        if (opaque) {
            for (i in row until row + width) {
                val pixel = pixels[i]
                val v = minusBytes(pixel, predict(left, pixels[i - width]))
                out[o] = (v shr 16).toByte()
                out[o + 1] = (v shr 8).toByte()
                out[o + 2] = v.toByte()
                o += 3
                left = pixel
            }
        } else {
            for (i in row until row + width) {
                val pixel = pixels[i]
                val v = minusBytes(pixel, predict(left, pixels[i - width]))
                out[o] = (v shr 16).toByte()
                out[o + 1] = (v shr 8).toByte()
                out[o + 2] = v.toByte()
                out[o + 3] = (v shr 24).toByte()
                o += 4
                left = pixel
            }
        }
        return o
    }

    private companion object {
        const val FILTER_SUB = 1
        const val FILTER_UP = 2
        const val FILTER_AVERAGE = 3
        const val SCORE_STEP = 3
    }
}

private const val LOW_BITS = 0x7F7F7F7F
private const val HIGH_BITS = LOW_BITS.inv()

/** `a - b` in each of the four bytes, modulo 256. */
@Suppress("NOTHING_TO_INLINE")
private inline fun minusBytes(a: Int, b: Int): Int =
    ((a or HIGH_BITS) - (b and LOW_BITS)) xor ((a xor b.inv()) and HIGH_BITS)

/** `floor((a + b) / 2)` in each of the four bytes. */
@Suppress("NOTHING_TO_INLINE")
private inline fun averageBytes(a: Int, b: Int): Int =
    (a and b) + (((a xor b) ushr 1) and LOW_BITS)

/** Sum of `|v|` over the four bytes, each read as signed. */
@Suppress("NOTHING_TO_INLINE")
private inline fun sumOfMagnitudes(v: Int): Int {
    val negative = (v ushr 7) and 0x01010101
    val magnitudes = (v xor (negative * 255)) + negative
    val pairs = (magnitudes and 0x00FF00FF) + ((magnitudes ushr 8) and 0x00FF00FF)
    return (pairs and 0xFFFF) + (pairs ushr 16)
}
