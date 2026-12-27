package me.rosuh.easywatermark.utils.bitmap

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Matrix.ScaleToFit
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.widget.ImageView
import android.widget.ImageView.ScaleType
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.Result
import java.io.Closeable
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.lang.ref.SoftReference
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val TAG = "BitmapUtils"
internal const val MAX_CANVAS_SAFE_BITMAP_BYTES: Long = 64L * 1024L * 1024L
internal const val MAX_CANVAS_SAFE_EDGE_PX: Int = 4096

private data class ExifTransform(val orientation: Int) {
    val swapsDimensions: Boolean get() = orientation in 5..8

    fun matrixOrNull(): Matrix? {
        return Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    setRotate(180f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    setRotate(-90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
                else -> return null
            }
        }
    }
}

/**
 * The encoded image behind [uri]. A provider that hands out a seekable file is opened once and rewound
 * between EXIF, bounds and pixels. A pipe, or an image inside a larger file, is opened again for each.
 */
private class EncodedImage(
    private val resolver: ContentResolver,
    private val uri: Uri,
) : Closeable {
    private val opened: AssetFileDescriptor? = try {
        resolver.openAssetFileDescriptor(uri, "r")
    } catch (denied: SecurityException) {
        throw denied
    } catch (_: Exception) {
        // The first read() reports it.
        null
    }

    /** Null for a pipe. Never closed: the descriptor belongs to [opened]. */
    private val file: FileInputStream? = opened
        ?.takeIf { it.startOffset == 0L }
        ?.let { FileInputStream(it.fileDescriptor) }
        ?.takeIf { it.rewind() }

    private var openedIsUnread = file == null

    /** Runs [block] on the image from its first byte; null when the provider has no stream. */
    fun <T> read(block: (InputStream) -> T): T? {
        if (file != null) {
            file.rewind()
            return block(file)
        }
        val stream = if (opened != null && openedIsUnread) {
            openedIsUnread = false
            opened.createInputStream()
        } else {
            resolver.openInputStream(uri)
        }
        return stream?.use(block)
    }

    fun decode(options: BitmapFactory.Options): Bitmap? = read { input ->
        if (input === file) {
            BitmapFactory.decodeFileDescriptor(file.fd, null, options)
        } else {
            BitmapFactory.decodeStream(input, null, options)
        }
    }

    override fun close() {
        opened?.close()
    }

    private fun FileInputStream.rewind(): Boolean = try {
        channel.position(0L)
        true
    } catch (_: IOException) {
        false
    }
}

private fun EncodedImage.decodeUpright(
    transform: ExifTransform,
    options: BitmapFactory.Options,
): Result<BitmapCache.BitmapValue> {
    val bitmap = decode(options)
        ?: return Result.failure(null, "-1", "Generate Bitmap failed.")
    val inSampleSize = options.inSampleSize.coerceAtLeast(1)
    val matrix = transform.matrixOrNull()
        ?: return Result.success(BitmapCache.BitmapValue(bitmap, inSampleSize))

    val uprightBitmap = try {
        Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            false
        )
    } catch (failure: Throwable) {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
        throw failure
    }
    if (uprightBitmap != bitmap && !bitmap.isRecycled) {
        bitmap.recycle()
    }
    return Result.success(BitmapCache.BitmapValue(uprightBitmap, inSampleSize))
}

/** Read EXIF once per decode operation; MediaStore degrees are only a missing-EXIF fallback. */
private fun EncodedImage.readExifTransform(
    resolver: ContentResolver,
    uri: Uri
): ExifTransform {
    val tagOrientation = runCatching {
        read { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        }
    }.getOrNull()
    if (tagOrientation != null && tagOrientation in 1..8) {
        return ExifTransform(tagOrientation)
    }

    val mediaStoreDegrees = try {
        resolver.query(
            uri,
            arrayOf(MediaStore.Images.ImageColumns.ORIENTATION),
            null,
            null,
            null,
        )?.use { cursor: Cursor ->
            if (cursor.count == 1 && cursor.moveToFirst()) cursor.getInt(0) else null
        }
    } catch (_: Exception) {
        null
    }
    val fallbackOrientation = when (mediaStoreDegrees) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }
    return ExifTransform(fallbackOrientation)
}

/**
 * Full-size upright decode for export. The bitmap is mutable and the caller's own, so the watermark can
 * be drawn into it; it keeps the colour space of the file.
 */
suspend fun decodeBitmapFromUri(
    resolver: ContentResolver,
    uri: Uri
): Result<BitmapCache.BitmapValue> =
    withContext(Dispatchers.IO) {
        EncodedImage(resolver, uri).use { image ->
            image.decodeUpright(
                transform = image.readExifTransform(resolver, uri),
                options = BitmapFactory.Options().apply { inMutable = true },
            )
        }
    }

private val sampledDecodeMutex = Mutex()

/** Upright size of the image that [decodeSampledBitmapFromResource] read last. */
private var sampledSource: Triple<Uri, Int, Int>? = null

/**
 * Sampled decode through [BitmapCache]. Requests that lead to the same sample size share one bitmap,
 * and concurrent ones (a batch export asks for its icon once per photo) wait for one decode.
 */
suspend fun decodeSampledBitmapFromResource(
    resolver: ContentResolver,
    uri: Uri,
    reqWidth: Int,
    reqHeight: Int
): Result<BitmapCache.BitmapValue> = withContext(Dispatchers.IO) {
    sampledDecodeMutex.withLock {
        sampledSource?.let { (source, width, height) ->
            if (source != uri) return@let
            BitmapCache.getFromCache(sampledKey(uri, width, height, reqWidth, reqHeight))
                ?.let { return@withLock Result.success(data = it) }
        }

        val decodeResult = decodeSampledBitmapFromResourceSync(
            resolver,
            uri,
            reqWidth,
            reqHeight,
            onUprightSize = { width, height -> sampledSource = Triple(uri, width, height) },
        )
        val decoded = decodeResult.data
        val source = sampledSource
        if (decoded == null || source == null) {
            return@withLock Result.failure(null, decodeResult.code, decodeResult.message)
        }
        BitmapCache.addToCache(sampledKey(uri, source.second, source.third, reqWidth, reqHeight), decoded)
        Result.success(data = decoded)
    }
}

private fun sampledKey(uri: Uri, width: Int, height: Int, reqWidth: Int, reqHeight: Int): BitmapCache.BitmapInfo {
    val inSampleSize = calculateInSampleSize(width, height, reqWidth, reqHeight)
    return BitmapCache.BitmapInfo(uri, width / inSampleSize, height / inSampleSize)
}

/**
 * The size the photo has once decoded, from its header only: the EXIF rotation the decode bakes in is
 * applied to the encoded bounds. Returns (-1, -1) if the stream cannot be read.
 */
fun probeUprightSize(resolver: ContentResolver, uri: Uri): Pair<Int, Int> {
    return try {
        EncodedImage(resolver, uri).use { image ->
            val transform = image.readExifTransform(resolver, uri)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            image.decode(options)
            when {
                options.outWidth <= 0 || options.outHeight <= 0 -> -1 to -1
                transform.swapsDimensions -> options.outHeight to options.outWidth
                else -> options.outWidth to options.outHeight
            }
        }
    } catch (_: Exception) {
        -1 to -1
    }
}

/**
 * Editor-preview Source decode. Bypasses [BitmapCache] so the preview working set is
 * the single owner of the focus frame. Never recycle the result.
 */
fun decodePreviewSourceBypassingCache(
    resolver: ContentResolver,
    uri: Uri,
    reqWidth: Int,
    reqHeight: Int,
): Result<BitmapCache.BitmapValue> {
    me.rosuh.easywatermark.render.PreviewSourceReuseProbe.recordSourceDecode()
    me.rosuh.easywatermark.render.PreviewSourceReuseProbe.recordContentResolverOpen()
    val result = decodeSampledBitmapFromResourceSync(resolver, uri, reqWidth, reqHeight)
    val value = result.data
    if (!result.isSuccess() || value == null) {
        return result
    }
    val clamped = clampBitmapForCanvas(value.bitmap)
    // Upload on the decode thread, not in the first frame that draws it.
    clamped.prepareToDraw()
    return if (clamped === value.bitmap) {
        result
    } else {
        Result.success(BitmapCache.BitmapValue(clamped, value.inSample))
    }
}

internal fun clampBitmapForCanvas(
    bitmap: Bitmap,
    maxEdgePx: Int = MAX_CANVAS_SAFE_EDGE_PX,
    maxBytes: Long = MAX_CANVAS_SAFE_BITMAP_BYTES,
): Bitmap {
    if (bitmap.isRecycled) return bitmap
    val safeMaxEdge = maxEdgePx.coerceAtLeast(1)
    val safeMaxBytes = maxBytes.coerceAtLeast(4L)
    if (bitmap.width <= safeMaxEdge &&
        bitmap.height <= safeMaxEdge &&
        bitmap.allocationByteCount.toLong() <= safeMaxBytes
    ) {
        return bitmap
    }
    val edgeScale = safeMaxEdge.toDouble() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1).toDouble()
    val byteScale = sqrt(
        safeMaxBytes.toDouble() / (bitmap.width.toLong() * bitmap.height.toLong() * 4L).coerceAtLeast(1L).toDouble(),
    )
    val scale = minOf(1.0, edgeScale, byteScale)
    var targetW = (bitmap.width * scale).roundToInt().coerceIn(1, safeMaxEdge)
    var targetH = (bitmap.height * scale).roundToInt().coerceIn(1, safeMaxEdge)
    if (targetW.toLong() * targetH.toLong() * 4L > safeMaxBytes) {
        val ratio = sqrt(safeMaxBytes.toDouble() / (targetW.toLong() * targetH.toLong() * 4L).toDouble())
        targetW = (targetW * ratio).toInt().coerceIn(1, safeMaxEdge)
        targetH = (targetH * ratio).toInt().coerceIn(1, safeMaxEdge)
    }
    val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return bitmap
    } else {
        bitmap
    }
    val scaled = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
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

fun decodeSampledBitmapFromResourceSync(
    resolver: ContentResolver,
    uri: Uri,
    reqWidth: Int,
    reqHeight: Int,
    onUprightSize: (width: Int, height: Int) -> Unit = { _, _ -> },
): Result<BitmapCache.BitmapValue> {
    try {
        EncodedImage(resolver, uri).use { image ->
            return image.decodeSampled(resolver, uri, reqWidth, reqHeight, onUprightSize)
        }
    } catch (fne: FileNotFoundException) {
        return Result.failure(null, "-1", fne.message)
    } catch (se: SecurityException) {
        throw se
    } catch (e: Exception) {
        Log.i("BitmapUtils", "Decoding sampled bitmap from resource failed", e)
        return Result.failure(null, "-1", e.message)
    } catch (oom: OutOfMemoryError) {
        Log.i("BitmapUtils", "Decoding sampled bitmap from resource throw oom")
        return Result.failure(
            null,
            "-1",
            "Decoding sampled bitmap from resource throw oom"
        )
    }
}

private fun EncodedImage.decodeSampled(
    resolver: ContentResolver,
    uri: Uri,
    reqWidth: Int,
    reqHeight: Int,
    onUprightSize: (width: Int, height: Int) -> Unit,
): Result<BitmapCache.BitmapValue> {
    val transform = readExifTransform(resolver, uri)
    val options = BitmapFactory.Options()
    options.inJustDecodeBounds = true
    // 1. decode bounds only
    decode(options)
    // 2. Calculate inSampleSize
    val (oHeight: Int, oWidth: Int) = if (transform.swapsDimensions) {
        options.run { outWidth to outHeight }
    } else {
        options.run { outHeight to outWidth }
    }
    onUprightSize(oWidth, oHeight)
    options.inSampleSize = calculateInSampleSize(oWidth, oHeight, reqWidth, reqHeight)
    Log.i(TAG, "reqW x reqH = $reqWidth x $reqHeight, outWidth x outHeight = $oWidth x $oHeight, inSampleSize = ${options.inSampleSize}")
    // 3. Decode bitmap with inSampleSize set
    options.inJustDecodeBounds = false
    return decodeUpright(transform, options)
}

fun calculateInSampleSize(
    width: Int,
    height: Int,
    reqWidth: Int,
    reqHeight: Int
): Int {
    require(reqWidth > 0 && reqHeight > 0) { "Requested bitmap dimensions must be positive" }
    // Raw height and width of image
    Log.i(
        "generateImage", "w = $width, h = $height, reqW = $reqWidth, reqH = $reqHeight"
    )
    var inSampleSize = 1

    val halfHeight = height / 2
    val halfWidth = width / 2
    // FIT_CENTER needs either dimension to cover the pane, not both. Keeping the
    // short edge for a panorama can leave a full-size bitmap on the UI Canvas.
    while ((halfHeight / inSampleSize >= reqHeight || halfWidth / inSampleSize >= reqWidth) &&
        inSampleSize < (1 shl 30)
    ) {
        inSampleSize *= 2
    }

    if (width > 0 && height > 0) {
        while (inSampleSize < (1 shl 30)) {
            val sampledW = width / inSampleSize
            val sampledH = height / inSampleSize
            val exceedsCanvasBounds = sampledW > MAX_CANVAS_SAFE_EDGE_PX ||
                sampledH > MAX_CANVAS_SAFE_EDGE_PX ||
                sampledW.toLong() * sampledH.toLong() * 4L > MAX_CANVAS_SAFE_BITMAP_BYTES
            if (!exceedsCanvasBounds) {
                break
            }
            inSampleSize *= 2
        }
    }

    return inSampleSize
}

/**
 * The most bytes that [decodePreviewSourceBypassingCache] can return for a [width] x [height] photo, by
 * its upright size ([probeUprightSize]): the decode picks its sample size from the same one. While the
 * size is not known (a side of 1 or less) it is the largest frame that [calculateInSampleSize] leaves
 * for the pane.
 */
internal fun maxSampledFrameBytes(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Long {
    val bytes = if (width <= 1 || height <= 1) {
        2L * reqWidth * 2L * reqHeight * 4L
    } else {
        val sample = calculateInSampleSize(width, height, reqWidth, reqHeight)
        // Decoders round a partial pixel up.
        ((width + sample - 1L) / sample) * ((height + sample - 1L) / sample) * 4L
    }
    return minOf(bytes, MAX_CANVAS_SAFE_BITMAP_BYTES)
}

// Get a MemoryInfo object for the device's current memory status.
fun getAvailableMemory(context: Context): ActivityManager.MemoryInfo {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    return ActivityManager.MemoryInfo().also { memoryInfo ->
        activityManager.getMemoryInfo(memoryInfo)
    }
}

/**
 * The memory that decoded photos can fill: the device's, or below API 26 the Java heap, where bitmap
 * pixels still lived.
 */
fun bitmapMemoryBytes(context: Context): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        getAvailableMemory(context).totalMem
    } else {
        Runtime.getRuntime().maxMemory()
    }

fun addInBitmapOptions(
    options: BitmapFactory.Options,
    reusableBitmaps: HashSet<SoftReference<Bitmap>>
) {
    options.inMutable = true
    getBitmapFromReusableSet(options, reusableBitmaps)?.also { inBitmap ->
        options.inBitmap = inBitmap
    }
}

fun getBitmapFromReusableSet(
    options: BitmapFactory.Options,
    reusableBitmaps: HashSet<SoftReference<Bitmap>>
): Bitmap? {
    synchronized(reusableBitmaps) {
        val iterator = reusableBitmaps.iterator()
        while (iterator.hasNext()) {
            iterator.next().get()?.let { item ->
                when {
                    !item.isMutable -> {
                        iterator.remove()
                    }
                    canUseForInBitmap(item, options) -> {
                        iterator.remove()
                        return item
                    }
                }
            }
        }
        return null
    }
}

/**
 * Only the size equals or larger target options can be reused.
 * @author hi@rosuh.me
 * @date 2021/8/16
 */
private fun canUseForInBitmap(
    candidate: Bitmap,
    targetOptions: BitmapFactory.Options
): Boolean {
    val width = targetOptions.outWidth / targetOptions.inSampleSize
    val height = targetOptions.outHeight / targetOptions.inSampleSize
    val byteCount = width * height * getBytesInPixel(candidate.config ?: Bitmap.Config.ARGB_8888)
    return byteCount <= candidate.allocationByteCount
}

private fun getBytesInPixel(config: Bitmap.Config): Int {
    return when (config) {
        Bitmap.Config.ALPHA_8 -> 1
        Bitmap.Config.RGB_565, Bitmap.Config.ARGB_4444 -> 2
        Bitmap.Config.ARGB_8888 -> 4
        else -> 1
    }
}



fun scaleTypeToScaleToFit(st: ScaleType): ScaleToFit {
    // ScaleToFit enum to their corresponding Matrix.ScaleToFit values
    return sS2FArray[st.toNativeInt() - 1]
}

private val sS2FArray = arrayOf(
    ScaleToFit.FILL,
    ScaleToFit.START,
    ScaleToFit.CENTER,
    ScaleToFit.END
)

fun ScaleType.toNativeInt(): Int {
    return when (this) {
        ScaleType.MATRIX -> 0
        ScaleType.FIT_XY -> 1
        ScaleType.FIT_START -> 2
        ScaleType.FIT_CENTER -> 3
        ScaleType.FIT_END -> 4
        ScaleType.CENTER -> 5
        ScaleType.CENTER_CROP -> 6
        ScaleType.CENTER_INSIDE -> 7
    }
}
