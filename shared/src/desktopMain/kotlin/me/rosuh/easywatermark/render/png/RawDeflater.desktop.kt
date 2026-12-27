package me.rosuh.easywatermark.render.png

import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.Deflater

internal actual class RawDeflater actual constructor(level: Int) {
    private val deflater = Deflater(level, true)

    actual fun deflate(
        input: ByteArray,
        length: Int,
        output: ByteArray,
        outputOffset: Int,
        last: Boolean,
    ): Int {
        deflater.reset()
        deflater.setInput(input, 0, length)
        val capacity = output.size - outputOffset
        val written = if (last) {
            deflater.finish()
            deflater.deflate(output, outputOffset, capacity)
        } else {
            deflater.deflate(output, outputOffset, capacity, Deflater.SYNC_FLUSH)
        }
        check(if (last) deflater.finished() else written in 1 until capacity) { "deflate output did not fit" }
        return written
    }

    actual fun close() = deflater.end()
}

internal actual fun adler32(bytes: ByteArray, length: Int): Int =
    Adler32().apply { update(bytes, 0, length) }.value.toInt()

internal actual fun crc32(bytes: ByteArray, offset: Int, length: Int): Int =
    CRC32().apply { update(bytes, offset, length) }.value.toInt()
