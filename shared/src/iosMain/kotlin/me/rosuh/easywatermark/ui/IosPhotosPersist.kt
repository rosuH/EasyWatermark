package me.rosuh.easywatermark.ui

import kotlinx.coroutines.suspendCancellableCoroutine
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.session.ExportErrorCodes
import kotlin.coroutines.resume

/**
 * Swift↔Kotlin Photos edge (D4).
 *
 * Invokes [onComplete] **exactly once** after Photos persistence finishes (success or failure).
 * Production Swift wraps `PHPhotoLibrary.performChanges`; tests inject fakes.
 */
/** J5: Photos save edge adapter — not a Swift product type. */
internal fun interface IosPhotosSaveEdge {
    fun save(bytes: ByteArray, onComplete: (success: Boolean, message: String?) -> Unit)

    companion object {
        /**
         * The failure message by which the edge reports that Photos access was not granted:
         * `ImageExportError.photoLibraryAccessDenied.errorDescription` in iosApp's ImageExport.swift
         * (keep the two in step). Any other failure is not an authorization error.
         */
        const val ACCESS_DENIED_MESSAGE: String = "Photo library access was not granted."
    }
}

/** Result of applying Photos persistence after Session render successes. */
internal data class PhotosPersistBatchResult(
    /** Items with Session [JobState.Success] and a non-blank result path. */
    val renderSuccessCount: Int,
    /** Items where Photos edge reported success after await. */
    val persistedCount: Int,
    /** Successful Photos writes, retained for retry within the same sheet batch. */
    val persistedPaths: Set<String> = emptySet(),
    /** Per-item Photos failure messages (order of failed Photos attempts). */
    val photosFailureMessages: List<String> = emptyList(),
    /** Render paths Photos refused because access was not granted ([IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE]). */
    val accessDeniedPaths: Set<String> = emptySet(),
)

/**
 * The export failure code of a render at [outPath] that did not reach Photos: the permission
 * reason only when the edge reported an authorization error for it, else the storage reason
 * (guide 11's "保存时出现存储问题…": unreadable export bytes, a failed Photos write).
 */
internal fun photosPersistFailureCode(outPath: String?, result: PhotosPersistBatchResult?): String =
    if (outPath != null && result != null && outPath in result.accessDeniedPaths) {
        ExportErrorCodes.PERMISSION
    } else {
        ExportErrorCodes.PERSISTENCE
    }

/**
 * For each Session render success, load encoded bytes and **await** Photos save.
 * Does not mutate [ImageInfo.jobState] on Photos failure (render success is preserved).
 */
internal suspend fun persistRenderSuccessesToPhotos(
    images: List<ImageInfo>,
    loadBytes: (filePath: String) -> ByteArray?,
    photosSave: IosPhotosSaveEdge,
    shouldStop: () -> Boolean = { false },
    alreadyPersistedPaths: Set<String> = emptySet(),
): PhotosPersistBatchResult {
    val renderedPaths = images.mapNotNull { info ->
        (info.result?.data as? MediaRef)?.value?.takeIf { info.jobState is JobState.Success && it.isNotBlank() }
    }
    // Only saves of these outputs: a photo rendered again since has a new path, its old save is not this picture.
    val persistedPaths = alreadyPersistedPaths.intersect(renderedPaths.toSet()).toMutableSet()
    val failures = mutableListOf<String>()
    val denied = mutableSetOf<String>()
    for (ref in renderedPaths) {
        // A submitted PhotoKit write must finish; cancellation stops the next submission.
        if (shouldStop()) break
        if (ref in persistedPaths) continue
        val encodedBytes = loadBytes(ref) ?: run {
            failures += "missing export bytes for $ref"
            continue
        }
        val (ok, message) = awaitPhotosSave(photosSave, encodedBytes)
        if (ok) {
            persistedPaths += ref
        } else {
            failures += message ?: "Photos save failed"
            if (message == IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE) denied += ref
        }
    }
    return PhotosPersistBatchResult(
        renderSuccessCount = renderedPaths.size,
        persistedCount = persistedPaths.size,
        persistedPaths = persistedPaths,
        photosFailureMessages = failures,
        accessDeniedPaths = denied,
    )
}

internal suspend fun awaitPhotosSave(
    photosSave: IosPhotosSaveEdge,
    bytes: ByteArray,
): Pair<Boolean, String?> = suspendCancellableCoroutine { cont ->
    photosSave.save(bytes) { success, message ->
        if (cont.isActive) {
            cont.resume(success to message)
        }
    }
}

/** Status line for save sheet after render + Photos phase (D4 honesty). */
/** J5: status helper for host sheet — not called from Swift. */
internal fun photosPersistStatusLine(
    batchSize: Int,
    result: PhotosPersistBatchResult,
): String = when {
    result.persistedCount > 0 && result.photosFailureMessages.isEmpty() ->
        "Saved ${result.persistedCount}/$batchSize to Photos"
    result.persistedCount > 0 ->
        "Saved ${result.persistedCount}/$batchSize to Photos " +
            "(${result.photosFailureMessages.size} Photos failed)"
    result.renderSuccessCount > 0 ->
        "Render ok but Photos failed: " +
            (result.photosFailureMessages.firstOrNull() ?: "unknown")
    else -> "Nothing to export"
}
