package me.rosuh.easywatermark.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import me.rosuh.easywatermark.data.model.*
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.MarkSpots
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.heldMarkCenter
import me.rosuh.easywatermark.render.repeatOffsetFor
import me.rosuh.easywatermark.render.STORED_PLACE_MARGIN_PX
import me.rosuh.easywatermark.render.shownSingleOffset
import me.rosuh.easywatermark.render.singleStart
import me.rosuh.easywatermark.ui.editor.LocalStagePhotoFrameSink
import me.rosuh.easywatermark.ui.editor.LocalStageSelectionSink
import me.rosuh.easywatermark.ui.editor.StageNudgeOrigin
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics
import me.rosuh.easywatermark.ui.kit.content.EwmStageRemoveTarget
import me.rosuh.easywatermark.ui.kit.content.EwmStageTools
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import me.rosuh.easywatermark.ui.theme.*
import kotlin.math.*

internal data class PreviewInteraction(
    val identity: String,
    val config: WaterMark,
    val onConfig: (WatermarkConfigChange) -> Unit,
    val onEditText: () -> Unit,
    val onClear: () -> Unit = {},
    /**
     * False: the watermark cannot be selected, dragged, transformed or dropped on the remove target
     * (the phone editor's typing state: an edit from the draft's bounds would outlive Cancel); photo
     * pan and zoom still work. A selection shown when it turns false is dropped.
     */
    val watermarkGestures: Boolean = true,
)
internal val PreviewToolbarHeight = 48.dp

/** Not static: hosts build a new value per slider tick, and only the preview reads it. */
internal val LocalPreviewInteraction = compositionLocalOf<PreviewInteraction?> { null }

internal data class PreviewCellHit(val origin: Offset, val column: Int, val row: Int)

/** All coordinates here are photo pixels, after undoing the view transform and Fit. */
internal fun previewCellHit(
    point: Offset, photo: Size, cell: Size, origin: Offset, repeat: Boolean,
): PreviewCellHit? {
    if (photo.width <= 0 || photo.height <= 0 || cell.width <= 0 || cell.height <= 0) return null
    if (!point.x.isFinite() || !point.y.isFinite() || point.x !in 0f..photo.width || point.y !in 0f..photo.height) return null
    val col = if (repeat) floor((point.x - origin.x) / cell.width).toInt() else 0
    val row = if (repeat) floor((point.y - origin.y) / cell.height).toInt() else 0
    val topLeft = origin + Offset(col * cell.width, row * cell.height)
    return if (point.x >= topLeft.x && point.x <= topLeft.x + cell.width &&
        point.y >= topLeft.y && point.y <= topLeft.y + cell.height
    ) PreviewCellHit(topLeft, col, row) else null
}

internal fun photoPoint(point: Offset, box: Size, fitted: FittedImageRect, zoom: Float, pan: Offset): Offset {
    val unzoomed = (point - box.center - pan) / zoom + box.center
    return Offset((unzoomed.x - fitted.left) / fitted.width, (unzoomed.y - fitted.top) / fitted.height)
}

/** `+ 0f` turns the -0f that the lower bound is at zoom 1 into 0f: an [Offset] with a -0f is not [Offset.Zero]. */
internal fun boundedViewPan(pan: Offset, zoom: Float, fitted: FittedImageRect): Offset = Offset(
    pan.x.coerceIn(-fitted.width * (zoom - 1) / 2, fitted.width * (zoom - 1) / 2) + 0f,
    pan.y.coerceIn(-fitted.height * (zoom - 1) / 2, fitted.height * (zoom - 1) / 2) + 0f,
)

/**
 * Pan for a resized preview surface ([from] → [to] fitted image): scaled with the fitted image so
 * the photo point under the surface centre stays there, then clamped by [boundedViewPan] for the
 * new fit. Zoom is untouched, and an unzoomed view keeps a zero pan.
 */
internal fun rebasedViewPan(
    pan: Offset,
    zoom: Float,
    from: FittedImageRect?,
    to: FittedImageRect?,
): Offset {
    if (from == null || to == null || from.width <= 0f || from.height <= 0f) return Offset.Zero
    return boundedViewPan(
        Offset(pan.x * to.width / from.width, pan.y * to.height / from.height),
        zoom,
        to,
    )
}

internal data class RotatedSelectionFrame(
    val centerCanvas: Offset,
    val halfW: Float,
    val halfH: Float,
    val degree: Float,
    val topLeftCanvas: Offset,
    val topRightCanvas: Offset,
    val bottomLeftCanvas: Offset,
    val bottomRightCanvas: Offset,
)

/** Computes the tight watermark selection rect rotated clockwise by [degree] around [centerCanvas]. */
internal fun computeRotatedSelectionFrame(
    centerCanvas: Offset,
    contentWCanvas: Float,
    contentHCanvas: Float,
    framePadPx: Float,
    minSizePx: Float,
    degree: Float,
): RotatedSelectionFrame {
    val safeW = if (contentWCanvas.isFinite() && contentWCanvas > 0f) contentWCanvas else minSizePx
    val safeH = if (contentHCanvas.isFinite() && contentHCanvas > 0f) contentHCanvas else minSizePx
    val halfW = max(safeW / 2f + framePadPx, minSizePx / 2f)
    val halfH = max(safeH / 2f + framePadPx, minSizePx / 2f)
    val rad = degree.toDouble() * PI / 180.0
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    fun rotatePoint(dx: Float, dy: Float): Offset = Offset(
        x = centerCanvas.x + dx * cosA - dy * sinA,
        y = centerCanvas.y + dx * sinA + dy * cosA,
    )
    return RotatedSelectionFrame(
        centerCanvas = centerCanvas,
        halfW = halfW,
        halfH = halfH,
        degree = degree,
        topLeftCanvas = rotatePoint(-halfW, -halfH),
        topRightCanvas = rotatePoint(halfW, -halfH),
        bottomLeftCanvas = rotatePoint(-halfW, halfH),
        bottomRightCanvas = rotatePoint(halfW, halfH),
    )
}

/**
 * Clamps a single (CLAMP) watermark center so any edge or corner of the mark can slide freely
 * past the photo border, leaving a small grabbable sliver inside the photo bounds.
 */
internal fun clampSingleWatermarkCenter(
    center: Offset,
    photoSize: IntSize,
    contentWidth: Float,
    contentHeight: Float,
    degree: Float,
): Offset {
    val photoW = photoSize.width.toFloat()
    val photoH = photoSize.height.toFloat()
    if (photoW <= 0f || photoH <= 0f) return center
    if (!center.x.isFinite() || !center.y.isFinite() || !degree.isFinite()) return center

    val halfW = contentWidth / 2f
    val halfH = contentHeight / 2f
    if (!halfW.isFinite() || !halfH.isFinite() || halfW <= 0f || halfH <= 0f) {
        return Offset(center.x.coerceIn(0f, photoW), center.y.coerceIn(0f, photoH))
    }
    val minHalf = min(halfW, halfH)
    val keepInside = min(minHalf * 0.25f, min(photoW, photoH) * 0.04f)
        .coerceAtLeast(min(12f, minHalf))
    val maxLocalX = (halfW - keepInside).coerceAtLeast(0f)
    val maxLocalY = (halfH - keepInside).coerceAtLeast(0f)

    val rad = degree.toDouble() * PI / 180.0
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val ux = cosA
    val uy = sinA
    val vx = -sinA
    val vy = cosA

    // Minkowski sum Box_XY ∩ Box_UV (Photo ⊕ (-RotatedInnerBox)) ensures exact nearest-point projection
    // with zero drift along rotated edges and idempotence: clamp(clamp(p)) == clamp(p).
    val extentX = maxLocalX * abs(ux) + maxLocalY * abs(vx)
    val extentY = maxLocalX * abs(uy) + maxLocalY * abs(vy)
    val minX = -extentX
    val maxX = photoW + extentX
    val minY = -extentY
    val maxY = photoH + extentY

    val minQu = (if (ux < 0f) photoW * ux else 0f) + (if (uy < 0f) photoH * uy else 0f)
    val maxQu = (if (ux > 0f) photoW * ux else 0f) + (if (uy > 0f) photoH * uy else 0f)
    val minQv = (if (vx < 0f) photoW * vx else 0f) + (if (vy < 0f) photoH * vy else 0f)
    val maxQv = (if (vx > 0f) photoW * vx else 0f) + (if (vy > 0f) photoH * vy else 0f)
    val minU = minQu - maxLocalX
    val maxU = maxQu + maxLocalX
    val minV = minQv - maxLocalY
    val maxV = maxQv + maxLocalY

    val eps = 1e-3f
    fun isValid(p: Offset): Boolean {
        if (!p.x.isFinite() || !p.y.isFinite()) return false
        val u = p.x * ux + p.y * uy
        val v = p.x * vx + p.y * vy
        return p.x in (minX - eps)..(maxX + eps) &&
            p.y in (minY - eps)..(maxY + eps) &&
            u in (minU - eps)..(maxU + eps) &&
            v in (minV - eps)..(maxV + eps)
    }

    if (isValid(center)) return center

    val cu = center.x * ux + center.y * uy
    val cv = center.x * vx + center.y * vy

    var best: Offset? = null
    var bestDistSq = Float.POSITIVE_INFINITY
    fun consider(candidate: Offset) {
        if (!isValid(candidate)) return
        val dx = candidate.x - center.x
        val dy = candidate.y - center.y
        val distSq = dx * dx + dy * dy
        if (distSq < bestDistSq) {
            bestDistSq = distSq
            best = candidate
        }
    }

    // 1) Orthogonal projections onto the 4 XY boundary lines.
    consider(Offset(minX, center.y))
    consider(Offset(maxX, center.y))
    consider(Offset(center.x, minY))
    consider(Offset(center.x, maxY))

    // 2) Orthogonal projections onto the 4 UV boundary lines.
    consider(Offset(minU * ux + cv * vx, minU * uy + cv * vy))
    consider(Offset(maxU * ux + cv * vx, maxU * uy + cv * vy))
    consider(Offset(cu * ux + minV * vx, cu * uy + minV * vy))
    consider(Offset(cu * ux + maxV * vx, cu * uy + maxV * vy))

    // 3) 4 corners of Box_XY.
    consider(Offset(minX, minY))
    consider(Offset(minX, maxY))
    consider(Offset(maxX, minY))
    consider(Offset(maxX, maxY))

    // 4) 4 corners of Box_UV.
    for (uVal in floatArrayOf(minU, maxU)) {
        for (vVal in floatArrayOf(minV, maxV)) {
            consider(Offset(uVal * ux + vVal * vx, uVal * uy + vVal * vy))
        }
    }

    // 5) Intersections of XY boundary lines with UV boundary lines.
    val xs = floatArrayOf(minX, maxX)
    val ys = floatArrayOf(minY, maxY)
    val us = floatArrayOf(minU, maxU)
    val vs = floatArrayOf(minV, maxV)
    for (xVal in xs) {
        if (abs(uy) > 1e-5f) for (uVal in us) consider(Offset(xVal, (uVal - xVal * ux) / uy))
        if (abs(vy) > 1e-5f) for (vVal in vs) consider(Offset(xVal, (vVal - xVal * vx) / vy))
    }
    for (yVal in ys) {
        if (abs(ux) > 1e-5f) for (uVal in us) consider(Offset((uVal - yVal * uy) / ux, yVal))
        if (abs(vx) > 1e-5f) for (vVal in vs) consider(Offset((vVal - yVal * vy) / vx, yVal))
    }

    return best ?: Offset(center.x.coerceIn(0f, photoW), center.y.coerceIn(0f, photoH))
}

internal fun hitSingleWatermark(
    point: Offset,
    photo: Size,
    cellCenter: Offset,
    contentWidth: Float,
    contentHeight: Float,
    degree: Float,
    minHalfSize: Float,
    slop: Float,
): Boolean {
    if (!point.x.isFinite() || !point.y.isFinite() ||
        !cellCenter.x.isFinite() || !cellCenter.y.isFinite() ||
        !degree.isFinite() || !minHalfSize.isFinite() || !slop.isFinite()
    ) return false
    if (photo.width <= 0f || photo.height <= 0f) return false
    if (point.x !in -slop..photo.width + slop || point.y !in -slop..photo.height + slop) return false
    val rad = degree.toDouble() * PI / 180.0
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val dx = point.x - cellCenter.x
    val dy = point.y - cellCenter.y
    val localX = dx * cosA + dy * sinA
    val localY = -dx * sinA + dy * cosA
    val safeHalfW = if (contentWidth.isFinite() && contentWidth > 0f) contentWidth / 2f else 0f
    val safeHalfH = if (contentHeight.isFinite() && contentHeight > 0f) contentHeight / 2f else 0f
    val halfW = max(safeHalfW, minHalfSize)
    val halfH = max(safeHalfH, minHalfSize)
    return abs(localX) <= halfW + slop && abs(localY) <= halfH + slop
}

internal data class PositionSnapResult(
    val center: Offset,
    val snappedX: Boolean,
    val snappedY: Boolean,
)

internal fun snapSingleWatermarkCenter(
    rawCenter: Offset,
    photoSize: IntSize,
    wasSnappedX: Boolean,
    wasSnappedY: Boolean,
    enterThresholdPx: Float,
    exitThresholdPx: Float,
): PositionSnapResult {
    if (photoSize.width <= 0 || photoSize.height <= 0 ||
        !rawCenter.x.isFinite() || !rawCenter.y.isFinite()
    ) {
        return PositionSnapResult(rawCenter, snappedX = false, snappedY = false)
    }
    val targetX = photoSize.width / 2f
    val targetY = photoSize.height / 2f
    val thresholdX = if (wasSnappedX) exitThresholdPx else enterThresholdPx
    val thresholdY = if (wasSnappedY) exitThresholdPx else enterThresholdPx
    val snappedX = abs(rawCenter.x - targetX) <= thresholdX
    val snappedY = abs(rawCenter.y - targetY) <= thresholdY
    return PositionSnapResult(
        center = Offset(
            x = if (snappedX) targetX else rawCenter.x,
            y = if (snappedY) targetY else rawCenter.y,
        ),
        snappedX = snappedX,
        snappedY = snappedY,
    )
}

internal data class AngleSnapResult(
    val degree: Float,
    val snapped: Boolean,
    val targetDegree: Float?,
)

private fun normalizeDegree360(degree: Float): Float {
    if (!degree.isFinite()) return 0f
    val mod = ((degree % 360f) + 360f) % 360f
    return if (mod >= 360f || mod < 0f || mod == -0f) 0f else mod
}

internal fun snapWatermarkDegree(
    rawDegree: Float,
    wasSnapped: Boolean,
    enterThresholdDeg: Float = 3.5f,
    exitThresholdDeg: Float = 6.0f,
): AngleSnapResult {
    val normalized = normalizeDegree360(rawDegree)
    val threshold = if (wasSnapped) exitThresholdDeg else enterThresholdDeg
    val cardinals = floatArrayOf(0f, 90f, 180f, 270f)
    var bestCardinal = cardinals[0]
    var bestDist = Float.POSITIVE_INFINITY
    for (cardinal in cardinals) {
        val diff = abs(normalized - cardinal)
        val circularDist = min(diff, 360f - diff)
        if (circularDist < bestDist) {
            bestDist = circularDist
            bestCardinal = cardinal
        }
    }
    return if (bestDist <= threshold) {
        AngleSnapResult(degree = bestCardinal, snapped = true, targetDegree = bestCardinal)
    } else {
        AngleSnapResult(degree = normalized, snapped = false, targetDegree = null)
    }
}

internal fun isInBottomTrashZone(
    fingerView: Offset,
    boxSize: IntSize,
    zoneCenterYOffsetPx: Float,
    hitRadiusPx: Float,
): Boolean {
    if (boxSize.width <= 0 || boxSize.height <= 0) return false
    if (!fingerView.x.isFinite() || !fingerView.y.isFinite() ||
        !zoneCenterYOffsetPx.isFinite() || !hitRadiusPx.isFinite()
    ) return false
    val center = Offset(boxSize.width / 2f, boxSize.height - zoneCenterYOffsetPx)
    return (fingerView - center).getDistance() <= hitRadiusPx
}

private data class PreviewDraft(
    val baseConfig: WaterMark,
    val config: WaterMark,
    val center: Offset,
    val hit: PreviewCellHit,
    val repeat: Boolean,
    val photoSize: IntSize,
    val committedOffset: Offset? = null,
    // 0: finger draft, 1: final raster requested, 2: submitted to the existing host.
    val stage: Int = 0,
) {
    fun offset(
        cellWidth: Int,
        cellHeight: Int,
        contentWidth: Float,
        contentHeight: Float,
        spots: MarkSpots?,
    ): Offset {
        committedOffset?.let { return it }
        if (repeat) {
            return repeatOffsetFor(
                photoSize.width.toFloat(), photoSize.height.toFloat(), cellWidth, cellHeight, center, hit.column, hit.row, spots,
            )
        }
        val clamped = clampSingleWatermarkCenter(
            center = center,
            photoSize = photoSize,
            contentWidth = contentWidth,
            contentHeight = contentHeight,
            degree = config.degree,
        )
        return Offset(
            (clamped.x - (hit.column + .5f) * cellWidth) / photoSize.width,
            (clamped.y - (hit.row + .5f) * cellHeight) / photoSize.height,
        )
    }
}

/** Of a drop at [offset]: where the mark shows clearly, which is what gets committed. */
internal fun RasteredWatermarkCell.shownSingleOffset(photo: IntSize, offset: Offset): Offset {
    val width = photo.width.toFloat()
    val height = photo.height.toFloat()
    return shownSingleOffset(width, height, offset, singleStart(width, height, offset, STORED_PLACE_MARGIN_PX))
}

/** The cell rastered for a draft's [config], with the stitched tile if one was built with it. */
private class DraftRaster(
    val config: WaterMark,
    val cell: RasteredWatermarkCell,
    val tile: PreviewRepeatTile?,
)

private fun draftRaster(config: WaterMark, cell: RasteredWatermarkCell): DraftRaster = DraftRaster(
    config = config,
    cell = cell,
    // Only looked up: the renderer already stitched it off the UI thread.
    tile = CommonWatermarkPipeline.repeatTileOrNull(cell.bitmap)?.let { PreviewRepeatTile(cell.bitmap, it) },
)

/**
 * The raster already on screen when it was rendered for exactly [config]: a REPEAT drag moves the
 * pattern and leaves its cell alone.
 */
private fun OverlayCell.draftRasterFor(config: WaterMark): DraftRaster? {
    if (tileMode != WatermarkTileMode.REPEAT || renderedConfig != config || contentWidth <= 0f || contentHeight <= 0f) return null
    return DraftRaster(
        config = config,
        cell = RasteredWatermarkCell(cell, logicalWidth, logicalHeight, drawWidth, drawHeight, contentWidth, contentHeight, spots),
        tile = previewRepeatTile,
    )
}

/**
 * Whether a visible pixel of [cell] lies under ([x], [y]) or within the touch margin around it; all
 * in cell pixels, with [scaleX] / [scaleY] cell pixels per photo pixel and [radius] in photo pixels.
 * Reads only the touched part of the cell (a cell can be 2048 × 2048).
 */
internal fun hitsVisibleCellPixel(
    cell: ImageBitmap,
    x: Float,
    y: Float,
    radius: Float,
    scaleX: Float,
    scaleY: Float,
): Boolean {
    val direct = x >= 0f && x < cell.width.toFloat() && y >= 0f && y < cell.height.toFloat()
    // Check the whole visible touch margin: sparse samples miss thin glyphs.
    val xs = ceil(x - radius * scaleX).toInt().coerceAtLeast(0)..
        floor(x + radius * scaleX).toInt().coerceAtMost(cell.width - 1)
    val ys = ceil(y - radius * scaleY).toInt().coerceAtLeast(0)..
        floor(y + radius * scaleY).toInt().coerceAtMost(cell.height - 1)
    if (direct && cell.toPixelMap(x.toInt(), y.toInt(), 1, 1)[0, 0].alpha > .05f) return true
    if (xs.isEmpty() || ys.isEmpty()) return false
    val pixels = cell.toPixelMap(xs.first, ys.first, xs.last - xs.first + 1, ys.last - ys.first + 1)
    return ys.any { py -> xs.any { px ->
        val dxPhoto = (px - x) / scaleX
        val dyPhoto = (py - y) / scaleY
        dxPhoto * dxPhoto + dyPhoto * dyPhoto <= radius * radius && pixels[px - xs.first, py - ys.first].alpha > .05f
    } }
}

/** UI-only view/selection/draft state; hosts retain Session and source ownership. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InteractiveOverlayPreview(
    photo: ImageBitmap,
    overlay: OverlayCell,
    interaction: PreviewInteraction,
    onOffsetCommit: (Float, Float) -> Unit,
    renderCell: suspend (WaterMark) -> RasteredWatermarkCell,
    contentDescription: String?,
) {
    key(interaction.identity) {
        var box by remember { mutableStateOf(IntSize.Zero) }
        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        val scope = rememberCoroutineScope()
        var resetJob by remember { mutableStateOf<Job?>(null) }
        var resetting by remember { mutableStateOf(false) }
        val motionPolicy = currentMotionPolicy()
        val fadeMs = motionDurationMs(motionPolicy, EwmTheme.motion.durPanel)
        val resetMs = motionDurationMs(motionPolicy, EwmTheme.motion.durView,
            reducedScale = 0f)
        val ease = EwmTheme.motion.easeStandard
        fun interruptReset() { resetJob?.cancel(); resetJob = null; resetting = false }
        LaunchedEffect(motionPolicy) {
            if (motionPolicy != MotionPolicy.Full && resetting) {
                interruptReset(); zoom = 1f; pan = Offset.Zero
            }
        }
        var selected by remember { mutableStateOf<PreviewCellHit?>(null) }
        var draft by remember { mutableStateOf<PreviewDraft?>(null) }
        var raster by remember { mutableStateOf<DraftRaster?>(null) }
        var dragging by remember { mutableStateOf(false) }
        var transforming by remember { mutableStateOf(false) }
        var gestureMultiTransform by remember { mutableStateOf(false) }
        var showTrashZone by remember { mutableStateOf(false) }
        var overTrash by remember { mutableStateOf(false) }
        var snapX by remember { mutableStateOf(false) }
        var snapY by remember { mutableStateOf(false) }
        var angleSnapped by remember { mutableStateOf(false) }
        var hudSizeRatio by remember { mutableFloatStateOf(1f) }
        var hudDegree by remember { mutableFloatStateOf(interaction.config.degree) }
        var handleTransformActive by remember { mutableStateOf(false) }
        var transformPivot by remember { mutableStateOf(Offset.Zero) }
        var transformLastAngle by remember { mutableFloatStateOf(0f) }
        var transformStartDist by remember { mutableFloatStateOf(1f) }
        var transformStartSize by remember { mutableFloatStateOf(interaction.config.textSize) }
        var transformRawDegree by remember { mutableFloatStateOf(interaction.config.degree) }
        var transformBaseConfig by remember { mutableStateOf(interaction.config) }
        var transformStartPhotoSize by remember { mutableStateOf(IntSize.Zero) }
        var transformStartCenterPhoto by remember { mutableStateOf(Offset.Zero) }
        var transformStartContentW by remember { mutableFloatStateOf(1f) }
        var transformStartContentH by remember { mutableFloatStateOf(1f) }
        var transformHit by remember { mutableStateOf<PreviewCellHit?>(null) }
        var renderFailed by remember { mutableStateOf(false) }
        val photoSize = IntSize(photo.width, photo.height)
        val currentPhotoSize by rememberUpdatedState(photoSize)
        val current by rememberUpdatedState(interaction)
        val currentOverlay by rememberUpdatedState(overlay)
        val currentCommit by rememberUpdatedState(onOffsetCommit)
        val currentRender by rememberUpdatedState(renderCell)
        // Snap and remove-zone haptics (guide 05): fired once per entry where the state flips below.
        val haptic = currentEwmHaptics()
        val currentHaptic by rememberUpdatedState(haptic)
        val isTextBlank = interaction.config.markMode == WatermarkMode.Text && interaction.config.text.isBlank()
        val overlayEmpty = overlay.alpha <= 0.01f || isTextBlank
        LaunchedEffect(overlay.tileMode, interaction.config.markMode, interaction.config.iconUri, overlayEmpty) {
            selected = null
            transforming = false
            handleTransformActive = false
            gestureMultiTransform = false
            showTrashZone = false
            overTrash = false
            snapX = false
            snapY = false
            angleSnapped = false
            draft = null
            raster = null
        }
        LaunchedEffect(selected) {
            if (selected == null) {
                transforming = false
                handleTransformActive = false
            }
        }
        LaunchedEffect(interaction.watermarkGestures) {
            if (!interaction.watermarkGestures) selected = null
        }
        // One conflated cell-only raster at a time, including the exact final cell before commit.
        LaunchedEffect(Unit) {
            snapshotFlow { draft }.filterNotNull().conflate().collect { request ->
                if (request.stage == 2) return@collect
                val rendered = try {
                    raster?.takeIf { it.config == request.config }
                        ?: currentOverlay.draftRasterFor(request.config)
                        ?: draftRaster(request.config, currentRender(request.config))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    draft = null; raster = null; renderFailed = true
                    return@collect
                }
                if (draft == null) return@collect
                if (request.photoSize != currentPhotoSize) {
                    if (draft == request) { draft = null; raster = null }
                    return@collect
                }
                if (request.stage == 1 && current.config != request.baseConfig) {
                    if (draft == request) { draft = null; raster = null }
                    return@collect
                }
                raster = rendered
                val cell = rendered.cell
                if (request.stage == 1 && draft == request && current.config == request.baseConfig) {
                    val offset = request.offset(
                        cell.logicalWidth,
                        cell.logicalHeight,
                        cell.contentWidth,
                        cell.contentHeight,
                        cell.spots,
                    ).let { if (request.repeat) it else cell.shownSingleOffset(request.photoSize, it) }
                    val config = request.config.copy(
                        repeatOffsetX = if (request.repeat) offset.x else request.config.repeatOffsetX,
                        repeatOffsetY = if (request.repeat) offset.y else request.config.repeatOffsetY,
                    )
                    draft = request.copy(config = config, committedOffset = offset, stage = 2)
                    raster = DraftRaster(config, cell, rendered.tile)
                    if (config != request.baseConfig) current.onConfig(WatermarkConfigChange.Transform(
                        config.textSize, config.degree,
                        if (request.repeat) offset.x else null, if (request.repeat) offset.y else null,
                    ))
                    if (!request.repeat) currentCommit(offset.x, offset.y)
                }
            }
        }
        LaunchedEffect(overlay, interaction.config, dragging, transforming, draft?.stage) {
            val pending = draft
            val expectedOffset = pending?.offset(
                overlay.logicalWidth,
                overlay.logicalHeight,
                overlay.contentWidth,
                overlay.contentHeight,
                overlay.spots,
            )
            if (!dragging && !transforming && pending?.stage == 2 && expectedOffset != null && (
                (overlay.renderedConfig == pending.config &&
                    abs(overlay.offsetX - expectedOffset.x) < .0001f &&
                    abs(overlay.offsetY - expectedOffset.y) < .0001f) ||
                (current.config != pending.baseConfig && current.config != pending.config)
            )) { draft = null; raster = null }
        }
        val activeDraft = draft?.takeIf { it.photoSize == photoSize }
        val activeDraftRaster = raster?.takeIf { activeDraft != null }
        val activeRaster = activeDraftRaster?.cell
        val shownCell = activeRaster?.bitmap ?: overlay.cell
        val shownLogicalW = activeRaster?.logicalWidth ?: overlay.logicalWidth
        val shownLogicalH = activeRaster?.logicalHeight ?: overlay.logicalHeight
        val shownDrawW = activeRaster?.drawWidth ?: overlay.drawWidth
        val shownDrawH = activeRaster?.drawHeight ?: overlay.drawHeight
        val shownContentW = activeRaster?.contentWidth ?: overlay.contentWidth
        val shownContentH = activeRaster?.contentHeight ?: overlay.contentHeight
        val shownSpots = if (activeRaster != null) activeRaster.spots else overlay.spots
        val shownOffset = activeDraft?.offset(
            shownLogicalW,
            shownLogicalH,
            shownContentW,
            shownContentH,
            shownSpots,
        ) ?: Offset(overlay.offsetX, overlay.offsetY)
        val shownOverlay = overlay.copy(
            cell = shownCell,
            offsetX = shownOffset.x,
            offsetY = shownOffset.y,
            logicalWidth = shownLogicalW,
            logicalHeight = shownLogicalH,
            drawWidth = shownDrawW,
            drawHeight = shownDrawH,
            contentWidth = shownContentW,
            contentHeight = shownContentH,
            previewRepeatTile = if (activeDraftRaster != null) activeDraftRaster.tile else overlay.previewRepeatTile,
            spots = shownSpots,
        )
        val density = LocalDensity.current
        val fitted = computeFittedImageRect(box.width.toFloat(), box.height.toFloat(), photo.width.toFloat(), photo.height.toFloat())
        val chromeColor = EwmTheme.colors.surface
        // Chrome in `accent-text`, or `ink` when the text watermark shown is drawn in a colour
        // close to the accent (gold text under a gold accent); image/icon watermarks keep the accent.
        val accentText = EwmTheme.colors.accentText
        val neutralText = EwmTheme.colors.ink
        val shownConfig = shownOverlay.renderedConfig ?: current.config
        val shownTextArgb = if (shownConfig.markMode == WatermarkMode.Text) shownConfig.textColor or 0xFF000000.toInt() else null
        val selectionColor = remember(accentText, neutralText, shownTextArgb) {
            resolveSelectionChromeColor(accentText, neutralText, shownTextArgb)
        }
        // Under-strokes and filled-surface edge: the original light black halos under the accent,
        // a strong inverse halo under the neutral chrome so it reads on a photo of its own lightness.
        val selectionHalo = remember(selectionColor, accentText) {
            resolveSelectionChromeHalo(selectionColor, accentText)
        }
        // Content on a filled chrome surface (transforming handle, snapped HUD): `on-accent` as
        // before, or `surface` (the inverse of `ink`) once the chrome is neutral.
        val onSelectionColor = if (selectionColor == accentText) MaterialTheme.colorScheme.onPrimary else chromeColor
        val isRepeatOverlay = shownOverlay.tileMode == WatermarkTileMode.REPEAT
        val isSingleOverlay = !isRepeatOverlay && shownOverlay.alpha > 0.01f && !isTextBlank
        val renderedSize = activeDraftRaster?.config?.textSize
            ?: shownOverlay.renderedConfig?.textSize
            ?: current.config.textSize
        val renderedDegree = activeDraftRaster?.config?.degree
            ?: shownOverlay.renderedConfig?.degree
            ?: current.config.degree
        val displaySize = activeDraft?.config?.textSize ?: renderedSize
        val displayDegree = activeDraft?.config?.degree ?: renderedDegree
        val visualScaleDelta = if (isSingleOverlay && (transforming || activeDraft != null) && renderedSize > 0f) {
            (displaySize / renderedSize).coerceIn(0.1f, 10f)
        } else {
            1f
        }
        val visualRotateDelta = if (isSingleOverlay && (transforming || activeDraft != null)) {
            displayDegree - renderedDegree
        } else {
            0f
        }
        // Over the remove target the dragged watermark shrinks and fades. The shrink is scale
        // (ADR-0044-D2): under Reduced and Off it stays at full size and only the fade marks the
        // arm, with the target's own `danger` state and the remove-zone haptic.
        val trashTravel = motionAllowsTravel(motionPolicy)
        val trashVisualScale by animateFloatAsState(
            targetValue = if (trashTravel && overTrash && !isRepeatOverlay) 0.72f else 1f,
            animationSpec = if (trashTravel) tween(fadeMs, easing = ease) else snap(),
        )
        val trashVisualAlpha by animateFloatAsState(
            targetValue = if (overTrash && !isRepeatOverlay) 0.45f else 1f,
            animationSpec = tween(fadeMs, easing = ease),
        )
        val originPhoto = shownOverlay.cellStart(photo.width, photo.height)
        val activeHitCol = selected?.column ?: activeDraft?.hit?.column ?: 0
        val activeHitRow = selected?.row ?: activeDraft?.hit?.row ?: 0
        val liveCenterPhoto = Offset(
            x = originPhoto.x + (activeHitCol + 0.5f) * shownLogicalW,
            y = originPhoto.y + (activeHitRow + 0.5f) * shownLogicalH,
        )
        val liveCenterCanvas = fitted?.let { fit ->
            val sx = fit.width / photo.width
            val sy = fit.height / photo.height
            Offset(fit.left + liveCenterPhoto.x * sx, fit.top + liveCenterPhoto.y * sy)
        }
        // Reads the zoom, so it is computed only while the selection or the HUD shows it.
        val frameShown = selected != null || transforming || gestureMultiTransform
        val liveSingleFrame: RotatedSelectionFrame? = if (frameShown && isSingleOverlay && fitted != null && liveCenterCanvas != null) {
            val sx = fitted.width / photo.width
            val sy = fitted.height / photo.height
            val framePadPx = with(density) { 8.dp.toPx() / zoom }
            val minSizePx = with(density) { 32.dp.toPx() / zoom }
            computeRotatedSelectionFrame(
                centerCanvas = liveCenterCanvas,
                contentWCanvas = shownContentW * sx * visualScaleDelta,
                contentHCanvas = shownContentH * sy * visualScaleDelta,
                framePadPx = framePadPx,
                minSizePx = minSizePx,
                degree = displayDegree,
            )
        } else {
            null
        }
        val singleFrame: RotatedSelectionFrame? = liveSingleFrame.takeIf { selected != null }
        val hudFrame: RotatedSelectionFrame? = liveSingleFrame.takeIf { transforming || (gestureMultiTransform && !isRepeatOverlay) }
        // UI refresh 5-0: tell the editor stage when a Single watermark is
        // selected and let it move that watermark one step through the same offset commit a
        // finished drag makes (host Session offset + one non-draft paint). Reporting and that one
        // commit only: gestures, drafts, hit-testing and the selection itself are untouched.
        val selectionSink = LocalStageSelectionSink.current
        if (selectionSink != null) {
            val nudgeable = selected != null && isSingleOverlay && interaction.watermarkGestures &&
                !dragging && !transforming && draft == null
            val frameForSink by rememberUpdatedState(singleFrame)
            SideEffect { selectionSink.single = nudgeable }
            DisposableEffect(selectionSink) {
                // Presses faster than the overlay shows each commit build on the previous step.
                val origin = StageNudgeOrigin()
                val nudge: (Float, Float) -> Boolean = nudge@{ dx, dy ->
                    val o = currentOverlay
                    val size = currentPhotoSize
                    val config = current.config
                    if (selected == null || dragging || transforming || draft != null || !current.watermarkGestures) return@nudge false
                    if (o.tileMode == WatermarkTileMode.REPEAT || o.alpha <= .01f || size.width <= 0 || size.height <= 0) return@nudge false
                    if (config.markMode == WatermarkMode.Text && config.text.isBlank()) return@nudge false
                    val shown = o.shownSingleOffset(size.width, size.height)
                    val from = origin.start(current.identity, shown)
                    val half = Offset(o.logicalWidth / 2f, o.logicalHeight / 2f)
                    val center = Offset(from.x * size.width, from.y * size.height) + half
                    val moved = clampSingleWatermarkCenter(
                        center = center + Offset(dx * size.width, dy * size.height),
                        photoSize = size,
                        contentWidth = o.contentWidth,
                        contentHeight = o.contentHeight,
                        degree = config.degree,
                    )
                    val x = (moved.x - half.x) / size.width
                    val y = (moved.y - half.y) / size.height
                    // At the edge the clamp leaves it where it is: nothing to commit. The same where the
                    // step would take the last of the mark out: it would jump back in ([singleStart]).
                    val stillShows = o.withOffset(x, y).shownSingleOffset(size.width, size.height) == Offset(x, y)
                    if (stillShows && (abs(x - from.x) > 1e-6f || abs(y - from.y) > 1e-6f)) {
                        origin.committed(shown, Offset(x, y))
                        currentCommit(x, y)
                    }
                    true
                }
                val frame: () -> Rect? = frame@{
                    val f = frameForSink ?: return@frame null
                    val b = box
                    if (b.width <= 0) return@frame null
                    val c = Offset(b.width / 2f, b.height / 2f)
                    val corners = listOf(f.topLeftCanvas, f.topRightCanvas, f.bottomLeftCanvas, f.bottomRightCanvas)
                        .map { (it - c) * zoom + c + pan }
                    Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
                }
                selectionSink.nudge = nudge
                selectionSink.frame = frame
                onDispose {
                    if (selectionSink.nudge === nudge) {
                        selectionSink.nudge = null
                        selectionSink.frame = null
                        selectionSink.single = false
                    }
                }
            }
        }
        // Reset view: the stage button, and the host's ⌘0 / Ctrl+0 through the selection sink (UI
        // refresh 5-Z). Back to the full view over the reset duration, keeping the selection; false
        // when the view is already full or a gesture or a reset runs.
        fun resetView(): Boolean {
            if (dragging || transforming || resetting || (zoom == 1f && pan == Offset.Zero)) return false
            val fromZoom = zoom
            val fromPan = pan
            resetting = true
            resetJob = scope.launch {
                try {
                    animate(0f, 1f, animationSpec = tween(resetMs, easing = ease)) { value, _ ->
                        zoom = fromZoom + (1f - fromZoom) * value
                        pan = fromPan * (1f - value)
                    }
                    zoom = 1f; pan = Offset.Zero
                } finally { resetting = false }
            }
            return true
        }
        if (selectionSink != null) {
            val resetNow: () -> Boolean = { resetView() }
            val latestReset by rememberUpdatedState(resetNow)
            DisposableEffect(selectionSink) {
                val reset: () -> Boolean = { latestReset() }
                selectionSink.resetView = reset
                onDispose { if (selectionSink.resetView === reset) selectionSink.resetView = null }
            }
        }
        val viewMoved by remember { derivedStateOf { zoom != 1f || pan != Offset.Zero } }
        Column(Modifier.fillMaxSize()) {
            // Keep controls outside the photo and reserve their height across selection changes.
            // UI refresh 4C: drawn with the kit's Stage tools (filled IconButtons in two fixed slots,
            // Reset view · Done, each named in its own tooltip; Stage page: they appear and go at once).
            // Still above the photo (the phone move is off); what shows them, what enables
            // them and what they do are unchanged.
            Row(Modifier.fillMaxWidth().height(PreviewToolbarHeight),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                EwmStageTools(
                    showReset = viewMoved || resetting,
                    showDone = selected != null,
                    reset = {
                        EwmIconButton(
                            EwmIcons.ResetView,
                            stringResource(Res.string.preview_reset_view),
                            onClick = { resetView() },
                            modifier = Modifier.testTag("previewResetView"),
                            variant = EwmIconButtonVariant.Filled,
                            enabled = !dragging && !transforming && !resetting,
                            // The host's ⌘0 / Ctrl+0, as the toolbar tooltips show theirs (ADR-0046-D12).
                            shortcut = selectionSink?.resetViewShortcut,
                        )
                    },
                    done = {
                        EwmIconButton(
                            EwmIcons.Check,
                            stringResource(Res.string.preview_selection_done),
                            onClick = { selected = null },
                            modifier = Modifier.testTag("previewSelectionDone"),
                            variant = EwmIconButtonVariant.Filled,
                            enabled = selected != null && !dragging && !transforming && draft == null,
                        )
                    },
                )
            }
            // The sticker panel refits this surface while it opens, frame by frame: rebase the pan
            // onto the new fit (no-op while unzoomed) instead of leaving a blank band behind.
            fun fittedFor(size: IntSize) = computeFittedImageRect(
                size.width.toFloat(), size.height.toFloat(), photo.width.toFloat(), photo.height.toFloat(),
            )
            // Phone shell stage (UI refresh 4-0): report the photo's on-screen rect for the crop marks.
            // Read-only reporting; gestures, fit and layout are unchanged.
            val photoFrameSink = LocalStagePhotoFrameSink.current
            if (photoFrameSink != null) {
                DisposableEffect(photoFrameSink, photo) {
                    val read: () -> Rect? = {
                        fittedFor(box)?.let { f ->
                            val cx = box.width / 2f
                            val cy = box.height / 2f
                            Rect(
                                Offset((f.left - cx) * zoom + cx + pan.x, (f.top - cy) * zoom + cy + pan.y),
                                Offset((f.left + f.width - cx) * zoom + cx + pan.x, (f.top + f.height - cy) * zoom + cy + pan.y),
                            )
                        }
                    }
                    photoFrameSink.reader = read
                    onDispose { if (photoFrameSink.reader === read) photoFrameSink.reader = null }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().testTag("previewGestureSurface")
                .then(if (photoFrameSink != null) Modifier.onGloballyPositioned { photoFrameSink.surface = it } else Modifier)
                .onSizeChanged { size ->
                    if (pan != Offset.Zero) {
                        pan = rebasedViewPan(pan, zoom, fittedFor(box), fittedFor(size))
                    }
                    box = size
                }) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
                    },
                ) {
                    Image(photo, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                    Canvas(Modifier.fillMaxSize()) {
                        val fit = fitted
                        val frame = singleFrame
                        val totalVisualScale = visualScaleDelta * trashVisualScale
                        val drawOverlay = shownOverlay.copy(alpha = (shownOverlay.alpha * trashVisualAlpha).coerceIn(0f, 1f))
                        if (drawOverlay.alpha > 0f && !isTextBlank) {
                            if (isSingleOverlay && fit != null && liveCenterCanvas != null &&
                                (abs(totalVisualScale - 1f) > 0.001f || abs(visualRotateDelta) > 0.01f)
                            ) {
                                clipRect(
                                    left = fit.left,
                                    top = fit.top,
                                    right = fit.left + fit.width,
                                    bottom = fit.top + fit.height,
                                ) {
                                    scale(scaleX = totalVisualScale, scaleY = totalVisualScale, pivot = liveCenterCanvas) {
                                        rotate(degrees = visualRotateDelta, pivot = liveCenterCanvas) {
                                            val sx = fit.width / photo.width.coerceAtLeast(1)
                                            val sy = fit.height / photo.height.coerceAtLeast(1)
                                            translate(fit.left, fit.top) {
                                                scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
                                                    drawOverlayTiles(drawOverlay, photo.width.toFloat(), photo.height.toFloat())
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                drawLiveOverlayLayer(photo.width, photo.height, drawOverlay)
                            }
                        }
                        if (isSingleOverlay && fit != null && (snapX || snapY)) {
                            clipRect(
                                left = fit.left,
                                top = fit.top,
                                right = fit.left + fit.width,
                                bottom = fit.top + fit.height,
                            ) {
                                val guideHalo = selectionHalo.guide
                                val guideFill = selectionColor.copy(alpha = 0.88f)
                                val guideHaloW = (2.dp + selectionHalo.extraWidth).toPx() / zoom
                                val guideW = 1.dp.toPx() / zoom
                                if (snapX) {
                                    val cx = fit.left + fit.width / 2f
                                    drawLine(guideHalo, Offset(cx, fit.top), Offset(cx, fit.top + fit.height), strokeWidth = guideHaloW)
                                    drawLine(guideFill, Offset(cx, fit.top), Offset(cx, fit.top + fit.height), strokeWidth = guideW)
                                }
                                if (snapY) {
                                    val cy = fit.top + fit.height / 2f
                                    drawLine(guideHalo, Offset(fit.left, cy), Offset(fit.left + fit.width, cy), strokeWidth = guideHaloW)
                                    drawLine(guideFill, Offset(fit.left, cy), Offset(fit.left + fit.width, cy), strokeWidth = guideW)
                                }
                            }
                        }
                        val hit = selected
                        if (hit != null && fit != null && shownOverlay.alpha > 0.01f && !isTextBlank) {
                            if (shownOverlay.tileMode == WatermarkTileMode.REPEAT) {
                                // Whole-layer: hairline + corner ticks; no handles on canvas. Same
                                // under-stroke as the single frame so it reads on light and gold content.
                                val contrastHalo = selectionHalo.line
                                val tickHalo = selectionHalo.mark
                                val stroke = Stroke(width = 1.dp.toPx() / zoom)
                                val left = fit.left
                                val top = fit.top
                                val right = fit.left + fit.width
                                val bottom = fit.top + fit.height
                                drawRect(
                                    contrastHalo,
                                    Offset(left, top),
                                    Size(fit.width, fit.height),
                                    style = Stroke(width = (2.2.dp + selectionHalo.extraWidth).toPx() / zoom),
                                )
                                drawRect(
                                    selectionColor.copy(alpha = 0.6f),
                                    Offset(left, top),
                                    Size(fit.width, fit.height),
                                    style = stroke,
                                )
                                val tick = 12.dp.toPx() / zoom
                                val tickW = 1.5.dp.toPx() / zoom
                                val tickHaloW = (2.5.dp + selectionHalo.extraWidth).toPx() / zoom
                                fun corner(x0: Float, y0: Float, dx: Float, dy: Float) {
                                    drawLine(tickHalo, Offset(x0, y0), Offset(x0 + dx, y0), strokeWidth = tickHaloW, cap = StrokeCap.Square)
                                    drawLine(tickHalo, Offset(x0, y0), Offset(x0, y0 + dy), strokeWidth = tickHaloW, cap = StrokeCap.Square)
                                    drawLine(selectionColor, Offset(x0, y0), Offset(x0 + dx, y0), strokeWidth = tickW)
                                    drawLine(selectionColor, Offset(x0, y0), Offset(x0, y0 + dy), strokeWidth = tickW)
                                }
                                corner(left, top, tick, tick)
                                corner(right, top, -tick, tick)
                                corner(left, bottom, tick, -tick)
                                corner(right, bottom, -tick, -tick)
                            } else if (frame != null) {
                                val contrastHalo = selectionHalo.line
                                val bracketHalo = selectionHalo.mark
                                val topLeftLocal = Offset(
                                    frame.centerCanvas.x - frame.halfW,
                                    frame.centerCanvas.y - frame.halfH,
                                )
                                val frameSize = Size(frame.halfW * 2f, frame.halfH * 2f)
                                val rectLeft = topLeftLocal.x
                                val rectTop = topLeftLocal.y
                                val rectRight = rectLeft + frameSize.width
                                val rectBottom = rectTop + frameSize.height
                                val tick = min(
                                    8.dp.toPx() / zoom,
                                    min(frame.halfW, frame.halfH) * 0.45f,
                                )
                                val haloW = (2.2.dp + selectionHalo.extraWidth).toPx() / zoom
                                val lineW = 1.dp.toPx() / zoom
                                val tickHaloW = (3.dp + selectionHalo.extraWidth).toPx() / zoom
                                val tickW = 2.dp.toPx() / zoom
                                rotate(degrees = frame.degree, pivot = frame.centerCanvas) {
                                    drawRect(contrastHalo, topLeftLocal, frameSize, style = Stroke(width = haloW))
                                    drawRect(
                                        selectionColor.copy(alpha = 0.92f),
                                        topLeftLocal,
                                        frameSize,
                                        style = Stroke(width = lineW),
                                    )
                                    // Free-corner architectural L-brackets (bottomRight hosts the scale+rotate handle).
                                    fun cornerBracket(x0: Float, y0: Float, dx: Float, dy: Float) {
                                        drawLine(bracketHalo, Offset(x0, y0), Offset(x0 + dx, y0), strokeWidth = tickHaloW, cap = StrokeCap.Square)
                                        drawLine(bracketHalo, Offset(x0, y0), Offset(x0, y0 + dy), strokeWidth = tickHaloW, cap = StrokeCap.Square)
                                        drawLine(selectionColor, Offset(x0, y0), Offset(x0 + dx, y0), strokeWidth = tickW, cap = StrokeCap.Square)
                                        drawLine(selectionColor, Offset(x0, y0), Offset(x0, y0 + dy), strokeWidth = tickW, cap = StrokeCap.Square)
                                    }
                                    cornerBracket(rectLeft, rectTop, tick, tick)
                                    cornerBracket(rectRight, rectTop, -tick, tick)
                                    cornerBracket(rectLeft, rectBottom, tick, -tick)
                                    if (transforming) {
                                        val cross = 5.dp.toPx() / zoom
                                        val crossHaloW = (2.dp + selectionHalo.extraWidth).toPx() / zoom
                                        val crossW = 1.dp.toPx() / zoom
                                        drawLine(
                                            bracketHalo,
                                            Offset(frame.centerCanvas.x - cross, frame.centerCanvas.y),
                                            Offset(frame.centerCanvas.x + cross, frame.centerCanvas.y),
                                            strokeWidth = crossHaloW,
                                        )
                                        drawLine(
                                            bracketHalo,
                                            Offset(frame.centerCanvas.x, frame.centerCanvas.y - cross),
                                            Offset(frame.centerCanvas.x, frame.centerCanvas.y + cross),
                                            strokeWidth = crossHaloW,
                                        )
                                        drawLine(
                                            selectionColor.copy(alpha = 0.85f),
                                            Offset(frame.centerCanvas.x - cross, frame.centerCanvas.y),
                                            Offset(frame.centerCanvas.x + cross, frame.centerCanvas.y),
                                            strokeWidth = crossW,
                                        )
                                        drawLine(
                                            selectionColor.copy(alpha = 0.85f),
                                            Offset(frame.centerCanvas.x, frame.centerCanvas.y - cross),
                                            Offset(frame.centerCanvas.x, frame.centerCanvas.y + cross),
                                            strokeWidth = crossW,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxSize().testTag(if (selected == null) "previewViewTarget" else "previewWatermarkTarget")
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type != PointerEventType.Scroll || dragging || transforming) continue
                                val change = event.changes.firstOrNull() ?: continue
                                interruptReset()
                                val fit = computeFittedImageRect(size.width.toFloat(), size.height.toFloat(), photo.width.toFloat(), photo.height.toFloat()) ?: continue
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val next = (zoom * exp(-change.scrollDelta.y * .08f)).coerceIn(1f, 4f)
                                pan = boundedViewPan((pan + center - change.position) * (next / zoom) - center + change.position, next, fit)
                                zoom = next
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .pointerInput(interaction.identity, photo.width, photo.height) {
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            interruptReset()
                            if (transforming || handleTransformActive || (draft?.stage ?: 0) > 0) {
                                firstDown.consume()
                                return@awaitEachGesture
                            }
                            val fit = computeFittedImageRect(size.width.toFloat(), size.height.toFloat(), photo.width.toFloat(), photo.height.toFloat()) ?: return@awaitEachGesture
                            val boxSize = Size(size.width.toFloat(), size.height.toFloat())
                            val config = current.config
                            val startOverlay = currentOverlay
                            val repeat = startOverlay.tileMode == WatermarkTileMode.REPEAT
                            val origin = startOverlay.cellStart(photo.width, photo.height)
                            val cellSize = Size(startOverlay.logicalWidth.toFloat(), startOverlay.logicalHeight.toFloat())
                            val drawW = startOverlay.drawWidth
                                .coerceIn(1, startOverlay.logicalWidth.coerceAtLeast(1))
                                .toFloat()
                            val drawH = startOverlay.drawHeight
                                .coerceIn(1, startOverlay.logicalHeight.coerceAtLeast(1))
                                .toFloat()
                            val padX = (cellSize.width - drawW) / 2f
                            val padY = (cellSize.height - drawH) / 2f
                            fun snapEnterPhotoPx(): Float = 5.dp.toPx() * photo.width / fit.width / zoom
                            fun snapExitPhotoPx(): Float = 9.dp.toPx() * photo.width / fit.width / zoom
                            fun hitAt(position: Offset): PreviewCellHit? {
                                if (!current.watermarkGestures) return null
                                if (startOverlay.alpha <= .01f ||
                                    (config.markMode == WatermarkMode.Text && config.text.isBlank())
                                ) return null
                                val normalized = photoPoint(position, boxSize, fit, zoom, pan)
                                val point = Offset(normalized.x * photo.width, normalized.y * photo.height)
                                if (!repeat) {
                                    val cellCenter = origin + Offset(cellSize.width / 2f, cellSize.height / 2f)
                                    val photoPerView = photo.width / fit.width / zoom
                                    val minHalf = 16.dp.toPx() * photoPerView
                                    val slop = 12.dp.toPx() * photoPerView
                                    return if (
                                        hitSingleWatermark(
                                            point = point,
                                            photo = Size(photo.width.toFloat(), photo.height.toFloat()),
                                            cellCenter = cellCenter,
                                            contentWidth = startOverlay.contentWidth,
                                            contentHeight = startOverlay.contentHeight,
                                            degree = config.degree,
                                            minHalfSize = minHalf,
                                            slop = slop,
                                        )
                                    ) {
                                        PreviewCellHit(origin, 0, 0)
                                    } else {
                                        null
                                    }
                                }
                                val candidate = previewCellHit(point, Size(photo.width.toFloat(), photo.height.toFloat()), cellSize, origin, true)
                                val pxScaleX = startOverlay.cell.width.toFloat() / drawW
                                val pxScaleY = startOverlay.cell.height.toFloat() / drawH
                                // Transparent gap is photo space; keep a bounded margin for small text.
                                return candidate?.takeIf {
                                    val local = point - it.origin
                                    hitsVisibleCellPixel(
                                        cell = startOverlay.cell,
                                        x = (local.x - padX) * pxScaleX,
                                        y = (local.y - padY) * pxScaleY,
                                        radius = 12.dp.toPx() * photo.width / fit.width / zoom,
                                        scaleX = pxScaleX,
                                        scaleY = pxScaleY,
                                    )
                                }
                            }
                            val down = firstDown
                            val wasSelected = selected != null
                            var activeTarget: PreviewCellHit? = if (repeat) {
                                selected?.takeIf { current.watermarkGestures }
                                    ?.let { it.copy(origin = origin + Offset(it.column * cellSize.width, it.row * cellSize.height)) }
                            } else {
                                hitAt(down.position)
                                    ?: currentEvent.changes.filter { it.pressed }.firstNotNullOfOrNull { hitAt(it.position) }
                            }
                            renderFailed = false
                            down.consume()
                            val startId = current.identity
                            var scale = 1f
                            var rawRotation = 0f
                            var dragCenter = (activeTarget?.origin ?: Offset.Zero) + Offset(cellSize.width / 2f, cellSize.height / 2f)
                            var rawDragCenter = dragCenter
                            var moved = false
                            var multi = false
                            var hasTranslated = false
                            var hasRotated = false
                            var hasTransformed = false
                            var cancelled = false
                            var lastPosition = down.position
                            val initialPointerCount = currentEvent.changes.count { it.pressed }
                            val gestureBench = ClampDragBench.previewScope("preview_gesture")
                            var addedPointerDelayMs: Long? = null
                            dragging = true
                            showTrashZone = false
                            overTrash = false
                            snapX = false
                            snapY = false
                            angleSnapped = false
                            gestureMultiTransform = false
                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.any { it.isConsumed }) { cancelled = true; break }
                                    val added = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                                    if (added != null) {
                                        addedPointerDelayMs = added.uptimeMillis - firstDown.uptimeMillis
                                        if (!repeat && !moved && activeTarget == null) {
                                            val secondHit = event.changes
                                                .filter { it.pressed && !it.previousPressed }
                                                .firstNotNullOfOrNull { hitAt(it.position) }
                                            if (secondHit != null) {
                                                activeTarget = secondHit
                                                val initCenter = secondHit.origin + Offset(cellSize.width / 2f, cellSize.height / 2f)
                                                dragCenter = initCenter
                                                rawDragCenter = initCenter
                                            }
                                        }
                                    }
                                    val pressed = event.changes.count { it.pressed }
                                    if (pressed > 1) { multi = true }
                                    val deltaPan = event.calculatePan()
                                    val deltaZoom = event.calculateZoom()
                                    val deltaRotation = event.calculateRotation()
                                    if (pressed > 0) {
                                        lastPosition = event.changes.firstOrNull { it.pressed }?.position
                                            ?: event.changes.first().position
                                        val stepTranslated = deltaPan != Offset.Zero
                                        val stepRotated = multi && abs(deltaRotation) > 0.001f
                                        val stepScaled = multi && abs(deltaZoom - 1f) > 0.0001f
                                        hasTranslated = hasTranslated || stepTranslated
                                        hasRotated = hasRotated || stepRotated
                                        hasTransformed = hasTransformed || stepTranslated || stepRotated || stepScaled
                                        moved = moved || (lastPosition - down.position).getDistance() > viewConfiguration.touchSlop || multi
                                        if (moved) {
                                            val target = activeTarget
                                            if (target != null) {
                                                val safeStartSize = config.textSize.coerceAtLeast(WatermarkConfigRules.MIN_TEXT_SIZE)
                                                scale = (scale * deltaZoom).coerceIn(
                                                    WatermarkConfigRules.MIN_TEXT_SIZE / safeStartSize,
                                                    WatermarkConfigRules.MAX_TEXT_SIZE / safeStartSize,
                                                )
                                                rawRotation += deltaRotation
                                                rawDragCenter += Offset(
                                                    (deltaPan.x / zoom) * photo.width / fit.width,
                                                    (deltaPan.y / zoom) * photo.height / fit.height,
                                                )
                                                if (repeat) {
                                                    // A pinch changes the pitch: go by the cell shown now.
                                                    val shown = raster?.cell
                                                    rawDragCenter = Offset(
                                                        heldMarkCenter(photo.width.toFloat(), shown?.logicalWidth ?: startOverlay.logicalWidth, rawDragCenter.x),
                                                        heldMarkCenter(photo.height.toFloat(), shown?.logicalHeight ?: startOverlay.logicalHeight, rawDragCenter.y),
                                                    )
                                                }
                                                val nextTextSize = if (multi) {
                                                    (safeStartSize * scale).coerceIn(
                                                        WatermarkConfigRules.MIN_TEXT_SIZE,
                                                        WatermarkConfigRules.MAX_TEXT_SIZE,
                                                    )
                                                } else {
                                                    config.textSize
                                                }
                                                val nextDegree = if (multi && hasRotated) {
                                                    if (!repeat) {
                                                        val snap = snapWatermarkDegree(config.degree + rawRotation, angleSnapped)
                                                        if (snap.snapped && !angleSnapped) {
                                                            currentHaptic.perform(EwmHapticEvent.Snap)
                                                        }
                                                        angleSnapped = snap.snapped
                                                        snap.degree
                                                    } else {
                                                        normalizeDegree360(config.degree + rawRotation)
                                                    }
                                                } else {
                                                    config.degree
                                                }
                                                if (!repeat && multi && hasTransformed) {
                                                    gestureMultiTransform = true
                                                    hudSizeRatio = nextTextSize / safeStartSize
                                                    hudDegree = nextDegree
                                                }
                                                val next = config.copy(
                                                    textSize = nextTextSize,
                                                    degree = nextDegree,
                                                )
                                                if (!repeat) {
                                                    val sizeRatio = (nextTextSize / safeStartSize).coerceAtLeast(0.01f)
                                                    val estContentW = startOverlay.contentWidth * sizeRatio
                                                    val estContentH = startOverlay.contentHeight * sizeRatio
                                                    rawDragCenter = clampSingleWatermarkCenter(
                                                        center = rawDragCenter,
                                                        photoSize = photoSize,
                                                        contentWidth = estContentW,
                                                        contentHeight = estContentH,
                                                        degree = next.degree,
                                                    )
                                                    if (!multi && hasTransformed) {
                                                        showTrashZone = true
                                                        val nextOverTrash = isInBottomTrashZone(
                                                            fingerView = lastPosition,
                                                            boxSize = size,
                                                            zoneCenterYOffsetPx = 40.dp.toPx(),
                                                            hitRadiusPx = 42.dp.toPx(),
                                                        )
                                                        if (nextOverTrash && !overTrash) {
                                                            currentHaptic.perform(EwmHapticEvent.RemoveZoneEnter)
                                                        }
                                                        overTrash = nextOverTrash
                                                    } else {
                                                        showTrashZone = false
                                                        overTrash = false
                                                    }
                                                    if (overTrash) {
                                                        snapX = false
                                                        snapY = false
                                                        dragCenter = rawDragCenter
                                                    } else if (hasTranslated) {
                                                        val snapPos = snapSingleWatermarkCenter(
                                                            rawCenter = rawDragCenter,
                                                            photoSize = photoSize,
                                                            wasSnappedX = snapX,
                                                            wasSnappedY = snapY,
                                                            enterThresholdPx = snapEnterPhotoPx(),
                                                            exitThresholdPx = snapExitPhotoPx(),
                                                        )
                                                        if ((snapPos.snappedX && !snapX) || (snapPos.snappedY && !snapY)) {
                                                            currentHaptic.perform(EwmHapticEvent.Snap)
                                                        }
                                                        snapX = snapPos.snappedX
                                                        snapY = snapPos.snappedY
                                                        dragCenter = clampSingleWatermarkCenter(
                                                            center = snapPos.center,
                                                            photoSize = photoSize,
                                                            contentWidth = estContentW,
                                                            contentHeight = estContentH,
                                                            degree = next.degree,
                                                        )
                                                    } else {
                                                        snapX = false
                                                        snapY = false
                                                        dragCenter = rawDragCenter
                                                    }
                                                } else {
                                                    dragCenter = rawDragCenter
                                                }
                                                if (hasTransformed) {
                                                    draft = PreviewDraft(config, next, dragCenter, target, repeat, photoSize)
                                                }
                                            } else {
                                                val centroid = event.calculateCentroid(useCurrent = false)
                                                val oldZoom = zoom
                                                zoom = (zoom * deltaZoom).coerceIn(1f, 4f)
                                                pan = boundedViewPan((pan + boxSize.center - centroid) * (zoom / oldZoom) - boxSize.center + centroid + deltaPan, zoom, fit)
                                            }
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                                if (!cancelled && startId == current.identity && config == current.config) {
                                    val committed = draft
                                    if (!repeat && !multi && activeTarget != null && moved && overTrash) {
                                        draft = null
                                        raster = null
                                        selected = null
                                        transforming = false
                                        handleTransformActive = false
                                        current.onClear()
                                    } else if (activeTarget != null && moved && committed != null) {
                                        draft = committed.copy(stage = 1)
                                        if (!repeat && !wasSelected) {
                                            selected = null
                                        }
                                    } else if (!moved && !multi) {
                                        val tapped = hitAt(down.position)
                                        val prev = selected
                                        selected = tapped
                                        if (prev != null && tapped != null && config.markMode == WatermarkMode.Text) {
                                            current.onEditText()
                                        }
                                    }
                                } else { draft = null; raster = null }
                            } finally {
                                dragging = false
                                showTrashZone = false
                                overTrash = false
                                snapX = false
                                snapY = false
                                angleSnapped = false
                                gestureMultiTransform = false
                                gestureBench.finish(mapOf("target" to if (activeTarget == null) "view" else "watermark",
                                    "initialPointers" to initialPointerCount, "addedDelayMs" to addedPointerDelayMs))
                                if (current.identity != startId || cancelled || draft?.stage == 0) { draft = null; raster = null }
                            }
                        }
                    })
                val frame = singleFrame
                if (frame != null && box.width > 0) {
                    val viewCenter = Offset(box.width / 2f, box.height / 2f)
                    fun toView(canvasOffset: Offset): Offset = (canvasOffset - viewCenter) * zoom + viewCenter + pan
                    val margin = with(density) { 22.dp.toPx() }
                    val maxX = (box.width - margin).coerceAtLeast(margin)
                    val maxY = (box.height - margin).coerceAtLeast(margin)
                    fun clampHandle(p: Offset) = Offset(p.x.coerceIn(margin, maxX), p.y.coerceIn(margin, maxY))
                    val transformAt = clampHandle(toView(frame.bottomRightCanvas))
                    val cellCenterView = toView(frame.centerCanvas)
                    val finishHandleTransform: (Boolean) -> Unit = { cancelled ->
                        if (!cancelled && handleTransformActive) {
                            val currentDraft = draft
                            if (currentDraft != null &&
                                currentDraft.photoSize == photoSize &&
                                currentPhotoSize == transformStartPhotoSize &&
                                current.config == currentDraft.baseConfig &&
                                currentDraft.config != currentDraft.baseConfig
                            ) {
                                draft = currentDraft.copy(stage = 1)
                            } else {
                                draft = null
                                raster = null
                            }
                        } else if (handleTransformActive) {
                            draft = null
                            raster = null
                        }
                        handleTransformActive = false
                        transforming = false
                        angleSnapped = false
                    }
                    SelectionHandle(
                        center = transformAt,
                        tag = "previewSelectionRotate",
                        // Guide 06 / Stage: the handle's glyph is the set's `rotate` (one clockwise arc).
                        icon = rememberVectorPainter(EwmIcons.Rotate.forSize(14.dp)),
                        description = stringResource(Res.string.preview_transform_handle),
                        container = if (transforming) selectionColor else chromeColor.copy(alpha = 0.92f),
                        border = if (transforming) selectionHalo.filledBorder else selectionColor,
                        tint = if (transforming) onSelectionColor else selectionColor,
                        iconSize = 14.dp,
                        modifier = Modifier.align(AbsoluteAlignment.TopLeft),
                        gestureLocked = dragging,
                        onTransform = { finger, dragStart ->
                            if (dragStart) {
                                val hit = selected
                                if (dragging || (draft?.stage ?: 0) > 0 || hit == null) {
                                    handleTransformActive = false
                                } else {
                                    interruptReset()
                                    val minStartDist = with(density) { 24.dp.toPx() }
                                    transformPivot = cellCenterView
                                    transformLastAngle = atan2(finger.y - cellCenterView.y, finger.x - cellCenterView.x)
                                    transformStartDist = hypot(finger.x - cellCenterView.x, finger.y - cellCenterView.y)
                                        .coerceAtLeast(minStartDist)
                                    transformStartSize = current.config.textSize
                                        .coerceAtLeast(WatermarkConfigRules.MIN_TEXT_SIZE)
                                    transformRawDegree = current.config.degree
                                    transformBaseConfig = current.config
                                    transformStartPhotoSize = photoSize
                                    transformStartCenterPhoto = liveCenterPhoto
                                    transformStartContentW = shownContentW
                                    transformStartContentH = shownContentH
                                    transformHit = hit
                                    angleSnapped = false
                                    hudSizeRatio = 1f
                                    hudDegree = normalizeDegree360(current.config.degree)
                                    transforming = true
                                    handleTransformActive = true
                                }
                            } else if (handleTransformActive) {
                                if (current.config != transformBaseConfig || currentPhotoSize != transformStartPhotoSize) {
                                    draft = null
                                    raster = null
                                    handleTransformActive = false
                                    transforming = false
                                    angleSnapped = false
                                } else {
                                    val dx = finger.x - transformPivot.x
                                    val dy = finger.y - transformPivot.y
                                    val dist = hypot(dx, dy)
                                    if (dist >= 4f) {
                                        val angle = atan2(dy, dx)
                                        var step = angle - transformLastAngle
                                        val pi = PI.toFloat()
                                        while (step > pi) step -= 2f * pi
                                        while (step < -pi) step += 2f * pi
                                        transformLastAngle = angle
                                        transformRawDegree += step * 180f / pi
                                    }
                                    val snap = snapWatermarkDegree(transformRawDegree, angleSnapped)
                                    if (snap.snapped && !angleSnapped) {
                                        currentHaptic.perform(EwmHapticEvent.Snap)
                                    }
                                    angleSnapped = snap.snapped
                                    val nextSize = (transformStartSize * (dist / transformStartDist))
                                        .coerceIn(WatermarkConfigRules.MIN_TEXT_SIZE, WatermarkConfigRules.MAX_TEXT_SIZE)
                                    val scaleRatio = (nextSize / transformStartSize).coerceAtLeast(0.01f)
                                    val clampedCenter = clampSingleWatermarkCenter(
                                        center = transformStartCenterPhoto,
                                        photoSize = photoSize,
                                        contentWidth = transformStartContentW * scaleRatio,
                                        contentHeight = transformStartContentH * scaleRatio,
                                        degree = snap.degree,
                                    )
                                    val nextConfig = transformBaseConfig.copy(
                                        textSize = nextSize,
                                        degree = snap.degree,
                                    )
                                    hudSizeRatio = nextSize / transformStartSize
                                    hudDegree = snap.degree
                                    val hit = transformHit
                                    if (hit != null) {
                                        draft = PreviewDraft(
                                            baseConfig = transformBaseConfig,
                                            config = nextConfig,
                                            center = clampedCenter,
                                            hit = hit,
                                            repeat = false,
                                            photoSize = photoSize,
                                        )
                                    }
                                }
                            }
                        },
                        onTransformEnd = finishHandleTransform,
                    )
                }
                val activeHudFrame = hudFrame
                if (activeHudFrame != null && box.width > 0) {
                    val viewCenter = Offset(box.width / 2f, box.height / 2f)
                    fun toViewHud(canvasOffset: Offset): Offset = (canvasOffset - viewCenter) * zoom + viewCenter + pan
                    val cellCenterView = toViewHud(activeHudFrame.centerCanvas)
                    val viewCorners = listOf(
                        toViewHud(activeHudFrame.topLeftCanvas),
                        toViewHud(activeHudFrame.topRightCanvas),
                        toViewHud(activeHudFrame.bottomLeftCanvas),
                        toViewHud(activeHudFrame.bottomRightCanvas),
                    )
                    val minCornerY = viewCorners.minOf { it.y }
                    val maxCornerY = viewCorners.maxOf { it.y }
                    val sizePct = (hudSizeRatio * 100f).roundToInt()
                    val deg = hudDegree.roundToInt().let { d -> (d % 360).let { if (it > 180) it - 360 else it } }
                    val hudShape = RoundedCornerShape(EwmTheme.radius.radiusSm)
                    val hudBg = if (angleSnapped) selectionColor.copy(alpha = 0.94f) else chromeColor.copy(alpha = 0.94f)
                    val hudBorder = if (angleSnapped) selectionHalo.filledBorder else selectionColor.copy(alpha = 0.85f)
                    val hudTextColor = if (angleSnapped) onSelectionColor else selectionColor
                    Layout(
                        content = {
                            Text(
                                text = "${sizePct}% · ${deg}°",
                                style = EwmTheme.type.valueSm,
                                color = hudTextColor,
                                maxLines = 1,
                                modifier = Modifier
                                    .background(hudBg, hudShape)
                                    .border(1.dp, hudBorder, hudShape)
                                    .padding(horizontal = EwmTheme.space.space8, vertical = EwmTheme.space.space4)
                                    .testTag("previewSelectionAngle"),
                            )
                        },
                        modifier = Modifier.align(AbsoluteAlignment.TopLeft).zIndex(3f),
                    ) { measurables, constraints ->
                        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val hudW = placeable.width.toFloat()
                        val hudH = placeable.height.toFloat()
                        val hudPad = with(density) { 10.dp.toPx() }
                        val hudGap = with(density) { 12.dp.toPx() }
                        val hudX = (cellCenterView.x - hudW / 2f)
                            .coerceIn(hudPad, (box.width - hudW - hudPad).coerceAtLeast(hudPad))
                        val hudY = if (minCornerY >= hudH + hudGap + with(density) { 6.dp.toPx() }) {
                            minCornerY - hudH - hudGap
                        } else {
                            (maxCornerY + hudGap)
                                .coerceIn(hudPad, (box.height - hudH - hudPad).coerceAtLeast(hudPad))
                        }
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(hudX.roundToInt(), hudY.roundToInt())
                        }
                    }
                }
                if (showTrashZone && !isRepeatOverlay) {
                    // UI refresh 4C: the kit's remove target (Stage page: `selected` ground with
                    // `danger` icon and label while over, `dur-fast`). Same place as before: its
                    // centre must stay inside the hit circle `isInBottomTrashZone` tests (40 up, r 42).
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = EwmTheme.space.space16)
                            .zIndex(3f)
                            .testTag("previewDragTrashZone"),
                        contentAlignment = Alignment.Center,
                    ) {
                        EwmStageRemoveTarget(
                            label = stringResource(Res.string.preview_drag_to_delete),
                            over = overTrash,
                            modifier = if (overTrash) Modifier.testTag("previewDragTrashArmed") else Modifier,
                        )
                    }
                }
                if (renderFailed) Text(
                    stringResource(Res.string.dialog_save_error_render),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

private class PlacedOffsetRef(var value: IntOffset = IntOffset.Zero)

@Composable
private fun SelectionHandle(
    center: Offset,
    tag: String,
    icon: Painter,
    description: String,
    container: Color,
    border: Color,
    tint: Color,
    iconSize: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    gestureLocked: Boolean = false,
    onClick: (() -> Unit)? = null,
    onTransform: ((finger: Offset, dragStart: Boolean) -> Unit)? = null,
    onTransformEnd: ((cancelled: Boolean) -> Unit)? = null,
) {
    val centerState = rememberUpdatedState(center)
    val lockedState = rememberUpdatedState(gestureLocked)
    val transformState = rememberUpdatedState(onTransform)
    val transformEndState = rememberUpdatedState(onTransformEnd)
    val placedTopLeft = remember { PlacedOffsetRef() }
    val handleShape = RoundedCornerShape(EwmTheme.radius.radiusSm)
    Box(
        modifier
            .zIndex(2f)
            .absoluteOffset {
                val half = 22.dp.roundToPx()
                val at = centerState.value
                IntOffset(at.x.roundToInt() - half, at.y.roundToInt() - half).also {
                    placedTopLeft.value = it
                }
            }
            .size(44.dp)
            .testTag(tag)
            .then(
                if (onTransform != null) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (lockedState.value) return@awaitEachGesture
                            val startTopLeft = placedTopLeft.value
                            val downAbs = Offset(startTopLeft.x.toFloat(), startTopLeft.y.toFloat()) + down.position
                            var started = false
                            var completed = false
                            try {
                                val drag = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                    change.consume()
                                }
                                if (drag != null) {
                                    transformState.value?.invoke(downAbs, true)
                                    started = true
                                    val dragTopLeft = placedTopLeft.value
                                    transformState.value?.invoke(
                                        Offset(dragTopLeft.x.toFloat(), dragTopLeft.y.toFloat()) + drag.position,
                                        false,
                                    )
                                    drag.consume()
                                    completed = drag(drag.id) { change ->
                                        val topLeft = placedTopLeft.value
                                        transformState.value?.invoke(
                                            Offset(topLeft.x.toFloat(), topLeft.y.toFloat()) + change.position,
                                            false,
                                        )
                                        change.consume()
                                    }
                                }
                            } finally {
                                if (started) {
                                    transformEndState.value?.invoke(!completed)
                                }
                            }
                        }
                    }
                } else {
                    Modifier.clickable { onClick?.invoke() }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(handleShape)
                .background(container, handleShape)
                .border(1.dp, border, handleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, description, Modifier.size(iconSize), tint = tint)
        }
    }
}
