package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_grid_label
import me.rosuh.easywatermark.shared.generated.resources.preview_selection_done
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_batch_confirm
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_selected
import me.rosuh.easywatermark.shared.generated.resources.sticker_delete_title
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_user
import me.rosuh.easywatermark.shared.generated.resources.sticker_manage
import me.rosuh.easywatermark.shared.generated.resources.sticker_select_all
import me.rosuh.easywatermark.shared.generated.resources.sticker_selected_count
import me.rosuh.easywatermark.shared.generated.resources.template_delete
import me.rosuh.easywatermark.shared.generated.resources.tips_cancel_dialog
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManageBar
import me.rosuh.easywatermark.ui.kit.inputs.EwmCheckbox
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// The library's parts shared by the expanded dock (StickerLibraryPanel) and the inspector's Content
// group in sticker mode (ContentStickerInspectorGroup): the grid's items, manage mode's selection
// rules, its bar, pencil and delete button with their tags, the delete confirmation's texts and the
// pointer's context menu. Grid keys as in StickerPanelParts: a BuiltInSticker, or a user sticker's id.

/** The grid's items for one composition: the built-ins with the painters a pick rasterises from, and the user's own. */
@Immutable
internal class StickerGridContent(
    val builtIns: List<EwmStickerGridItem>,
    val mine: List<EwmStickerGridItem>,
    private val painters: Map<BuiltInSticker, Painter>,
) {
    /** The painter of a built-in [key], for [EditorStickerBinding.apply]; null for a user sticker. */
    fun painter(key: Any): Painter? = (key as? BuiltInSticker)?.let { painters[it] }
}

@Composable
internal fun stickerGridContent(mine: List<Sticker>): StickerGridContent {
    val painters = BuiltInSticker.entries.associateWith { painterResource(it.drawable) }
    val builtIns = BuiltInSticker.entries.map { sticker ->
        EwmStickerGridItem(sticker, stringResource(sticker.label), painters[sticker], familyStart = sticker.familyStart)
    }
    val mineItems = mine.mapIndexed { index, sticker ->
        key(sticker.id) {
            EwmStickerGridItem(sticker.id, stringResource(Res.string.sticker_label_user, index + 1), rememberUserStickerPainter(sticker.icon))
        }
    }
    return StickerGridContent(builtIns, mineItems, painters)
}

/** The grid tiles' tags (`editorPanel-content-sticker-…`), the same in the dock's library and the inspector. */
internal val stickerGridTileTag: (EwmStickerGridTile) -> String = { tile ->
    when (tile) {
        EwmStickerGridTile.None -> StickerTags.None
        EwmStickerGridTile.Import -> StickerTags.Import
        EwmStickerGridTile.All -> StickerTags.All
        is EwmStickerGridTile.Sticker -> StickerTags.tile(tile.key)
    }
}

/** Manage mode's tick on [key] flipped: only the user's own stickers (String ids) can be ticked. */
internal fun Set<String>.toggled(key: Any): Set<String> =
    if (key !is String) this else if (key in this) this - key else this + key

/** The select-all Checkbox's state for [manage] over [mine]: none, some or all ticked. */
internal fun stickerSelectAllState(manage: Set<String>, mine: List<Sticker>): ToggleableState = when {
    manage.isEmpty() -> ToggleableState.Off
    mine.all { it.id in manage } -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}

/**
 * Ticks follow the list (StickerGrid "管理中"): deleted stickers drop out, and manage mode ends with
 * the last one. Call while the library is composed.
 */
@Composable
internal fun KeepManageInStep(mine: List<Sticker>, manage: () -> Set<String>?, onManage: (Set<String>?) -> Unit) {
    val current by rememberUpdatedState(manage)
    val set by rememberUpdatedState(onManage)
    LaunchedEffect(mine) {
        val ticked = current() ?: return@LaunchedEffect
        val ids = mine.mapTo(HashSet()) { it.id }
        set(if (ids.isEmpty()) null else ticked.filterTo(HashSet()) { it in ids })
    }
}

/**
 * The manage bar (ADR-0041-A6): the tri-state select-all Checkbox, "n selected" and the check that
 * leaves manage mode ([onManage] with null). It replaces the dock library's title row, and the 我的
 * row in the inspector; the check takes the pencil's place at the pencil's [doneSize], so the row
 * keeps its height and no tile moves.
 */
@Composable
internal fun StickerManageBar(
    manage: Set<String>,
    mine: List<Sticker>,
    onManage: (Set<String>?) -> Unit,
    modifier: Modifier = Modifier,
    doneSize: EwmIconButtonSize = EwmIconButtonSize.Regular,
) {
    val selectAll = stickerSelectAllState(manage, mine)
    val selectAllLabel = stringResource(Res.string.sticker_select_all)
    val doneLabel = stringResource(Res.string.preview_selection_done)
    EwmStickerManageBar(
        count = stringResource(Res.string.sticker_selected_count, manage.size),
        selectAll = {
            EwmCheckbox(
                selectAll,
                onClick = { onManage(if (selectAll == ToggleableState.On) emptySet() else mine.mapTo(HashSet()) { it.id }) },
                modifier = Modifier.testTag(StickerTags.SelectAll).semantics { contentDescription = selectAllLabel },
            )
        },
        done = { EwmIconButton(EwmIcons.Check, doneLabel, { onManage(null) }, Modifier.testTag(StickerTags.ManageDone), size = doneSize) },
        modifier = modifier,
    )
}

/** The pencil that enters manage mode (ADR-0041-A5), carrying its new tag and the old `stickerManageToggle`. */
@Composable
internal fun StickerManageButton(onClick: () -> Unit, size: EwmIconButtonSize) {
    Box(Modifier.testTag(StickerTags.Manage)) {
        EwmStickerGridDefaults.ManageButton(stringResource(Res.string.sticker_manage), onClick, Modifier.testTag(StickerTags.OldManage), size = size)
    }
}

/** 删除（n）, disabled while nothing is ticked, carrying its new tag and the old `stickerManageDeleteSelected`. */
@Composable
internal fun StickerDeleteButton(ticked: Int, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().testTag(StickerTags.OldDelete)) {
        EwmStickerGridDefaults.DeleteButton(
            stringResource(Res.string.sticker_delete_selected, ticked),
            onClick,
            Modifier.testTag(StickerTags.Delete),
            enabled = ticked > 0,
        )
    }
}

/** The delete confirmation's texts (guide 11 "删除贴纸的确认"; the Dialog and the pointer's Popover say the same). */
@Immutable
internal class StickerDeleteTexts(val title: String, val text: String, val confirm: String, val dismiss: String)

@Composable
internal fun stickerDeleteTexts(count: Int): StickerDeleteTexts = StickerDeleteTexts(
    title = stringResource(Res.string.sticker_delete_title),
    text = stringResource(Res.string.sticker_delete_batch_confirm, count),
    confirm = stringResource(Res.string.template_delete),
    dismiss = stringResource(Res.string.tips_cancel_dialog),
)

/** The touch confirmation before deleting (EditorPhoneConfirm): Cancel first, the danger verb last. */
@Composable
internal fun StickerDeleteDialog(visible: Boolean, count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val texts = stickerDeleteTexts(count)
    EwmDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = texts.title,
        text = texts.text,
        confirmText = texts.confirm,
        onConfirm = onConfirm,
        dismissText = texts.dismiss,
    )
}

/**
 * The pointer's context menu on one of the user's stickers (guide 07 "右键"): one danger item,
 * 删除, at the press ([menu] = the sticker's id and the press in window coordinates).
 */
@Composable
internal fun StickerContextMenu(menu: Pair<String, Offset>?, onDismiss: () -> Unit, onDelete: (id: String, at: Offset) -> Unit) {
    EwmMenu(
        expanded = menu != null,
        onDismissRequest = onDismiss,
        contentDescription = stringResource(Res.string.ewm_content_sticker_grid_label),
        anchor = EwmMenuAnchor.AtWindow(menu?.second ?: Offset.Zero),
    ) {
        EwmMenuItem(stringResource(Res.string.template_delete), onClick = {
            val target = menu
            onDismiss()
            if (target != null) onDelete(target.first, target.second)
        }, danger = true)
    }
}
