package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_grid_label
import me.rosuh.easywatermark.shared.generated.resources.sticker_label_user
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.derived
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTileShape
import me.rosuh.easywatermark.ui.kit.content.StickerRowLayout
import me.rosuh.easywatermark.ui.kit.content.stickerRowWells
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Content panel, sticker mode, rows 2–3 under the shell's Text / Sticker row (EditorPhoneSticker):
 * StickerGrid `--row` centred in a double dock row (sticker-row redesign, direction 2): a rail of 无
 * over 导入, then square wells: the applied sticker, the user's own, the built-ins, as many as fit
 * (`stickerRowWells`), the last well "+N" (全部, the stickers not shown), which grows the dock into
 * the library ([StickerLibraryPanel]). No names are drawn; each piece keeps its name for screen readers.
 *
 * Built from the kit's tiles rather than `EwmStickerGrid(layout = Row)` only because every tile
 * carries two tags, the new `editorPanel-content-sticker-*` and the old editor's (`stickerClear`,
 * `stickerAdd` with `sharedComposeIconWatermarkOption`, `stickerBuiltIn_*`, `stickerUser_*`,
 * `stickerExpand`, which tests, the testmap and the Maestro journeys name); the kit's
 * `itemTestTag` gives one per tile. Order, capacity, sizes and semantics are the kit row's own
 * (`stickerRowWells`, `StickerRowLayout`, the same 无 / 导入 / 全部 tiles and shapes); when the old tags go, this
 * becomes `EwmStickerGrid(layout = Row, itemTestTag = …)`.
 */
object ContentStickerToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val binding = context.stickers
        // The old sticker control re-read the catalog each time it was shown; so does this panel.
        val reload by rememberUpdatedState(binding.onReload)
        LaunchedEffect(Unit) { reload() }
        EwmDockRow(span = EwmDockRowSpan.Double) {
            // Centred in the double row: as much room above the wells as below them (the applied
            // bar hangs in the lower margin).
            StickerRow(context, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StickerRow(context: EditorToolPanelContext, modifier: Modifier) {
    val binding = context.stickers
    val mine = binding.stickers
    val applied = appliedStickerKey(context.derived { waterMark.iconUri }, mine)
    val labels = stickerGridLabels()
    val groupLabel = stringResource(Res.string.ewm_content_sticker_grid_label)
    val shape = EwmStickerTileShape.Row
    // The order is taken when the row appears (entering the panel, collapsing the library) and when
    // the user's stickers change; a tap never reorders tiles under the finger (StickerGrid "单行").
    val keys: List<Any> = mine.map { it.id } + BuiltInSticker.entries
    val order = remember(keys) { listOfNotNull(keys.firstOrNull { it == applied }) + keys.filter { it != applied } }
    val byId = mine.associateBy { it.id }

    BoxWithConstraints(modifier.fillMaxWidth().testTag(StickerTags.Row)) {
        val wells = stickerRowWells(maxWidth)
        val shown = order.take(wells.stickers)
        StickerRowLayout(
            wells,
            Modifier
                .testTag(StickerTags.OldRail)
                .selectableGroup()
                .semantics { contentDescription = groupLabel },
            rail = { upper, lower ->
                // Each tag sits on the button's whole touch target, the drawn button inside it.
                Box(upper.modifier.testTag(StickerTags.None)) {
                    EwmStickerActionTile(
                        EwmStickerActionKind.None, labels.none, context.events.onClearWatermark,
                        Modifier.fillMaxSize().testTag(StickerTags.OldNone),
                        selected = applied == null, shape = shape, targetPadding = upper.targetPadding,
                    )
                }
                Box(lower.modifier.testTag(StickerTags.Import)) {
                    Box(Modifier.fillMaxSize().testTag(StickerTags.OldIconOption)) {
                        EwmStickerActionTile(
                            EwmStickerActionKind.Import, labels.import, binding.onImport,
                            Modifier.fillMaxSize().testTag(StickerTags.OldImport), shape = shape,
                            targetPadding = lower.targetPadding,
                        )
                    }
                }
            },
            strip = { well ->
                shown.forEach { itemKey ->
                    key(itemKey) {
                        Box(well.testTag(StickerTags.tile(itemKey))) {
                            when (itemKey) {
                                is BuiltInSticker -> BuiltInRowTile(itemKey, applied == itemKey, shape) { painter ->
                                    binding.apply(itemKey, painter, mine)
                                }
                                is String -> byId[itemKey]?.let { sticker ->
                                    UserRowTile(sticker, mine.indexOf(sticker), applied == itemKey, shape, onClick = { binding.apply(itemKey, null, mine) }) {
                                        binding.handoff?.manageWith = sticker.id
                                        context.dock.expand(EditorDockList.Stickers)
                                    }
                                }
                            }
                        }
                    }
                }
                Box(well.testTag(StickerTags.All)) {
                    EwmStickerActionTile(
                        EwmStickerActionKind.All, labels.all, { context.dock.expand(EditorDockList.Stickers) },
                        Modifier.fillMaxSize().testTag(StickerTags.OldExpand),
                        shape = shape, contentDescription = labels.allDescription, count = order.size - shown.size,
                    )
                }
            },
        )
    }
}

@Composable
private fun BuiltInRowTile(sticker: BuiltInSticker, applied: Boolean, shape: EwmStickerTileShape, onApply: (Painter) -> Unit) {
    val painter = painterResource(sticker.drawable)
    EwmStickerTile(
        art = painter,
        name = stringResource(sticker.label),
        applied = applied,
        onClick = { onApply(painter) },
        modifier = Modifier.fillMaxSize().testTag(StickerTags.oldBuiltIn(sticker)),
        shape = shape,
    )
}

@Composable
private fun UserRowTile(
    sticker: Sticker,
    index: Int,
    applied: Boolean,
    shape: EwmStickerTileShape,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    EwmStickerTile(
        art = rememberUserStickerPainter(sticker.icon),
        name = stringResource(Res.string.sticker_label_user, index + 1),
        applied = applied,
        onClick = onClick,
        modifier = Modifier.fillMaxSize().testTag(StickerTags.oldUser(sticker.id)),
        shape = shape,
        onLongClick = onLongClick,
    )
}
