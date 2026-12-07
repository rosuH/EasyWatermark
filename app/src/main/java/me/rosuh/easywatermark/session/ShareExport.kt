package me.rosuh.easywatermark.session

import java.io.File

/**
 * Where an Android export run writes (ADR-0048).
 *
 * [Gallery] is the export as it always was (MediaStore `Pictures/<folder>/`, pre-Q public file).
 * [ShareCache] is share without saving: the same render and encode, written to app-private cache
 * and handed out through the FileProvider only, so nothing lands in the gallery.
 */
enum class ExportTarget { Gallery, ShareCache }

/**
 * The run rules of share without saving (ADR-0048), kept free of Android types for unit tests.
 */
object ShareExportPolicy {

    /**
     * Whether a run to [next] must first forget the batch's results: the Session's export loop skips
     * photos that already succeeded (retry keeps them), so a result written to the other target
     * would otherwise stand in for this one (a shared-only copy is not in the gallery, and a gallery
     * export already done need not be rendered again for sharing).
     */
    fun needsReset(previous: ExportTarget?, next: ExportTarget): Boolean =
        previous != null && previous != next

    /**
     * Whether a finished share run opens the share sheet by itself: only when every photo of the
     * batch rendered. A cancel, a failure or a part result stays on the export so the user sees it,
     * and shares what rendered from there (or retries).
     */
    fun opensShareSheet(state: ExportJobState): Boolean =
        state.isFinished && !state.isSaving && state.totalCount > 0 &&
            state.failureCount == 0 && state.successCount >= state.totalCount
}

/**
 * The app-private folder share-without-saving outputs live in (ADR-0048): `cacheDir/share/`,
 * served by the FileProvider (`res/xml/filepaths.xml` `share_exports`) and never scanned into
 * MediaStore.
 *
 * A receiving app reads a shared file when it likes (a messenger may upload it in the background
 * long after the share sheet closed), so files are not removed when the share returns. They are
 * pruned by age instead: at process start and before each share run, files older than
 * [maxAgeMillis] go. The system may also clear the cache under storage pressure.
 */
class ShareCacheStore(
    val dir: File,
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /**
     * Reserves a new empty file `ewm_<millis>.<extension>` (with `_2`, `_3`… when a photo of the
     * same batch took that millisecond), the same name pattern as the gallery export.
     */
    fun newFile(extension: String): File {
        if (!dir.exists()) dir.mkdirs()
        val stem = "$FILE_PREFIX${clock()}"
        var index = 1
        while (true) {
            val name = if (index == 1) "$stem.$extension" else "${stem}_$index.$extension"
            val file = File(dir, name)
            if (file.createNewFile()) return file
            index++
            check(index < MAX_NAME_TRIES) { "no free share file name for $stem" }
        }
    }

    /**
     * Deletes outputs older than [maxAgeMillis], except the files named in [keep] (the batch's
     * current results, which a retry or a second share still hands out). Returns how many went.
     */
    fun prune(keep: Set<String> = emptySet()): Int {
        val files = dir.listFiles() ?: return 0
        val cutoff = clock() - maxAgeMillis
        var removed = 0
        for (file in files) {
            if (!file.isFile || file.name in keep) continue
            if (file.lastModified() < cutoff && file.delete()) removed++
        }
        return removed
    }

    companion object {
        /** Folder under `cacheDir`; must match `filepaths.xml` `<cache-path path="share/">`. */
        const val DIR_NAME = "share"
        const val FILE_PREFIX = "ewm_"

        /** One hour: long past any share sheet, short enough that the cache does not grow for days. */
        const val DEFAULT_MAX_AGE_MILLIS: Long = 60L * 60L * 1000L
        private const val MAX_NAME_TRIES = 10_000

        fun inCacheDir(cacheDir: File): ShareCacheStore = ShareCacheStore(File(cacheDir, DIR_NAME))
    }
}
