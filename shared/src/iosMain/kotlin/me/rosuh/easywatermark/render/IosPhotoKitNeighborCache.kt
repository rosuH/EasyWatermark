@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.render

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.Photos.PHImageContentModeAspectFit

/**
 * Photos-daemon prefetch for already-picked neighbor assets (ADR-0029 P4).
 *
 * Not an [me.rosuh.easywatermark.render.IosPreviewImageRepository] citizen.
 * Callers pass registry asset ids; production resolves [platform.Photos.PHAsset]
 * only at this edge. Never writes bitmaps into product caches.
 */
internal interface IosPhotoKitNeighborCache {
    fun start(assetIds: Collection<String>, targetPx: Int)
    fun stop(assetIds: Collection<String>, targetPx: Int)
    fun stopAll()
}

internal class PhotosDaemonNeighborCache : IosPhotoKitNeighborCache {
    /** Asset fetches go to the Photos database: off the caller's thread, one after the other. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val manager get() = IosPhotoKitImageSource.manager
    private var used = false

    override fun start(assetIds: Collection<String>, targetPx: Int) = inOrder {
        val assets = resolve(assetIds)
        if (assets.isEmpty() || targetPx <= 0) return@inOrder
        used = true
        manager.startCachingImagesForAssets(
            assets = assets,
            targetSize = IosPhotoKitImageSource.previewTargetSize(targetPx),
            contentMode = PHImageContentModeAspectFit,
            options = IosPhotoKitImageSource.previewRequestOptions(),
        )
    }

    override fun stop(assetIds: Collection<String>, targetPx: Int) = inOrder {
        val assets = resolve(assetIds)
        if (assets.isEmpty() || targetPx <= 0) return@inOrder
        manager.stopCachingImagesForAssets(
            assets = assets,
            targetSize = IosPhotoKitImageSource.previewTargetSize(targetPx),
            contentMode = PHImageContentModeAspectFit,
            options = IosPhotoKitImageSource.previewRequestOptions(),
        )
    }

    override fun stopAll() = inOrder {
        if (used) manager.stopCachingImagesForAllAssets()
    }

    private fun inOrder(block: () -> Unit) {
        scope.launch { block() }
    }

    private fun resolve(assetIds: Collection<String>) =
        assetIds.mapNotNull { id ->
            id.takeIf { it.isNotBlank() }?.let(IosPhotoKitImageSource::resolveAsset)
        }
}
