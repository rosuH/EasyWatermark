package me.rosuh.easywatermark.ui.image

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MAX_THUMB_BITMAP_BYTES: Long = 64L * 1024L * 1024L

/**
 * Android product UI Fetcher: MediaStore system thumbnail first, subsampled content decode fallback.
 * Never opens bare full content via Coil's default ContentUriFetcher (ADR-0028 / Q4=A).
 *
 * `loadThumbnail(Size(n, n))` fits the whole image into a square. Extreme aspects
 * collapse the short edge; those slivers are discarded and re-decoded so Crop cells
 * keep a usable short edge ([ProductThumbFit]).
 *
 * Below API 29 neither `Thumbnails.getThumbnail` (MINI_KIND) nor a plain `BitmapFactory`
 * decode applies EXIF orientation, so those bitmaps are turned upright by the MediaStore
 * `ORIENTATION` column (filled from EXIF by the scanner). API 29+ `loadThumbnail` is
 * already upright and is left untouched.
 *
 * Lives in :shared androidMain — does not call :app BitmapUtils (module boundary).
 */
class ProductThumbFetcher(
    private val context: Context,
    private val data: ProductThumb,
) : Fetcher {

    // Runs on the loader's fetcherCoroutineContext, which is a parallelism-bounded view of
    // Dispatchers.IO — do not re-dispatch to plain IO here or the bound is bypassed.
    override suspend fun fetch(): FetchResult? {
        if (data.ref.isEmpty()) return null
        val uri = Uri.parse(data.ref.value)
        val size = data.maxEdgePx.coerceIn(64, 512)
        val bitmap = loadThumbBitmap(context, uri, size) ?: return null
        // isSampled=false: ProductThumb maxEdge is the product-final UI size, not an
        // intermediate sample. Coil request is size(maxEdge)+FILL+INEXACT; sampled
        // cache entries fail size validation and never memory-hit → blank flash on
        // LazyRow recycle (filmstrip scroll away/back).
        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = false,
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Fetcher.Factory<ProductThumb> {
        override fun create(
            data: ProductThumb,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = ProductThumbFetcher(options.context, data)
    }
}

private fun loadThumbBitmap(context: Context, uri: Uri, sizePx: Int): Bitmap? {
    // Only set below API 29; 0 keeps the API 29+ result exactly as before.
    var preQRotation = 0
    if (Build.VERSION.SDK_INT >= 29) {
        try {
            val thumb = context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            if (!thumb.isRecycled) {
                if (ProductThumbFit.isUsableSquareThumb(thumb.width, thumb.height, sizePx)) {
                    return clampThumbBitmapForCanvas(thumb)
                }
                thumb.recycle()
            }
        } catch (_: Exception) {
            // fall through
        }
    } else {
        preQRotation = ProductThumbFit.uprightRotationDegrees(mediaStoreOrientation(context, uri))
        try {
            @Suppress("DEPRECATION")
            val id = ContentUris.parseId(uri)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            @Suppress("DEPRECATION")
            val thumb = MediaStore.Images.Thumbnails.getThumbnail(
                context.contentResolver,
                id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                opts,
            )
            if (thumb != null && !thumb.isRecycled) {
                if (ProductThumbFit.isUsableSquareThumb(thumb.width, thumb.height, sizePx)) {
                    return rotateThumbBitmap(clampThumbBitmapForCanvas(thumb), preQRotation)
                }
                thumb.recycle()
            }
        } catch (_: Exception) {
            // fall through
        }
    }
    // Subsampled full decode for app-private / non-MediaStore refs (last chance).
    return try {
        var outW = 0
        var outH = 0
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(stream, null, bounds)
            outW = bounds.outWidth
            outH = bounds.outHeight
        }
        val sample = ProductThumbFit.inSampleSizeForCrop(outW, outH, sizePx)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeStream(stream, null, opts)
                ?.let(::clampThumbBitmapForCanvas)
                ?.let { rotateThumbBitmap(it, preQRotation) }
        }
    } catch (_: Exception) {
        null
    }
}

/** MediaStore `ORIENTATION` degrees for a MediaStore ref; null for other refs or on failure. */
private fun mediaStoreOrientation(context: Context, uri: Uri): Int? = try {
    @Suppress("DEPRECATION")
    context.contentResolver.query(
        uri,
        arrayOf(MediaStore.Images.ImageColumns.ORIENTATION),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else null
    }
} catch (_: Exception) {
    null
}

private fun rotateThumbBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees == 0 || bitmap.isRecycled) return bitmap
    val rotated = try {
        Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            Matrix().apply { setRotate(degrees.toFloat()) },
            false,
        )
    } catch (_: Throwable) {
        return bitmap
    }
    if (rotated !== bitmap && !bitmap.isRecycled) bitmap.recycle()
    return rotated
}

private fun clampThumbBitmapForCanvas(bitmap: Bitmap): Bitmap {
    if (bitmap.isRecycled) return bitmap
    val maxEdge = ProductThumbFit.MAX_THUMB_LONG_EDGE_PX
    if (bitmap.width <= maxEdge &&
        bitmap.height <= maxEdge &&
        bitmap.allocationByteCount.toLong() <= MAX_THUMB_BITMAP_BYTES
    ) {
        return bitmap
    }
    val targetConfig = if (bitmap.config == Bitmap.Config.RGB_565 && !bitmap.hasAlpha()) {
        Bitmap.Config.RGB_565
    } else {
        Bitmap.Config.ARGB_8888
    }
    val bpp = if (targetConfig == Bitmap.Config.RGB_565) 2L else 4L
    val edgeScale = maxEdge.toDouble() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1).toDouble()
    val byteScale = sqrt(
        MAX_THUMB_BITMAP_BYTES.toDouble() /
            (bitmap.width.toLong() * bitmap.height.toLong() * bpp).coerceAtLeast(1L).toDouble(),
    )
    val scale = minOf(1.0, edgeScale, byteScale)
    var targetW = (bitmap.width * scale).roundToInt().coerceIn(1, maxEdge)
    var targetH = (bitmap.height * scale).roundToInt().coerceIn(1, maxEdge)
    if (targetW.toLong() * targetH.toLong() * bpp > MAX_THUMB_BITMAP_BYTES) {
        val ratio = sqrt(MAX_THUMB_BITMAP_BYTES.toDouble() / (targetW.toLong() * targetH.toLong() * bpp).toDouble())
        targetW = (targetW * ratio).toInt().coerceIn(1, maxEdge)
        targetH = (targetH * ratio).toInt().coerceIn(1, maxEdge)
    }
    val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return bitmap
    } else {
        bitmap
    }
    val scaled = Bitmap.createBitmap(targetW, targetH, targetConfig)
    try {
        Canvas(scaled).drawBitmap(
            source,
            null,
            Rect(0, 0, targetW, targetH),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
    } catch (t: Throwable) {
        if (!scaled.isRecycled) scaled.recycle()
        if (source !== bitmap && !source.isRecycled) source.recycle()
        throw t
    }
    if (source !== bitmap && !source.isRecycled) {
        source.recycle()
    }
    if (scaled !== bitmap && !bitmap.isRecycled) {
        bitmap.recycle()
    }
    return scaled
}
