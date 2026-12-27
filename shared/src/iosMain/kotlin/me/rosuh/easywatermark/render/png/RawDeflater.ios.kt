@file:OptIn(ExperimentalForeignApi::class)

package me.rosuh.easywatermark.render.png

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.Z_SYNC_FLUSH
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.deflateReset
import platform.zlib.z_stream

internal actual class RawDeflater actual constructor(level: Int) {
    private var stream: z_stream? = null

    init {
        val z = nativeHeap.alloc<z_stream>()
        z.zalloc = null
        z.zfree = null
        z.opaque = null
        // Negative window bits: raw deflate. 15 / 8 are zlib's defaults, as java.util.zip uses.
        val result = deflateInit2_(
            z.ptr, level, Z_DEFLATED, -15, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().convert(),
        )
        if (result != Z_OK) {
            nativeHeap.free(z)
            error("deflateInit2 failed: $result")
        }
        stream = z
    }

    actual fun deflate(
        input: ByteArray,
        length: Int,
        output: ByteArray,
        outputOffset: Int,
        last: Boolean,
    ): Int {
        val z = checkNotNull(stream) { "RawDeflater is closed" }
        val capacity = output.size - outputOffset
        return input.usePinned { source ->
            output.usePinned { target ->
                deflateReset(z.ptr)
                z.next_in = source.addressOf(0).reinterpret<UByteVar>()
                z.avail_in = length.convert()
                z.next_out = target.addressOf(outputOffset).reinterpret<UByteVar>()
                z.avail_out = capacity.convert()
                val result = platform.zlib.deflate(z.ptr, if (last) Z_FINISH else Z_SYNC_FLUSH)
                val written = capacity - z.avail_out.toInt()
                check(if (last) result == Z_STREAM_END else result == Z_OK && written < capacity) {
                    "deflate output did not fit ($result)"
                }
                written
            }
        }
    }

    actual fun close() {
        val z = stream ?: return
        stream = null
        deflateEnd(z.ptr)
        nativeHeap.free(z)
    }
}

internal actual fun adler32(bytes: ByteArray, length: Int): Int = bytes.usePinned {
    platform.zlib.adler32(1u, it.addressOf(0).reinterpret<UByteVar>(), length.convert()).toInt()
}

internal actual fun crc32(bytes: ByteArray, offset: Int, length: Int): Int = bytes.usePinned {
    platform.zlib.crc32(0u, it.addressOf(offset).reinterpret<UByteVar>(), length.convert()).toInt()
}
