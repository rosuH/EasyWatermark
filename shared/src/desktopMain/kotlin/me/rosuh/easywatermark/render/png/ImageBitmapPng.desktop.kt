package me.rosuh.easywatermark.render.png

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import java.nio.ByteOrder
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.BufferUtil
import org.jetbrains.skia.impl.use

/**
 * The same Skia conversion as Compose's `readPixels`, but through native memory that is freed at once.
 * `readPixels` leaves a byte array as big as the rows behind on every call: 93 MB for a 12 MP photo,
 * which is read twice. With several photos at once the Java heap grew by gigabytes.
 */
internal actual fun ImageBitmap.asPngRows(): PngRowSource {
    val bitmap = asSkiaBitmap()
    val rowBytes = width * 4
    return PngRowSource { firstRow, rowCount, out, outOffset ->
        val info = ImageInfo(width, rowCount, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB)
        Data.makeUninitialized(rowBytes * rowCount).use { data ->
            // Into an address, not into another Pixmap: Skiko lets only one thread at a time do that.
            val address = data.writableData()
            val converted = bitmap.peekPixels()?.use { it.readPixels(info, address, rowBytes, 0, firstRow) }
            check(converted == true) { "Could not read $rowCount rows from row $firstRow on" }
            // B, G, R, A in memory is one ARGB Int on the little-endian machines that Skiko runs on.
            BufferUtil.getByteBufferFromPointer(address, rowBytes * rowCount)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asIntBuffer()
                .get(out, outOffset, width * rowCount)
        }
    }
}
