package me.rosuh.easywatermark.render

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/** Editor-preview chrome: wait slot or atomic two-layer live paint. */
enum class OverlayPreviewChrome {
    EditorEmpty,
    WaitThumb,
    WaitEmpty,
    LiveLayers,
}

/**
 * Pure gate for the editor main preview.
 *
 * [OverlayPreviewChrome.LiveLayers] only when a preview-resolution photo and a matching
 * overlay cell can appear together. A cell must match the displayed photo width, because
 * text and stickers are sized by it. A late cell never publishes
 * a bare Source / Library photo — wait chrome stays thumb or empty.
 */
@OptIn(ExperimentalObjCRefinement::class)
@HiddenFromObjC
object OverlayPreviewPolicy {

    fun decide(
        selectedPath: String?,
        photoPath: String?,
        photoWidth: Int?,
        cellReadyForWidth: Int?,
        hasThumb: Boolean,
    ): OverlayPreviewChrome {
        if (selectedPath.isNullOrBlank()) return OverlayPreviewChrome.EditorEmpty
        if (canPublishLivePhoto(selectedPath, photoPath, photoWidth, cellReadyForWidth)) {
            return OverlayPreviewChrome.LiveLayers
        }
        return if (hasThumb) OverlayPreviewChrome.WaitThumb else OverlayPreviewChrome.WaitEmpty
    }

    fun canPublishLivePhoto(
        selectedPath: String?,
        photoPath: String?,
        photoWidth: Int?,
        cellReadyForWidth: Int?,
    ): Boolean {
        if (selectedPath.isNullOrBlank() || photoPath.isNullOrBlank()) return false
        if (photoPath != selectedPath) return false
        val width = photoWidth ?: return false
        if (width <= 0) return false
        return cellMatchesDisplayedWidth(width, cellReadyForWidth)
    }

    fun cellMatchesDisplayedWidth(
        displayedWidth: Int,
        cellReadyForWidth: Int?,
    ): Boolean {
        val ready = cellReadyForWidth ?: return false
        if (ready <= 0 || displayedWidth <= 0) return false
        return ready == displayedWidth
    }
}
