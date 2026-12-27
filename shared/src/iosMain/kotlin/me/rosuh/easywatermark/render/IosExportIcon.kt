package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap

/**
 * The full-size icon of an export run, decoded once for all its photos: [CommonWatermarkPipeline] finds
 * its memoised cell only for the same bitmap. Call [release] when the run is over; a photo that still
 * draws the icon then keeps it until it is done.
 */
internal object IosExportIcon {
    private class Key(private val encoded: ByteArray) {
        override fun equals(other: Any?): Boolean = other is Key && encoded.contentEquals(other.encoded)
        override fun hashCode(): Int = encoded.contentHashCode()
    }

    private val slot = ExportIconSlot<Key>()

    fun <R> use(iconBytes: ByteArray, draw: (ImageBitmap) -> R): R =
        slot.use(Key(iconBytes), { IosImageDecoder.decode(iconBytes) }, draw)

    fun release() = slot.release()
}
