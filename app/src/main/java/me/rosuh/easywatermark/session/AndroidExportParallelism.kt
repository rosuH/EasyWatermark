package me.rosuh.easywatermark.session

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.utils.bitmap.getAvailableMemory

/** How many photos of a batch export are held in memory at once: bounded by cores, free memory and photo size. */
internal object AndroidExportParallelism {
    /** Every export decodes and encodes on one thread, and the UI and the PNG workers need cores too. */
    private const val MAX_PHOTOS = 4

    /** The decoded photo, plus its upright copy (EXIF) or its sRGB copy (wide gamut). */
    private const val FRAMES_PER_PHOTO = 2

    /**
     * The watermark cell and, while an image cell is drawn, the scaled sticker: 16 MiB each at most.
     * The PNG bands and write buffers come later and fit in what the sticker leaves.
     */
    private const val FIXED_BYTES = 2L * 16 * 1024 * 1024

    /** Enough for four 12 MP photos; more would push other apps out to finish little sooner. */
    private const val MAX_TOTAL_BYTES = 512L * 1024 * 1024

    /** Size assumed for a photo whose bounds could not be read. */
    private const val UNKNOWN_PIXELS = 50_000_000L

    fun forPhotos(context: Context, images: List<ImageInfo>): Int {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 1
        val memory = getAvailableMemory(context)
        return photosAtOnce(
            sdkInt = Build.VERSION.SDK_INT,
            cores = Runtime.getRuntime().availableProcessors(),
            // Below the threshold the system starts to kill processes.
            freeBytes = if (memory.lowMemory || activityManager.isLowRamDevice) 0L else memory.availMem - memory.threshold,
            largestPhotoPixels = images.maxOfOrNull {
                if (it.width <= 1 || it.height <= 1) UNKNOWN_PIXELS else it.width.toLong() * it.height
            } ?: return 1,
        )
    }

    fun photosAtOnce(sdkInt: Int, cores: Int, freeBytes: Long, largestPhotoPixels: Long): Int {
        // Bitmap pixels live on the Java heap there, which is far smaller than the free memory.
        if (sdkInt < Build.VERSION_CODES.O) return 1
        val perPhoto = largestPhotoPixels * 4 * FRAMES_PER_PHOTO + FIXED_BYTES
        val byMemory = minOf(freeBytes / 2, MAX_TOTAL_BYTES) / perPhoto
        return byMemory.coerceIn(1L, minOf(MAX_PHOTOS, cores / 2).coerceAtLeast(1).toLong()).toInt()
    }
}
