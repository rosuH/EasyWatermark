package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.concurrent.Volatile
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfoUi

/**
 * One host-owned source/preview cache state machine.
 *
 * Generic over the platform bitmap type. Decode stays at the platform edge — this type
 * never opens files or ContentResolver.
 *
 * **Invariant:** a [PreviewPurpose.Watermarked] key is only path + bucket. It does **not**
 * include config or offset. ApplyConfig must [clearPurpose] Watermarked; offset commit
 * [invalidateOwnedPath] for that path. Draft frames must never be written as Watermarked.
 *
 * Every cache/in-flight/epoch/closed read or write is guarded by [mutex]. The owner completion
 * lives under [ownerScope]'s lifecycle, while individual waiters are allowed to cancel normally:
 * cancelling one visible cell never strands an in-flight map entry or forces another waiter to
 * wait in NonCancellable. `clear` and `close` both gate late completions before caching them.
 *
 * The repository never recycles or closes a value, because a caller may still show it. A host that
 * wants the memory back at once passes `onReleased`: it hears once of every value the repository lets
 * go of or never kept, with the key it was decoded for. Those who are in [load] for that key may still
 * receive the value afterwards. It is called with [mutex] held, so it must not call the repository.
 *
 * Hidden from Shared.framework (J5). Not a Swift product API.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
open class PreviewImageRepository<T : Any>(
    private val ownerScope: CoroutineScope,
    private val approxBytes: (T) -> Long,
    sourceAndPreviewBytesMax: Long = SOURCE_AND_PREVIEW_BYTES_MAX,
    private val filmstripBytesMax: Long = FILMSTRIP_BYTES_MAX,
    watermarkedEntriesMax: Int = DEFAULT_WATERMARKED_ENTRIES_MAX,
    sourcePlaceholderEntriesMax: Int = DEFAULT_SOURCE_PLACEHOLDER_ENTRIES_MAX,
    private val filmstripEntriesMax: Int = DEFAULT_FILMSTRIP_ENTRIES_MAX,
    private val exportThumbnailEntriesMax: Int = DEFAULT_EXPORT_THUMBNAIL_ENTRIES_MAX,
    private val sourceFastPathEntriesMax: Int = DEFAULT_SOURCE_FAST_PATH_ENTRIES_MAX,
    watermarkedBytesMax: Long = DEFAULT_WATERMARKED_BYTES_MAX,
    sourcePlaceholderBytesMax: Long = DEFAULT_SOURCE_PLACEHOLDER_BYTES_MAX,
    private val exportThumbnailBytesMax: Long = DEFAULT_EXPORT_THUMBNAIL_BYTES_MAX,
    private val sourceFastPathBytesMax: Long = DEFAULT_SOURCE_FAST_PATH_BYTES_MAX,
    private val onReleased: ((PreviewKey, T) -> Unit)? = null,
) {
    private var sourceAndPreviewBytesMax: Long = sourceAndPreviewBytesMax
    private var watermarkedEntriesMax: Int = watermarkedEntriesMax
    private var sourcePlaceholderEntriesMax: Int = sourcePlaceholderEntriesMax
    private var watermarkedBytesMax: Long = watermarkedBytesMax
    private var sourcePlaceholderBytesMax: Long = sourcePlaceholderBytesMax

    private data class InFlight<T>(
        val epoch: Long,
        val deferred: CompletableDeferred<T?>,
    )

    private val mutex = Mutex()
    private val cache = linkedMapOf<PreviewKey, T>()
    private val inFlight = mutableMapOf<PreviewKey, InFlight<T>>()
    private var epoch = 0L
    private var closed = false

    /** Written without [mutex]: the next eviction has to see it even while a put holds the lock. */
    @Volatile
    private var focus: PreviewKey? = null

    private val completionJob = SupervisorJob(ownerScope.coroutineContext[Job])
    private val completionScope = CoroutineScope(ownerScope.coroutineContext + completionJob)
    /** Contended close only — never a child of the Host Job. */
    private val orphanCloseJob = SupervisorJob()

    /**
     * Return the cached value for [key], joining an in-flight decode or starting one.
     *
     * **Dispatcher contract:** [decoder] runs on the completion scope, which inherits
     * [ownerScope]'s dispatcher — Main on every current Host. A [decoder] that decodes, rasters,
     * or touches IO **must** hop itself (`withContext(Dispatchers.IO / Default)`). Wrapping the
     * `load` *call site* is not enough: that only moves the await, not the decode. Every platform
     * neighbor prefetch has hit this at least once.
     */
    suspend fun load(
        key: PreviewKey,
        decoder: suspend () -> T?,
    ): T? {
        require(key.ownedPath.isNotBlank()) { "PreviewImageRepository: blank owned path" }
        require(key.pixelBucket > 0) { "PreviewImageRepository: non-positive bucket" }
        val deferred: Deferred<T?> = mutex.withLock {
            if (closed) return@withLock completedDeferred(null)
            touchLocked(key)?.let { return@withLock completedDeferred(it) }
            inFlight[key]?.deferred ?: startCompletionLocked(key, decoder)
        }
        return deferred.await()
    }

    /**
     * [load] for a neighbour prefetch: returns null without decoding when [key] could only be cached
     * by evicting the focus ([setFocusFromOwner]) or one of [keep] (the nearer neighbours).
     * A cached or in-flight [key] is served as by [load].
     *
     * [estimatedBytes] is trusted ([PreviewWorkingSetBudget.estimatedFrameBytes]); a [keep] entry
     * still decoding counts as that size too. [keep] (nearest first) becomes the most recently
     * used, so that the eviction [key] causes takes the photos outside the window first.
     */
    suspend fun loadIfFits(
        key: PreviewKey,
        estimatedBytes: Long,
        keep: Collection<PreviewKey>,
        decoder: suspend () -> T?,
    ): T? {
        val skip = mutex.withLock {
            !closed && key !in cache && key !in inFlight && !fitsLocked(key, estimatedBytes, keep)
        }
        return if (skip) null else load(key, decoder)
    }

    private fun fitsLocked(key: PreviewKey, estimatedBytes: Long, keep: Collection<PreviewKey>): Boolean {
        keep.reversed().forEach(::touchLocked)
        val protectedKeys = keep.toSet() + setOfNotNull(focus) - key
        fun bytesOf(protected: PreviewKey): Long = cache[protected]?.let(approxBytes)
            ?: if (protected in inFlight) estimatedBytes else 0L
        val present = protectedKeys.filter { it in cache || it in inFlight }
        val samePurpose = present.filter { it.purpose == key.purpose }
        if (samePurpose.size + 1 > entriesMaxOf(key.purpose)) return false
        if (samePurpose.sumOf(::bytesOf) + estimatedBytes > bytesMaxOf(key.purpose)) return false
        return key.purpose == PreviewPurpose.Filmstrip ||
            present.filter { it.purpose != PreviewPurpose.Filmstrip }.sumOf(::bytesOf) + estimatedBytes <=
            sourceAndPreviewBytesMax
    }

    private fun entriesMaxOf(purpose: PreviewPurpose): Int = when (purpose) {
        PreviewPurpose.SourcePlaceholder -> sourcePlaceholderEntriesMax
        PreviewPurpose.Watermarked -> watermarkedEntriesMax
        PreviewPurpose.Filmstrip -> filmstripEntriesMax
        PreviewPurpose.ExportThumbnail -> exportThumbnailEntriesMax
        PreviewPurpose.SourceFastPath -> sourceFastPathEntriesMax
    }

    private fun bytesMaxOf(purpose: PreviewPurpose): Long = when (purpose) {
        PreviewPurpose.SourcePlaceholder -> sourcePlaceholderBytesMax
        PreviewPurpose.Watermarked -> watermarkedBytesMax
        PreviewPurpose.Filmstrip -> filmstripBytesMax
        PreviewPurpose.ExportThumbnail -> exportThumbnailBytesMax
        PreviewPurpose.SourceFastPath -> sourceFastPathBytesMax
    }

    /**
     * Names the photo on screen (null: none). Budget eviction never removes it, however recently the
     * others were used, so a slider tick cannot lose its source to a neighbour prefetch. Takes
     * effect at once and never waits. Explicit [invalidate], [clear], [evictPurposeExcept] and
     * [close] still drop it.
     */
    fun setFocusFromOwner(key: PreviewKey?) {
        focus = key
    }

    /**
     * Pins [focus] and decodes the photos around it ([neighborIndices]) into the same bucket and
     * purpose, nearest first, as far as they fit. Call it once per focus and bucket, after the focus
     * has been painted (ADR-0030); a second call only repeats what is not cached.
     *
     * [isStillFocus] must compare the selected path and the size bucket, not a paint counter: a
     * slider tick must not end the warm-up. It runs on [ownerScope]'s dispatcher, where hosts change
     * the focus, so a warm-up that is out of date never pins its photo again.
     *
     * One decode at a time: the budget does not see the full-size buffers a decoder holds, the next
     * photo should not share the decoder with a farther one, and after a switch at most one decode
     * that nobody needs is still running.
     *
     * [estimatedBytes] must not be less than what [decoder] returns for the photo, or a farther
     * neighbour evicts a nearer one. The default fits a decoder that scales to the size bucket.
     *
     * A photo that cannot be decoded is skipped. [decoder] follows the contract of [load].
     */
    suspend fun warmNeighbors(
        focus: PreviewKey,
        photos: List<ImageInfoUi>,
        isStillFocus: () -> Boolean,
        estimatedBytes: (ImageInfoUi) -> Long = {
            PreviewWorkingSetBudget.estimatedFrameBytes(it.width, it.height, focus.pixelBucket)
        },
        decoder: suspend (ImageInfoUi) -> T?,
    ) = withContext(ownerScope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext) {
        if (!isStillFocus()) return@withContext
        setFocusFromOwner(focus)
        val nearer = mutableListOf<PreviewKey>()
        for (i in neighborIndices(photos.indexOfFirst { it.uri.value == focus.ownedPath }, photos.size)) {
            val photo = photos[i]
            if (photo.uri.value.isBlank()) continue
            val key = focus.copy(ownedPath = photo.uri.value)
            try {
                loadIfFits(key, estimatedBytes(photo), keep = nearer) { decoder(photo) }
            } catch (_: CancellationException) {
                // Someone invalidated this entry; only the caller's own cancel ends the warm-up.
                ensureActive()
            }
            if (!isStillFocus()) return@withContext
            nearer += key
        }
    }

    /** Cache-only lookup; unlike [load], this never begins a decode. */
    suspend fun cached(key: PreviewKey): T? = mutex.withLock {
        if (closed) null else touchLocked(key)
    }

    /**
     * Non-suspending cache peek for composition hot paths.
     * Uncontended: returns the cached value. Contended/closed: null (caller falls through to load).
     * Never starts a decode and never blocks the main thread on the repository mutex.
     */
    fun peekCached(key: PreviewKey): T? {
        if (closed) return null
        if (!mutex.tryLock()) return null
        try {
            if (closed) return null
            return touchLocked(key)
        } finally {
            mutex.unlock()
        }
    }

    /**
     * LRU recency update: re-insert a hit at the tail of the insertion-ordered [cache].
     */
    private fun touchLocked(key: PreviewKey): T? {
        val value = cache.remove(key) ?: return null
        cache[key] = value
        return value
    }

    suspend fun invalidate(key: PreviewKey) {
        mutex.withLock {
            dropLocked(key)
            inFlight.remove(key)?.deferred?.cancel()
        }
    }

    /** Remove every pixel bucket for one source/purpose (for example after an offset commit). */
    suspend fun invalidateOwnedPath(ownedPath: String, purpose: PreviewPurpose) {
        mutex.withLock {
            cache.keys
                .filter { it.ownedPath == ownedPath && it.purpose == purpose }
                .toList()
                .forEach(::dropLocked)
            inFlight.keys
                .filter { it.ownedPath == ownedPath && it.purpose == purpose }
                .toList()
                .forEach { key -> inFlight.remove(key)?.deferred?.cancel() }
        }
    }

    /** Invalidate all completed values; a late pre-clear completion cannot repopulate them. */
    suspend fun clear() {
        mutex.withLock {
            epoch += 1
            cache.keys.toList().forEach(::dropLocked)
            inFlight.values.forEach { it.deferred.cancel() }
            inFlight.clear()
        }
    }

    /** Invalidate only one product use case (for example, config-invalidated watermarked previews). */
    suspend fun clearPurpose(purpose: PreviewPurpose) {
        mutex.withLock {
            cache.keys
                .filter { it.purpose == purpose }
                .toList()
                .forEach(::dropLocked)
            inFlight.keys
                .filter { it.purpose == purpose }
                .toList()
                .forEach { key -> inFlight.remove(key)?.deferred?.cancel() }
        }
    }

    /**
     * Drop every [purpose] entry except those whose [PreviewKey.ownedPath] is in [keepOwnedPaths].
     * Used on Android trim: drop neighbor Sources, keep the focus Source.
     */
    suspend fun evictPurposeExcept(purpose: PreviewPurpose, keepOwnedPaths: Set<String>) {
        mutex.withLock {
            cache.keys
                .filter { it.purpose == purpose && it.ownedPath !in keepOwnedPaths }
                .toList()
                .forEach(::dropLocked)
            inFlight.keys
                .filter { it.purpose == purpose && it.ownedPath !in keepOwnedPaths }
                .toList()
                .forEach { key -> inFlight.remove(key)?.deferred?.cancel() }
        }
    }

    /** Permanent Host teardown. Subsequent requests fail closed and owner work is cancelled. */
    suspend fun close() {
        val waiters = mutex.withLock { markClosedAndDrainLocked() }
        waiters.forEach { it.complete(null) }
        completionJob.cancel()
        orphanCloseJob.cancel()
    }

    /**
     * Owner lifecycle bridge for non-suspending UIKit/Compose disposal hooks.
     */
    fun closeFromOwner() {
        if (mutex.tryLock()) {
            val waiters = try {
                markClosedAndDrainLocked()
            } finally {
                mutex.unlock()
            }
            waiters.forEach { it.complete(null) }
            return
        }
        CoroutineScope(ownerScope.coroutineContext.minusKey(Job) + orphanCloseJob)
            .launch(start = CoroutineStart.UNDISPATCHED) {
                close()
            }
    }

    private fun markClosedAndDrainLocked(): List<CompletableDeferred<T?>> {
        if (closed) return emptyList()
        closed = true
        epoch += 1
        cache.keys.toList().forEach(::dropLocked)
        val pending = inFlight.values.map { it.deferred }
        inFlight.clear()
        return pending
    }

    /**
     * Test seam: hold the repository mutex while [block] runs so [closeFromOwner] must take the
     * contended orphan path. Production code never calls this.
     */
    suspend fun withMutexHeldForTests(block: suspend () -> Unit) {
        mutex.withLock { block() }
    }

    fun clearFromOwner() {
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) { clear() }
    }

    fun clearPurposeFromOwner(purpose: PreviewPurpose) {
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) { clearPurpose(purpose) }
    }

    fun evictPurposeExceptFromOwner(purpose: PreviewPurpose, keepOwnedPaths: Set<String>) {
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) {
            evictPurposeExcept(purpose, keepOwnedPaths)
        }
    }

    fun invalidateFromOwner(key: PreviewKey) {
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) { invalidate(key) }
    }

    /**
     * Apply formula caps for the current preview long-edge. Sync when the mutex is free so
     * Host layout / bench pin takes effect before the next put.
     */
    fun applyWorkingSetCapsFromOwner(caps: PreviewWorkingSetCaps) {
        if (mutex.tryLock()) {
            try {
                applyWorkingSetCapsLocked(caps)
            } finally {
                mutex.unlock()
            }
            return
        }
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) {
            mutex.withLock { applyWorkingSetCapsLocked(caps) }
        }
    }

    suspend fun applyWorkingSetCaps(caps: PreviewWorkingSetCaps) {
        mutex.withLock { applyWorkingSetCapsLocked(caps) }
    }

    private fun applyWorkingSetCapsLocked(caps: PreviewWorkingSetCaps) {
        sourcePlaceholderBytesMax = caps.sourceBytesMax
        watermarkedBytesMax = caps.watermarkedBytesMax
        sourceAndPreviewBytesMax = caps.jointBytesMax
        watermarkedEntriesMax = caps.watermarkedEntriesMax
        sourcePlaceholderEntriesMax = caps.sourceEntriesMax
        if (!closed) {
            enforceBudgetsLocked()
        }
    }

    fun invalidateOwnedPathFromOwner(ownedPath: String, purpose: PreviewPurpose) {
        completionScope.launch(start = CoroutineStart.UNDISPATCHED) {
            invalidateOwnedPath(ownedPath, purpose)
        }
    }

    /** Test/host cache insertion for values already decoded by a renderer edge. */
    suspend fun putForTests(key: PreviewKey, value: T) {
        mutex.withLock {
            if (closed) return
            putLocked(key, value)
        }
    }

    /** Synchronous test seam only; it never waits for a mutex or performs IO. */
    fun putForTestsImmediate(key: PreviewKey, value: T) {
        check(mutex.tryLock()) { "PreviewImageRepository test seam contended" }
        try {
            if (closed) return
            putLocked(key, value)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun snapshot(): PreviewRepositorySnapshot = mutex.withLock {
        snapshotLocked()
    }

    /**
     * Synchronous test seam only; production reads through suspend APIs.
     * When the owner completion holds the mutex, return an empty-cache snapshot rather than
     * throwing — Host path identity remains authoritative.
     */
    fun snapshotForTestsImmediate(): PreviewRepositorySnapshot {
        if (!mutex.tryLock()) {
            return PreviewRepositorySnapshot(
                cachedEntries = 0,
                inFlightEntries = -1,
                previewBytes = 0,
                filmstripBytes = 0,
                closed = closed,
                cachedKeys = emptySet(),
            )
        }
        return try {
            snapshotLocked()
        } finally {
            mutex.unlock()
        }
    }

    private fun startCompletionLocked(
        key: PreviewKey,
        decoder: suspend () -> T?,
    ): CompletableDeferred<T?> {
        val deferred = CompletableDeferred<T?>()
        val entry = InFlight(epoch = epoch, deferred = deferred)
        inFlight[key] = entry
        completionScope.launch {
            val decoded = runCatching { decoder() }.getOrNull()
            val toComplete: T? = withContext(NonCancellable) {
                mutex.withLock {
                    val current = inFlight[key] === entry
                    if (current) {
                        inFlight.remove(key)
                    }
                    val cacheable = current && !closed && entry.epoch == epoch && decoded != null
                    if (cacheable) {
                        putLocked(key, decoded)
                    } else if (decoded != null) {
                        onReleased?.invoke(key, decoded)
                    }
                    if (cacheable || current) decoded else null
                }
            }
            deferred.complete(toComplete)
        }
        return deferred
    }

    private fun completedDeferred(value: T?): CompletableDeferred<T?> =
        CompletableDeferred<T?>().also { it.complete(value) }

    private fun putLocked(key: PreviewKey, value: T) {
        val replaced = cache.put(key, value)
        if (replaced != null && replaced !== value) onReleased?.invoke(key, replaced)
        enforceBudgetsLocked()
    }

    /** The only way out of [cache]. */
    private fun dropLocked(key: PreviewKey) {
        val value = cache.remove(key) ?: return
        onReleased?.invoke(key, value)
    }

    private fun enforceBudgetsLocked() {
        evictToEntryCapLocked(PreviewPurpose.Watermarked, watermarkedEntriesMax)
        evictToEntryCapLocked(PreviewPurpose.SourcePlaceholder, sourcePlaceholderEntriesMax)
        evictToEntryCapLocked(PreviewPurpose.Filmstrip, filmstripEntriesMax)
        evictToEntryCapLocked(PreviewPurpose.ExportThumbnail, exportThumbnailEntriesMax)
        evictToEntryCapLocked(PreviewPurpose.SourceFastPath, sourceFastPathEntriesMax)
        evictLeastRecentlyUsedMatchingLocked(
            maxBytes = watermarkedBytesMax,
            matches = { it.purpose == PreviewPurpose.Watermarked },
        )
        evictLeastRecentlyUsedMatchingLocked(
            maxBytes = sourcePlaceholderBytesMax,
            matches = { it.purpose == PreviewPurpose.SourcePlaceholder },
        )
        evictLeastRecentlyUsedMatchingLocked(
            maxBytes = exportThumbnailBytesMax,
            matches = { it.purpose == PreviewPurpose.ExportThumbnail },
        )
        evictLeastRecentlyUsedMatchingLocked(
            maxBytes = sourceFastPathBytesMax,
            matches = { it.purpose == PreviewPurpose.SourceFastPath },
        )
        evictJointNonFilmstripLocked(sourceAndPreviewBytesMax)
        evictLeastRecentlyUsedMatchingLocked(
            maxBytes = filmstripBytesMax,
            matches = { it.purpose == PreviewPurpose.Filmstrip },
        )
    }

    private fun evictToEntryCapLocked(purpose: PreviewPurpose, maxEntries: Int) {
        while (cache.keys.count { it.purpose == purpose } > maxEntries) {
            val leastRecent = evictableLocked { it.purpose == purpose } ?: return
            dropLocked(leastRecent)
        }
    }

    private fun evictableLocked(matches: (PreviewKey) -> Boolean): PreviewKey? {
        val pinned = focus
        return cache.keys.firstOrNull { it != pinned && matches(it) }
    }

    private fun evictLeastRecentlyUsedMatchingLocked(
        maxBytes: Long,
        matches: (PreviewKey) -> Boolean,
    ) {
        while (bytesForLocked(matches) > maxBytes) {
            val leastRecent = evictableLocked(matches) ?: return
            dropLocked(leastRecent)
        }
    }

    /**
     * While joint non-filmstrip bytes exceed [maxBytes], remove the least recently used entry in
     * priority order ExportThumbnail → SourceFastPath → Watermarked → SourcePlaceholder
     * (never Filmstrip here).
     *
     * Watermarked goes before SourcePlaceholder because the two cost very different amounts to
     * rebuild: a Watermarked frame whose Source is still resident is a compose, while a Source is
     * a cold decode (~94% of a 12MP paint on device).
     */
    private fun evictJointNonFilmstripLocked(maxBytes: Long) {
        fun isNonFilmstrip(key: PreviewKey) =
            key.purpose != PreviewPurpose.Filmstrip
        while (bytesForLocked(::isNonFilmstrip) > maxBytes) {
            val leastRecent = evictableLocked {
                it.purpose == PreviewPurpose.ExportThumbnail
            } ?: evictableLocked {
                it.purpose == PreviewPurpose.SourceFastPath
            } ?: evictableLocked {
                it.purpose == PreviewPurpose.Watermarked
            } ?: evictableLocked {
                it.purpose == PreviewPurpose.SourcePlaceholder
            } ?: return
            dropLocked(leastRecent)
        }
    }

    private fun bytesForLocked(matches: (PreviewKey) -> Boolean): Long =
        cache.entries
            .asSequence()
            .filter { matches(it.key) }
            .sumOf { (_, value) -> approxBytes(value) }

    private fun snapshotLocked(): PreviewRepositorySnapshot =
        PreviewRepositorySnapshot(
            cachedEntries = cache.size,
            inFlightEntries = inFlight.size,
            previewBytes = bytesForLocked { it.purpose != PreviewPurpose.Filmstrip },
            filmstripBytes = bytesForLocked { it.purpose == PreviewPurpose.Filmstrip },
            closed = closed,
            watermarkedEntries = cache.keys.count { it.purpose == PreviewPurpose.Watermarked },
            sourcePlaceholderEntries = cache.keys.count {
                it.purpose == PreviewPurpose.SourcePlaceholder
            },
            filmstripEntries = cache.keys.count { it.purpose == PreviewPurpose.Filmstrip },
            exportThumbnailEntries = cache.keys.count {
                it.purpose == PreviewPurpose.ExportThumbnail
            },
            watermarkedBytes = bytesForLocked { it.purpose == PreviewPurpose.Watermarked },
            sourcePlaceholderBytes = bytesForLocked {
                it.purpose == PreviewPurpose.SourcePlaceholder
            },
            exportThumbnailBytes = bytesForLocked {
                it.purpose == PreviewPurpose.ExportThumbnail
            },
            cachedKeys = cache.keys.toSet(),
        )

    companion object {
        const val SOURCE_AND_PREVIEW_BYTES_MAX: Long = 64L * 1024 * 1024
        const val FILMSTRIP_BYTES_MAX: Long = 8L * 1024 * 1024
        const val DEFAULT_WATERMARKED_ENTRIES_MAX: Int = 48
        const val DEFAULT_SOURCE_PLACEHOLDER_ENTRIES_MAX: Int = 12
        const val DEFAULT_FILMSTRIP_ENTRIES_MAX: Int = 48
        const val DEFAULT_EXPORT_THUMBNAIL_ENTRIES_MAX: Int = 48
        /** Focus ±1 chrome only (ADR-0029). */
        const val DEFAULT_SOURCE_FAST_PATH_ENTRIES_MAX: Int = 3
        const val DEFAULT_WATERMARKED_BYTES_MAX: Long = 48L * 1024 * 1024
        const val DEFAULT_SOURCE_PLACEHOLDER_BYTES_MAX: Long = 12L * 1024 * 1024
        const val DEFAULT_EXPORT_THUMBNAIL_BYTES_MAX: Long = 8L * 1024 * 1024
        const val DEFAULT_SOURCE_FAST_PATH_BYTES_MAX: Long = 12L * 1024 * 1024

        fun approxImageBitmapBytes(bitmap: ImageBitmap): Long =
            bitmap.width.toLong().coerceAtLeast(0L) * bitmap.height.toLong().coerceAtLeast(0L) * 4L
    }
}
