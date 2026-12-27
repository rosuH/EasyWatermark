package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextLayoutResult
import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.native.HiddenFromObjC

/** Characters looked at in a text, spread over all of it. */
private const val MAX_TEXT_SPOTS = 64

/** A sticker is looked at in this many columns and rows. */
private const val ICON_BLOCKS = 8

/** Rows and columns read of a sticker: a full-size one is read for every photo it is exported on. */
private const val MAX_ICON_LINES = 128

/** Fainter pixels of a sticker do not count as visible. */
internal const val VISIBLE_ALPHA = 48

/** How much heavier than the preferred spot of a mark the opposite one is. */
private const val MAX_EXTRA_WEIGHT = 8f

/**
 * A few places where a mark has something to see: characters of a text, visible pixels of a sticker.
 * The middle of a mark can be empty (a frame, a blank line), so its box does not tell.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
class MarkSpots internal constructor(
    /** x and y of each spot in cell pixels, from the centre of the cell. */
    internal val at: FloatArray,
    /**
     * What the way of each spot into the photo counts, from 1. A ring or a frame is as near on several
     * sides, and rounding would choose another one at every step of a slider. This grows with the
     * angle from a direction right of the top, between all axes of symmetry, and turns with the mark.
     */
    internal val weight: FloatArray,
    /** How much around a spot belongs to it, to each side: half a character. */
    internal val reachX: Float,
    internal val reachY: Float,
) {
    @Volatile
    private var ink: MarkInk? = null

    /** All visible pixels of [cell], the raster these spots belong to. Read once, when first needed. */
    internal fun inkOf(cell: ImageBitmap): MarkInk = ink ?: MarkInk.of(cell).also { ink = it }

    /** Whether [inkOf] is read already. */
    internal val hasInk: Boolean get() = ink != null

    /** Whether the photo has one of them with all that belongs to it, when the cell's centre is at [center]. */
    internal fun anyWhollyInside(photoWidth: Float, photoHeight: Float, center: Offset): Boolean {
        for (i in 0 until at.size / 2) {
            val x = center.x + at[2 * i]
            val y = center.y + at[2 * i + 1]
            if (x >= reachX && x <= photoWidth - reachX && y >= reachY && y <= photoHeight - reachY) return true
        }
        return false
    }

    override fun equals(other: Any?): Boolean =
        other is MarkSpots && reachX == other.reachX && reachY == other.reachY &&
            at.contentEquals(other.at) && weight.contentEquals(other.weight)

    override fun hashCode(): Int = at.contentHashCode()
}

/** The characters of a text cell, null when there are none. Reads the finished [layout], no pixels. */
internal fun textSpots(layout: TextLayoutResult, degree: Float): MarkSpots? {
    val text = layout.layoutInput.text.text
    fun isDrawn(i: Int) = !text[i].isWhitespace() && !text[i].isLowSurrogate()
    val drawn = text.indices.count(::isDrawn)
    val step = (drawn + MAX_TEXT_SPOTS - 1) / MAX_TEXT_SPOTS
    val at = FloatArray(2 * if (step == 0) 0 else (drawn + step - 1) / step)
    var found = 0
    var seen = 0
    var width = 0f
    var height = 0f
    for (i in text.indices) {
        if (!isDrawn(i)) continue
        if (seen++ % step != 0) continue
        val box = layout.getBoundingBox(i)
        if (box.width <= 0f || box.height <= 0f) continue
        at[2 * found] = box.center.x - layout.size.width / 2f
        at[2 * found + 1] = box.center.y - layout.size.height / 2f
        found++
        width = maxOf(width, box.width)
        height = maxOf(height, box.height)
    }
    return if (found == 0) null else rotated(at.copyOf(2 * found), width, height, degree)
}

/**
 * Where a sticker has visible pixels: x and y as fractions of its size, from its centre. One pixel for
 * each block of it, the nearest to the block's inner corner, so that a filled sticker has one in its
 * middle. Up and down counts double: in the corner of a frame two sides are as near, and a sticker
 * decoded smaller must get the same spots.
 */
internal fun iconInk(icon: ImageBitmap): FloatArray =
    // All that is visible can lie between the lines read.
    iconInk(icon, MAX_ICON_LINES).takeIf { it.isNotEmpty() } ?: iconInk(icon, Int.MAX_VALUE)

private fun iconInk(icon: ImageBitmap, maxLines: Int): FloatArray {
    val width = icon.width
    val height = icon.height
    val nearest = FloatArray(ICON_BLOCKS * ICON_BLOCKS) { Float.MAX_VALUE }
    val at = FloatArray(2 * nearest.size)
    val row = IntArray(width)
    val rows = minOf(height, maxLines)
    val columns = minOf(width, maxLines)
    for (n in 0 until rows) {
        val y = lineAt(n, rows, height)
        icon.readPixels(row, startX = 0, startY = y, width = width, height = 1)
        val fromMiddleY = (y + .5f) / height - .5f
        val blockY = y * ICON_BLOCKS / height
        for (m in 0 until columns) {
            val x = lineAt(m, columns, width)
            if (row[x] ushr 24 < VISIBLE_ALPHA) continue
            val fromMiddleX = (x + .5f) / width - .5f
            val blockX = x * ICON_BLOCKS / width
            val awayX = fromMiddleX - innerEdge(blockX)
            val awayY = fromMiddleY - innerEdge(blockY)
            val distance = awayX * awayX + 2f * awayY * awayY
            val block = blockY * ICON_BLOCKS + blockX
            if (distance >= nearest[block]) continue
            nearest[block] = distance
            at[2 * block] = fromMiddleX
            at[2 * block + 1] = fromMiddleY
        }
    }
    var found = 0
    for (block in nearest.indices) {
        if (nearest[block] == Float.MAX_VALUE) continue
        at[2 * found] = at[2 * block]
        at[2 * found + 1] = at[2 * block + 1]
        found++
    }
    return at.copyOf(2 * found)
}

/** The edge of a [block] that is towards the centre of the sticker, as a fraction from there. */
private fun innerEdge(block: Int): Float = (if (block < ICON_BLOCKS / 2) block + 1 else block) / ICON_BLOCKS.toFloat() - .5f

private fun lineAt(n: Int, lines: Int, size: Int): Int = ((n + .5f) * size / lines).toInt().coerceAtMost(size - 1)

/** [ink] ([iconInk]) of a sticker drawn [width] × [height] and rotated by [degree]; null when empty. */
internal fun iconSpots(ink: FloatArray, width: Float, height: Float, degree: Float): MarkSpots? {
    if (ink.isEmpty()) return null
    val at = FloatArray(ink.size) { if (it % 2 == 0) ink[it] * width else ink[it] * height }
    return rotated(at, width / ICON_BLOCKS, height / ICON_BLOCKS, degree)
}

/** Turns [at] in place, like the cell. [width] and [height]: the size of what one spot stands for. */
internal fun rotated(at: FloatArray, width: Float, height: Float, degree: Float): MarkSpots {
    val radians = degree * PI / 180.0
    val cos = cos(radians).toFloat()
    val sin = sin(radians).toFloat()
    val weight = FloatArray(at.size / 2)
    for (i in weight.indices) {
        val x = at[2 * i]
        val y = at[2 * i + 1]
        // The angle to the direction 20 degrees right of the top.
        val turn = abs(atan2(.94f * x + .34f * y, .34f * x - .94f * y))
        weight[i] = 1f + MAX_EXTRA_WEIGHT * turn / PI.toFloat()
        at[2 * i] = x * cos - y * sin
        at[2 * i + 1] = x * sin + y * cos
    }
    return MarkSpots(
        at = at,
        weight = weight,
        reachX = (width * abs(cos) + height * abs(sin)) / 2f,
        reachY = (width * abs(sin) + height * abs(cos)) / 2f,
    )
}
