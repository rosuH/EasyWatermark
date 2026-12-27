package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs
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
 * @param margin the mark comes in unless it shows at least this far from the edges of the photo.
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
    margin: Float = 0f,
): Offset {
    val start = Offset(offsetX * photoWidth, offsetY * photoHeight)
    if (spots == null || !start.x.isFinite() || !start.y.isFinite()) return start
    val middle = Offset(cellWidth / 2f, cellHeight / 2f)
    val inMargin = start + middle - Offset(margin, margin)
    if (spots.anyWhollyInside(photoWidth - 2 * margin, photoHeight - 2 * margin, inMargin)) return start
    val ink = spots.inkOf(cell)
    if (ink.isEmpty) return start

    val scaleX = drawWidth / cell.width.toFloat()
    val scaleY = drawHeight / cell.height.toFloat()
    val pad = Offset((cellWidth - drawWidth) / 2f, (cellHeight - drawHeight) / 2f)
    fun shows(at: Offset, margin: Float) =
        ink.showsIn(cell, at + pad, scaleX, scaleY, photoWidth, photoHeight, margin)
    if (shows(start, margin)) return start

    // Rounding must not make an exact fit too large.
    val fitsX = (ink.right - ink.left) * scaleX <= photoWidth + .01f
    val fitsY = (ink.bottom - ink.top) * scaleY <= photoHeight + .01f
    val near = Offset(
        if (fitsX) wholeInside(photoWidth, start.x, pad.x + ink.left * scaleX, pad.x + ink.right * scaleX) else start.x,
        if (fitsY) wholeInside(photoHeight, start.y, pad.y + ink.top * scaleY, pad.y + ink.bottom * scaleY) else start.y,
    )
    // A piece that comes in shows clearly, not by one pixel that another resolution does not have. All
    // parts of this grow with the photo, so that the preview and the export choose the same place.
    val side = min(photoWidth, photoHeight)
    val clear = min(side / 100f, min(spots.reachX, spots.reachY) / 2f)
    if ((fitsX && fitsY) || shows(near, clear)) return near

    var place: Offset? = null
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
        if (!shows(candidate, clear)) continue
        least = way
        place = candidate
    }
    // Every spot can be one: a low photo between the two strokes of a large letter.
    return place ?: (near + ink.wayIn(near + pad, scaleX, scaleY, photoWidth, photoHeight, fitsX, fitsY, side / 25f))
}

/**
 * The preview stores a place only if the mark shows this many of its pixels from the edges of the
 * photo. The export has its own raster of the mark: where one pixel shows, there may be none in it.
 * Text widths round differently in the two: the default text reaches up to 4 px further in the preview.
 */
internal const val STORED_PLACE_MARGIN_PX = 5f

/** [singleStart] of this cell. */
internal fun RasteredWatermarkCell.singleStart(
    photoWidth: Float,
    photoHeight: Float,
    offset: Offset,
    margin: Float = 0f,
): Offset = singleStart(
    photoWidth, photoHeight, bitmap, logicalWidth, logicalHeight, drawWidth, drawHeight, offset.x, offset.y, spots, margin,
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
    /** The alpha from which a drawn pixel is seen. */
    private val seenAlpha: Float,
) {
    val isEmpty: Boolean get() = right <= left

    /**
     * Whether anything is seen of [cell], drawn from [at], more than [margin] inside the photo. Between
     * whole pixels each pixel drawn is a mix of its neighbours, and at an edge the strong one can be
     * outside. So this mixes them like the drawing does (bilinear), around the visible pixels only.
     */
    fun showsIn(
        cell: ImageBitmap,
        at: Offset,
        scaleX: Float,
        scaleY: Float,
        photoWidth: Float,
        photoHeight: Float,
        margin: Float,
    ): Boolean {
        val columns = ceil(margin).toInt()..floor(photoWidth - margin).toInt() - 1
        val rows = ceil(margin).toInt()..floor(photoHeight - margin).toInt() - 1
        if (columns.isEmpty() || rows.isEmpty()) return false
        // Where the middle of a drawn pixel lies in the cell; whole numbers are middles of cell pixels.
        fun cellX(column: Int) = (column + .5f - at.x) / scaleX - .5f
        fun cellY(row: Int) = (row + .5f - at.y) / scaleY - .5f
        val fromX = maxOf(floor(cellX(columns.first)).toInt(), left)
        val toX = minOf(floor(cellX(columns.last)).toInt() + 2, right)
        val fromY = maxOf(floor(cellY(rows.first)).toInt(), top)
        val toY = minOf(floor(cellY(rows.last)).toInt() + 2, bottom)
        if (fromX >= toX) return false

        val readX = maxOf(fromX - 1, 0)
        val readWidth = minOf(toX + 1, cell.width) - readX
        var pixels: IntArray? = null
        for (y in fromY until toY) {
            var x = nextIn(y, fromX)
            if (x < 0 || x >= toX) continue
            val readY = maxOf(y - 1, 0)
            val readHeight = minOf(y + 2, cell.height) - readY
            val read = pixels ?: IntArray(readWidth * 3).also { pixels = it }
            cell.readPixels(read, startX = readX, startY = readY, width = readWidth, height = readHeight)
            fun alpha(cellX: Int, cellY: Int): Int {
                val column = cellX - readX
                val row = cellY - readY
                return if (column in 0 until readWidth && row in 0 until readHeight) read[row * readWidth + column] ushr 24 else 0
            }
            fun drawn(column: Int, row: Int): Float {
                val mixX = cellX(column)
                val mixY = cellY(row)
                val x0 = floor(mixX).toInt()
                val y0 = floor(mixY).toInt()
                val partX = mixX - x0
                val partY = mixY - y0
                return (alpha(x0, y0) * (1f - partX) + alpha(x0 + 1, y0) * partX) * (1f - partY) +
                    (alpha(x0, y0 + 1) * (1f - partX) + alpha(x0 + 1, y0 + 1) * partX) * partY
            }
            val row = floor(at.y + (y + .5f) * scaleY - .5f).toInt()
            while (x in 0 until toX) {
                val column = floor(at.x + (x + .5f) * scaleX - .5f).toInt()
                for (r in row..row + 1) {
                    for (c in column..column + 1) {
                        // Half a step: the drawing rounds.
                        if (drawn(c.coerceIn(columns), r.coerceIn(rows)) >= seenAlpha - .5f) return true
                    }
                }
                x = nextIn(y, x + 1)
            }
        }
        return false
    }

    /**
     * The shortest way that brings a visible pixel [margin] into the photo, when the cell is drawn from
     * [at]. On an axis where the mark fits it stays.
     */
    fun wayIn(
        at: Offset,
        scaleX: Float,
        scaleY: Float,
        photoWidth: Float,
        photoHeight: Float,
        fitsX: Boolean,
        fitsY: Boolean,
        margin: Float,
    ): Offset {
        var way = Offset.Zero
        var least = Float.MAX_VALUE
        // The first cell pixel whose middle is far enough in the photo.
        val inner = ceil((margin - at.x) / scaleX - .5f).coerceIn(left.toFloat(), right.toFloat()).toInt()
        for (y in top until bottom) {
            val wayY = if (fitsY) 0f else wayInto(photoHeight, at.y + (y + .5f) * scaleY, margin)
            if (abs(wayY) >= least) continue
            fun take(x: Int) {
                if (x < 0) return
                val wayX = if (fitsX) 0f else wayInto(photoWidth, at.x + (x + .5f) * scaleX, margin)
                val length = hypot(wayX, wayY)
                if (length >= least) return
                least = length
                way = Offset(wayX, wayY)
            }
            take(nextIn(y, inner))
            take(previousIn(y, inner))
        }
        return way
    }

    /** The first visible pixel of row [y] at [from] or after it; -1: none. */
    private fun nextIn(y: Int, from: Int): Int {
        if (from >= right) return -1
        var word = from shr 6
        var found = bits[y * wordsPerRow + word] and (-1L shl (from and 63))
        while (found == 0L) {
            if (++word >= wordsPerRow) return -1
            found = bits[y * wordsPerRow + word]
        }
        return (word shl 6) + found.countTrailingZeroBits()
    }

    /** The last visible pixel of row [y] before [until]; -1: none. */
    private fun previousIn(y: Int, until: Int): Int {
        if (until <= 0) return -1
        var word = (until - 1) shr 6
        var found = bits[y * wordsPerRow + word] and (-1L ushr (63 - ((until - 1) and 63)))
        while (found == 0L) {
            if (--word < 0) return -1
            found = bits[y * wordsPerRow + word]
        }
        return (word shl 6) + 63 - found.countLeadingZeroBits()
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
                // In a mark that is faint all over, a pixel is seen wherever it lies between whole ones.
                val seen = if (threshold < VISIBLE_ALPHA) threshold / 4f else threshold.toFloat()
                return MarkInk(wordsPerRow, bits, left, top, right, bottom, seen) to strongest
            }
            val (ink, strongest) = read(VISIBLE_ALPHA)
            return if (ink.isEmpty && strongest > 0) read(strongest).first else ink
        }
    }
}
