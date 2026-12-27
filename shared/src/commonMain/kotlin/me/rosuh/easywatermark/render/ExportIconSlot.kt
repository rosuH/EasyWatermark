package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.concurrent.Volatile

/**
 * The full-size sticker of an export run, decoded once for all its photos. They may draw it at the same
 * time; the others wait for the first decode.
 *
 * The garbage collector does not see its pixels (native memory), so they are freed by hand: once the slot has
 * let go of the sticker ([release], or another [K]) and the last photo that draws it is done. The end of
 * a run alone is not enough, because the next run may already draw the same sticker.
 *
 * The key of a memoised cell may hold a freed sticker until the cell is evicted. It only compares it.
 */
internal class ExportIconSlot<K : Any> {

    private class Held<K>(val key: K, val icon: ImageBitmap) {
        var users = 0
    }

    private val lock = IconCacheLock()
    private var held: Held<K>? = null

    /** Lends the sticker to [draw], which must not keep it. */
    fun <R> use(key: K, decode: () -> ImageBitmap, draw: (ImageBitmap) -> R): R {
        val borrowed = borrow(key, decode)
        return try {
            draw(borrowed.icon)
        } finally {
            giveBack(borrowed)
        }
    }

    fun release() = lock.withLock { letGo() }

    private fun borrow(key: K, decode: () -> ImageBitmap): Held<K> = lock.withLock {
        val current = held?.takeIf { it.key == key } ?: Held(key, decode()).also {
            letGo()
            held = it
            exportIconForTests?.invoke(it.icon)
        }
        current.users += 1
        current
    }

    private fun giveBack(borrowed: Held<K>) = lock.withLock {
        borrowed.users -= 1
        if (borrowed.users == 0 && borrowed !== held) borrowed.icon.releasePixels()
    }

    private fun letGo() {
        held?.let { if (it.users == 0) it.icon.releasePixels() }
        held = null
    }
}

/** Test seam: sees every sticker that is decoded for an export. */
@Volatile
internal var exportIconForTests: ((ImageBitmap) -> Unit)? = null
