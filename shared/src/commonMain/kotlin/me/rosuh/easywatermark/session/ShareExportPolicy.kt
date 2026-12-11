package me.rosuh.easywatermark.session

/**
 * Where an export run writes (ADR-0048).
 *
 * [Gallery] is the export as it always was (Android MediaStore `Pictures/<folder>/`, iOS Photos).
 * [ShareCache] is share without saving: the same render and encode, written to app-private
 * storage (Android `cacheDir/share/`, iOS a temporary folder) and handed to the system share sheet
 * only, so nothing lands in the gallery.
 */
enum class ExportTarget { Gallery, ShareCache }

/**
 * The run rules of share without saving (ADR-0048), shared by the Android and iOS hosts.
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
