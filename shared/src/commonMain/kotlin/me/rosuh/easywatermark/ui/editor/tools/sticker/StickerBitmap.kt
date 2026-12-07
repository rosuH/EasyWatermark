package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import me.rosuh.easywatermark.render.WatermarkIconCache

/**
 * Rasterise a sticker painter for the render pipeline: aspect ratio preserved, long edge
 * [maxEdgePx] (the pipeline's icon decode bound), no tint — the art owns its colour.
 */
fun Painter.toStickerBitmap(
    maxEdgePx: Int = WatermarkIconCache.ICON_MAX_EDGE_PX,
): ImageBitmap {
    val edge = maxEdgePx.coerceAtLeast(1)
    val intrinsic = intrinsicSize
    val ratio = if (
        intrinsic.width > 0f && intrinsic.height > 0f &&
        intrinsic.width.isFinite() && intrinsic.height.isFinite()
    ) {
        intrinsic.width / intrinsic.height
    } else {
        1f
    }
    val widthPx: Int
    val heightPx: Int
    if (ratio >= 1f) {
        widthPx = edge
        heightPx = (edge / ratio).roundToInt().coerceIn(1, edge)
    } else {
        heightPx = edge
        widthPx = (edge * ratio).roundToInt().coerceIn(1, edge)
    }
    val bitmap = ImageBitmap(widthPx, heightPx)
    val target = Size(widthPx.toFloat(), heightPx.toFloat())
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(bitmap),
        size = target,
    ) {
        draw(size = target)
    }
    return bitmap
}
