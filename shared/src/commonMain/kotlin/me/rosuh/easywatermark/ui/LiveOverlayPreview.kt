package me.rosuh.easywatermark.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.drawWatermarkTiles
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_stage_preview
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/**
 * One watermark cell plus REPEAT/CLAMP placement for the editor overlay (ADR-0033).
 * [builtForWidth] is the preview-resolution photo width the cell was rastered for.
 * [logicalWidth] / [logicalHeight] track the un-capped cell pitch when [cell] omits gap margins
 * or is downscaled; [drawWidth] / [drawHeight] track the centered content box represented by [cell].
 */
data class OverlayCell(
    val cell: ImageBitmap,
    val tileMode: WatermarkTileMode,
    val offsetX: Float,
    val offsetY: Float,
    val alpha: Float,
    val builtForWidth: Int,
    val renderedConfig: WaterMark? = null,
    val logicalWidth: Int = cell.width,
    val logicalHeight: Int = cell.height,
    val drawWidth: Int = logicalWidth,
    val drawHeight: Int = logicalHeight,
    val contentWidth: Float = drawWidth.toFloat(),
    val contentHeight: Float = drawHeight.toFloat(),
    /** Preview-only REPEAT tile built from [cell] off the UI thread ([withPreviewRepeatTile]). */
    val previewRepeatTile: PreviewRepeatTile? = null,
)

/**
 * Whole REPEAT cells stitched edge to edge at their pitch ([bitmap] is exactly `columns ×
 * logicalWidth` by `rows × logicalHeight`), so the preview layer draws a few dozen images instead
 * of one per cell: the default text at size 1 is a ~15 px cell, ~14 000 draws per frame over a
 * 1440 × 1920 photo (owner, 2026-12-06: Size sweeps drop frames). Its grid is a subset of the
 * cell grid, so the tiling math and placement are unchanged. Used only while [source] is still
 * the overlay's cell (a gesture draft that swaps the cell falls back to the per-cell loop).
 * Export never uses it.
 */
class PreviewRepeatTile internal constructor(
    internal val source: ImageBitmap,
    val bitmap: ImageBitmap,
)

/**
 * Only a cell smaller than this many pixels is stitched: past it the photo takes at most a couple
 * of hundred cells, and a bigger tile would only add raster time and texture upload per paint.
 */
private const val PreviewRepeatTileMaxCellAreaPx = 128 * 128

/** A stitched tile's sides aim at this (px): a few dozen draws over a phone photo, ≤ 512 px a side. */
private const val PreviewRepeatTileTargetPx = 256

/**
 * This overlay with a [PreviewRepeatTile] for a small REPEAT cell, else unchanged. Allocates and
 * rasters: call it off the UI thread, where the cell itself was rastered.
 */
fun OverlayCell.withPreviewRepeatTile(): OverlayCell {
    if (tileMode != WatermarkTileMode.REPEAT || alpha <= 0f) return this
    // Only an exact-pitch cell (no omitted gap margins, no downscale) stitches without resampling.
    if (cell.width != logicalWidth || cell.height != logicalHeight) return this
    if (drawWidth != logicalWidth || drawHeight != logicalHeight) return this
    if (previewRepeatTile?.source === cell) return this
    if (logicalWidth.toLong() * logicalHeight >= PreviewRepeatTileMaxCellAreaPx) return this
    val columns = ((PreviewRepeatTileTargetPx + logicalWidth - 1) / logicalWidth).coerceAtLeast(1)
    val rows = ((PreviewRepeatTileTargetPx + logicalHeight - 1) / logicalHeight).coerceAtLeast(1)
    if (columns == 1 && rows == 1) return this
    val w = columns * logicalWidth
    val h = rows * logicalHeight
    val tile = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    // 1:1 at integer pitch: repeated sampling copies the cell's pixels exactly, in one draw.
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(tile), Size(w.toFloat(), h.toFloat())) {
        drawRect(ShaderBrush(ImageShader(cell, TileMode.Repeated, TileMode.Repeated)))
    }
    return copy(previewRepeatTile = PreviewRepeatTile(source = cell, bitmap = tile))
}

private val EmptyOverlayPixel: ImageBitmap by lazy { ImageBitmap(1, 1) }

/**
 * Empty transparent overlay cell representing intentional "no active sticker" idle state while
 * keeping live photo layers active and razor-sharp (zero fallback to low-res WaitThumb).
 */
fun emptyOverlayCellFor(config: WaterMark, builtForWidth: Int): OverlayCell = OverlayCell(
    cell = EmptyOverlayPixel,
    tileMode = when (config.tileMode) {
        WatermarkTileMode.CLAMP -> WatermarkTileMode.CLAMP
        else -> WatermarkTileMode.REPEAT
    },
    offsetX = 0.5f,
    offsetY = 0.5f,
    alpha = 0f,
    builtForWidth = builtForWidth.coerceAtLeast(1),
    renderedConfig = config,
    logicalWidth = 1,
    logicalHeight = 1,
    drawWidth = 1,
    drawHeight = 1,
    contentWidth = 0f,
    contentHeight = 0f,
)

fun OverlayCell.withOffset(offsetX: Float, offsetY: Float): OverlayCell =
    copy(offsetX = offsetX, offsetY = offsetY)

fun overlayCellFrom(
    cell: ImageBitmap,
    config: WaterMark,
    offsetX: Float,
    offsetY: Float,
    builtForWidth: Int,
): OverlayCell = overlayCellFrom(
    raster = RasteredWatermarkCell(cell),
    config = config,
    offsetX = offsetX,
    offsetY = offsetY,
    builtForWidth = builtForWidth,
)

fun overlayCellFrom(
    raster: RasteredWatermarkCell,
    config: WaterMark,
    offsetX: Float,
    offsetY: Float,
    builtForWidth: Int,
): OverlayCell = OverlayCell(
    cell = raster.bitmap,
    tileMode = when (config.tileMode) {
        WatermarkTileMode.CLAMP -> WatermarkTileMode.CLAMP
        else -> WatermarkTileMode.REPEAT
    },
    offsetX = if (config.tileMode == WatermarkTileMode.REPEAT) config.repeatOffsetX else offsetX,
    offsetY = if (config.tileMode == WatermarkTileMode.REPEAT) config.repeatOffsetY else offsetY,
    alpha = (config.alpha.coerceIn(0, 255)) / 255f,
    builtForWidth = builtForWidth,
    renderedConfig = config,
    logicalWidth = raster.logicalWidth,
    logicalHeight = raster.logicalHeight,
    drawWidth = raster.drawWidth,
    drawHeight = raster.drawHeight,
    contentWidth = raster.contentWidth,
    contentHeight = raster.contentHeight,
)

/**
 * Display size of [overlay] after ContentScale.Fit of [photo] into [boxWidth]×[boxHeight].
 * Used for CLAMP hit-testing (cell box, not the full photo).
 */
fun overlayCellDisplaySize(
    photo: ImageBitmap,
    overlay: OverlayCell,
    boxWidth: Float,
    boxHeight: Float,
): Pair<Float, Float> {
    val dest = fitDestRect(
        srcW = photo.width.toFloat(),
        srcH = photo.height.toFloat(),
        boxW = boxWidth,
        boxH = boxHeight,
    ) ?: return 0f to 0f
    val scale = dest.width / photo.width.coerceAtLeast(1)
    return overlay.logicalWidth * scale to overlay.logicalHeight * scale
}

/**
 * Tile [overlay] in the ContentScale.Fit photo rect. Bake clips via the output bitmap;
 * this Canvas is the full preview pane, so callers must clip to [fitDestRect] or tiles
 * leak into letterbox (device: extra REPEAT row below a landscape photo).
 */
internal fun DrawScope.drawLiveOverlayLayer(
    photoWidth: Int,
    photoHeight: Int,
    overlay: OverlayCell,
) {
    if (overlay.alpha <= 0f) return
    val dest = fitDestRect(
        srcW = photoWidth.toFloat(),
        srcH = photoHeight.toFloat(),
        boxW = size.width,
        boxH = size.height,
    ) ?: return
    clipRect(
        left = dest.left,
        top = dest.top,
        right = dest.left + dest.width,
        bottom = dest.top + dest.height,
    ) {
        val sx = dest.width / photoWidth.coerceAtLeast(1)
        val sy = dest.height / photoHeight.coerceAtLeast(1)
        translate(dest.left, dest.top) {
            scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
                drawOverlayTiles(overlay, photoWidth.toFloat(), photoHeight.toFloat())
            }
        }
    }
}

/**
 * [drawWatermarkTiles] for the preview overlay in photo-pixel space: REPEAT draws the stitched
 * [OverlayCell.previewRepeatTile] when it still belongs to [OverlayCell.cell] (same grid, far
 * fewer draws), else one image per cell.
 */
internal fun DrawScope.drawOverlayTiles(overlay: OverlayCell, destWidth: Float, destHeight: Float) {
    val tile = overlay.previewRepeatTile?.takeIf {
        overlay.tileMode == WatermarkTileMode.REPEAT && it.source === overlay.cell &&
            overlay.cell.width == overlay.logicalWidth && overlay.cell.height == overlay.logicalHeight
    }?.bitmap
    drawWatermarkTiles(
        cell = tile ?: overlay.cell,
        tileMode = overlay.tileMode,
        destWidth = destWidth,
        destHeight = destHeight,
        offsetX = overlay.offsetX,
        offsetY = overlay.offsetY,
        alpha = overlay.alpha,
        tileWidth = tile?.width ?: overlay.logicalWidth,
        tileHeight = tile?.height ?: overlay.logicalHeight,
        drawWidth = tile?.width ?: overlay.drawWidth,
        drawHeight = tile?.height ?: overlay.drawHeight,
    )
}

internal fun fitDestRect(
    srcW: Float,
    srcH: Float,
    boxW: Float,
    boxH: Float,
): FittedImageRect? {
    if (srcW <= 0f || srcH <= 0f || boxW <= 0f || boxH <= 0f) return null
    val scale = min(boxW / srcW, boxH / srcH)
    val destW = srcW * scale
    val destH = srcH * scale
    return FittedImageRect(
        left = (boxW - destW) / 2f,
        top = (boxH - destH) / 2f,
        width = destW,
        height = destH,
    )
}

/**
 * Editor main preview: wait chrome (filmstrip thumb / empty) or atomic photo + tiled cell.
 * Hard-cut on path change — no previous photo, no path-change crossfade.
 */
@Composable
fun LiveOverlayPreview(
    chrome: OverlayPreviewChrome,
    photo: ImageBitmap?,
    overlay: OverlayCell?,
    waitThumb: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
    contentDescription: String? = stringResource(Res.string.editor_stage_preview),
    onOffsetCommit: ((Float, Float) -> Unit)? = null,
    renderGestureCell: (suspend (WaterMark) -> ImageBitmap)? = null,
    renderGestureCellRaster: (suspend (WaterMark) -> RasteredWatermarkCell)? = null,
) {
    val interaction = LocalPreviewInteraction.current
    val effectiveRenderRaster: (suspend (WaterMark) -> RasteredWatermarkCell)? =
        renderGestureCellRaster ?: renderGestureCell?.let { fn ->
            { wm: WaterMark -> RasteredWatermarkCell(fn(wm)) }
        }
    val interactive = interaction != null && onOffsetCommit != null && effectiveRenderRaster != null
    // Wait thumbs and live layers must use the same Fit viewport during photo switches.
    val waitingModifier = if (interactive) modifier.padding(top = PreviewToolbarHeight) else modifier
    when (chrome) {
        OverlayPreviewChrome.EditorEmpty,
        OverlayPreviewChrome.WaitEmpty,
        -> Box(waitingModifier)
        OverlayPreviewChrome.WaitThumb -> {
            Box(waitingModifier) {
                waitThumb?.invoke(Modifier.fillMaxSize())
            }
        }
        OverlayPreviewChrome.LiveLayers -> {
            if (photo == null || overlay == null) {
                Box(waitingModifier)
                return
            }
            if (interaction != null && onOffsetCommit != null && effectiveRenderRaster != null) {
                Box(modifier) {
                    InteractiveOverlayPreview(photo, overlay, interaction, onOffsetCommit, effectiveRenderRaster, contentDescription)
                }
                return
            }
            Box(modifier) {
                Image(
                    bitmap = photo,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(Modifier.fillMaxSize()) {
                    drawLiveOverlayLayer(
                        photoWidth = photo.width,
                        photoHeight = photo.height,
                        overlay = overlay,
                    )
                }
            }
        }
    }
}
