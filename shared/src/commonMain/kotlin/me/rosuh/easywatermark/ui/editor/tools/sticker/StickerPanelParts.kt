package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.sticker_all_open
import me.rosuh.easywatermark.shared.generated.resources.sticker_import
import me.rosuh.easywatermark.shared.generated.resources.sticker_none
import me.rosuh.easywatermark.shared.generated.resources.sticker_section_builtin
import me.rosuh.easywatermark.shared.generated.resources.sticker_section_mine
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.image.productThumbCacheKey
import me.rosuh.easywatermark.ui.image.rememberProductThumbFade
import me.rosuh.easywatermark.ui.image.rememberProductThumbFadePainter
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import org.jetbrains.compose.resources.stringResource

// Shared by the sticker row (ContentStickerToolPanel), the library (StickerLibraryPanel) and the
// inspector group (ContentStickerInspectorGroup).
// Grid keys: a BuiltInSticker for a built-in, the Sticker id (String) for one of the user's own.

/** The applied icon is a file the library does not hold (an old built-in, a sticker deleted elsewhere): no tile, not even 无, is applied. */
internal object UnmatchedSticker

/**
 * The grid key of the sticker [waterMark] shows: null for no sticker (无 applied), a
 * [BuiltInSticker], a user sticker's id, or [UnmatchedSticker].
 */
internal fun appliedStickerKey(waterMark: WaterMark, mine: List<Sticker>): Any? {
    val icon = waterMark.iconUri
    if (icon.value.isBlank()) return null
    BuiltInSticker.fromIcon(icon)?.let { return it }
    return mine.firstOrNull { it.icon.value == icon.value }?.id ?: UnmatchedSticker
}

/** Apply the sticker behind grid [key]: a built-in is rasterised from its [painter] for the host to persist. */
internal fun EditorStickerBinding.apply(key: Any, painter: Painter?, mine: List<Sticker>) {
    when (key) {
        is BuiltInSticker -> if (painter != null) onApplyBuiltIn(key, painter.toStickerBitmap())
        is String -> mine.firstOrNull { it.id == key }?.let(onApplyUser)
    }
}

/** The texts StickerGrid draws (StickerGrid "使用方提供", guide 11). */
@Composable
internal fun stickerGridLabels(): EwmStickerGridLabels {
    val all = stringResource(Res.string.sticker_all_open)
    return EwmStickerGridLabels(
        none = stringResource(Res.string.sticker_none),
        import = stringResource(Res.string.sticker_import),
        all = all,
        allDescription = all,
        mine = stringResource(Res.string.sticker_section_mine),
        builtIn = stringResource(Res.string.sticker_section_builtin),
    )
}

/**
 * A user sticker's art as a painter, through the product Coil path (ADR-0028) with the same
 * request and memory-cache key as `ProductAsyncImage`, so the old surfaces and these tiles share
 * one decoded thumb, and with its fade in.
 */
@Composable
internal fun rememberUserStickerPainter(ref: MediaRef): Painter {
    val context = LocalPlatformContext.current
    val request = remember(ref.value) {
        val edge = ProductThumb.UI_THUMB_MAX_EDGE
        val cacheKey = productThumbCacheKey(ref.value, edge)
        ImageRequest.Builder(context)
            .data(ProductThumb(ref, edge))
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(cacheKey)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .size(edge)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .crossfade(false)
            .build()
    }
    // A real load fades in like every product thumb; a memory-cache hit is drawn at once.
    val fade = rememberProductThumbFade()
    val painter = rememberAsyncImagePainter(model = request, onState = fade::onState, contentScale = ContentScale.Fit)
    return rememberProductThumbFadePainter(painter, fade)
}

/** Test tags of the sticker panels: `editorPanel-content-sticker…` (the library lives under the Content tool). */
internal object StickerTags {
    fun control(name: String): String = EditorTestTags.panelControl(EditorTool.Content, name)

    val Row = control("stickerRow")
    val None = control("sticker-none")
    val Import = control("sticker-import")
    val All = control("sticker-all")
    fun tile(key: Any): String = control(
        when (key) {
            is BuiltInSticker -> "sticker-${key.key}"
            else -> "sticker-user-$key"
        },
    )

    val Manage = control("stickers-manage")
    val SelectAll = control("stickers-selectAll")
    val ManageDone = control("stickers-manageDone")
    val Delete = control("stickers-delete")

    // Old tags kept on the equivalent new nodes (tests, docs/testmap, iOS UI tests and the Maestro journeys in `e2e/flows/` name them).
    const val OldRail = "stickerInlineRail"
    const val OldNone = "stickerClear"
    const val OldImport = "stickerAdd"
    const val OldIconOption = "sharedComposeIconWatermarkOption"
    const val OldExpand = "stickerExpand"
    const val OldManage = "stickerManageToggle"
    const val OldDelete = "stickerManageDeleteSelected"

    /** The old inspector's inline library (ADR-0041 "Expanded/Wide"), on the inspector group's library. */
    const val OldInlinePanel = "stickerInlinePanel"
    fun oldBuiltIn(sticker: BuiltInSticker) = "stickerBuiltIn_${sticker.key}"
    fun oldUser(id: String) = "stickerUser_$id"
}
