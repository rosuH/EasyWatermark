package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.round

/**
 * Where the REPEAT grid lies: the top-left of one cell in photo pixels. The others follow at whole
 * pitches. Every place that draws, hits or drags repeated cells asks here.
 *
 * On an axis where the cell is no larger than the photo it starts at the user's offset (a fraction of
 * the photo), so without one the grid starts at the photo's corner. Of larger cells only one fits, and
 * its mark sits in its middle: from the corner that could lie outside the photo. There offset 0 centres
 * the mark, and its centre stays in the photo. Both agree where the cell is as large as the photo.
 *
 * A centre in the photo does not always show the mark: a slanted line passes a corner outside, and a
 * frame is empty in the middle. If none of [spots] is well inside, the cell moves on its larger axes
 * until the nearest one is, by [MarkSpots.even] and [MarkSpots.weight], even if that takes the centre
 * outside. A way of 0 weighs nothing, so nothing jumps when a drag takes the last spot out.
 *
 * @param cellWidth the pitch of a single cell, also when a stitched tile of several cells is drawn.
 */
internal fun repeatOrigin(
    photoWidth: Float,
    photoHeight: Float,
    cellWidth: Int,
    cellHeight: Int,
    offsetX: Float,
    offsetY: Float,
    spots: MarkSpots?,
): Offset {
    val start = Offset(cellStart(photoWidth, cellWidth, offsetX), cellStart(photoHeight, cellHeight, offsetY))
    if (spots == null || (cellWidth <= photoWidth && cellHeight <= photoHeight)) return start
    // Of a larger cell. Not from the rounded start: half a pixel would choose between equal ways.
    val centerX = (.5f + withinPhoto(offsetX)) * photoWidth
    val centerY = (.5f + withinPhoto(offsetY)) * photoHeight
    val even = spots.even
    var wayX = 0f
    var wayY = 0f
    var least = Float.MAX_VALUE
    for (i in 0 until spots.at.size / 2) {
        val x = moveInto(photoWidth, cellWidth, centerX + spots.at[2 * i], spots.reachX)
        val y = moveInto(photoHeight, cellHeight, centerY + spots.at[2 * i + 1], spots.reachY)
        if (x == 0f && y == 0f) return start
        val evenX = moveInto(photoWidth, cellWidth, centerX + even.at[2 * i], even.reachX)
        val evenY = moveInto(photoHeight, cellHeight, centerY + even.at[2 * i + 1], even.reachY)
        val weighted = hypot(evenX, evenY) * even.weight[i]
        if (weighted < least) {
            least = weighted
            wayX = x
            wayY = y
        }
    }
    return start + Offset(
        wholePixels(wayX, centerX - cellWidth / 2f - start.x),
        wholePixels(wayY, centerY - cellHeight / 2f - start.y),
    )
}

/**
 * The offset with which [repeatOrigin] shows a mark at [center], or as near to it as it goes: of the
 * mark [column] and [row] cells after the origin, or of the only one on an axis with larger cells. It
 * is the offset of the place that is shown, so it leaves nothing for the next drag to undo.
 */
internal fun repeatOffsetFor(
    photoWidth: Float,
    photoHeight: Float,
    cellWidth: Int,
    cellHeight: Int,
    center: Offset,
    column: Int,
    row: Int,
    spots: MarkSpots?,
): Offset {
    val x = offsetFor(photoWidth, cellWidth, center.x, column)
    val y = offsetFor(photoHeight, cellHeight, center.y, row)
    if (spots == null || (cellWidth <= photoWidth && cellHeight <= photoHeight)) return Offset(x, y)
    val shown = repeatOrigin(photoWidth, photoHeight, cellWidth, cellHeight, x, y, spots)
    val shownX = shown.x + cellWidth / 2f
    val shownY = shown.y + cellHeight / 2f
    // No offset puts the centre outside the photo, where a spot can need it. The nearest one could
    // choose another spot, so keep the one that leads there.
    if ((cellWidth > photoWidth && shownX !in 0f..photoWidth) || (cellHeight > photoHeight && shownY !in 0f..photoHeight)) {
        return Offset(x, y)
    }
    return Offset(
        if (cellWidth <= photoWidth) x else offsetFor(photoWidth, cellWidth, shownX, 0),
        if (cellHeight <= photoHeight) y else offsetFor(photoHeight, cellHeight, shownY, 0),
    )
}

/**
 * One axis of the centre a drag has moved its mark to. Past the edge of the photo, where a mark with a
 * larger cell stops, the drag goes on unseen; as soon as it would bring the next mark into the photo,
 * it holds that one. So a pattern can be pulled on from either side.
 */
internal fun heldMarkCenter(photo: Float, cell: Int, center: Float): Float {
    if (cell <= photo) return center
    val nextIn = center.mod(cell.toFloat())
    return if (nextIn <= photo || abs(center - photo / 2f) > cell) nextIn else center
}

private fun cellStart(photo: Float, cell: Int, offset: Float): Float =
    if (cell <= photo) offset * photo else centredCellStart(photo, cell) + withinPhoto(offset) * photo

/**
 * Whole photos away, as smaller cells may have left it, is the same place: then the pitch is the photo
 * when a cell outgrows it. Going by the cell instead would move the mark as the cell grows.
 */
private fun withinPhoto(offset: Float): Float = offset - round(offset)

private fun offsetFor(photo: Float, cell: Int, center: Float, index: Int): Float =
    if (cell <= photo) {
        (center - (index + .5f) * cell) / photo
    } else {
        ((center - cell / 2f - centredCellStart(photo, cell)) / photo).coerceIn(-.5f, .5f)
    }

/** On a whole pixel, because half a pixel blurs the mark. */
private fun centredCellStart(photo: Float, cell: Int): Float = floor((photo - cell) / 2f)

/** The way that brings a spot at [at] into the photo with its [reach]; 0 if it is. */
private fun moveInto(photo: Float, cell: Int, at: Float, reach: Float): Float {
    if (cell <= photo) return 0f
    // The nearest of its repeats.
    val fromMiddle = at - photo / 2f - round((at - photo / 2f) / cell) * cell
    val limit = photo / 2f - min(reach, photo / 4f)
    val move = fromMiddle.coerceIn(-limit, limit) - fromMiddle
    return if (abs(move) < .1f) 0f else move
}

/** [way] from [ahead] of the start as a move of the start, so far that the spot is inside. */
private fun wholePixels(way: Float, ahead: Float): Float = when {
    way == 0f -> 0f
    way > 0f -> ceil(way + ahead)
    else -> floor(way + ahead)
}
