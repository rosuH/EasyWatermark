package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import me.rosuh.easywatermark.data.model.Sticker

/**
 * The host's sticker library for the phone editor's sticker panels (UI refresh phase 4): the user's
 * own stickers and what can be done with them, each callback backed by the host's existing
 * persistence (Android `MainViewModel`, Desktop `DesktopIconPersistence`, iOS `IosIconPersistence`).
 * It replaces the old host composable slot (`iconOption`), which needed the old editor's docked
 * overlay. Every callback is fire-and-forget from the UI thread; results come back as a new
 * [stickers] list or a new watermark.
 */
@Stable
class EditorStickerBinding private constructor(
    /** The user's own stickers, newest first (the host's catalog order). */
    val stickers: List<Sticker>,
    /**
     * Apply a built-in: [bitmap] is its art rasterised at the pipeline's icon edge; the host encodes
     * it as PNG, writes it to the deterministic file of [BuiltInSticker.storageKey] (overwriting) and
     * swaps only the watermark's icon.
     */
    val onApplyBuiltIn: (sticker: BuiltInSticker, bitmap: ImageBitmap) -> Unit,
    /** Apply one of the user's stickers (marks it used; swaps only the icon). */
    val onApplyUser: (Sticker) -> Unit,
    /** Open the platform picker; the imported image joins the library first and is applied. */
    val onImport: () -> Unit,
    /** Delete these user stickers (already confirmed); a deleted applied sticker clears the watermark. */
    val onDelete: (List<Sticker>) -> Unit,
    /** Re-read the catalog (the panel asks when it appears, as the old sticker control did). */
    val onReload: () -> Unit,
    internal val handoff: EditorStickerHandoff?,
) {
    constructor(
        stickers: List<Sticker>,
        onApplyBuiltIn: (sticker: BuiltInSticker, bitmap: ImageBitmap) -> Unit,
        onApplyUser: (Sticker) -> Unit,
        onImport: () -> Unit,
        onDelete: (List<Sticker>) -> Unit,
        onReload: () -> Unit,
    ) : this(stickers, onApplyBuiltIn, onApplyUser, onImport, onDelete, onReload, handoff = null)

    /** The same binding carrying the editor's [handoff] (attached by `EditorScreen`, not by hosts). */
    internal fun withHandoff(handoff: EditorStickerHandoff): EditorStickerBinding =
        EditorStickerBinding(stickers, onApplyBuiltIn, onApplyUser, onImport, onDelete, onReload, handoff)

    companion object {
        /** No library: hosts or tests that have none (the panels still show 无 and the built-ins). */
        val Empty: EditorStickerBinding = EditorStickerBinding(emptyList(), { _, _ -> }, {}, {}, {}, {})
    }
}

/**
 * What the sticker row hands to the library it opens: a long press on one of the user's stickers
 * opens the library in manage mode with that sticker ticked (StickerGrid "进入管理"). Remembered by
 * `EditorScreen` so it outlives the row's leaving composition when the dock expands.
 */
@Stable
class EditorStickerHandoff {
    /** The user sticker id the next library opening starts manage mode with, or null. */
    internal var manageWith: String? by mutableStateOf(null)
}
