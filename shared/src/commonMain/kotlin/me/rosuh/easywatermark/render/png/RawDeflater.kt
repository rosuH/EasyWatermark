package me.rosuh.easywatermark.render.png

/** Raw DEFLATE (no zlib header) over the platform's zlib. Not thread-safe; [close] frees native memory. */
internal expect class RawDeflater(level: Int) {
    /**
     * Compresses the first [length] bytes of [input] on their own (no history from earlier calls) and
     * returns how many bytes were written to [output] from [outputOffset] on.
     *
     * Ends on a byte boundary, so results can be concatenated; only the [last] one closes the stream.
     * [output] must have [deflateBound] bytes free.
     */
    fun deflate(input: ByteArray, length: Int, output: ByteArray, outputOffset: Int, last: Boolean): Int

    fun close()
}

internal expect fun adler32(bytes: ByteArray, length: Int): Int

internal expect fun crc32(bytes: ByteArray, offset: Int, length: Int): Int

/** zlib's own worst case for any level and window, plus the empty block that a sync flush appends. */
internal fun deflateBound(length: Int): Int = length + length / 8 + length / 64 + 32

private const val ADLER_BASE = 65521L

/** Adler-32 of two joined blocks, from the sum of each and the [secondLength] of the second. */
internal fun combineAdler32(first: Int, second: Int, secondLength: Int): Int {
    val a1 = (first and 0xFFFF).toLong()
    val b1 = (first ushr 16).toLong()
    val a2 = (second and 0xFFFF).toLong()
    val b2 = (second ushr 16).toLong()
    val a = (a1 + a2 + ADLER_BASE - 1) % ADLER_BASE
    val b = (b1 + b2 + (secondLength % ADLER_BASE) * (a1 + ADLER_BASE - 1)) % ADLER_BASE
    return ((b shl 16) or a).toInt()
}
