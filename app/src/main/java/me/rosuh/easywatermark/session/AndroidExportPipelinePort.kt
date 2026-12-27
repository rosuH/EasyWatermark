package me.rosuh.easywatermark.session

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.render.WatermarkGeometry
import me.rosuh.easywatermark.render.png.PngEncoder
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.utils.FileUtils.Companion.outPutFolderName
import me.rosuh.easywatermark.utils.bitmap.decodeBitmapFromUri
import me.rosuh.easywatermark.utils.bitmap.decodeSampledBitmapFromResource
import me.rosuh.easywatermark.utils.ktx.toCompressFormat
import me.rosuh.easywatermark.utils.ktx.toMediaRef
import me.rosuh.easywatermark.utils.ktx.toMediaStoreMimeType
import me.rosuh.easywatermark.utils.ktx.toUri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Android [ExportPipelinePort]: decode → commonMain raster ([AndroidCommonRaster]) → MediaStore /
 * Pre-Q file path. Production path (always common; no rollout flag).
 *
 * ADR-0050: when [target] says [ExportTarget.ShareCache] the same render and encode write to
 * app-private cache ([shareCache]) instead, and the result is a FileProvider URI for sharing only.
 *
 * D1: typed [ExportOutcome] with [ExportedMedia] facts.
 * D3: transactional persistence — Q+ pending rows deleted on failure; pre-Q temp+rename so
 * failed writes never leave a scannable final name; success only after publish/rename.
 */
class AndroidExportPipelinePort(
    private val appContext: Context,
    private val contentResolver: ContentResolver = appContext.contentResolver,
    /**
     * Injectable encode / FD open for unit tests (A1/A2). Production uses [PersistenceHooks.Default].
     */
    private val hooks: PersistenceHooks = PersistenceHooks.Default,
    private val fontAccess: AndroidWatermarkFontAccess = AndroidWatermarkFontAccess.shared(appContext),
    /** Read once per photo, as it starts; the host sets it before a run (the export is locked while it runs). */
    private val target: () -> ExportTarget = { ExportTarget.Gallery },
    private val shareCache: ShareCacheStore = ShareCacheStore.inCacheDir(appContext.cacheDir),
    /** The URI a share output is handed out by (FileProvider in production). */
    private val shareUriFor: (File) -> Uri = { file ->
        FileProvider.getUriForFile(appContext, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
    },
) : ExportPipelinePort {

    /**
     * Test/production hooks around the encode/write edge only (not a second persistence stack).
     */
    data class PersistenceHooks(
        val compress: suspend (
            bitmap: Bitmap,
            format: Bitmap.CompressFormat,
            quality: Int,
            out: OutputStream,
        ) -> Boolean = { bitmap, format, quality, out ->
            if (format == Bitmap.CompressFormat.PNG) {
                bitmap.encodePng(out)
                true
            } else {
                bitmap.compress(format, quality, out)
            }
        },
        val openWriteDescriptor: (ContentResolver, Uri) -> ParcelFileDescriptor? = { cr, uri ->
            cr.openFileDescriptor(uri, "w", null)
        },
    ) {
        companion object {
            val Default = PersistenceHooks()
        }
    }

    /** Name stamps of the photos the running batch still has to write; see [maxParallelExports]. */
    private val reservedStamps = ConcurrentHashMap<MediaRef, Long>()

    /** Also hands out the output names, so that they follow the batch order and not the finish order. */
    override fun maxParallelExports(images: List<ImageInfo>): Int {
        reservedStamps.clear()
        images.forEach { reservedStamps[it.uri] = nextNameStamp() }
        return AndroidExportParallelism.forPhotos(appContext, images)
    }

    override suspend fun exportOne(
        imageInfo: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
    ): ExportOutcome {
        val photoTarget = target()
        // Kept outside the switch back: withContext drops its result when a cancel arrived meanwhile,
        // and a photo that is already in the album would be exported again by a retry.
        var outcome: ExportOutcome? = null
        try {
            withContext(Dispatchers.IO) {
                outcome = try {
                    exportOneInternal(imageInfo, config, prefs, photoTarget)
                } catch (_: FileNotFoundException) {
                    ExportOutcome.failure(ExportFailure.SourceDecode())
                } catch (e: OutOfMemoryError) {
                    ExportOutcome.failure(ExportFailure.Io.outOfMemory(e.message))
                }
            }
        } catch (e: CancellationException) {
            return outcome ?: throw e
        }
        return outcome!!
    }

    private suspend fun exportOneInternal(
        imageInfo: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
        photoTarget: ExportTarget,
    ): ExportOutcome {
        val fontFamily: FontFamily? = if (config.markMode == WatermarkMode.Text) {
            when (val resolution = fontAccess.resolve(config.fontRef)) {
                is FontResolution.Success -> resolution.family
                is FontResolution.Failure -> {
                    return ExportOutcome.failure(
                        ExportFailure.Render(message = resolution.reason),
                    )
                }
            }
        } else {
            null
        }
        val rect = decodeBitmapFromUri(contentResolver, imageInfo.uri.toUri())
        if (rect.isFailure()) {
            return ExportOutcome.failure(
                ExportFailure.SourceDecode(message = rect.message),
            )
        }
        val sourceBitmap = rect.data?.bitmap
            ?: return ExportOutcome.failure(
                ExportFailure.SourceDecode(message = "Copy bitmap from uri failed."),
            )

        imageInfo.width = sourceBitmap.width
        imageInfo.height = sourceBitmap.height

        val iconBitmap: Bitmap? = when (config.markMode) {
            WatermarkMode.Image -> {
                val iconBitmapRect = decodeSampledBitmapFromResource(
                    contentResolver,
                    config.iconUri.toUri(),
                    // Never below the size a sticker counts with: on a tiny photo it would come out smaller.
                    imageInfo.width.coerceAtLeast(WatermarkGeometry.ICON_BASE_EDGE_PX),
                    imageInfo.height.coerceAtLeast(WatermarkGeometry.ICON_BASE_EDGE_PX),
                )
                iconBitmapRect.data?.bitmap ?: run {
                    recycleOwnedQuietly(sourceBitmap)
                    return ExportOutcome.failure(
                        ExportFailure.Render(
                            message = "decodeSampledBitmapFromResource == null",
                        ),
                    )
                }
            }
            WatermarkMode.Text -> null
        }
        // H2: source is decode-owned (decodeBitmapFromUri is not BitmapCache-backed), so the watermark
        // goes into it. Icon may be BitmapCache-owned via decodeSampledBitmapFromResource — never recycle.
        val composed = try {
            AndroidCommonRaster.composeForExport(
                context = appContext,
                source = sourceBitmap,
                config = config,
                imageInfo = imageInfo,
                icon = iconBitmap,
                fontFamily = fontFamily,
            )
        } catch (e: Exception) {
            recycleOwnedQuietly(sourceBitmap)
            return ExportOutcome.failure(
                ExportFailure.Render(message = e.message ?: "compose failed"),
            )
        }
        if (composed !== sourceBitmap) recycleOwnedQuietly(sourceBitmap)
        AndroidExportMemoryProbe.onSourceReleasedAfterCompose()

        val outputFormat = prefs.outputFormat
        val compressLevel = prefs.compressLevel
        val stamp = reservedStamps.remove(imageInfo.uri) ?: nextNameStamp()
        val displayName = "ewm_$stamp.${outputFormat.fileExtension}"
        try {
            // JPEG has no alpha: opaque white behind the photo, for every target. PNG keeps alpha as-is.
            if (outputFormat == ImageFormat.JPEG) composed.paintWhiteBehind()
            return when {
                photoTarget == ExportTarget.ShareCache ->
                    persistShareCache(composed, outputFormat, compressLevel, stamp)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    persistQPlus(composed, outputFormat, compressLevel, displayName)
                else -> persistPreQ(composed, outputFormat, compressLevel, displayName)
            }
        } finally {
            // H2: composed export buffer is fully owned by this stack — free after encode/write.
            recycleOwnedQuietly(composed)
            AndroidExportMemoryProbe.onComposedReleasedAfterEncode()
        }
    }

    /** Recycle only when still alive; never throws (export cleanup). */
    private fun recycleOwnedQuietly(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    /**
     * API 29+: insert pending row → write → publish (`IS_PENDING=0`).
     * Any failure/cancel after insert deletes the pending URI (D3).
     */
    private suspend fun persistQPlus(
        encodeBitmap: Bitmap,
        outputFormat: ImageFormat,
        compressLevel: Int,
        displayName: String,
    ): ExportOutcome {
        val imageCollection =
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val imageDetail = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, outputFormat.toMediaStoreMimeType())
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/$outPutFolderName/")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val imageContentUri = contentResolver.insert(imageCollection, imageDetail)
            ?: return ExportOutcome.failure(
                ExportFailure.Persistence(message = "MediaStore insert returned null"),
            )

        var published = false
        try {
            val pfd = hooks.openWriteDescriptor(contentResolver, imageContentUri)
            if (pfd == null) {
                return ExportOutcome.failure(
                    ExportFailure.Persistence(message = "openFileDescriptor returned null"),
                )
            }
            val byteCount = pfd.use { descriptor ->
                val counting = CountingOutputStream(FileOutputStream(descriptor.fileDescriptor))
                val ok = hooks.compress(
                    encodeBitmap,
                    outputFormat.toCompressFormat(),
                    compressLevel,
                    counting,
                )
                if (!ok) {
                    return ExportOutcome.failure(
                        ExportFailure.Encode(message = "Bitmap.compress returned false"),
                    )
                }
                counting.flush()
                counting.count
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            contentResolver.update(imageContentUri, publishValues, null, null)
            published = true
            return ExportOutcome.success(
                ExportedMedia(
                    ref = imageContentUri.toMediaRef(),
                    width = encodeBitmap.width,
                    height = encodeBitmap.height,
                    format = outputFormat,
                    byteCount = byteCount,
                ),
            )
        } catch (e: CancellationException) {
            // D2/D3: rethrow after finally cleanup of pending row.
            throw e
        } catch (e: Exception) {
            return ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "MediaStore write failed"),
            )
        } finally {
            if (!published) {
                runCatching { contentResolver.delete(imageContentUri, null, null) }
            }
        }
    }

    /**
     * API 23–28: write a hidden temp file, then rename to the final display name and scan.
     * Failed encode/write never leaves a scannable final path (D3).
     */
    private suspend fun persistPreQ(
        encodeBitmap: Bitmap,
        outputFormat: ImageFormat,
        compressLevel: Int,
        displayName: String,
    ): ExportOutcome {
        val picturesFile: File =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                ?: return ExportOutcome.failure(
                    ExportFailure.Io(message = "Can't get pictures directory."),
                )
        if (!picturesFile.exists()) {
            picturesFile.mkdir()
        }
        val mediaDir = File(picturesFile, outPutFolderName)
        if (!mediaDir.exists()) {
            mediaDir.mkdirs()
        }

        // Temp name is not a product final; delete on any failure.
        val tempFile = File(mediaDir, ".$displayName.ewm_tmp")
        val outputFile = File(mediaDir, displayName)
        var committed = false
        try {
            if (tempFile.exists()) tempFile.delete()
            if (outputFile.exists()) outputFile.delete()

            val byteCount = tempFile.outputStream().use { fileOutputStream ->
                val counting = CountingOutputStream(fileOutputStream)
                val ok = hooks.compress(
                    encodeBitmap,
                    outputFormat.toCompressFormat(),
                    compressLevel,
                    counting,
                )
                if (!ok) {
                    return ExportOutcome.failure(
                        ExportFailure.Encode(message = "Bitmap.compress returned false"),
                    )
                }
                counting.flush()
                counting.count
            }

            // Atomic enough for same-directory rename on local filesystem.
            if (!tempFile.renameTo(outputFile)) {
                // Fallback: copy then delete temp.
                tempFile.inputStream().use { input ->
                    outputFile.outputStream().use { output -> input.copyTo(output) }
                }
                tempFile.delete()
            }
            if (!outputFile.exists() || outputFile.length() <= 0L) {
                return ExportOutcome.failure(
                    ExportFailure.Persistence(message = "rename/publish did not produce final file"),
                )
            }

            // File is already committed on disk; FileProvider may reject some Robolectric /
            // external-storage layouts — fall back to file URI so success still matches the file.
            val outputUri = try {
                FileProvider.getUriForFile(
                    appContext,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    outputFile,
                )
            } catch (_: IllegalArgumentException) {
                Uri.fromFile(outputFile)
            }
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(outputFile.absolutePath),
                arrayOf(outputFormat.toMediaStoreMimeType()),
                null,
            )
            committed = true
            return ExportOutcome.success(
                ExportedMedia(
                    ref = outputUri.toMediaRef(),
                    width = encodeBitmap.width,
                    height = encodeBitmap.height,
                    format = outputFormat,
                    byteCount = byteCount,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "pre-Q write failed"),
            )
        } finally {
            if (!committed) {
                runCatching { if (tempFile.exists()) tempFile.delete() }
                // Never leave a half-written final name from a failed attempt.
                runCatching {
                    if (outputFile.exists() && outputFile.length() == 0L) outputFile.delete()
                }
            } else {
                runCatching { if (tempFile.exists()) tempFile.delete() }
            }
        }
    }

    /**
     * ADR-0050 share without saving: encode into a reserved file of [shareCache] (app-private, never
     * scanned) and return its FileProvider URI. Same encoder as the gallery paths, so the output has
     * no EXIF either. Any failure deletes the file: a part-written output is never handed out.
     */
    private suspend fun persistShareCache(
        encodeBitmap: Bitmap,
        outputFormat: ImageFormat,
        compressLevel: Int,
        stamp: Long,
    ): ExportOutcome {
        val file = try {
            shareCache.newFile(outputFormat.fileExtension, stamp)
        } catch (e: Exception) {
            return ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "share cache unavailable"),
            )
        }
        var committed = false
        try {
            val byteCount = file.outputStream().use { stream ->
                val counting = CountingOutputStream(stream)
                val ok = hooks.compress(
                    encodeBitmap,
                    outputFormat.toCompressFormat(),
                    compressLevel,
                    counting,
                )
                if (!ok) {
                    return ExportOutcome.failure(
                        ExportFailure.Encode(message = "Bitmap.compress returned false"),
                    )
                }
                counting.flush()
                counting.count
            }
            if (byteCount <= 0L) {
                return ExportOutcome.failure(
                    ExportFailure.Persistence(message = "share output is empty"),
                )
            }
            val uri = shareUriFor(file)
            committed = true
            return ExportOutcome.success(
                ExportedMedia(
                    ref = uri.toMediaRef(),
                    width = encodeBitmap.width,
                    height = encodeBitmap.height,
                    format = outputFormat,
                    byteCount = byteCount,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "share cache write failed"),
            )
        } finally {
            if (!committed) runCatching { file.delete() }
        }
    }

    /**
     * Counts bytes (D1 ExportedMedia.byteCount) on their way through a buffer to [file]: the platform
     * encoders write a few KB at a time. [flush] before the file counts as written.
     */
    private class CountingOutputStream(file: OutputStream) : OutputStream() {
        private val delegate = BufferedOutputStream(file, WRITE_BUFFER_BYTES)

        var count: Long = 0
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            count += len.toLong()
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()
    }

    private companion object {
        const val WRITE_BUFFER_BYTES = 256 * 1024

        val lastNameStamp = AtomicLong()

        /** The current time in ms, moved on when that name is taken: pre-Q would overwrite the file. */
        fun nextNameStamp(): Long {
            while (true) {
                val last = lastNameStamp.get()
                val next = maxOf(System.currentTimeMillis(), last + 1)
                if (lastNameStamp.compareAndSet(last, next)) return next
            }
        }
    }
}

/**
 * JPEG cannot retain alpha: transparent pixels must decode near-white, never black. In place, and
 * nothing to do for an opaque photo.
 */
internal fun Bitmap.paintWhiteBehind() {
    if (hasAlpha()) Canvas(this).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
}

internal suspend fun Bitmap.encodePng(out: OutputStream) = PngEncoder.encode(
    width = width,
    height = height,
    rows = { firstRow, rowCount, pixels, offset ->
        getPixels(pixels, offset, width, 0, firstRow, width, rowCount)
    },
    sink = { bytes, offset, length -> out.write(bytes, offset, length) },
    knownOpaque = !hasAlpha(),
)
