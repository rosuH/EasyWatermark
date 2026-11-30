package me.rosuh.easywatermark.ui.editor.tools.sticker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import kotlin.math.ceil
import kotlin.math.max
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * The inspector's Content group in sticker mode (EditorDesktopSticker, EditorTablet, StickerGrid,
 * StickerTile; ADR-0041 amendment A1–A7 on inspector windows): the whole library inline under the
 * shell's title row (文字 / 贴纸 at its end), four columns, 无 · 导入, 我的 when there are any (the
 * pencil at the end of its label row), then the built-ins one family per row. A tap applies and
 * keeps the library; the library never becomes a page ([listPresentation] Inline).
 *
 * Manage mode (the pencil, or a touch long press on one of the user's stickers, which ticks it): the
 * 我的 row becomes the manage bar, every other tile goes inert, 删除（n） is pinned to the inspector's
 * bottom ([me.rosuh.easywatermark.ui.editor.tools.EditorInspectorActions.PinnedFoot]) and asks first:
 * a Popover against the button on Pointer, the Dialog on Touch. The check, Back and Esc leave the
 * mode; so do folding the group and switching to text. Pointer also deletes one sticker through the
 * hover badge (a Popover against it), the context menu (a Popover at the press) or the Delete key on
 * a focused tile (a Popover against the tile), outside manage mode; screen readers have the tile's
 * "Delete sticker" action on both densities (the Dialog on Touch).
 *
 * Opening (ADR-0041-A7): only when the user switched to sticker mode with the shell's Text / Sticker
 * control, or the editor's inspector first showed in sticker mode
 * ([me.rosuh.easywatermark.ui.editor.tools.EditorInspectorActions.takeStickerReveal]), the inspector
 * jumps so the applied sticker's row (as the kit grid reports it) shows in full with half a row
 * above it. Unfolding the group, scrolling, a page closing or a window change never do.
 */
object ContentStickerInspectorGroup : EditorInspectorGroup {
    override fun listPresentation(list: EditorDockList, density: EwmDensity): EditorInspectorListPresentation =
        if (list.owner == EditorTool.Content) EditorInspectorListPresentation.Inline else EditorInspectorListPresentation.Page

    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val binding = context.stickers
        val mine = binding.stickers
        val pointer = context.density == EwmDensity.Pointer
        val haptics = LocalHapticFeedback.current
        // Taken as the group enters composition: true only after the user's switch to sticker mode.
        val revealOnOpening = remember { context.inspector?.takeStickerReveal() == true }
        val state = remember {
            // A long press in the phone row that a window change overtook: keep its manage mode.
            val pending = binding.handoff?.manageWith
            binding.handoff?.manageWith = null
            InspectorStickerState(pending?.let { setOf(it) })
        }

        val reload by rememberUpdatedState(binding.onReload)
        LaunchedEffect(Unit) { reload() }
        KeepManageInStep(mine, { state.manage }, { state.manage = it })
        context.dock.BackLayer(enabled = state.manage != null) { state.manage = null }

        val content = stickerGridContent(mine)
        val manage = state.manage
        val applied = appliedStickerKey(context.waterMark, mine)
        val geometry = rememberLibraryGeometry()
        // The pencil and the check that replaces it sit in the 我的 label row: `--small` on Pointer rows.
        val rowButton = if (pointer) EwmIconButtonSize.Small else EwmIconButtonSize.Regular

        RevealOnOpening(context, state, geometry, revealOnOpening, mine)

        Box(
            Modifier
                .fillMaxWidth()
                .testTag(StickerTags.OldInlinePanel)
                .onPlaced { state.coordinates = it },
        ) {
            EwmStickerGrid(
                mine = content.mine,
                builtIns = content.builtIns,
                applied = applied,
                labels = stickerGridLabels(),
                onApply = { key -> binding.apply(key, content.painter(key), mine) },
                onClear = context.events.onClearWatermark,
                onImport = binding.onImport,
                modifier = Modifier.fillMaxWidth(),
                layout = EwmStickerGridLayout.Library,
                manage = manage,
                onToggle = { key -> state.manage = state.manage?.toggled(key) },
                onEnterManage = { key ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    state.manage = setOfNotNull(key as? String)
                },
                // One sticker, confirmed, no manage mode: the hover badge and the Delete key (Pointer), the
                // screen reader's action (both); the confirmation stands against what the kit reports.
                onRemoveAt = { key, bounds -> state.ask(mine.filter { it.id == key }, bounds) },
                onContextMenu = if (pointer) ({ key, at -> (key as? String)?.let { state.menu = it to at } }) else null,
                onAppliedRowPlaced = { top, bottom -> state.appliedRow = top to bottom },
                mineAction = { StickerManageButton({ state.manage = emptySet() }, rowButton) },
                manageBar = { state.manage?.let { StickerManageBar(it, mine, { next -> state.manage = next }, doneSize = rowButton) } },
                itemTestTag = stickerGridTileTag,
            )
            // The layers live with the library they act on: closed they add no node anywhere (the
            // kit's overlays have no probe); open, the platform popup's host node stays out of the
            // group column's row gaps.
            StickerContextMenu(state.menu, onDismiss = { state.menu = null }) { id, at ->
                state.ask(mine.filter { it.id == id }, geometry.around(at))
            }
            if (pointer) {
                DeleteConfirmPopover(state, binding, expanded = state.confirmVisible && !state.confirmFromFoot, anchor = state.confirmAnchor)
            } else {
                StickerDeleteDialog(
                    visible = state.confirmVisible,
                    count = state.confirmTargets.size,
                    onDismiss = { state.confirmVisible = false },
                    onConfirm = { state.confirmDelete(binding) },
                )
            }
        }

        val ticked = manage?.size ?: 0
        context.inspector?.PinnedFoot(enabled = manage != null && mine.isNotEmpty()) {
            Box(Modifier.fillMaxWidth()) {
                StickerDeleteButton(ticked) { state.ask(mine.filter { it.id in (state.manage ?: emptySet()) }, anchor = null, fromFoot = true) }
                if (pointer) DeleteConfirmPopover(state, binding, expanded = state.confirmVisible && state.confirmFromFoot, anchor = null)
            }
        }
    }
}

/** The group's state for one stay in composition (folding the group or leaving sticker mode ends it). */
@Stable
private class InspectorStickerState(manage: Set<String>?) {
    /** The ticked user sticker ids in manage mode, null outside it. */
    var manage: Set<String>? by mutableStateOf(manage)

    var confirmVisible: Boolean by mutableStateOf(false)

    /** The stickers the confirmation is about; kept while it fades out so its sentence does not change. */
    var confirmTargets: List<Sticker> by mutableStateOf(emptyList())

    /** Where the pointer's single-sticker confirmation stands, in window coordinates. */
    var confirmAnchor: IntRect? by mutableStateOf(null)

    /** The confirmation is about 删除（n）in the pinned foot, and stands against that button. */
    var confirmFromFoot: Boolean by mutableStateOf(false)

    /** The pointer's context menu on one of the user's stickers: which one and where. */
    var menu: Pair<String, Offset>? by mutableStateOf(null)

    var coordinates: LayoutCoordinates? = null

    /** The applied sticker's row, top and bottom in the library's pixels, as the kit grid last placed it. */
    var appliedRow: Pair<Float, Float>? = null
    var hadMine: Boolean? = null

    fun ask(targets: List<Sticker>, anchor: IntRect?, fromFoot: Boolean = false) {
        if (targets.isEmpty()) return
        confirmTargets = targets
        confirmAnchor = anchor
        confirmFromFoot = fromFoot
        confirmVisible = true
    }

    fun confirmDelete(binding: EditorStickerBinding) {
        confirmVisible = false
        manage = null
        binding.onDelete(confirmTargets)
    }
}

private fun boxAround(center: IntOffset, half: Int): IntRect =
    IntRect(IntOffset(center.x - half, center.y - half), IntSize(half * 2, half * 2))

/** The library's layout facts in pixels for this density, read by the first import's reveal and the menu's anchor. */
private class LibraryGeometry(val gap: Float, val labelMargin: Float, val minTile: Float, val badge: Int) {
    fun around(at: Offset): IntRect = boxAround(at.round(), badge)
}

@Composable
private fun rememberLibraryGeometry(): LibraryGeometry {
    val density = LocalDensity.current
    val ewm = LocalEwmDensity.current
    val space = EwmTheme.space
    val size = EwmTheme.size
    return with(density) {
        // The kit's library: tiles space-8 apart, a label row space-8 (pointer space-4) below the row before it.
        val margin = if (ewm == EwmDensity.Pointer) space.space4 else space.space8
        remember(density, ewm) {
            LibraryGeometry(space.space8.toPx(), margin.toPx(), ewm.target.toPx(), (size.iconPointer / 2).roundToPx())
        }
    }
}

/**
 * The reveal on opening and the first import's 我的 row (ADR-0041-A7, StickerGrid "打开时看得见正在用的").
 * [reveal]: the user switched to sticker mode (or the inspector first showed in it); waits two frames
 * so the shell's own moves (the group unfolding, the mode's rows swapping in) have settled, then jumps
 * the inspector to the applied row the grid reported (nothing for 无 or a file the library does not
 * hold). Never on a mere entry into composition.
 */
@Composable
private fun RevealOnOpening(context: EditorToolPanelContext, state: InspectorStickerState, geometry: LibraryGeometry, reveal: Boolean, mine: List<Sticker>) {
    val inspector = context.inspector ?: return
    val currentMine by rememberUpdatedState(mine)
    LaunchedEffect(Unit) {
        if (!reveal) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        if (state.manage != null) return@LaunchedEffect
        val coords = state.coordinates?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val (top, bottom) = state.appliedRow ?: return@LaunchedEffect
        inspector.revealInGroup(EditorTool.Content, coords, top, bottom)
    }
    // The first import adds the 我的 row at the library's top with the new sticker in it: show the
    // library down to that row (as the dock's library does). Later imports keep the position.
    LaunchedEffect(mine.isNotEmpty()) {
        val has = mine.isNotEmpty()
        val had = state.hadMine
        state.hadMine = has
        if (had != false || !has) return@LaunchedEffect
        withFrameNanos { }
        val coords = state.coordinates?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val span = libraryRowSpan(currentMine.first().id, currentMine, coords, geometry) ?: return@LaunchedEffect
        inspector.revealInGroup(EditorTool.Content, coords, 0f, span.endInclusive)
    }
}

private fun libraryRowSpan(applied: Any?, mine: List<Sticker>, coords: LayoutCoordinates, geometry: LibraryGeometry): ClosedFloatingPointRange<Float>? {
    if (applied == null || applied == UnmatchedSticker) return null
    return stickerLibraryRowSpan(
        applied = applied,
        mineIds = mine.map { it.id },
        builtIns = BuiltInSticker.entries,
        width = coords.size.width.toFloat(),
        height = coords.size.height.toFloat(),
        gap = geometry.gap,
        labelMargin = geometry.labelMargin,
        minTile = geometry.minTile,
    )
}

/**
 * Where the tile row holding [applied] sits inside the library (`EwmStickerGrid`, Library layout), in
 * pixels from its top, or null when no tile holds it. The kit tracks that row only when the grid
 * scrolls itself, so this follows the kit's layout rules (StickerGrid page): [columns] square tiles
 * [gap] apart per row, 无 · 导入 first, 我的 under its label, then 内置 under its label with a family
 * per row; label rows are as tall as the library has left over for them ([height] minus the tile
 * rows and gaps), the second one [labelMargin] taller.
 */
internal fun stickerLibraryRowSpan(
    applied: Any,
    mineIds: List<String>,
    builtIns: List<BuiltInSticker>,
    width: Float,
    height: Float,
    gap: Float,
    labelMargin: Float,
    minTile: Float,
    columns: Int = 4,
): ClosedFloatingPointRange<Float>? {
    // Each line: null for a label row, else the keys of a tile row (无 and 导入 as markers).
    val lines = mutableListOf<List<Any>?>()
    var row = mutableListOf<Any>()
    fun flush() {
        if (row.isNotEmpty()) lines += row
        row = mutableListOf()
    }
    fun add(key: Any, startsRow: Boolean = false) {
        if (startsRow || row.size == columns) flush()
        row += key
    }
    if (mineIds.isNotEmpty()) lines += null
    add(RowMarker.None)
    add(RowMarker.Import)
    mineIds.forEach { add(it) }
    if (mineIds.isNotEmpty()) {
        flush()
        lines += null
    }
    builtIns.forEachIndexed { i, sticker -> add(sticker, startsRow = sticker.familyStart || i == 0) }
    flush()

    val tile = max(ceil((width - gap * (columns - 1)) / columns), minTile)
    val tileRows = lines.count { it != null }
    val labels = lines.count { it == null }
    val margins = lines.withIndex().count { (i, line) -> line == null && i > 0 }
    val label = if (labels == 0) 0f else max(0f, (height - tile * tileRows - gap * (lines.size - 1) - labelMargin * margins) / labels)
    var top = 0f
    lines.forEachIndexed { i, line ->
        if (line == null) {
            top += label + if (i > 0) labelMargin else 0f
        } else {
            if (applied in line) return top..(top + tile)
            top += tile
        }
        top += gap
    }
    return null
}

private enum class RowMarker { None, Import }

/** The pointer's confirmation (Popover `--confirm`): against [anchor] (window coordinates), or against its parent (删除（n）in the foot) when null. */
@Composable
private fun DeleteConfirmPopover(state: InspectorStickerState, binding: EditorStickerBinding, expanded: Boolean, anchor: IntRect?) {
    val texts = stickerDeleteTexts(state.confirmTargets.size)
    EwmConfirmPopover(
        expanded = expanded,
        onDismissRequest = { state.confirmVisible = false },
        title = texts.title,
        text = texts.text,
        confirmText = texts.confirm,
        onConfirm = { state.confirmDelete(binding) },
        dismissText = texts.dismiss,
        anchorBounds = anchor,
    )
}
