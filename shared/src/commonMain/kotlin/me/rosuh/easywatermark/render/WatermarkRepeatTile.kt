package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Only a cell smaller than this many pixels is stitched: past it a photo takes few enough cells, and
 * a bigger tile would only add raster time and texture upload.
 */
private const val REPEAT_TILE_MAX_CELL_AREA_PX = 128 * 128

/** A stitched tile's sides aim at this (px): a few dozen draws over a phone photo, ≤ 512 px a side. */
private const val REPEAT_TILE_TARGET_PX = 256

/** Rows [cropToInk] reads at a time, so that a 2048 px cell does not need a 16 MiB buffer. */
private const val INK_SCAN_ROWS = 64

/** Whether [stitchRepeatTile] builds a tile for a cell of this size. */
internal fun stitchesRepeatTile(cellWidth: Int, cellHeight: Int): Boolean =
    cellWidth.toLong() * cellHeight < REPEAT_TILE_MAX_CELL_AREA_PX &&
        (cellWidth < REPEAT_TILE_TARGET_PX || cellHeight < REPEAT_TILE_TARGET_PX)

/**
 * Whole copies of an exact-pitch [cell] edge to edge, frozen, or null when the cell is not small.
 * Cells are placed 1:1 at whole pixels, so every pixel of the tile is a pixel of the cell and drawing
 * the tile at a whole-pixel phase equals drawing the cells one by one.
 */
internal fun stitchRepeatTile(cell: ImageBitmap): ImageBitmap? {
    if (!stitchesRepeatTile(cell.width, cell.height)) return null
    val columns = (REPEAT_TILE_TARGET_PX + cell.width - 1) / cell.width
    val rows = (REPEAT_TILE_TARGET_PX + cell.height - 1) / cell.height
    val row = if (columns == 1) cell else copies(cell, columns, stepX = cell.width, stepY = 0)
    if (rows == 1) return row
    return try {
        copies(row, rows, stepX = 0, stepY = cell.height)
    } finally {
        if (row !== cell) row.releasePixels()
    }
}

/** The visible part of a cell, frozen: [bitmap] sits at ([left], [top]) inside the cell. */
internal class CellInk(val bitmap: ImageBitmap, val left: Int, val top: Int)

/**
 * [cell] cropped to its non-transparent pixels, or null when it has none. Found by reading the pixels:
 * glyphs may reach past their measured box. Drawing the crop at whole pixels skips only blends that
 * leave the photo as it is.
 */
internal fun cropToInk(cell: ImageBitmap): CellInk? {
    val width = cell.width
    val height = cell.height
    val rows = minOf(INK_SCAN_ROWS, height)
    val pixels = IntArray(width * rows)
    var left = width
    var right = -1
    var top = -1
    var bottom = -1
    var stripTop = 0
    while (stripTop < height) {
        val stripRows = minOf(rows, height - stripTop)
        cell.readPixels(pixels, startX = 0, startY = stripTop, width = width, height = stripRows)
        for (row in 0 until stripRows) {
            val start = row * width
            var first = 0
            while (first < width && pixels[start + first] == 0) first++
            if (first == width) continue
            var last = width - 1
            while (pixels[start + last] == 0) last--
            if (top < 0) top = stripTop + row
            bottom = stripTop + row
            if (first < left) left = first
            if (last > right) right = last
        }
        stripTop += stripRows
    }
    if (top < 0) return null
    val out = drawnBitmap(right - left + 1, bottom - top + 1) {
        drawImage(cell, Offset(-left.toFloat(), -top.toFloat()))
    }
    out.freezePixels()
    return CellInk(out, left, top)
}

private fun copies(image: ImageBitmap, count: Int, stepX: Int, stepY: Int): ImageBitmap {
    val width = image.width + stepX * (count - 1)
    val height = image.height + stepY * (count - 1)
    val out = drawnBitmap(width, height) {
        repeat(count) { i -> drawImage(image, Offset((i * stepX).toFloat(), (i * stepY).toFloat())) }
    }
    out.freezePixels()
    return out
}
