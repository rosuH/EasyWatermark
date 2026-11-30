package me.rosuh.easywatermark.ui.editor.tools.sticker

import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_film_original
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_hand_mine
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_hand_no_repost
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_hand_signature
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_label_private
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_copyright
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_no_ai
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_no_repost
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_original
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_receipt_sample
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_no_repost
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_original_v2
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_rights
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_theft
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_tape_do_not_copy
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_y2k_original
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_film_original
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_hand_mine
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_hand_no_repost
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_hand_signature
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_label_private
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_poster_copyright
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_poster_no_ai
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_poster_no_repost
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_poster_original
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_receipt_sample
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_seal_no_repost
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_seal_original
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_seal_rights
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_seal_theft
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_tape_do_not_copy
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_y2k_original
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

/** The four families of the built-in set (Stickers asset page); each one fills one library row. */
enum class StickerFamily { Cut, Hand, Seal, Poster }

/**
 * The 16 built-in stickers of the phone editor (ADR-0041-A8 as implemented in UI refresh phase 4),
 * in display order: family by family, Cut · Hand · Seal · Poster. Raster art, drawn untinted; the
 * art carries its own colour and die-cut edge. [key] names the drawable (`ic_sticker_<key>.webp`;
 * `seal_original` is `ic_sticker_seal_original_v2.webp`) and the label (`sticker_label_<key>`).
 *
 * The old 12-entry `ui.compose.BuiltInSticker` still serves the old editor behind the debug switch
 * until phase 7; the two sets share only the key `seal_original`, whose art changed: the new art has
 * its own drawable so the old path keeps drawing, and writing to its unversioned file, the old art.
 *
 * Migration (lead's ruling on ADR-0041-A9, which stays unsigned): nothing is migrated. A watermark
 * that still points at an old built-in file keeps rendering from that persisted PNG until the user
 * picks another sticker, and no tile shows as applied for it. A pick writes the new art at
 * [storageKey]'s file, a name no old build ever wrote: an old cached PNG (above all the old
 * `seal_original`, same key, different art) can never be reused for a new pick, and a pick always
 * changes the watermark's path, so no preview cache keyed by path keeps the old pixels.
 */
enum class BuiltInSticker(
    val key: String,
    val family: StickerFamily,
    val drawable: DrawableResource,
    val label: StringResource,
) {
    TapeDoNotCopy("tape_do_not_copy", StickerFamily.Cut, Res.drawable.ic_sticker_tape_do_not_copy, Res.string.sticker_label_tape_do_not_copy),
    ReceiptSample("receipt_sample", StickerFamily.Cut, Res.drawable.ic_sticker_receipt_sample, Res.string.sticker_label_receipt_sample),
    LabelPrivate("label_private", StickerFamily.Cut, Res.drawable.ic_sticker_label_private, Res.string.sticker_label_label_private),
    FilmOriginal("film_original", StickerFamily.Cut, Res.drawable.ic_sticker_film_original, Res.string.sticker_label_film_original),
    HandMine("hand_mine", StickerFamily.Hand, Res.drawable.ic_sticker_hand_mine, Res.string.sticker_label_hand_mine),
    HandSignature("hand_signature", StickerFamily.Hand, Res.drawable.ic_sticker_hand_signature, Res.string.sticker_label_hand_signature),
    HandNoRepost("hand_no_repost", StickerFamily.Hand, Res.drawable.ic_sticker_hand_no_repost, Res.string.sticker_label_hand_no_repost),
    Y2kOriginal("y2k_original", StickerFamily.Hand, Res.drawable.ic_sticker_y2k_original, Res.string.sticker_label_y2k_original),
    // Its own drawable: the old editor's `seal_original` still draws (and persists) the old art from
    // `ic_sticker_seal_original` until phase 7 removes it.
    SealOriginal("seal_original", StickerFamily.Seal, Res.drawable.ic_sticker_seal_original_v2, Res.string.sticker_label_seal_original),
    SealNoRepost("seal_no_repost", StickerFamily.Seal, Res.drawable.ic_sticker_seal_no_repost, Res.string.sticker_label_seal_no_repost),
    SealTheft("seal_theft", StickerFamily.Seal, Res.drawable.ic_sticker_seal_theft, Res.string.sticker_label_seal_theft),
    SealRights("seal_rights", StickerFamily.Seal, Res.drawable.ic_sticker_seal_rights, Res.string.sticker_label_seal_rights),
    PosterCopyright("poster_copyright", StickerFamily.Poster, Res.drawable.ic_sticker_poster_copyright, Res.string.sticker_label_poster_copyright),
    PosterNoAi("poster_no_ai", StickerFamily.Poster, Res.drawable.ic_sticker_poster_no_ai, Res.string.sticker_label_poster_no_ai),
    PosterOriginal("poster_original", StickerFamily.Poster, Res.drawable.ic_sticker_poster_original, Res.string.sticker_label_poster_original),
    PosterNoRepost("poster_no_repost", StickerFamily.Poster, Res.drawable.ic_sticker_poster_no_repost, Res.string.sticker_label_poster_no_repost),
    ;

    /**
     * The id the hosts' deterministic built-in file is named after (Android `icon-builtin-<id>.png`
     * through `writeOwnedPng(fixedId = "builtin-<id>")`, Desktop `persistBuiltInPng(key = <id>)`, iOS
     * `icon_builtin_<id>.png`). Versioned so it never names a file of the old set; see the class KDoc.
     */
    val storageKey: String get() = "$STORAGE_PREFIX$key"

    /** Whether this sticker's own file is [ref] (either platform spelling of the deterministic name). */
    fun matches(ref: MediaRef): Boolean {
        val fileName = ref.value.substringAfterLast('/').substringAfterLast('\\')
        return fileName == "icon-builtin-$storageKey.png" || fileName == "icon_builtin_$storageKey.png"
    }

    /** Whether this sticker starts its family's row in the library. */
    val familyStart: Boolean get() = entries.firstOrNull { it.family == family } == this

    companion object {
        /** The art set 2 prefix of [storageKey]; bump it only if the art under a key changes again. */
        private const val STORAGE_PREFIX = "v2-"

        /** The built-in whose file [ref] is, or null (no sticker, a user sticker, or a file of the old set). */
        fun fromIcon(ref: MediaRef): BuiltInSticker? = if (ref.isEmpty()) null else entries.firstOrNull { it.matches(ref) }
    }
}
