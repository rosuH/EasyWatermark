package me.rosuh.easywatermark.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.session.ExportJobState
import me.rosuh.easywatermark.session.ExportTarget
import me.rosuh.easywatermark.session.IosShareExportFiles
import me.rosuh.easywatermark.session.ShareExportPolicy

/**
 * iOS share without saving (ADR-0048): which target each export run writes to, which files the
 * share sheet gets, and when they are removed. The host runs the Session's export; this class never
 * sees Photos, so a share run cannot save one.
 *
 * - A run to a target other than the previous run's resets the batch first, as on Android, so
 *   Save to gallery after a share run renders (and saves) every photo.
 * - A share run whose outputs were removed after an earlier sheet completed renders those photos
 *   again; the others are kept. Share from the result then opens the sheet with what rendered.
 * - [share] hands every rendered output of the batch to one activity sheet; once the sheet reports
 *   completion (done, cancelled or failed) the share-only files among them are deleted. A gallery
 *   export's temp files are not touched.
 */
internal class IosShareWithoutSaving(
    private val files: IosShareExportFiles,
    /** Routes the export port ([me.rosuh.easywatermark.session.IosShareExportRouting.target]). */
    private val setTarget: (ExportTarget) -> Unit,
    /** Swift `UIActivityViewController` edge; must call `onComplete` once the sheet is done. */
    private val present: (paths: List<String>, onComplete: () -> Unit) -> Unit,
) {
    /** The target of the last run started (null before the first); Compose state for the export. */
    var lastTarget: ExportTarget? by mutableStateOf(null)
        private set

    val shareRun: Boolean get() = lastTarget == ExportTarget.ShareCache

    /**
     * Call before every export run of [images] to [target]. [resetAll] forgets the batch's results
     * (the Session's `resetJobStatus`).
     */
    fun beginRun(target: ExportTarget, images: List<ImageInfo>, resetAll: () -> Unit) {
        if (ShareExportPolicy.needsReset(lastTarget, target)) {
            resetAll()
        } else if (target == ExportTarget.ShareCache) {
            // Only for share runs: a gallery retry must not render (and save) again a photo whose
            // temp file is gone after it reached Photos.
            for (info in images) {
                val out = successPath(info) ?: continue
                if (!files.exists(out)) info.jobState = JobState.Ready
            }
        }
        if (target == ExportTarget.ShareCache) {
            // Outputs this batch still hands out stay; any other share file goes.
            files.sweep(keep = images.mapNotNull(::successPath).toSet())
        }
        setTarget(target)
        lastTarget = target
    }

    /** Every rendered output of [images], in batch order, whose file is still there. */
    fun outputPaths(images: List<ImageInfo>): List<String> =
        images.mapNotNull(::successPath).filter(files::exists)

    /** True when some photo rendered and every rendered output is still on disk. */
    fun outputsPresent(images: List<ImageInfo>): Boolean {
        val rendered = images.mapNotNull(::successPath)
        return rendered.isNotEmpty() && rendered.all(files::exists)
    }

    /**
     * After a share run's render: opens the sheet by itself only when every photo rendered and the
     * run was not cancelled (the same rule as Android). Returns whether it opened.
     *
     * [requested] is a run started by the result's Share after its files went with an earlier
     * sheet: the user asked to share, so the sheet opens with what rendered even when other photos
     * failed again. A cancel, or nothing rendered, still opens nothing.
     */
    fun finishShareRun(
        images: List<ImageInfo>,
        state: ExportJobState,
        cancelled: Boolean,
        requested: Boolean = false,
    ): Boolean {
        if (cancelled) return false
        if (!requested && !ShareExportPolicy.opensShareSheet(state)) return false
        return share(images)
    }

    /** Hands every output of [images] to one sheet. Returns false when there is none. */
    fun share(images: List<ImageInfo>): Boolean {
        val paths = outputPaths(images)
        if (paths.isEmpty()) return false
        present(paths) { files.delete(paths) }
        return true
    }

    private fun successPath(info: ImageInfo): String? {
        if (info.jobState !is JobState.Success) return null
        return (info.result?.data as? MediaRef)?.value?.takeIf { it.isNotBlank() }
    }
}
