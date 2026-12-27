package me.rosuh.easywatermark.ui.export

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.session.ExportErrorCodes
import me.rosuh.easywatermark.session.ExportRun
import me.rosuh.easywatermark.ui.editor.editorFileNameParts
import me.rosuh.easywatermark.ui.editor.editorPixelSizeKnown
import me.rosuh.easywatermark.ui.kit.content.EwmExportBatchStatus
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.save.ExportFailureUserKind
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.save.ExportRecoveryUiState

/**
 * What the new editors' export shows (UI refresh phase 6; design system ExportPhone,
 * ExportPhoneResult, ExportDesktop, ExportDesktopStates, ExportList): the host's export state and
 * actions, unchanged in meaning from what the old `SaveExportSheetShell` took. The hosts still own
 * the export itself (Session, MediaStore / Photos / folder, permissions, share); this only says what
 * to draw and which host action each control calls.
 *
 * [EditorScreen] gets it through [EditorExportBinding] and draws it as the phone shell's Sheet or the
 * inspector shell's export page ([EditorExportSheet], [editorInspectorExportPage]).
 */
@Stable
class EditorExportPanel(
    /** The Session's counts, as the old sheet read them (D5: the Session is the source of truth). */
    val recovery: ExportRecoveryUiState,
    /** One row per photo of the batch, in batch order ([editorExportItems]). */
    items: List<EditorExportItem>,
    val format: ImageFormat,
    /** JPEG quality 20–100 in steps of 20 (PNG keeps it, disabled). */
    val quality: Int,
    val destination: EditorExportDestination,
    /** Writes the format preference, as the old sheet's format chips did. */
    val onFormatChange: (ImageFormat) -> Unit,
    /** Writes the quality preference at each step the slider lands on, as the old slider did. */
    val onQualityChange: (Int) -> Unit,
    /** Export (before the export): the host's start path (Android below API 29 asks for storage first). */
    val onExport: () -> Unit,
    /** Cancel export (while it runs). */
    val onCancel: () -> Unit,
    /** Retry failed (after a failure or a cancel): redoes the failed and the never-done photos. */
    val onRetryFailed: () -> Unit,
    /** Share after the export (Android, iOS); null where the platform has none (Desktop). */
    val share: EditorExportAction? = null,
    /** View the result: "View in gallery" (Android), "View in folder" (Desktop); null on iOS. */
    val view: EditorExportAction? = null,
    /** False while the host cannot start an export (a running import): Export is disabled. */
    val startEnabled: Boolean = true,
    /** The row's photo, filling the box the row gives it; the default loads the product thumb. */
    val thumbnail: (@Composable (EditorExportItem) -> Unit)? = null,
    /**
     * False when the job in [recovery] ran on other photos, or drew them with another watermark or
     * placement, than the batch has now ([editorExportResultApplies]). A finished result is then not
     * shown: the export is at its before-export moment for the batch as it is (the job itself is left
     * as it is, and a running one shows as it runs).
     */
    val resultApplies: Boolean = true,
    /**
     * False when the watermark has nothing to draw ([hasExportableMark]): every photo would fail, so
     * Export, Share beside it and Retry failed are disabled and the before-export moment says why.
     */
    val hasMark: Boolean = true,
    /**
     * Share without saving (ADR-0050), beside Export before the export: the host renders the batch
     * through the same export path into app-private storage and opens the system share sheet; no copy
     * lands in the gallery. Null where the host has none (Desktop).
     */
    val shareWithoutSaving: EditorExportAction? = null,
    /**
     * True when the job in [recovery] was a share-without-saving run: its outputs exist only for
     * sharing. The result then names that destination and offers [saveCopy] instead of [view].
     */
    val shareOnly: Boolean = false,
    /** After a share-without-saving run that rendered a photo: export the batch to the gallery as well ("Save to gallery"). */
    val saveCopy: EditorExportAction? = null,
) {
    /** Whether Export, Share beside it and Retry failed can run now. */
    val canStart: Boolean get() = startEnabled && hasMark

    /** Whether the export shows a share-without-saving run (running or its result), not the before-export moment. */
    val showsShareOnly: Boolean get() = editorExportShowsShareOnly(shareOnly, stage)

    val stage: EditorExportStage get() = editorExportStage(recovery).let {
        if (it != EditorExportStage.Running && !resultApplies) EditorExportStage.Ready else it
    }
    val running: Boolean get() = stage == EditorExportStage.Running

    /** One row per photo of the batch; without marks while a result that no longer applies is not shown. */
    val items: List<EditorExportItem> = if (resultApplies || editorExportStage(recovery) == EditorExportStage.Running) {
        items
    } else {
        items.map { it.copy(state = EwmExportItemState.Idle, failure = null) }
    }
}

/** Whether a share-without-saving job ([shareOnly]) shows at [stage]: from the run on, never before the export. */
fun editorExportShowsShareOnly(shareOnly: Boolean, stage: EditorExportStage): Boolean =
    shareOnly && stage != EditorExportStage.Ready

/** Whether a finished job that drew with [run] (null: none recorded) is what exporting [batch] with [waterMark] would give now. */
fun editorExportResultApplies(run: ExportRun?, waterMark: WaterMark, batch: List<ImageInfo>): Boolean =
    run == null || run.matches(waterMark, batch)

/** Whether an export can draw this watermark: Sticker mode with "None" chosen has no picture to draw. */
fun WaterMark.hasExportableMark(): Boolean = markMode != WatermarkMode.Image || iconUri.value.isNotBlank()

/**
 * A host action after the export, and whether it can run now (an output exists). One that cannot is
 * not drawn: a result that saved nothing has no next step but Retry failed.
 */
@Immutable
class EditorExportAction(val enabled: Boolean, val onClick: () -> Unit)

/** Where the export writes (guide 09 "导出目标"); it names the destination line and the result actions. */
@Immutable
sealed interface EditorExportDestination {
    /** Android: the device album (Pictures/EasyWaterMark). */
    data object Album : EditorExportDestination

    /** iOS: Photos. */
    data object Photos : EditorExportDestination

    /** Desktop: a folder the user picks; [path] as shown, [onChoose] the folder dialog. */
    class Folder(val path: String, val onChoose: () -> Unit) : EditorExportDestination
}

/** One photo of the export: its name split for the ExportList row, pixel size, and state. */
@Immutable
data class EditorExportItem(
    val key: String,
    val ref: MediaRef,
    /**
     * The file name's stem, or null when the photo has no name the user knows (an Android `content:`
     * URI, an iOS working copy): the row then says "Photo N of M".
     */
    val stem: String?,
    /** The extension with its dot ("" when none). */
    val extension: String,
    /** The pixel size; both 0 while it is not known (the row then shows no size). */
    val widthPx: Int,
    val heightPx: Int,
    val state: EwmExportItemState,
    /** Why it failed (only for [EwmExportItemState.Failed]); never the exception text (I0). */
    val failure: ExportFailureUserKind? = null,
)

/** The six moments of an export (ExportList "整批"). */
enum class EditorExportStage {
    /** Before the export: options enabled, 导出. */
    Ready,

    /** Running: options disabled, progress, 取消导出; the Sheet is locked and ‹ disabled. */
    Running,

    /** Every photo exported. */
    Done,

    /** Some exported, some failed. */
    Partial,

    /** None exported, some failed. */
    AllFailed,

    /** Stopped by Cancel export before every photo was done. */
    Cancelled,
}

/** The [EditorExportStage] of the Session's counts. */
fun editorExportStage(recovery: ExportRecoveryUiState): EditorExportStage = when {
    recovery.isExporting -> EditorExportStage.Running
    !recovery.isFinished || recovery.totalCount <= 0 -> EditorExportStage.Ready
    recovery.isCancelled -> EditorExportStage.Cancelled
    recovery.failureCount > 0 && recovery.successCount > 0 -> EditorExportStage.Partial
    recovery.failureCount > 0 -> EditorExportStage.AllFailed
    recovery.successCount > 0 -> EditorExportStage.Done
    else -> EditorExportStage.Ready
}

/** The summary's icon for [stage] (ExportList "整批"). */
internal fun editorExportBatchStatus(stage: EditorExportStage): EwmExportBatchStatus = when (stage) {
    EditorExportStage.Ready, EditorExportStage.Running -> EwmExportBatchStatus.None
    EditorExportStage.Done -> EwmExportBatchStatus.Done
    EditorExportStage.Partial, EditorExportStage.AllFailed -> EwmExportBatchStatus.Failed
    EditorExportStage.Cancelled -> EwmExportBatchStatus.Cancelled
}

/** Whether "Retry failed" shows at the summary's end: after a failure or a cancel, as the old sheet's `showRetryFailed`. */
internal fun editorExportShowsRetry(stage: EditorExportStage): Boolean =
    stage == EditorExportStage.Partial || stage == EditorExportStage.AllFailed || stage == EditorExportStage.Cancelled

/**
 * [path] whole when it [fits], else shortened in the middle so the folder that receives the files stays
 * readable: the longest start that fits, "…", then the last segment with its separator (`/` or `\`).
 * Only when that segment does not fit on its own is it cut, at its end. Never splits a surrogate pair.
 */
internal fun editorShortenPath(path: String, fits: (String) -> Boolean): String {
    if (fits(path)) return path
    val whole = path.trimEnd('/', '\\')
    val separator = whole.lastIndexOfAny(charArrayOf('/', '\\'))
    if (separator > 0) {
        val tail = "\u2026" + whole.substring(separator)
        if (fits(tail)) return longestStart(whole.substring(0, separator)) { fits(it + tail) } + tail
    }
    return longestStart(whole.substring(separator + 1)) { fits("$it\u2026") } + "\u2026"
}

/** The longest start of [text] that [fits]; "" when none does. */
private fun longestStart(text: String, fits: (String) -> Boolean): String {
    var low = 0
    var high = text.length
    while (low < high) {
        var mid = (low + high + 1) / 2
        if (mid < text.length && text[mid - 1].isHighSurrogate()) mid += 1
        if (mid > high) break
        if (fits(text.substring(0, mid))) low = mid else high = mid - 1
    }
    return text.substring(0, low)
}

/**
 * The rows of [images] (the Session's batch, whose `jobState` the export loop mutates in place:
 * call this on each export tick). [running] is the Session's `isSaving`. [jobOf] lets a host show a
 * state of its own for a photo (iOS: a render that has not reached Photos yet).
 *
 * While running: the photos being exported turn, done ones check, ones that failed in this run show
 * their reason, the rest wait. After: done and failed as they ended; a cancelled or never-reached
 * photo has no mark. Before: no marks.
 *
 * Photos start in batch order, so a failure before the last turning one is from this run. One after
 * it is from this run only when several photos run at once ([parallel]: the host's port allows more
 * than one): the later photo may end first. A serial run never has that.
 */
fun editorExportItems(
    images: List<ImageInfo>,
    running: Boolean,
    finished: Boolean,
    parallel: Boolean = false,
    jobOf: (ImageInfo) -> JobState = { it.jobState },
): List<EditorExportItem> {
    val jobs = images.map(jobOf)
    val lastBusy = jobs.indexOfLast { it is JobState.Ing }
    return images.mapIndexed { index, info ->
        val job = jobs[index]
        val code = (job as? JobState.Failure)?.result?.code ?: info.result?.code
        val cancelled = job is JobState.Failure && code == ExportErrorCodes.CANCELLED
        val state = when {
            running -> when {
                job is JobState.Ing -> EwmExportItemState.Busy
                job is JobState.Success -> EwmExportItemState.Done
                job is JobState.Failure && !cancelled && (parallel || lastBusy < 0 || index < lastBusy) -> EwmExportItemState.Failed
                else -> EwmExportItemState.Waiting
            }
            finished -> when {
                job is JobState.Success -> EwmExportItemState.Done
                job is JobState.Failure && !cancelled -> EwmExportItemState.Failed
                else -> EwmExportItemState.Idle
            }
            else -> EwmExportItemState.Idle
        }
        val (stem, extension) = editorFileNameParts(info.uri)
        val sized = editorPixelSizeKnown(info.width, info.height)
        EditorExportItem(
            key = info.uri.value,
            ref = info.uri,
            stem = stem,
            extension = extension.orEmpty(),
            widthPx = if (sized) info.width else 0,
            heightPx = if (sized) info.height else 0,
            state = state,
            failure = if (state == EwmExportItemState.Failed) ExportRecoveryUi.kindOfCode(code) else null,
        )
    }
}
