package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import kotlin.math.max
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_grid_label
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmGridPos
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmCheckbox
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmSelectionMark
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * One sticker for [EwmStickerGrid]: plain values, no domain type. [key] identifies it in callbacks
 * ([applied], [manage]); [name] is for screen readers and the Tooltip; [familyStart] marks the first
 * built-in of a family (剪贴 · 手记 · 朱印 · 海报), which starts a library row; [busy] is an import in
 * progress (shown first among the user's own).
 */
@Immutable
class EwmStickerGridItem(
    val key: Any,
    val name: String,
    val art: Painter?,
    val familyStart: Boolean = false,
    val busy: Boolean = false,
)

/** One tile of [EwmStickerGrid], for [EwmStickerGrid]'s `itemTestTag`: a special tile or a sticker by its key. */
sealed interface EwmStickerGridTile {
    data object None : EwmStickerGridTile
    data object Import : EwmStickerGridTile

    /** 全部 (the single row only). */
    data object All : EwmStickerGridTile

    data class Sticker(val key: Any) : EwmStickerGridTile
}

/** Which of the StickerGrid page's two arrangements. */
enum class EwmStickerGridLayout {
    /** The library: four columns everywhere (the expanded dock, the inspector), labels across the row. */
    Library,

    /**
     * The phone's content panel: one row (`stickerRowWells`): the rail of 无 over 导入, then as many
     * square sticker wells as fit, the last well "+N" (全部).
     */
    Row,
}

/** The fixed texts the grid draws; the host passes `stringResource`s ("无", "导入", "全部", "我的", "内置"). */
@Immutable
class EwmStickerGridLabels(
    val none: String,
    val import: String,
    val all: String,
    val allDescription: String,
    val mine: String,
    val builtIn: String,
)

/**
 * StickerGrid (design system v21): the sticker library. 无 and 导入 first, then 我的 (only when there are
 * any, newest first), then 内置 in family order; section labels show only when there are stickers of
 * the user's own. One component for the expanded dock, the inspector and (with
 * [EwmStickerGridLayout.Row]) the phone's content panel row.
 *
 * Choosing applies at once and never scrolls; with a [scrollState] the library also scrolls itself
 * and, once per opening, brings the applied sticker's row into full view with half a row above it
 * (no animation; nothing when it is already in view or 无 is applied). Without one the host's column
 * scrolls (the inspector) and that reveal is the host's (ADR-0041 amendment: `ScrollState.scrollTo`).
 *
 * Manage mode is [manage] non-null (the ticked keys): the user's own stickers become checkboxes, every
 * other tile goes inert, [manageBar] replaces the 我的 label row (pass it where the pencil sits on that
 * row: the inspector; the dock replaces its own title instead) and [deleteFoot] is pinned under the
 * tiles. Slots, each with its specified part: [mineAction] the pencil at the end of the 我的 row
 * (inspector only; [EwmStickerGridDefaults.ManageButton]); [manageBar] an [EwmStickerManageBar];
 * [deleteFoot] the danger block Button "删除（n）" ([EwmStickerGridDefaults.DeleteButton]); [mark]
 * the Checkbox `--mark` for ticked / unticked tiles (default [EwmSelectionMark]).
 *
 * Keyboard: outside manage mode the choice tiles (无 and the stickers) are one Tab stop with 2-D
 * arrows; 导入 and 全部 are Tab stops of their own.
 *
 * [enabled] false makes every tile inert (`opacity-inert`, no input), as manage mode does to the
 * tiles it does not tick. [itemTestTag] tags each tile, the special ones included.
 *
 * [onRemoveAt] (Library layout): like [onRemove], with what the confirmation should stand against in
 * window coordinates (the hover badge, or the tile for the Delete key and the screen-reader action;
 * see `EwmStickerTile`). [onAppliedRowPlaced] (Library layout): where the row holding [applied]
 * sits, top and bottom in pixels from the grid's top, each time it is placed; for a host whose
 * column scrolls the library (the inspector) and reveals that row itself.
 */
@Composable
fun EwmStickerGrid(
    mine: List<EwmStickerGridItem>,
    builtIns: List<EwmStickerGridItem>,
    applied: Any?,
    labels: EwmStickerGridLabels,
    onApply: (Any) -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    layout: EwmStickerGridLayout = EwmStickerGridLayout.Library,
    onOpenAll: () -> Unit = {},
    manage: Set<Any>? = null,
    onToggle: (Any) -> Unit = {},
    onEnterManage: ((Any) -> Unit)? = null,
    onRemove: ((Any) -> Unit)? = null,
    onContextMenu: ((key: Any, position: Offset) -> Unit)? = null,
    scrollState: ScrollState? = null,
    mineAction: (@Composable RowScope.() -> Unit)? = null,
    manageBar: (@Composable () -> Unit)? = null,
    deleteFoot: (@Composable () -> Unit)? = null,
    mark: @Composable (checked: Boolean) -> Unit = { EwmSelectionMark(it) },
    enabled: Boolean = true,
    itemTestTag: ((EwmStickerGridTile) -> String)? = null,
    onRemoveAt: ((key: Any, bounds: IntRect) -> Unit)? = null,
    onAppliedRowPlaced: ((top: Float, bottom: Float) -> Unit)? = null,
) {
    val groupLabel = stringResource(Res.string.ewm_content_sticker_grid_label)
    val tag: (EwmStickerGridTile) -> Modifier = { tile -> if (itemTestTag != null) Modifier.testTag(itemTestTag(tile)) else Modifier }
    when (layout) {
        EwmStickerGridLayout.Row -> StickerRow(
            mine, builtIns, applied, labels, onApply, onClear, onImport, onOpenAll, onEnterManage, onContextMenu, groupLabel, modifier,
            enabled, tag,
        )
        EwmStickerGridLayout.Library -> StickerLibrary(
            mine, builtIns, applied, labels, onApply, onClear, onImport, manage, onToggle, onEnterManage, onRemove,
            onContextMenu, scrollState, mineAction, manageBar, deleteFoot, mark, groupLabel, modifier, enabled, tag,
            onRemoveAt, onAppliedRowPlaced,
        )
    }
}

/**
 * The manage bar that replaces the row holding the pencil: [selectAll] (a tri-state Checkbox "全选"),
 * the count sentence [count] ("已选 2 个", `label`, `ink`), and [done] (an IconButton "完成管理").
 */
@Composable
fun EwmStickerManageBar(
    count: String,
    selectAll: @Composable () -> Unit,
    done: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(start = EwmTheme.space.space4),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        selectAll()
        EwmText(count, Modifier.weight(1f), style = EwmTheme.type.label, color = EwmTheme.colors.ink)
        done()
    }
}

/**
 * [EwmStickerManageBar] with its specified controls (StickerGrid "管理"): the tri-state Checkbox
 * [selectAllLabel] ("全选") showing [selectAll] (none / some / all ticked) and calling
 * [onSelectAll] (the caller decides what a click means), the count sentence, and the
 * `EwmIconButton(check)` [doneLabel] ("完成管理") calling [onDone].
 */
@Composable
fun EwmStickerManageBar(
    count: String,
    selectAll: ToggleableState,
    onSelectAll: () -> Unit,
    selectAllLabel: String,
    onDone: () -> Unit,
    doneLabel: String,
    modifier: Modifier = Modifier,
) {
    EwmStickerManageBar(
        count = count,
        selectAll = {
            EwmCheckbox(selectAll, onSelectAll, Modifier.semantics { contentDescription = selectAllLabel })
        },
        done = { EwmIconButton(EwmIcons.Check, doneLabel, onDone) },
        modifier = modifier,
    )
}

/** The specified buttons of [EwmStickerGrid]'s slots (StickerGrid page). */
object EwmStickerGridDefaults {
    /**
     * [EwmStickerGrid.mineAction] (and the dock library's header action): the pencil
     * `EwmIconButton(edit)` [label] ("管理贴纸") that enters manage mode; `--small` on Pointer rows.
     */
    @Composable
    fun ManageButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: EwmIconButtonSize = EwmIconButtonSize.Small) {
        EwmIconButton(EwmIcons.Edit, label, onClick, modifier, size = size)
    }

    /** [EwmStickerGrid.deleteFoot]: 删除（n）, a danger lg block `EwmButton`, disabled while nothing is ticked. */
    @Composable
    fun DeleteButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.Danger, size = EwmButtonSize.Lg, fill = true, enabled = enabled)
    }
}

// region Library

/** One line of the library: a section label, or up to four tiles. */
private sealed interface LibraryLine {
    data class Label(val text: String, val mineRow: Boolean) : LibraryLine
    data class Tiles(val cells: List<LibraryCell>) : LibraryLine
}

private sealed interface LibraryCell {
    data object None : LibraryCell
    data object Import : LibraryCell
    data class Sticker(val item: EwmStickerGridItem, val mine: Boolean) : LibraryCell
}

/** Lays the library out in rows of [columns]: labels span the row, a family start or a label begins a new one. */
private fun libraryLines(
    mine: List<EwmStickerGridItem>,
    builtIns: List<EwmStickerGridItem>,
    labels: EwmStickerGridLabels,
    columns: Int,
): List<LibraryLine> {
    val lines = mutableListOf<LibraryLine>()
    var row = mutableListOf<LibraryCell>()
    fun flush() {
        if (row.isNotEmpty()) lines += LibraryLine.Tiles(row)
        row = mutableListOf()
    }
    fun add(cell: LibraryCell, startsRow: Boolean = false) {
        if (startsRow || row.size == columns) flush()
        row += cell
    }
    if (mine.isNotEmpty()) lines += LibraryLine.Label(labels.mine, mineRow = true)
    add(LibraryCell.None)
    add(LibraryCell.Import)
    mine.forEach { add(LibraryCell.Sticker(it, mine = true)) }
    if (mine.isNotEmpty()) {
        flush()
        lines += LibraryLine.Label(labels.builtIn, mineRow = false)
    }
    // Without 我的, the built-ins still start below 无 · 导入: the first one is a family start.
    builtIns.forEachIndexed { i, item -> add(LibraryCell.Sticker(item, mine = false), startsRow = item.familyStart || i == 0) }
    flush()
    return lines
}

@Composable
private fun StickerLibrary(
    mine: List<EwmStickerGridItem>,
    builtIns: List<EwmStickerGridItem>,
    applied: Any?,
    labels: EwmStickerGridLabels,
    onApply: (Any) -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    manage: Set<Any>?,
    onToggle: (Any) -> Unit,
    onEnterManage: ((Any) -> Unit)?,
    onRemove: ((Any) -> Unit)?,
    onContextMenu: ((Any, Offset) -> Unit)?,
    scrollState: ScrollState?,
    mineAction: (@Composable RowScope.() -> Unit)?,
    manageBar: (@Composable () -> Unit)?,
    deleteFoot: (@Composable () -> Unit)?,
    mark: @Composable (Boolean) -> Unit,
    groupLabel: String,
    modifier: Modifier,
    enabled: Boolean,
    tag: (EwmStickerGridTile) -> Modifier,
    onRemoveAt: ((Any, IntRect) -> Unit)?,
    onAppliedRowPlaced: ((Float, Float) -> Unit)?,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val gap = EwmTheme.space.space8
    val columns = ContentGeometry.StickerColumns
    val lines = libraryLines(mine, builtIns, labels, columns)
    val managing = manage != null
    val labelMargin = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8

    // Roving focus over the choice tiles (无 and every sticker), positioned by line and column.
    val choiceCells = mutableListOf<LibraryCell>()
    val positions = mutableListOf<EwmGridPos>()
    lines.forEachIndexed { lineIndex, line ->
        if (line is LibraryLine.Tiles) {
            line.cells.forEachIndexed { col, cell ->
                if (cell !is LibraryCell.Import) {
                    choiceCells += cell
                    positions += EwmGridPos(lineIndex, col)
                }
            }
        }
    }
    val appliedChoice = choiceCells.indexOfFirst { it is LibraryCell.Sticker && it.item.key == applied }
        .let { if (it < 0) choiceCells.indexOf(LibraryCell.None) else it }
    val roving = rememberEwmRovingFocus(choiceCells.size, appliedChoice.coerceAtLeast(0))
    val skip: (Int) -> Boolean = { (choiceCells.getOrNull(it) as? LibraryCell.Sticker)?.item?.busy == true }
    val moveTo: (Int) -> Unit = { index ->
        when (val cell = choiceCells.getOrNull(index)) {
            LibraryCell.None -> onClear()
            is LibraryCell.Sticker -> onApply(cell.item.key)
            else -> Unit
        }
    }

    // Reveal the applied row once per opening (only when this grid scrolls itself).
    var revealed by rememberSaveable { mutableStateOf(false) }
    var appliedRow by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    // An applied key no tile holds (a file the library does not know) has no row to reveal: the
    // opening is over, or the reveal would wait and fire on a later tap, which must never scroll.
    val appliedHasTile = applied != null && (mine.any { it.key == applied } || builtIns.any { it.key == applied })
    if (scrollState != null && !revealed) {
        LaunchedEffect(appliedRow, applied) {
            if (applied == null || !appliedHasTile) {
                revealed = true
                return@LaunchedEffect
            }
            val bounds = appliedRow ?: return@LaunchedEffect
            val viewport = scrollState.viewportSize
            if (viewport <= 0) return@LaunchedEffect
            val (top, bottom) = bounds
            val inView = top >= scrollState.value && bottom <= scrollState.value + viewport
            if (!inView) {
                val half = (bottom - top) / 2f
                scrollState.scrollTo(max(0f, top - half).toInt())
            }
            revealed = true
        }
    }

    Column(modifier) {
        val tilesModifier = if (scrollState != null) Modifier.weight(1f, fill = false).verticalScroll(scrollState) else Modifier
        Column(
            tilesModifier.selectableGroup().semantics { contentDescription = groupLabel },
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            var choiceIndex = 0
            lines.forEachIndexed { lineIndex, line ->
                when (line) {
                    is LibraryLine.Label -> {
                        val showBar = managing && line.mineRow && manageBar != null
                        Row(
                            Modifier
                                .fillMaxWidth()
                                // A label sits a further space-8 (pointer space-4) below the row before it.
                                .then(if (lineIndex > 0) Modifier.padding(top = labelMargin) else Modifier)
                                .heightIn(min = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlMdTouch),
                            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showBar) {
                                manageBar()
                            } else {
                                EwmText(line.text, Modifier.weight(1f), style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2)
                                if (line.mineRow) mineAction?.invoke(this)
                            }
                        }
                    }
                    is LibraryLine.Tiles -> Row(
                        Modifier.fillMaxWidth().onPlaced { coords ->
                            if (line.cells.any { it is LibraryCell.Sticker && it.item.key == applied }) {
                                val top = coords.positionInParent().y
                                appliedRow = top to top + coords.size.height
                                onAppliedRowPlaced?.invoke(top, top + coords.size.height)
                            }
                        },
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        line.cells.forEach { cell ->
                            val cellModifier = Modifier.weight(1f)
                            val thisChoice = if (cell is LibraryCell.Import) -1 else choiceIndex++
                            val focus = if (!managing && enabled && thisChoice >= 0) {
                                Modifier.ewmRovingItem(roving, thisChoice, positions, skip, moveTo)
                            } else {
                                Modifier
                            }
                            val cellTag = tag(
                                when (cell) {
                                    LibraryCell.None -> EwmStickerGridTile.None
                                    LibraryCell.Import -> EwmStickerGridTile.Import
                                    is LibraryCell.Sticker -> EwmStickerGridTile.Sticker(cell.item.key)
                                },
                            )
                            LibraryTile(
                                cell, applied, labels, manage, onApply, onClear, onImport, onToggle, onEnterManage, onRemove,
                                onContextMenu, mark, cellModifier.then(cellTag).then(focus), enabled, onRemoveAt,
                            )
                        }
                        repeat(columns - line.cells.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (managing && deleteFoot != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(EwmTheme.colors.surface)
                    .padding(top = EwmTheme.space.space16, bottom = EwmTheme.space.space8),
            ) { deleteFoot() }
        }
    }
}

@Composable
private fun LibraryTile(
    cell: LibraryCell,
    applied: Any?,
    labels: EwmStickerGridLabels,
    manage: Set<Any>?,
    onApply: (Any) -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    onToggle: (Any) -> Unit,
    onEnterManage: ((Any) -> Unit)?,
    onRemove: ((Any) -> Unit)?,
    onContextMenu: ((Any, Offset) -> Unit)?,
    mark: @Composable (Boolean) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    onRemoveAt: ((Any, IntRect) -> Unit)?,
) {
    val managing = manage != null
    when (cell) {
        LibraryCell.None -> EwmStickerActionTile(
            EwmStickerActionKind.None, labels.none, onClear, modifier, selected = applied == null, inert = managing || !enabled,
        )
        LibraryCell.Import -> EwmStickerActionTile(
            EwmStickerActionKind.Import, labels.import, onImport, modifier, inert = managing || !enabled,
        )
        is LibraryCell.Sticker -> {
            val item = cell.item
            val state = when {
                !enabled -> EwmStickerManage.Inert
                !managing -> EwmStickerManage.Off
                cell.mine && !item.busy -> if (item.key in manage) EwmStickerManage.Checked else EwmStickerManage.Unchecked
                else -> EwmStickerManage.Inert
            }
            EwmStickerTile(
                art = item.art,
                name = item.name,
                applied = item.key == applied,
                onClick = { if (managing) onToggle(item.key) else onApply(item.key) },
                modifier = modifier,
                manage = state,
                busy = item.busy,
                onLongClick = if (cell.mine && onEnterManage != null) ({ onEnterManage(item.key) }) else null,
                onRemove = if (cell.mine && onRemove != null) ({ onRemove(item.key) }) else null,
                onContextMenu = if (cell.mine && onContextMenu != null) ({ at -> onContextMenu(item.key, at) }) else null,
                mark = mark,
                onRemoveAt = if (cell.mine && onRemoveAt != null) ({ bounds -> onRemoveAt(item.key, bounds) }) else null,
            )
        }
    }
}

// endregion

// region Row

/**
 * The single-row order: 无, 导入, the applied sticker, the user's own, the built-ins; frozen while the
 * row stays composed and the sticker sets are unchanged, so a choice never reorders under the finger.
 */
internal fun stickerRowOrder(
    mine: List<EwmStickerGridItem>,
    builtIns: List<EwmStickerGridItem>,
    applied: Any?,
): List<EwmStickerGridItem> {
    val all = mine + builtIns
    val first = all.firstOrNull { it.key == applied }
    return listOfNotNull(first) + all.filter { it !== first }
}

/**
 * The single row's wells for a row [width] wide (the panel's content width, gutters excluded): after
 * the rail ([ContentGeometry.StickerRailWidth] + [ContentGeometry.StickerRailGap]) as many square
 * wells as fit at least [ContentGeometry.StickerWellMin] wide, [ContentGeometry.StickerWellGap]
 * apart, the last of them "+N" (全部); [stickers] is how many hold a sticker (at least one), [edge]
 * the wells' side: the strip shared out, at most [ContentGeometry.StickerWellMax] (the row then
 * spreads the wells edge to edge). A 390 phone (358) and a 360 one (328) show 3 stickers, a 320
 * one (288) 2, a 430 one (398) 4.
 */
internal fun stickerRowWells(width: Dp): StickerRowWells {
    val g = ContentGeometry
    val strip = (width - g.StickerRailWidth - g.StickerRailGap).coerceAtLeast(0.dp)
    val wells = max(MinRowWells, ((strip + g.StickerWellGap) / (g.StickerWellMin + g.StickerWellGap)).toInt())
    val edge = ((strip - g.StickerWellGap * (wells - 1)) / wells).coerceIn(0.dp, g.StickerWellMax)
    return StickerRowWells(stickers = wells - 1, edge = edge)
}

/** What [stickerRowWells] works out: how many stickers the row shows, and the wells' side. */
@Immutable
internal data class StickerRowWells(val stickers: Int, val edge: Dp)

/** One sticker well and the "+N" well, however narrow the row. */
private const val MinRowWells = 2

/**
 * One of the rail's two buttons, as [StickerRowLayout] hands it out: [modifier] is its target (the
 * rail's width, at least the density's `target` high), [targetPadding] the part of that target
 * outside the drawn button (give it to `EwmStickerActionTile(targetPadding = …)`).
 */
@Immutable
internal data class StickerRailButton(val modifier: Modifier, val targetPadding: PaddingValues)

/**
 * The single row's frame (StickerGrid `--row`): the rail ([rail], 无 over 导入), then the strip
 * ([strip], one well per call of the given modifier: [StickerRowWells.edge] square, spread edge to
 * edge). The drawn block is as high as a well and centres in the row that holds it; the bar of an
 * applied well hangs [ContentGeometry.StickerWellBarGap] under it, outside the block.
 *
 * Each rail button is drawn half the well's edge less half [ContentGeometry.StickerRailButtonGap],
 * the two together as high as a well; each takes presses in a whole target (48 × 48 touch, the
 * upper one reaching up into the row's margin, the lower one down, meeting in the gap), so the
 * touch rail is two targets high (the 96 double row) while the wells stay centred in it.
 */
@Composable
internal fun StickerRowLayout(
    wells: StickerRowWells,
    modifier: Modifier = Modifier,
    rail: @Composable ColumnScope.(upper: StickerRailButton, lower: StickerRailButton) -> Unit,
    strip: @Composable RowScope.(well: Modifier) -> Unit,
) {
    val g = ContentGeometry
    val halfGap = g.StickerRailButtonGap / 2
    val button = ((wells.edge - g.StickerRailButtonGap) / 2).coerceAtLeast(0.dp)
    val slot = maxOf(button + halfGap, LocalEwmDensity.current.target)
    val reach = slot - button - halfGap
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(g.StickerRailWidth)) {
            val target = Modifier.fillMaxWidth().height(slot)
            rail(
                StickerRailButton(target, PaddingValues(top = reach, bottom = halfGap)),
                StickerRailButton(target, PaddingValues(top = halfGap, bottom = reach)),
            )
        }
        Spacer(Modifier.width(g.StickerRailGap))
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) { strip(Modifier.size(wells.edge)) }
    }
}

@Composable
private fun StickerRow(
    mine: List<EwmStickerGridItem>,
    builtIns: List<EwmStickerGridItem>,
    applied: Any?,
    labels: EwmStickerGridLabels,
    onApply: (Any) -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    onOpenAll: () -> Unit,
    onEnterManage: ((Any) -> Unit)?,
    onContextMenu: ((Any, Offset) -> Unit)?,
    groupLabel: String,
    modifier: Modifier,
    enabled: Boolean,
    tag: (EwmStickerGridTile) -> Modifier,
) {
    val keys = (mine + builtIns).map { it.key }
    val order = remember(keys) { stickerRowOrder(mine, builtIns, applied) }
    val byKey = (mine + builtIns).associateBy { it.key }
    val mineKeys = mine.map { it.key }.toSet()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wells = stickerRowWells(maxWidth)
        // The applied sticker leads (taken when the row appears); 全部 counts the rest.
        val stickers = order.take(wells.stickers).mapNotNull { byKey[it.key] }
        val shape = EwmStickerTileShape.Row
        StickerRowLayout(
            wells,
            Modifier.selectableGroup().semantics { contentDescription = groupLabel },
            rail = { upper, lower ->
                EwmStickerActionTile(
                    EwmStickerActionKind.None, labels.none, onClear, upper.modifier.then(tag(EwmStickerGridTile.None)),
                    selected = applied == null, inert = !enabled, shape = shape, targetPadding = upper.targetPadding,
                )
                EwmStickerActionTile(
                    EwmStickerActionKind.Import, labels.import, onImport, lower.modifier.then(tag(EwmStickerGridTile.Import)),
                    inert = !enabled, shape = shape, targetPadding = lower.targetPadding,
                )
            },
            strip = { well ->
                stickers.forEach { item ->
                    val own = item.key in mineKeys
                    EwmStickerTile(
                        art = item.art,
                        name = item.name,
                        applied = item.key == applied,
                        onClick = { onApply(item.key) },
                        modifier = well.then(tag(EwmStickerGridTile.Sticker(item.key))),
                        manage = if (enabled) EwmStickerManage.Off else EwmStickerManage.Inert,
                        busy = item.busy,
                        shape = shape,
                        onLongClick = if (own && onEnterManage != null) ({ onEnterManage(item.key) }) else null,
                        onContextMenu = if (own && onContextMenu != null) ({ at -> onContextMenu(item.key, at) }) else null,
                    )
                }
                EwmStickerActionTile(
                    EwmStickerActionKind.All, labels.all, onOpenAll, well.then(tag(EwmStickerGridTile.All)), shape = shape,
                    inert = !enabled, contentDescription = labels.allDescription, count = order.size - stickers.size,
                )
            },
        )
    }
}

// endregion
