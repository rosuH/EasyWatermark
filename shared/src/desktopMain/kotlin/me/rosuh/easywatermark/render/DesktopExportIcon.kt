package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

/**
 * The full-size Image-mode icon of an export run, decoded once for all its photos and again when its file
 * changes. Safe to share between photos exporting at the same time. Call [release] when the run is over;
 * a photo that still draws the icon then keeps it until it is done.
 */
class DesktopExportIcon {
    private data class Key(val file: File, val modifiedAt: Long, val length: Long)

    private val slot = ExportIconSlot<Key>()

    /** @throws IllegalArgumentException if [file] is missing, not a regular file, or empty. */
    internal fun <R> use(file: File, draw: (ImageBitmap) -> R): R {
        require(file.isFile) { "Image-mode icon file is missing or not a regular file: '${file.path}'" }
        val wanted = Key(file, file.lastModified(), file.length())
        require(wanted.length > 0) { "Image-mode icon file is empty: '${file.path}'" }
        // Frozen, because Skiko copies a writable bitmap for every draw.
        return slot.use(wanted, { DesktopImageDecoder.decode(file).also { it.freezePixels() } }, draw)
    }

    fun release() = slot.release()
}
