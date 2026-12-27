package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Small LRU of rastered cells, each with what was derived from it (the stitched REPEAT tile, the crop
 * to its visible pixels), bounded by [maxEntries] and [maxBytes]. The newest entry always stays, whatever its size.
 *
 * Holds finished cells only; [CommonWatermarkPipeline] owns the keys and the single flight. A cell
 * whose bitmap was released elsewhere is dropped, never handed out.
 */
internal class WatermarkCellMemo(
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxBytes: Long = MAX_BYTES,
) {
    private class Entry(val cell: RasteredWatermarkCell, val iconBytes: Long) {
        var tile: ImageBitmap? = null
        var ink: CellInk? = null

        fun bytes(): Long =
            cell.bitmap.byteSize() + iconBytes + (tile?.byteSize() ?: 0L) + (ink?.bitmap?.byteSize() ?: 0L)
    }

    private val lock = IconCacheLock()
    private val entries = LinkedHashMap<Any, Entry>()

    fun get(key: Any): RasteredWatermarkCell? = lock.withLock {
        val entry = entries.remove(key) ?: return@withLock null
        if (entry.cell.bitmap.isReleased()) return@withLock null
        entries[key] = entry
        entry.cell
    }

    /** [iconBytes]: size of an icon bitmap that [key] keeps alive. */
    fun put(key: Any, cell: RasteredWatermarkCell, iconBytes: Long = 0L) {
        lock.withLock {
            entries.remove(key)
            entries[key] = Entry(cell, iconBytes)
            trim()
        }
    }

    /** The tile stored for [cell] (by identity), if that cell is still held. */
    fun repeatTile(cell: ImageBitmap): ImageBitmap? = lock.withLock {
        entries.values.firstOrNull { it.cell.bitmap === cell }?.tile?.takeUnless { it.isReleased() }
    }

    /**
     * Keeps [tile] with [cell]; returns the kept tile, which is an earlier one if a caller raced, or
     * null when that cell is not held. Others may draw a kept tile: never release it.
     */
    fun putRepeatTile(cell: ImageBitmap, tile: ImageBitmap): ImageBitmap? = lock.withLock {
        val entry = entries.values.firstOrNull { it.cell.bitmap === cell } ?: return@withLock null
        entry.tile?.takeUnless { it.isReleased() }?.let { return@withLock it }
        entry.tile = tile
        trim()
        tile
    }

    /** The crop stored for [cell] (by identity), if that cell is still held. */
    fun ink(cell: ImageBitmap): CellInk? = lock.withLock {
        entries.values.firstOrNull { it.cell.bitmap === cell }?.ink?.takeUnless { it.bitmap.isReleased() }
    }

    /** [putRepeatTile] for the crop. */
    fun putInk(cell: ImageBitmap, ink: CellInk): CellInk? = lock.withLock {
        val entry = entries.values.firstOrNull { it.cell.bitmap === cell } ?: return@withLock null
        entry.ink?.takeUnless { it.bitmap.isReleased() }?.let { return@withLock it }
        entry.ink = ink
        trim()
        ink
    }

    fun clear() {
        lock.withLock { entries.clear() }
    }

    fun sizeForTests(): Int = lock.withLock { entries.size }

    private fun trim() {
        var bytes = entries.values.sumOf { it.bytes() }
        while (entries.size > 1 && (entries.size > maxEntries || bytes > maxBytes)) {
            val eldest = entries.entries.iterator().next()
            bytes -= eldest.value.bytes()
            entries.remove(eldest.key)
        }
    }

    companion object {
        /** The preview cell, an export cell for a few photo widths, and the previous value of each. */
        const val MAX_ENTRIES: Int = 6

        /** Two cells at the 2048 px cap (16 MiB each); a default preview cell is ~160 KiB. */
        const val MAX_BYTES: Long = 32L * 1024 * 1024
    }
}

internal fun ImageBitmap.byteSize(): Long = width.toLong() * height * 4
