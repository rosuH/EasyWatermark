package me.rosuh.easywatermark.ui.image

import me.rosuh.easywatermark.data.model.MediaRef

/**
 * Coil `data` for product UI chrome thumbs (ADR-0028).
 *
 * Platform Fetchers map this to MediaStore (Android) or a file source
 * (Desktop/iOS JPEG/PNG → Coil/Skia size; iOS HEIC → ImageIO). Never bare full content open.
 * [maxEdgePx] is part of the memory-cache key so consumers that ask for the same edge share
 * entries.
 */
data class ProductThumb(
    val ref: MediaRef,
    val maxEdgePx: Int = UI_THUMB_MAX_EDGE,
    val purpose: Purpose = Purpose.Chrome,
) {
    enum class Purpose {
        /** Gallery / filmstrip / save-sheet / icon preview. */
        Chrome,
    }

    companion object {
        /**
         * Shared UI thumb long-edge (px): filmstrip, save sheet and comparable chrome use one
         * edge so they hit the same Coil memory entries (ADR-0028).
         */
        const val UI_THUMB_MAX_EDGE: Int = 128
    }
}
