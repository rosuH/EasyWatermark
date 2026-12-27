package me.rosuh.easywatermark.session

import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.render.DesktopImageDecoder
import java.io.File
import javax.imageio.ImageIO

/**
 * Desktop **import-only** selection seam used by Open / Add more / Drop.
 *
 * Builds Session [ImageInfo] lists and commits [AppIntent.EnterEditor].
 * Does **not** choose export destinations or call [ExportPipelinePort] / [WatermarkSessionViewModel.exportAndAwait].
 *
 * [ImageInfo.width]/[ImageInfo.height] come from the image header (ImageIO reader, no full decode):
 * the toolbar shows them, and the preview prepares the watermark for the right width with them.
 */
object DesktopSessionImport {

    /** The photos in [files]; their sizes stay unknown until [readSizes]. */
    fun imageInfosFromFiles(files: List<File>): List<ImageInfo> =
        files.map { ImageInfo(uri = MediaRef(it.absolutePath)) }

    /**
     * Reads the sizes of the Session's photos that have none yet, a few headers at a time, and sets
     * them on the Session's own objects. Returns whether it set any.
     */
    suspend fun readSizes(session: WatermarkSessionViewModel): Boolean {
        fun unknown() = session.launchScreenUiStateFlow.value.selectedImageList.filterNot { it.hasSize() }
        val sizes = readSizes(unknown())
        return withContext(Dispatchers.Main.immediate) {
            unknown().count { it.takeSize(sizes[it.uri]) } > 0
        }
    }

    private suspend fun readSizes(photos: List<ImageInfo>): Map<MediaRef, IntSize?> {
        val headers = Dispatchers.IO.limitedParallelism(PARALLEL_HEADERS)
        return coroutineScope {
            photos.map { photo -> async(headers) { photo.uri to probeImageSize(File(photo.uri.value)) } }
                .awaitAll()
                .toMap()
        }
    }

    private fun ImageInfo.hasSize() = width > 1 || height > 1

    private fun ImageInfo.takeSize(size: IntSize?): Boolean {
        if (size == null) return false
        width = size.width
        height = size.height
        return true
    }

    /**
     * The size [file] has when shown upright, as the export writes it, from its header alone; null when
     * the header cannot be read, so that nobody works with a made-up shape.
     */
    internal fun probeImageSize(file: File): IntSize? = try {
        val stored = ImageIO.createImageInputStream(file)?.use { stream ->
            ImageIO.getImageReaders(stream).asSequence().firstOrNull()?.let { reader ->
                try {
                    reader.input = stream
                    IntSize(reader.getWidth(0), reader.getHeight(0))
                } finally {
                    reader.dispose()
                }
            }
        }
        stored?.takeIf { it.width > 0 && it.height > 0 }?.let { size ->
            // 5..8 are the EXIF orientations that lie on their side.
            if (DesktopImageDecoder.exifOrientation(file) >= 5) IntSize(size.height, size.width) else size
        }
    } catch (_: Exception) {
        null
    }

    /**
     * [append]=false replaces the selection (Launch Open).
     * [append]=true keeps existing order and appends paths not already present (Add more / Drop).
     */
    fun mergeSelection(
        existing: List<ImageInfo>,
        incoming: List<ImageInfo>,
        append: Boolean,
    ): List<ImageInfo> {
        if (!append || existing.isEmpty()) return incoming
        val seen = existing.map { it.uri.value }.toMutableSet()
        val out = existing.toMutableList()
        for (info in incoming) {
            if (seen.add(info.uri.value)) out.add(info)
        }
        return out
    }

    /**
     * Production import path: merge → [AppIntent.EnterEditor] only.
     * Callers must not start export after this for Open/Add/Drop. Only the photo the editor opens on
     * has its size then; the caller goes on with [readSizes].
     *
     * @return the committed selection (empty if [files] empty).
     */
    suspend fun commitImport(
        session: WatermarkSessionViewModel,
        files: List<File>,
        existingSelection: List<ImageInfo>,
        append: Boolean,
        waterMark: WaterMark,
    ): List<ImageInfo> {
        if (files.isEmpty()) return existingSelection
        val selected = mergeSelection(
            existingSelection,
            imageInfosFromFiles(files),
            append = append,
        )
        if (selected.isEmpty()) return selected
        // The first photo is the one the editor opens on; it does not wait for the others.
        selected.first().let { focus ->
            if (!focus.hasSize()) focus.takeSize(readSizes(listOf(focus))[focus.uri])
        }
        publishBatch(session, selected, waterMark)
        return selected
    }

    /**
     * Publishes a changed batch (Open, Add more, Drop, a photo removed) the way the Android and iOS
     * hosts do, through [WatermarkSessionViewModel.publishEditorSelectionIf]: unless an export runs,
     * the batch starts with no export status. A photo kept from a finished export would otherwise
     * still be [me.rosuh.easywatermark.data.model.JobState.Success], and the next export of the
     * changed batch would skip it without writing a file.
     *
     * @param focus the photo to make current; null keeps EnterEditor's first photo.
     */
    suspend fun publishBatch(
        session: WatermarkSessionViewModel,
        selected: List<ImageInfo>,
        waterMark: WaterMark,
        focus: MediaRef? = null,
    ) {
        session.publishEditorSelectionIf(
            stillValid = { true },
            selected = selected,
            waterMark = waterMark,
            focusUriIfNotFirst = focus,
        )
    }

    private const val PARALLEL_HEADERS = 8
}
