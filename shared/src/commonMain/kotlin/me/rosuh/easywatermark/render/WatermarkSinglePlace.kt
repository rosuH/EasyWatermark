package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * Where the one cell of a Single (CLAMP) mark lies: its top-left in photo pixels. Every place that
 * draws, hits or drags a Single mark asks here, so the preview and the export agree.
 *
 * It is the user's offset (a fraction of the photo) for as long as anything of the mark shows. The
 * mark sits in the middle of its cell, and a ring or a frame is empty in its own middle, so a large
 * one or one with wide gaps can miss the photo altogether, and the export would carry no watermark.
 * Only then it comes in by the shortest way (owner's choice, 2026-12-27, over the photo's centre and
 * over a warning): all of it on an axis where it fits, else until a piece of it shows.
 *
 * @param cell the raster, drawn [drawWidth] × [drawHeight] in the middle of the cell.
 * @param spots of [cell]; null: nothing is known of the mark, and it stays at the offset.
 */
internal fun singleStart(
    photoWidth: Float,
    photoHeight: Float,
    cell: ImageBitmap,
    cellWidth: Int,
    cellHeight: Int,
    drawWidth: Int,
    drawHeight: Int,
    offsetX: Float,
    offsetY: Float,
    spots: MarkSpots?,
): Offset {
    val start = Offset(offsetX * photoWidth, offsetY * photoHeight)
    if (spots == null || !start.x.isFinite() || !start.y.isFinite()) return start
    val middle = Offset(cellWidth / 2f, cellHeight / 2f)
    if (spots.anyWhollyInside(photoWidth, photoHeight, start + middle)) return start
    val ink = spots.inkOf(cell)
    if (ink.isEmpty) return start

    val scaleX = drawWidth / cell.width.toFloat()
    val scaleY = drawHeight / cell.height.toFloat()
    val padX = (cellWidth - drawWidth) / 2f
    val padY = (cellHeight - drawHeight) / 2f
    fun shows(at: Offset): Boolean {
        val x = at.x + padX
        val y = at.y + padY
        return ink.anyIn(
            firstPixelIn(-x / scaleX), firstPixelIn(-y / scaleY),
            firstPixelOut((photoWidth - x) / scaleX), firstPixelOut((photoHeight - y) / scaleY),
        )
    }
    if (shows(start)) return start

    // Rounding must not make an exact fit too large.
    val fitsX = (ink.right - ink.left) * scaleX <= photoWidth + .01f
    val fitsY = (ink.bottom - ink.top) * scaleY <= photoHeight + .01f
    val near = Offset(
        if (fitsX) wholeInside(photoWidth, start.x, padX + ink.left * scaleX, padX + ink.right * scaleX) else start.x,
        if (fitsY) wholeInside(photoHeight, start.y, padY + ink.top * scaleY, padY + ink.bottom * scaleY) else start.y,
    )
    if ((fitsX && fitsY) || shows(near)) return near

    var place = near
    var least = Float.MAX_VALUE
    for (i in 0 until spots.at.size / 2) {
        val wayX = if (fitsX) 0f else wayInto(photoWidth, near.x + middle.x + spots.at[2 * i], spots.reachX)
        val wayY = if (fitsY) 0f else wayInto(photoHeight, near.y + middle.y + spots.at[2 * i + 1], spots.reachY)
        // The weight only chooses between ways about as short: a ring is as near on several sides, and
        // rounding would choose another one at every step of a slider.
        val way = hypot(wayX, wayY) * (100f + spots.weight[i])
        if (way >= least) continue
        val candidate = near + Offset(wayX, wayY)
        // A spot can be the empty middle of a letter.
        if (!shows(candidate)) continue
        least = way
        place = candidate
    }
    return place
}

/** [singleStart] of this cell. */
internal fun RasteredWatermarkCell.singleStart(photoWidth: Float, photoHeight: Float, offset: Offset): Offset =
    singleStart(
        photoWidth, photoHeight, bitmap, logicalWidth, logicalHeight, drawWidth, drawHeight, offset.x, offset.y, spots,
    )

/**
 * The offset of the place where [singleStart] shows a mark with [offset]: [offset] itself unless the
 * mark was brought in. Committing it leaves nothing for the next drag or step to undo.
 */
internal fun shownSingleOffset(photoWidth: Float, photoHeight: Float, offset: Offset, start: Offset): Offset =
    if (start == Offset(offset.x * photoWidth, offset.y * photoHeight)) {
        offset
    } else {
        Offset(start.x / photoWidth, start.y / photoHeight)
    }

/**
 * How much of a pixel must lie in the photo. Between whole pixels its edge row is drawn that much
 * fainter, and it is seen down to [VISIBLE_ALPHA].
 */
private const val SEEN_PART = VISIBLE_ALPHA / 255f

/** The first pixel that is seen when the photo starts at [edge]. */
private fun firstPixelIn(edge: Float): Int = ceil(edge - 1f + SEEN_PART).toInt()

/** The first pixel that is no longer seen when the photo ends at [edge]. */
private fun firstPixelOut(edge: Float): Int = floor(edge - SEEN_PART).toInt() + 1

/** The start nearest to [start] with all from [first] to [last] after it in the photo, where that fits. */
private fun wholeInside(photo: Float, start: Float, first: Float, last: Float): Float =
    // Not coerceIn: rounding can put the limits of an exact fit the wrong way round, and it would throw.
    start.coerceAtMost(photo - last).coerceAtLeast(-first)

/** The way that brings a spot at [at] into the photo with its [reach]; 0 if it is. */
private fun wayInto(photo: Float, at: Float, reach: Float): Float {
    val margin = min(reach, photo / 4f)
    return at.coerceIn(margin, photo - margin) - at
}

/** One bit for each pixel of a cell: whether it is visible. Small enough to keep, and fast to ask. */
internal class MarkInk private constructor(
    private val wordsPerRow: Int,
    private val bits: LongArray,
    /** The box around all visible pixels; [right] and [bottom] are behind the last one. */
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val isEmpty: Boolean get() = right <= left

    /** Whether a visible pixel lies in the rectangle; [toX] and [toY] are not part of it. */
    fun anyIn(fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
        val x0 = maxOf(fromX, left)
        val x1 = minOf(toX, right)
        val y0 = maxOf(fromY, top)
        val y1 = minOf(toY, bottom)
        if (x0 >= x1 || y0 >= y1) return false
        val firstWord = x0 shr 6
        val lastWord = (x1 - 1) shr 6
        val firstMask = -1L shl (x0 and 63)
        val lastMask = -1L ushr (63 - ((x1 - 1) and 63))
        for (y in y0 until y1) {
            for (word in firstWord..lastWord) {
                var found = bits[y * wordsPerRow + word]
                if (word == firstWord) found = found and firstMask
                if (word == lastWord) found = found and lastMask
                if (found != 0L) return true
            }
        }
        return false
    }

    companion object {
        /** Rows read at a time, so that a 2048 px cell does not need a 16 MiB buffer. */
        private const val STRIP_ROWS = 64

        /** Reads [cell]. Pixels fainter than [VISIBLE_ALPHA] count only in a mark that has no others. */
        fun of(cell: ImageBitmap): MarkInk {
            val wordsPerRow = (cell.width + 63) shr 6
            val bits = LongArray(wordsPerRow * cell.height)
            val strip = minOf(STRIP_ROWS, cell.height)
            val pixels = IntArray(cell.width * strip)
            fun read(threshold: Int): Pair<MarkInk, Int> {
                var left = cell.width
                var right = 0
                var top = cell.height
                var bottom = 0
                var strongest = 0
                for (y in 0 until cell.height) {
                    val inStrip = y % strip
                    if (inStrip == 0) {
                        cell.readPixels(pixels, startX = 0, startY = y, width = cell.width, height = minOf(strip, cell.height - y))
                    }
                    for (x in 0 until cell.width) {
                        val alpha = pixels[inStrip * cell.width + x] ushr 24
                        if (alpha == 0) continue
                        if (alpha > strongest) strongest = alpha
                        if (alpha < threshold) continue
                        val word = y * wordsPerRow + (x shr 6)
                        bits[word] = bits[word] or (1L shl (x and 63))
                        if (x < left) left = x
                        if (x >= right) right = x + 1
                        if (y < top) top = y
                        bottom = y + 1
                    }
                }
                return MarkInk(wordsPerRow, bits, left, top, right, bottom) to strongest
            }
            val (ink, strongest) = read(VISIBLE_ALPHA)
            return if (ink.isEmpty && strongest > 0) read(strongest).first else ink
        }
    }
}
