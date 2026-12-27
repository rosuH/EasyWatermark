package me.rosuh.easywatermark.render.png

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/** PNG file bytes of this bitmap; see [PngEncoder.encode]. */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
suspend fun ImageBitmap.encodeToPng(): ByteArray {
    val out = PngBytes()
    PngEncoder.encode(width, height, asPngRows(), out)
    return out.toByteArray()
}

/** [encodeToPng] for call sites that cannot suspend; see [PngEncoder.encodeBlocking]. */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun ImageBitmap.encodeToPngBlocking(): ByteArray {
    val out = PngBytes()
    PngEncoder.encodeBlocking(width, height, asPngRows(), out)
    return out.toByteArray()
}

/** This bitmap's pixels for [PngEncoder]. */
internal expect fun ImageBitmap.asPngRows(): PngRowSource

/** [asPngRows] through Compose alone. */
internal fun ImageBitmap.readPixelsAsPngRows() = PngRowSource { firstRow, rowCount, out, outOffset ->
    readPixels(
        buffer = out,
        startX = 0,
        startY = firstRow,
        width = width,
        height = rowCount,
        bufferOffset = outOffset,
        stride = width,
    )
}

/** Keeps the pieces and joins them once, instead of growing one array through several copies. */
internal class PngBytes : PngSink {
    private val pieces = ArrayList<ByteArray>()

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        pieces += bytes.copyOfRange(offset, offset + length)
    }

    fun toByteArray(): ByteArray {
        val out = ByteArray(pieces.sumOf { it.size })
        var end = 0
        for (piece in pieces) {
            piece.copyInto(out, end)
            end += piece.size
        }
        return out
    }
}
