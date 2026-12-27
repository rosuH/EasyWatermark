package me.rosuh.easywatermark.ui

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.session.ExportErrorCodes
import platform.Foundation.NSFileManager
import kotlin.coroutines.resume

/**
 * Swift↔Kotlin Photos edge (D4).
 *
 * Invokes [onComplete] **exactly once** after Photos persistence finishes (success or failure).
 * Production Swift wraps `PHPhotoLibrary.performChanges`; tests inject fakes.
 */
/** J5: Photos save edge adapter — not a Swift product type. */
internal fun interface IosPhotosSaveEdge {
    /** [checkAccess]: ask for add-only access first. True for the first photo of a batch only. */
    fun save(filePath: String, checkAccess: Boolean, onComplete: (success: Boolean, message: String?) -> Unit)

    companion object {
        /**
         * The failure message by which the edge reports that Photos access was not granted:
         * `ImageExportError.photoLibraryAccessDenied.errorDescription` in iosApp's ImageExport.swift
         * (keep the two in step). Any other failure is not an authorization error.
         */
        const val ACCESS_DENIED_MESSAGE: String = "Photo library access was not granted."
    }
}

/** Result of applying Photos persistence to Session render successes. */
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
 * (guide 11's "保存时出现存储问题…": a missing export file, a failed Photos write).
 */
internal fun photosPersistFailureCode(outPath: String?, result: PhotosPersistBatchResult?): String =
    if (outPath != null && result != null && outPath in result.accessDeniedPaths) {
        ExportErrorCodes.PERMISSION
    } else {
        ExportErrorCodes.PERSISTENCE
    }

/**
 * Runs [render] and saves each finished photo of [images] to Photos meanwhile, one at a time and in
 * batch order: a later photo that is ready first waits, so the library keeps the order of the batch.
 * Every save is awaited, and a submitted one is always seen to its end (D4).
 *
 * Does not mutate [ImageInfo.jobState] on Photos failure (render success is preserved).
 *
 * @param shouldStop the user cancelled: [render] is not started, nor is the next save.
 * @param renderTicks emits after [render] changed the job state of a photo (the Session's
 *   `exportJobState`); only the job states themselves are read.
 * @param onPersisted the paths saved so far, after each save: the record a retry needs even when
 *   [render] throws.
 */
internal suspend fun renderAndPersistToPhotos(
    images: List<ImageInfo>,
    photosSave: IosPhotosSaveEdge,
    renderTicks: Flow<*>,
    shouldStop: () -> Boolean = { false },
    alreadyPersistedPaths: Set<String> = emptySet(),
    fileExists: (filePath: String) -> Boolean = { NSFileManager.defaultManager.fileExistsAtPath(it) },
    onPersisted: (Set<String>) -> Unit = {},
    render: suspend () -> Unit,
): PhotosPersistBatchResult = coroutineScope {
    val queue = PhotosPersistQueue(images, photosSave, shouldStop, alreadyPersistedPaths, fileExists, onPersisted)
    val wake = Channel<Unit>(Channel.CONFLATED)
    val ticks = launch { renderTicks.collect { wake.trySend(Unit) } }
    val saver = launch {
        for (tick in wake) queue.saveFinished(rendering = true)
        queue.saveFinished(rendering = false)
    }
    try {
        if (!shouldStop()) render()
    } finally {
        ticks.cancel()
        wake.close()
    }
    saver.join()
    queue.result()
}

private class PhotosPersistQueue(
    private val images: List<ImageInfo>,
    private val photosSave: IosPhotosSaveEdge,
    private val shouldStop: () -> Boolean,
    alreadyPersistedPaths: Set<String>,
    private val fileExists: (String) -> Boolean,
    private val onPersisted: (Set<String>) -> Unit,
) {
    private val persisted = alreadyPersistedPaths.toMutableSet()
    private val failed = mutableSetOf<String>()
    private val failures = mutableListOf<String>()
    private val denied = mutableSetOf<String>()
    private var accessChecked = false

    suspend fun saveFinished(rendering: Boolean) {
        for (info in images) {
            // A submitted PhotoKit write must finish; cancellation stops the next submission.
            if (shouldStop()) return
            val job = info.jobState
            if (rendering && (job is JobState.Ready || job is JobState.Ing)) return
            val path = (info.result?.data as? MediaRef)?.value
            if (job !is JobState.Success || path.isNullOrBlank()) continue
            if (path in persisted || path in failed) continue
            save(path)
        }
    }

    private suspend fun save(path: String) {
        if (denied.isNotEmpty()) {
            // Access was refused for this batch; asking again would give the same answer.
            fail(path, IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE)
            return
        }
        if (!fileExists(path)) {
            fail(path, "missing export file $path")
            return
        }
        withContext(NonCancellable) {
            val (ok, message) = awaitPhotosSave(photosSave, path, checkAccess = !accessChecked)
            accessChecked = true
            if (ok) {
                persisted += path
                onPersisted(persisted.toSet())
            } else {
                fail(path, message ?: "Photos save failed")
            }
        }
    }

    private fun fail(path: String, message: String) {
        failed += path
        failures += message
        if (message == IosPhotosSaveEdge.ACCESS_DENIED_MESSAGE) denied += path
    }

    fun result() = PhotosPersistBatchResult(
        renderSuccessCount = images.count {
            it.jobState is JobState.Success && !(it.result?.data as? MediaRef)?.value.isNullOrBlank()
        },
        persistedCount = persisted.size,
        persistedPaths = persisted.toSet(),
        photosFailureMessages = failures.toList(),
        accessDeniedPaths = denied.toSet(),
    )
}

internal suspend fun awaitPhotosSave(
    photosSave: IosPhotosSaveEdge,
    filePath: String,
    checkAccess: Boolean,
): Pair<Boolean, String?> = suspendCancellableCoroutine { cont ->
    photosSave.save(filePath, checkAccess) { success, message ->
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
