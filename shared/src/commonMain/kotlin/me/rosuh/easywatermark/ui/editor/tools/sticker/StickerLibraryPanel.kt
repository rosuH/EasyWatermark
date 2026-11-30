package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_sticker_close
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_grid_label
import me.rosuh.easywatermark.shared.generated.resources.sticker_selected_count
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.theme.EwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * One opening of the sticker library: its scroll (the kit grid reveals the applied row once per
 * opening through it), manage mode ([manage] = the ticked user sticker ids, null outside manage
 * mode) and the delete confirmation. Created fresh each time the dock expands.
 */
@Stable
class StickerLibraryState internal constructor(manage: Set<String>?) {
    internal val scroll = ScrollState(0)
    internal var manage: Set<String>? by mutableStateOf(manage)
    internal var confirmVisible: Boolean by mutableStateOf(false)

    /** The stickers the confirmation is about; kept while it fades out so its sentence does not change. */
    internal var confirmTargets: List<Sticker> by mutableStateOf(emptyList())

    /** The pointer's context menu on one of the user's stickers: which one and where. */
    internal var menu: Pair<String, Offset>? by mutableStateOf(null)

    internal fun askDelete(targets: List<Sticker>) {
        if (targets.isEmpty()) return
        confirmTargets = targets
        confirmVisible = true
    }
}

/**
 * The sticker library as the expanded dock (EditorPhoneLibrary, StickerGrid, ADR-0041-A3…A7): 4
 * columns, 无 · 导入 first, 我的 when there are any, the 16 built-ins one family per row. A tap applies
 * and keeps the library open; it opens scrolled to the applied sticker's row (kit, once per opening);
 * the first import shows the 我的 row.
 *
 * Manage mode (the pencil beside the title, or a long press on one of the user's stickers, also in
 * the content row): the whole title row (title, pencil, close) becomes the manage bar, the
 * select-all Checkbox, "n selected" and the check that leaves the mode (ADR-0041-A6, through the
 * dock's header override); the user's stickers tick, everything else goes inert, 删除（n） is pinned
 * at the bottom and asks first (Dialog, EditorPhoneConfirm). The check, Back and Esc leave manage
 * mode before the dock collapses; deleting the last sticker leaves it too.
 */
object StickerLibraryPanel : EditorDockLibraryPanel<StickerLibraryState> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext): StickerLibraryState {
        val handoff = context.stickers.handoff
        return remember {
            // A long press in the content row opens the library in manage mode with that sticker ticked.
            val pending = handoff?.manageWith
            handoff?.manageWith = null
            StickerLibraryState(pending?.let { setOf(it) })
        }
    }

    @Composable
    override fun title(context: EditorToolPanelContext, state: StickerLibraryState): String {
        val manage = state.manage
        return if (manage != null) {
            stringResource(Res.string.sticker_selected_count, manage.size)
        } else {
            stringResource(Res.string.ewm_content_sticker_grid_label)
        }
    }

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: StickerLibraryState): String =
        stringResource(Res.string.cd_sticker_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: StickerLibraryState): Boolean =
        state.manage != null && context.stickers.stickers.isNotEmpty()

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: StickerLibraryState) {
        // The pencil exists only while there is something to manage (ADR-0041-A5); manage mode has its own header.
        if (state.manage != null || context.stickers.stickers.isEmpty()) return
        StickerManageButton({ state.manage = emptySet() }, EwmIconButtonSize.Regular)
    }

    @Composable
    override fun header(context: EditorToolPanelContext, state: StickerLibraryState): (@Composable RowScope.() -> Unit)? {
        val manage = state.manage ?: return null
        val mine = context.stickers.stickers
        return { StickerManageBar(manage, mine, { state.manage = it }, Modifier.weight(1f)) }
    }

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: StickerLibraryState) {
        val binding = context.stickers
        val mine = binding.stickers
        val haptics = LocalHapticFeedback.current
        val pointer = context.density == EwmDensity.Pointer

        val reload by rememberUpdatedState(binding.onReload)
        LaunchedEffect(Unit) { reload() }
        KeepManageInStep(mine, { state.manage }, { state.manage = it })
        // The first import adds the 我的 row above 无 · 导入: show it (the imported sticker is first there
        // and applied, so this agrees with the reveal on opening). Later imports keep the position.
        var hadMine by remember { mutableStateOf(mine.isNotEmpty()) }
        LaunchedEffect(mine.isNotEmpty()) {
            if (mine.isNotEmpty() && !hadMine) state.scroll.scrollTo(0)
            hadMine = mine.isNotEmpty()
        }
        context.dock.BackLayer(enabled = state.manage != null) { state.manage = null }

        val content = stickerGridContent(mine)
        val manage = state.manage
        val ticked = manage?.size ?: 0

        EwmStickerGrid(
            mine = content.mine,
            builtIns = content.builtIns,
            // Manage mode draws no applied highlight, and it never scrolls (StickerGrid): a library
            // opened straight into manage mode (a long press in the row) stays at its top, on 我的,
            // because the kit's reveal-on-opening treats "nothing applied" as the top.
            applied = if (manage != null) null else appliedStickerKey(context.waterMark, mine),
            labels = stickerGridLabels(),
            onApply = { key -> binding.apply(key, content.painter(key), mine) },
            onClear = context.events.onClearWatermark,
            onImport = binding.onImport,
            modifier = Modifier.fillMaxSize(),
            layout = EwmStickerGridLayout.Library,
            manage = manage,
            onToggle = { key -> state.manage = state.manage?.toggled(key) },
            onEnterManage = { key ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state.manage = setOfNotNull(key as? String)
            },
            // Pointer only (the kit shows the badge on Pointer): one sticker, confirmed, no manage mode.
            onRemove = if (pointer) ({ key -> state.askDelete(mine.filter { it.id == key }) }) else null,
            onContextMenu = if (pointer) ({ key, at -> (key as? String)?.let { state.menu = it to at } }) else null,
            scrollState = state.scroll,
            itemTestTag = stickerGridTileTag,
            deleteFoot = {
                StickerDeleteButton(ticked) { state.askDelete(mine.filter { it.id in (state.manage ?: emptySet()) }) }
            },
        )

        StickerContextMenu(state.menu, onDismiss = { state.menu = null }) { id, _ -> state.askDelete(mine.filter { it.id == id }) }

        StickerDeleteDialog(
            visible = state.confirmVisible,
            count = state.confirmTargets.size,
            onDismiss = { state.confirmVisible = false },
            onConfirm = {
                state.confirmVisible = false
                state.manage = null
                binding.onDelete(state.confirmTargets)
            },
        )
    }
}
