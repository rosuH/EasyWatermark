package me.rosuh.easywatermark.render.png

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Source pixels, as `Bitmap.getPixels` and `ImageBitmap.readPixels` give them.
 *
 * [read] fills [IntArray] `out` from `outOffset` on with `rowCount` full rows starting at `firstRow`:
 * packed, non-premultiplied sRGB ARGB, no padding between rows. It is called from several threads at
 * once (each with its own array) and may be asked for the same row more than once, so the pixels must
 * not change until the encoder returns. It is never called after that.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun interface PngRowSource {
    fun read(firstRow: Int, rowCount: Int, out: IntArray, outOffset: Int)
}

/** Receives the file front to back, one call at a time. The array is reused: copy what must be kept. */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun interface PngSink {
    fun write(bytes: ByteArray, offset: Int, length: Int)
}

/**
 * Lossless PNG encoder that filters and deflates bands of rows on several cores.
 *
 * Every band is compressed on its own and ends on a byte boundary, so the bands join into one ordinary
 * zlib stream. The bands depend on the image size only: the bytes are the same on every run.
 *
 * Images without transparent pixels are written as 8-bit RGB, others as RGBA. The only chunk besides
 * IHDR / IDAT / IEND is sRGB, so nothing from the source file, EXIF included, can leak.
 *
 * Extra memory is about 11 MB at most, whatever the image size: [MAX_BANDS_IN_FLIGHT] bands with
 * 0.8 MB of buffers and 0.3 MB of zlib state each. Only rows wider than [BAND_PIXELS] need more.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
object PngEncoder {
    /**
     * Bands run on [Dispatchers.Default]; [sink] is called in the caller's context. Cancellation is
     * noticed between bands. Exceptions from [rows] and [sink] are rethrown as they are.
     *
     * @param knownOpaque true skips the search for transparent pixels. Alpha is dropped then, so pass
     *   it only when the bitmap itself says that it has none.
     */
    suspend fun encode(
        width: Int,
        height: Int,
        rows: PngRowSource,
        sink: PngSink,
        knownOpaque: Boolean = false,
    ) = encode(width, height, rows, sink, knownOpaque, Dispatchers.Default)

    /**
     * [encode] for call sites that cannot suspend. The calling thread does the next band itself when
     * no worker has picked it up, so this finishes even if every worker thread is blocked in here.
     */
    fun encodeBlocking(
        width: Int,
        height: Int,
        rows: PngRowSource,
        sink: PngSink,
        knownOpaque: Boolean = false,
    ) = runBlocking {
        encode(width, height, rows, sink, knownOpaque, Dispatchers.Default, callerHelps = true)
    }

    internal suspend fun encode(
        width: Int,
        height: Int,
        rows: PngRowSource,
        sink: PngSink,
        knownOpaque: Boolean,
        workers: CoroutineDispatcher,
        callerHelps: Boolean = false,
        level: Int = DEFAULT_LEVEL,
    ) {
        require(width > 0 && height > 0) { "PNG needs at least one pixel, got ${width}x$height" }
        val bandRows = bandRows(width)
        val bandCount = (height - 1) / bandRows + 1
        val slots = ArrayList<BandSlot>(MAX_BANDS_IN_FLIGHT)
        try {
            repeat(minOf(MAX_BANDS_IN_FLIGHT, bandCount)) {
                slots += BandSlot(width, height, minOf(bandRows, height), rows, level)
            }
            val scope = CoroutineScope(workers)

            var opaque = true
            if (!knownOpaque) {
                inOrder(scope, slots, bandCount, callerHelps, BandSlot::findAlpha) { slot, _ ->
                    opaque = slot.opaque
                    opaque
                }
            }

            val head = pngHead(width, height, opaque)
            sink.write(head, 0, head.size)
            var adler = 1
            inOrder(scope, slots, bandCount, callerHelps, { compress(it, opaque) }) { slot, band ->
                adler = combineAdler32(adler, slot.adler, slot.filteredSize)
                if (band == bandCount - 1) slot.sealLast(adler)
                sink.write(slot.chunk, 0, slot.chunkSize)
                true
            }
            sink.write(PNG_END, 0, PNG_END.size)
        } finally {
            slots.forEach(BandSlot::close)
        }
    }

    /** Whole rows per band: about [BAND_PIXELS] pixels, at least one row. */
    internal fun bandRows(width: Int): Int = maxOf(1, BAND_PIXELS / width)

    /**
     * Runs [work] for every band on [scope], at most one band per slot at a time, and [consume] in band
     * order in the caller's context until it returns false. No [work] is running when this returns.
     */
    private suspend fun inOrder(
        scope: CoroutineScope,
        slots: List<BandSlot>,
        bandCount: Int,
        callerHelps: Boolean,
        work: BandSlot.(Int) -> Unit,
        consume: (BandSlot, Int) -> Boolean,
    ) {
        val turns = arrayOfNulls<Turn>(slots.size)
        fun start(band: Int) {
            val slot = slots[band % slots.size]
            val turn = Turn { slot.work(band) }
            turns[band % slots.size] = turn
            scope.launch { turn.run() }
        }
        try {
            for (band in slots.indices) start(band)
            for (band in 0 until bandCount) {
                currentCoroutineContext().ensureActive()
                val turn = checkNotNull(turns[band % slots.size])
                if (callerHelps) turn.run()
                turn.await()
                if (!consume(slots[band % slots.size], band)) return
                if (band + slots.size < bandCount) start(band + slots.size)
            }
        } finally {
            withContext(NonCancellable) { turns.forEach { it?.revoke() } }
        }
    }

    internal const val BAND_PIXELS = 64 * 1024
    internal const val MAX_BANDS_IN_FLIGHT = 10

    /** Smaller files than the platform encoders at their level 6; levels 1-3 lose that on screenshots. */
    internal const val DEFAULT_LEVEL = 4
}

/** One band's work: done once, by whoever claims it first, or by nobody once revoked. */
private class Turn(private val work: () -> Unit) {
    private val claimed = CompletableDeferred<Unit>()
    private val finished = CompletableDeferred<Unit>()
    private var failure: Throwable? = null

    fun run() {
        if (!claimed.complete(Unit)) return
        try {
            work()
        } catch (t: Throwable) {
            failure = t
        } finally {
            finished.complete(Unit)
        }
    }

    suspend fun await() {
        finished.await()
        failure?.let { throw it }
    }

    /** Afterwards the work is not running and never will. */
    suspend fun revoke() {
        if (!claimed.complete(Unit)) finished.await()
    }
}

/** Reusable buffers for one band, from source pixels to a finished IDAT chunk. */
private class BandSlot(
    private val width: Int,
    private val height: Int,
    private val bandRows: Int,
    private val rows: PngRowSource,
    level: Int,
) {
    /** The row above the band, then the band. */
    private val pixels = IntArray(width * (bandRows + 1))
    private var filter: PngRowFilter? = null
    private var filtered = ByteArray(0)

    var opaque = false
        private set
    var chunk = ByteArray(0)
        private set
    var chunkSize = 0
        private set
    var filteredSize = 0
        private set
    var adler = 0
        private set
    private var deflatedEnd = 0

    /** Holds native memory, so it comes last: nothing can fail between here and the slot's [close]. */
    private val deflater = RawDeflater(level)

    fun findAlpha(band: Int) {
        val firstRow = band * bandRows
        val rowCount = minOf(bandRows, height - firstRow)
        rows.read(firstRow, rowCount, pixels, 0)
        var all = -1
        for (i in 0 until width * rowCount) all = all and pixels[i]
        opaque = all ushr 24 == 0xFF
    }

    fun compress(band: Int, opaque: Boolean) {
        val filter = filter ?: PngRowFilter(width, opaque).also {
            filter = it
            filtered = ByteArray((width * (if (opaque) 3 else 4) + 1) * bandRows)
            chunk = ByteArray(CHUNK_DATA + ZLIB_HEADER.size + deflateBound(filtered.size) + ADLER_SIZE + CRC_SIZE)
        }
        val firstRow = band * bandRows
        val rowCount = minOf(bandRows, height - firstRow)
        if (firstRow == 0) {
            pixels.fill(filter.outside, 0, width)
            rows.read(0, rowCount, pixels, width)
        } else {
            rows.read(firstRow - 1, rowCount + 1, pixels, 0)
        }
        var end = 0
        for (row in 1..rowCount) end = filter.filter(pixels, row * width, filtered, end)
        filteredSize = end
        adler = adler32(filtered, end)

        var start = CHUNK_DATA
        if (band == 0) {
            ZLIB_HEADER.copyInto(chunk, start)
            start += ZLIB_HEADER.size
        }
        val last = firstRow + rowCount == height
        deflatedEnd = start + deflater.deflate(filtered, end, chunk, start, last)
        // The last chunk also carries the checksum over all bands, which only the consumer knows.
        if (!last) seal(deflatedEnd)
    }

    fun sealLast(adlerOfAll: Int) {
        chunk.putInt(deflatedEnd, adlerOfAll)
        seal(deflatedEnd + ADLER_SIZE)
    }

    private fun seal(end: Int) {
        chunkSize = chunk.sealChunk(0, "IDAT", end - CHUNK_DATA)
    }

    fun close() = deflater.close()
}

private const val CHUNK_DATA = 8
private const val CRC_SIZE = 4
private const val ADLER_SIZE = 4

/** Deflate, 32 KB window, "fast" level hint, no dictionary. */
private val ZLIB_HEADER = byteArrayOf(0x78, 0x5E)

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

private val PNG_END = ByteArray(CHUNK_DATA + CRC_SIZE).also { it.sealChunk(0, "IEND", 0) }

/** Signature, IHDR and sRGB (perceptual intent, as Skia writes it). */
private fun pngHead(width: Int, height: Int, opaque: Boolean): ByteArray {
    val ihdr = PNG_SIGNATURE.size
    val srgb = ihdr + CHUNK_DATA + 13 + CRC_SIZE
    val head = ByteArray(srgb + CHUNK_DATA + 1 + CRC_SIZE)
    PNG_SIGNATURE.copyInto(head)
    head.putInt(ihdr + CHUNK_DATA, width)
    head.putInt(ihdr + CHUNK_DATA + 4, height)
    head[ihdr + CHUNK_DATA + 8] = 8
    head[ihdr + CHUNK_DATA + 9] = if (opaque) 2 else 6
    head.sealChunk(ihdr, "IHDR", 13)
    head.sealChunk(srgb, "sRGB", 1)
    return head
}

/** Adds length, type and CRC around the [dataSize] bytes already in place; returns the index after them. */
private fun ByteArray.sealChunk(start: Int, type: String, dataSize: Int): Int {
    putInt(start, dataSize)
    for (i in 0 until 4) this[start + 4 + i] = type[i].code.toByte()
    val end = start + CHUNK_DATA + dataSize
    putInt(end, crc32(this, start + 4, 4 + dataSize))
    return end + CRC_SIZE
}

private fun ByteArray.putInt(offset: Int, value: Int) {
    this[offset] = (value ushr 24).toByte()
    this[offset + 1] = (value ushr 16).toByte()
    this[offset + 2] = (value ushr 8).toByte()
    this[offset + 3] = value.toByte()
}
