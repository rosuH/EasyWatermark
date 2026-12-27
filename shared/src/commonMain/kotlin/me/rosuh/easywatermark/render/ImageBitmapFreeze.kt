package me.rosuh.easywatermark.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/**
 * Marks this bitmap's pixels as final and hints that it is about to be drawn; returns the receiver.
 *
 * Skiko wraps an [ImageBitmap] in a new Skia image on every `drawImage` and copies the pixels unless
 * the bitmap is immutable, so a photo or cell that is drawn more than once should be frozen after its
 * last write. On Android this only asks for an early texture upload.
 *
 * Nothing may draw into the bitmap afterwards: [CommonWatermarkPipeline.canComposeInto] turns false on
 * Skiko, where Skia itself would not complain.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
fun ImageBitmap.freezeForDraw(): ImageBitmap {
    freezePixels()
    prepareToDraw()
    return this
}

/** [freezeForDraw] without the upload hint, for bitmaps that may only ever be drawn by an export. */
internal expect fun ImageBitmap.freezePixels()

/**
 * Draws [block] into this bitmap, on a canvas that is closed afterwards.
 *
 * An open Skiko canvas holds the pixels of its bitmap, also after the bitmap is closed, until the
 * garbage collector finds it. The collector does not see how big they are, so every exported photo
 * would stay in memory (ADR-0051).
 */
internal fun ImageBitmap.drawInto(
    density: Density = Density(1f),
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    block: DrawScope.() -> Unit,
) {
    val canvas = Canvas(this)
    try {
        CanvasDrawScope().draw(density, layoutDirection, canvas, Size(width.toFloat(), height.toFloat()), block)
    } finally {
        canvas.closeTarget()
    }
}

/**
 * A new bitmap with [block] drawn on it. Its pixels are freed if that fails, because then nobody gets
 * to see the bitmap.
 */
internal fun drawnBitmap(
    width: Int,
    height: Int,
    density: Density = Density(1f),
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    block: DrawScope.() -> Unit,
): ImageBitmap {
    val bitmap = ImageBitmap(width, height, ImageBitmapConfig.Argb8888)
    try {
        drawnBitmapForTests?.invoke(bitmap)
        bitmap.drawInto(density, layoutDirection, block)
    } catch (t: Throwable) {
        bitmap.releasePixels()
        throw t
    }
    return bitmap
}

/** Test seam: sees every bitmap of [drawnBitmap] before it is drawn on, and may throw to make that fail. */
@Volatile
internal var drawnBitmapForTests: ((ImageBitmap) -> Unit)? = null

/**
 * Frees the pixels now instead of at some garbage collection. Only for a bitmap that nobody else has
 * seen: drawing it afterwards fails.
 */
internal expect fun ImageBitmap.releasePixels()

/** Lets go of the bitmap this canvas was opened on. Nothing may be drawn with the canvas afterwards. */
internal expect fun Canvas.closeTarget()

/** The platform bitmap was recycled or closed: it cannot be read or drawn any more. */
internal expect fun ImageBitmap.isReleased(): Boolean

/** Alive, writable, 8888 and sRGB: drawing into it gives the pixels a fresh sRGB copy would get. */
internal expect fun ImageBitmap.isInPlaceTarget(): Boolean

/** The platform bitmap behind this wrapper; hosts may wrap one bitmap anew for every call. */
internal expect fun ImageBitmap.pixelSource(): Any

/** Changes when the pixels of [pixelSource] are written. */
internal expect fun ImageBitmap.pixelGeneration(): Int
