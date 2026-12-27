@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.render

import kotlinx.cinterop.cValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap as SkiaBitmap
import platform.CoreGraphics.CGSize
import platform.Foundation.NSNumber
import platform.Photos.PHAsset
import platform.Photos.PHCachingImageManager
import platform.Photos.PHImageContentModeAspectFit
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsDeliveryModeOpportunistic
import platform.Photos.PHImageRequestOptionsResizeModeFast
import platform.Photos.PHImageResultIsDegradedKey
import platform.UIKit.UIImage
import kotlin.concurrent.AtomicInt
import kotlin.coroutines.resume
import kotlin.time.TimeSource

/**
 * One PhotoKit frame, still PhotoKit's own image: most are degraded previews nobody shows, so only
 * the one that is wanted is converted. Never written to SourcePlaceholder / Watermarked caches (P2).
 */
internal class PhotoKitFrame(
    private val image: UIImage,
    val degraded: Boolean,
) {
    /** A full-frame draw: call it off the main thread. */
    fun toBitmap(): SkiaBitmap =
        IosCgImageBridge.toSkiaBitmap(image.CGImage ?: error("IosPhotoKitImageSource: frame without a CGImage"))
}

internal data class PhotoKitRequestTiming(
    val frame: PhotoKitFrame? = null,
    val degradedMs: Long? = null,
    val finalMs: Long? = null,
    val timedOut: Boolean = false,
    val missed: Boolean = false,
)

/**
 * Library-derivative producer (ADR-0029 P2). Offline only.
 *
 * Production editor does not call this. Bench (`-ewmPhotoKitFastPath`) may.
 */
internal object IosPhotoKitImageSource {
    /** The one manager of requests and of the neighbor window: it serves only what it cached itself. */
    internal val manager by lazy { PHCachingImageManager() }

    fun resolveAsset(localIdentifier: String): PHAsset? {
        if (localIdentifier.isBlank()) return null
        val result = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(localIdentifier), null)
        if (result.count() == 0uL) return null
        return result.firstObject() as? PHAsset
    }

    /** @param isWanted asked again when the frame has come, before it is converted. */
    suspend fun requestBitmap(
        asset: PHAsset,
        targetPx: Int,
        deadlineMs: Long,
        isWanted: () -> Boolean = { true },
    ): SkiaBitmap? {
        val timing = requestTimed(asset, targetPx, deadlineMs)
        val frame = timing.frame.takeIf { !timing.timedOut && !timing.missed && isWanted() } ?: return null
        return withContext(Dispatchers.Default) { frame.toBitmap() }
    }

    suspend fun requestTimed(
        asset: PHAsset,
        targetPx: Int,
        deadlineMs: Long,
    ): PhotoKitRequestTiming {
        if (deadlineMs <= 0L) {
            return PhotoKitRequestTiming(timedOut = true)
        }
        val options = previewRequestOptions()
        val targetSize = previewTargetSize(targetPx)
        return awaitImageRequest(deadlineMs) { onFrame, onMiss, onCancelable ->
            val requestId = manager.requestImageForAsset(
                asset = asset,
                targetSize = targetSize,
                contentMode = PHImageContentModeAspectFit,
                options = options,
            ) { image, info ->
                if (image?.CGImage == null) {
                    onMiss()
                    return@requestImageForAsset
                }
                onFrame(PhotoKitFrame(image = image, degraded = infoIsDegraded(info)))
            }
            onCancelable(requestId) { id -> manager.cancelImageRequest(id) }
        }
    }

    /**
     * Timeout wrapper shared with tests. [start] must call [onCancelable] with the
     * native request id and a cancel function.
     */
    internal suspend fun awaitImageRequest(
        deadlineMs: Long,
        start: (
            onFrame: (PhotoKitFrame) -> Unit,
            onMiss: () -> Unit,
            onCancelable: (requestId: Int, cancel: (Int) -> Unit) -> Unit,
        ) -> Unit,
    ): PhotoKitRequestTiming = coroutineScope {
        if (deadlineMs <= 0L) return@coroutineScope PhotoKitRequestTiming(timedOut = true)
        val mark = TimeSource.Monotonic.markNow()
        suspendCancellableCoroutine { cont ->
            val done = AtomicInt(0)
            val requestId = AtomicInt(0)
            var cancelFn: ((Int) -> Unit)? = null
            var lastDegradedMs: Long? = null
            fun complete(value: PhotoKitRequestTiming) {
                if (!done.compareAndSet(0, 1)) return
                if (cont.isActive) cont.resume(value)
            }
            val timeoutJob = launch {
                delay(deadlineMs)
                cancelFn?.invoke(requestId.value)
                complete(
                    PhotoKitRequestTiming(
                        timedOut = true,
                        degradedMs = lastDegradedMs,
                    ),
                )
            }
            start(
                { frame ->
                    val elapsed = mark.elapsedNow().inWholeMilliseconds
                    if (frame.degraded) {
                        lastDegradedMs = lastDegradedMs ?: elapsed
                    } else {
                        timeoutJob.cancel()
                        complete(
                            PhotoKitRequestTiming(
                                frame = frame,
                                degradedMs = lastDegradedMs,
                                finalMs = elapsed,
                            ),
                        )
                    }
                },
                {
                    timeoutJob.cancel()
                    complete(PhotoKitRequestTiming(missed = true, degradedMs = lastDegradedMs))
                },
                { id, cancel ->
                    requestId.value = id
                    cancelFn = cancel
                },
            )
            cont.invokeOnCancellation {
                timeoutJob.cancel()
                cancelFn?.invoke(requestId.value)
            }
        }
    }

    /** Shared with [IosPhotoKitNeighborCache] so daemon prefetch matches P3 first paint. */
    internal fun previewRequestOptions(): PHImageRequestOptions {
        val options = PHImageRequestOptions()
        options.deliveryMode = PHImageRequestOptionsDeliveryModeOpportunistic
        options.resizeMode = PHImageRequestOptionsResizeModeFast
        options.networkAccessAllowed = false
        options.setSynchronous(false)
        return options
    }

    internal fun previewTargetSize(targetPx: Int) = cValue<CGSize> {
        width = targetPx.toDouble()
        height = targetPx.toDouble()
    }

    private fun infoIsDegraded(info: Map<Any?, *>?): Boolean {
        val raw = info?.get(PHImageResultIsDegradedKey) ?: return false
        return when (raw) {
            is Boolean -> raw
            is NSNumber -> raw.boolValue
            else -> raw.toString() == "1" || raw.toString().equals("true", ignoreCase = true)
        }
    }
}
