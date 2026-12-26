package me.rosuh.easywatermark.session

import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.ui.Image
import java.io.File
import javax.imageio.ImageIO

/**
 * Desktop **import-only** selection seam used by Open / Add more / Drop.
 *
 * Builds Session [ImageInfo] lists and commits [AppIntent.EnterEditor].
 * Does **not** choose export destinations or call [ExportPipelinePort] / [WatermarkSessionViewModel.exportAndAwait].
 *
 * Populates [ImageInfo.width]/[ImageInfo.height] from the image header (ImageIO reader, no full
 * decode) so [me.rosuh.easywatermark.render.PreviewResolutionPolicy.committedMaxEdgePxForFit] can
 * size the light preview to the Fit rect on large screens.
 */
object DesktopSessionImport {

    fun imageInfosFromFiles(files: List<File>): List<ImageInfo> =
        files.map { file ->
            val (w, h) = probeImageSize(file)
            ImageInfo(
                uri = MediaRef(file.absolutePath),
                width = w,
                height = h,
            )
        }

    /**
     * Best-effort header probe of the upright size: the EXIF rotation [DesktopImageDecoder] bakes in is
     * applied, so the size shown before an export is the one the export writes. Returns (1, 1) if the
     * format is unknown so Fit policy falls back to container-only buckets rather than inventing
     * geometry.
     */
    internal fun probeImageSize(file: File): Pair<Int, Int> {
        if (!file.isFile) return 1 to 1
        return try {
            ImageIO.createImageInputStream(file).use { stream ->
                if (stream == null) return 1 to 1
                val readers = ImageIO.getImageReaders(stream)
                if (!readers.hasNext()) return 1 to 1
                val reader = readers.next()
                try {
                    reader.input = stream
                    val w = reader.getWidth(0)
                    val h = reader.getHeight(0)
                    when {
                        w <= 0 || h <= 0 -> 1 to 1
                        exifSwapsDimensions(file) -> h to w
                        else -> w to h
                    }
                } finally {
                    reader.dispose()
                }
            }
        } catch (_: Exception) {
            1 to 1
        }
    }

    /** EXIF orientations 5–8 stand the photo on its side. Reads the JPEG's leading segments only. */
    private fun exifSwapsDimensions(file: File): Boolean {
        val head = file.inputStream().use { it.readNBytes(EXIF_SCAN_BYTES) }
        return DesktopImageDecoder.parseExifOrientation(head) in 5..8
    }

    /** Room for the EXIF segment (at most 64 KB) behind a few others, such as JFIF or a colour profile. */
    private const val EXIF_SCAN_BYTES = 256 * 1024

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

    fun galleryRows(selected: List<ImageInfo>): List<Image> =
        selected.mapIndexed { i, info ->
            val f = File(info.uri.value)
            Image(
                id = i,
                uri = info.uri,
                name = f.name.ifEmpty { info.uri.value },
                size = if (f.isFile) f.length() else 0L,
                date = if (f.isFile) f.lastModified() else 0L,
                check = true,
            )
        }

    /**
     * Production import path: merge → [AppIntent.EnterEditor] only.
     * Callers must not start export after this for Open/Add/Drop.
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
            gallerySnapshot = galleryRows(selected),
        )
    }
}
