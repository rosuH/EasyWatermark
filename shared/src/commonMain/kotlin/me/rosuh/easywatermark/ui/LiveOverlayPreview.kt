package me.rosuh.easywatermark.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.MarkSpots
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.STORED_PLACE_MARGIN_PX
import me.rosuh.easywatermark.render.TextRasterEnv
import me.rosuh.easywatermark.render.drawWatermarkTiles
import me.rosuh.easywatermark.render.repeatOrigin
import me.rosuh.easywatermark.render.shownSingleOffset
import me.rosuh.easywatermark.render.singleStart
import me.rosuh.easywatermark.render.stitchesRepeatTile
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_stage_preview
import org.jetbrains.compose.resources.stringResource
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.math.min
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One watermark cell plus REPEAT/CLAMP placement for the editor overlay.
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
    /** [RasteredWatermarkCell.spots] of [cell]. */
    val spots: MarkSpots? = null,
)

/**
 * Whole REPEAT cells stitched edge to edge at their pitch ([bitmap] is exactly `columns ×
 * logicalWidth` by `rows × logicalHeight`), so the preview layer draws a few dozen images instead
 * of one per cell: the default text at size 1 is a ~15 px cell, ~14 000 draws per frame over a
 * 1440 × 1920 photo (owner, 2026-12-06: Size sweeps drop frames). Its grid is a subset of the
 * cell grid, so the tiling math and placement are unchanged. Used only while [source] is still
 * the overlay's cell (a gesture draft swaps the cell and brings its own tile).
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
class PreviewRepeatTile internal constructor(
    internal val source: ImageBitmap,
    val bitmap: ImageBitmap,
) {
    override fun equals(other: Any?): Boolean =
        other is PreviewRepeatTile && source === other.source && bitmap === other.bitmap

    override fun hashCode(): Int = bitmap.width * 31 + bitmap.height
}

/**
 * This overlay with a [PreviewRepeatTile] for a small REPEAT cell, else unchanged. The tile is kept
 * with its cell, so a repeated cell costs no raster; the first call for a cell does: call it off the
 * UI thread, where the cell itself was rastered.
 */
fun OverlayCell.withPreviewRepeatTile(): OverlayCell {
    if (alpha <= 0f) return this
    val tile = if (!drawsWholeCells()) {
        null
    } else {
        previewRepeatTile?.takeIf { it.source === cell }
            ?: CommonWatermarkPipeline.repeatTileFor(cell)?.let { PreviewRepeatTile(source = cell, bitmap = it) }
    }
    return withTile(tile)
}

private fun OverlayCell.withTile(tile: PreviewRepeatTile?): OverlayCell {
    (tile?.bitmap ?: cell).prepareToDraw()
    return if (tile == null || tile === previewRepeatTile) this else copy(previewRepeatTile = tile)
}

private fun OverlayCell.drawsWholeCells(): Boolean = tileMode == WatermarkTileMode.REPEAT && isExactPitch()

// Only an exact-pitch cell (no omitted gap margins, no downscale) stitches without resampling.
private fun OverlayCell.isExactPitch(): Boolean = cell.width == logicalWidth && cell.height == logicalHeight &&
    drawWidth == logicalWidth && drawHeight == logicalHeight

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
    spots = raster.spots,
)

/** Nothing to draw: Image mode before an icon is chosen, or Text mode without visible text. */
private fun WaterMark.hasNoSticker(): Boolean = when (markMode) {
    WatermarkMode.Text -> text.isBlank()
    WatermarkMode.Image -> iconUri.value.isBlank()
}

/**
 * The overlay [renderOverlayCell] would return, from memory only: null when its cell, its stitched tile
 * or what a large Single cell needs to be placed is not there yet. For the UI thread, to publish a cached photo and its overlay in one frame, and
 * for edits that move or fade the cell without changing its pixels.
 *
 * [icon] and [fontFamily] must be the ones that [renderOverlayCell] got.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun cachedOverlayCell(
    config: WaterMark,
    imageWidth: Int,
    offsetX: Float,
    offsetY: Float,
    env: TextRasterEnv,
    icon: ImageBitmap? = null,
    fontFamily: FontFamily? = null,
): OverlayCell? {
    if (config.hasNoSticker()) return emptyOverlayCellFor(config, imageWidth)
    val raster = CommonWatermarkPipeline.cachedCellRaster(imageWidth, config, env, icon, fontFamily) ?: return null
    val overlay = photoOverlayCell(raster, config, imageWidth, offsetX, offsetY)
    if (overlay.alpha <= 0f) return overlay
    if (!CommonWatermarkPipeline.isReadyToPlace(raster, config)) return null
    val tile = CommonWatermarkPipeline.repeatTileOrNull(raster.bitmap).takeIf { overlay.drawsWholeCells() }
    if (tile == null && overlay.drawsWholeCells() && stitchesRepeatTile(overlay.cell.width, overlay.cell.height)) {
        return null
    }
    return overlay.withTile(tile?.let { PreviewRepeatTile(source = overlay.cell, bitmap = it) })
}

/**
 * The ready-to-draw overlay of [config] for a photo [imageWidth] px wide: the cell and its stitched
 * tile are rastered on [Dispatchers.Default] unless they are memoised. It always fits that photo
 * ([OverlayPreviewPolicy.canPublishLivePhoto][me.rosuh.easywatermark.render.OverlayPreviewPolicy.canPublishLivePhoto]);
 * whether the photo is still the selected one is for the caller to check.
 *
 * @param icon the decoded icon; Image mode with an icon chosen throws without it.
 * @param fontFamily the resolved family of [WaterMark.fontRef] in Text mode.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
suspend fun renderOverlayCell(
    config: WaterMark,
    imageWidth: Int,
    offsetX: Float,
    offsetY: Float,
    env: TextRasterEnv,
    icon: ImageBitmap? = null,
    fontFamily: FontFamily? = null,
): OverlayCell {
    if (config.hasNoSticker()) return emptyOverlayCellFor(config, imageWidth)
    return withContext(Dispatchers.Default) {
        val raster = CommonWatermarkPipeline.composeCellRaster(imageWidth, config, env, icon, fontFamily)
        photoOverlayCell(raster, config, imageWidth, offsetX, offsetY).withPreviewRepeatTile()
    }
}

/** A text cell fits one photo width only; an icon cell fits every width. */
private fun photoOverlayCell(
    raster: RasteredWatermarkCell,
    config: WaterMark,
    imageWidth: Int,
    offsetX: Float,
    offsetY: Float,
): OverlayCell = overlayCellFrom(
    raster = raster,
    config = config,
    offsetX = offsetX,
    offsetY = offsetY,
    builtForWidth = if (config.markMode == WatermarkMode.Text) imageWidth else raster.logicalWidth,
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
        pitchWidth = overlay.logicalWidth,
        pitchHeight = overlay.logicalHeight,
        spots = overlay.spots,
    )
}

/**
 * Top-left of the overlay's cell in photo pixels, as [drawOverlayTiles] draws it: of one cell in REPEAT.
 * [singleMargin]: the margin of [singleStart].
 */
internal fun OverlayCell.cellStart(photoWidth: Int, photoHeight: Int, singleMargin: Float = 0f): Offset =
    if (tileMode == WatermarkTileMode.REPEAT) {
        repeatOrigin(photoWidth.toFloat(), photoHeight.toFloat(), logicalWidth, logicalHeight, offsetX, offsetY, spots)
    } else {
        singleStart(
            photoWidth.toFloat(), photoHeight.toFloat(), cell, logicalWidth, logicalHeight, drawWidth, drawHeight,
            offsetX, offsetY, spots, singleMargin,
        )
    }

/** The offset to store for a Single overlay: its own, or where the mark comes in ([STORED_PLACE_MARGIN_PX]). */
internal fun OverlayCell.shownSingleOffset(photoWidth: Int, photoHeight: Int): Offset = shownSingleOffset(
    photoWidth.toFloat(), photoHeight.toFloat(), Offset(offsetX, offsetY),
    cellStart(photoWidth, photoHeight, STORED_PLACE_MARGIN_PX),
)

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
