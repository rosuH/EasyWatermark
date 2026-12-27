package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_busy
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_done
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_failed
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_add
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_failed
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_label
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_pending
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_remove
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmBusyGlyph
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmColumnPositions
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmRowPositions
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmDelayedBusy
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** A filmstrip photo's own state (the Filmstrip page, "状态"). */
enum class EwmFilmstripStatus {
    Ready,

    /** Still being prepared: dimmed (`opacity-film-pending`), a spinner after `delay-loading`, not selectable. */
    Pending,

    /** Import failed: `failure` in `danger` on a `field` square; focusable, a press opens Menu 重试 / 移除. */
    Failed,
}

/** The export mark a cell carries while a large window's export holds the inspector; none while waiting. */
enum class EwmFilmstripExportMark { Busy, Done, Failed }

/**
 * One cell of the Filmstrip (design system v21). The thumbnail comes in as [thumbnail] (the host's
 * `-320` image, drawn to fill: the cell crops it square and clips it to `radius-xs` with a 1 dp
 * `swatch-edge` edge); null shows the `field` blank (interface, no edge). [selected]: `selected` fill
 * plus the bar (under the thumbnail, or on the end side in [Orientation.Vertical]); never an outline.
 *
 * Pointer: hovering shows the `close` remove badge on the top-end corner ([onRemove]: from this batch
 * only, the file stays). A secondary click, or a touch long press, calls [onContextMenu] with the
 * press in window coordinates (Menu 移除 at `EwmMenuAnchor.AtWindow`).
 * [exportMark] adds the mark disc at the thumbnail's lower end corner. [contentDescription] is the
 * position ("照片 2，共 3 张"); the state (preparing, import failed, exporting…) is added as the state
 * description. [customActions] go on the node that carries both: a screen reader offers actions only
 * on the element it reads out. Switching photos is a hard cut: nothing here animates but the fill.
 */
@Composable
fun EwmFilmstripCell(
    selected: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    status: EwmFilmstripStatus = EwmFilmstripStatus.Ready,
    exportMark: EwmFilmstripExportMark? = null,
    orientation: Orientation = Orientation.Horizontal,
    onRemove: (() -> Unit)? = null,
    onContextMenu: ((Offset) -> Unit)? = null,
    thumbnail: (@Composable () -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    customActions: List<CustomAccessibilityAction> = emptyList(),
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val itemHover = remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val colors = EwmTheme.colors
    val metrics = filmstripMetrics(density)
    val vertical = orientation == Orientation.Vertical
    val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
    val pending = status == EwmFilmstripStatus.Pending
    val failed = status == EwmFilmstripStatus.Failed
    val showSelected = selected && status == EwmFilmstripStatus.Ready
    // The cell's ground (pressed, then selected) is one continuous colour through a tap.
    val indication = rememberEwmSelectableIndication(shape, showSelected, if (pending) EwmStateLayer.None else EwmStateLayer.Neutral, holdOnRelease = !failed)
    val state = when {
        pending -> stringResource(Res.string.ewm_content_film_pending)
        failed -> stringResource(Res.string.ewm_content_film_failed)
        exportMark == EwmFilmstripExportMark.Busy -> stringResource(Res.string.ewm_content_export_busy)
        exportMark == EwmFilmstripExportMark.Done -> stringResource(Res.string.ewm_content_export_done)
        exportMark == EwmFilmstripExportMark.Failed -> stringResource(Res.string.ewm_content_export_failed)
        else -> null
    }
    val gesture = when {
        failed -> Modifier.clickable(source, indication = null, role = Role.Button, onClick = onClick)
        else -> Modifier.selectable(showSelected, source, indication = null, enabled = !pending, role = Role.RadioButton, onClick = onClick)
    }.ewmInteractionGuard(source)
    val itemHovered by itemHover.collectIsHoveredAsState()
    val cellHovered by source.collectIsHoveredAsState()
    Box(modifier.hoverable(itemHover)) {
        Box(
            Modifier
                .then(
                    if (onContextMenu != null) {
                        Modifier.ewmContextMenuTrigger(!pending, inWindow = true, onOpen = onContextMenu)
                    } else {
                        Modifier
                    },
                )
                .then(gesture)
                .semantics {
                    this.contentDescription = contentDescription
                    if (state != null) stateDescription = state
                    if (pending) disabled()
                    if (customActions.isNotEmpty()) this.customActions = customActions
                }
                .size(if (vertical) metrics.cellLong else metrics.cellShort, if (vertical) metrics.cellShort else metrics.cellLong)
                .ewmFocusRing(source, shape, inset = true)
                .indication(source, indication),
        ) {
            val pad = metrics.pad
            Box(
                Modifier
                    .align(if (vertical) Alignment.CenterStart else Alignment.TopCenter)
                    .then(if (vertical) Modifier.padding(start = pad) else Modifier.padding(top = pad)),
                contentAlignment = Alignment.Center,
            ) {
                FilmstripThumb(metrics.thumb, status, thumbnail)
            }
            ContentSelectionBar(
                visible = showSelected,
                length = EwmTheme.space.space16,
                vertical = vertical,
                modifier = if (vertical) {
                    Modifier.align(Alignment.CenterEnd).padding(end = EwmTheme.space.space2)
                } else {
                    Modifier.align(Alignment.BottomCenter).padding(bottom = EwmTheme.space.space2)
                },
            )
            if (exportMark != null) {
                ContentBadgeDisc(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = EwmTheme.space.space4)
                        .clearAndSetSemantics {},
                ) {
                    when (exportMark) {
                        EwmFilmstripExportMark.Busy -> EwmBusyGlyph(EwmTheme.size.iconBadge, tint = colors.ink2)
                        EwmFilmstripExportMark.Done -> EwmIcon(EwmIcons.Check, EwmTheme.size.iconBadge, contentDescription = null, tint = colors.success)
                        EwmFilmstripExportMark.Failed -> EwmIcon(EwmIcons.Close, EwmTheme.size.iconBadge, contentDescription = null, tint = colors.danger)
                    }
                }
            }
        }
        if (onRemove != null && density == EwmDensity.Pointer && (itemHovered || cellHovered)) {
            // The disc sits in the item's top-end corner; its 28 hit box is centred on it.
            val reach = (EwmTheme.size.targetPointer - EwmTheme.size.iconPointer) / 2
            ContentRemoveBadge(
                EwmIcons.Close,
                stringResource(Res.string.ewm_content_film_remove),
                onRemove,
                Modifier.align(Alignment.TopEnd).offset(x = reach, y = -reach).hoverable(itemHover),
            )
        }
    }
}

/**
 * The add tile (`__add`): the thumbnail's footprint in `field` with the `add-photos` glyph, only where no
 * bar above offers 添加图片 (the landscape rail). Labelled "Add images". Disabled ([enabled] false):
 * no reaction, the glyph in `ink-3` as the kit's other disabled glyphs.
 */
@Composable
fun EwmFilmstripAddCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Horizontal,
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val metrics = filmstripMetrics(density)
    val colors = EwmTheme.colors
    val vertical = orientation == Orientation.Vertical
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val blank by animateEwmColorAsState(
        when {
            pressed -> colors.pressed
            hovered -> colors.hover
            else -> colors.field
        },
    )
    val ink by animateEwmColorAsState(
        when {
            !enabled -> colors.ink3
            hovered || pressed -> colors.ink
            else -> colors.ink2
        },
    )
    val label = stringResource(Res.string.ewm_content_film_add)
    val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
    Box(
        modifier
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            .semantics { contentDescription = label }
            .size(if (vertical) metrics.cellLong else metrics.cellShort, if (vertical) metrics.cellShort else metrics.cellLong)
            .ewmFocusRing(source, shape, inset = true),
    ) {
        Box(
            Modifier
                .align(if (vertical) Alignment.CenterStart else Alignment.TopCenter)
                .then(if (vertical) Modifier.padding(start = metrics.pad) else Modifier.padding(top = metrics.pad))
                .size(metrics.thumb)
                .background(blank, RoundedCornerShape(EwmTheme.radius.radiusXs)),
            contentAlignment = Alignment.Center,
        ) {
            EwmIcon(EwmIcons.AddPhotos, density.iconInline, contentDescription = null, tint = ink)
        }
    }
}

/**
 * The strip (design system v21 Filmstrip): `filmstrip-touch` 64 / `filmstrip-pointer` 76 high (in
 * [Orientation.Vertical] as wide), cells `space-4` apart. Touch keeps half the strip's length of
 * padding at both ends so any cell can stand in the middle (the centre-locked carousel); Pointer pads
 * `space-12` and centres the cells while they fit, scrolling from the start when they do not.
 *
 * One Tab stop: arrows (up / down when vertical) move and select, skipping cells [isSelectable] rejects
 * (pending); Home / End go to the ends; Delete calls [onDelete]. The strip only lays out and routes
 * keys: snapping, "the centred cell becomes current", scrolling to the current photo (`dur-view`) and
 * the hard cut stay with the host (today `EditorPhoneFilmstrip`). [item] draws cell [index] (an
 * [EwmFilmstripCell]) and must apply the given Modifier to it; [trailing] adds items after the
 * photos (an [EwmFilmstripAddCell]).
 */
@Composable
fun EwmFilmstrip(
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Horizontal,
    state: LazyListState = rememberLazyListState(),
    isSelectable: (Int) -> Boolean = { true },
    onDelete: ((Int) -> Unit)? = null,
    key: ((Int) -> Any)? = null,
    trailing: (LazyListScope.() -> Unit)? = null,
    item: @Composable LazyItemScope.(index: Int, cellModifier: Modifier) -> Unit,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val metrics = filmstripMetrics(density)
    val vertical = orientation == Orientation.Vertical
    val positions = remember(count, vertical) { if (vertical) ewmColumnPositions(count) else ewmRowPositions(count) }
    val roving = rememberEwmRovingFocus(count, ewmRovingAnchor(selected, count) { !isSelectable(it) })
    val label = stringResource(Res.string.ewm_content_film_label)
    val gap = EwmTheme.space.space4
    val thickness = if (pointer) EwmTheme.size.filmstripPointer else EwmTheme.size.filmstripTouch
    val itemModifier: @Composable (Int) -> Modifier = { index ->
        Modifier.ewmRovingItem(
            roving,
            index,
            positions,
            skip = { !isSelectable(it) },
            onMove = onSelect,
            onKey = { event -> if (event.key == Key.Delete && onDelete != null) { onDelete(index); true } else false },
        )
    }
    val content: LazyListScope.() -> Unit = {
        items(count, key = key) { index -> item(index, itemModifier(index)) }
        trailing?.invoke(this)
    }
    val group = Modifier.selectableGroup().semantics { contentDescription = label }
    BoxWithConstraints(if (vertical) modifier.width(thickness).fillMaxHeight() else modifier.height(thickness).fillMaxWidth()) {
        val length = if (vertical) maxHeight else maxWidth
        val endPad = if (pointer) EwmTheme.space.space12 else ((length - metrics.cellShort) / 2).coerceAtLeast(gap)
        val arrangement = if (pointer) Arrangement.spacedBy(gap, Alignment.CenterHorizontally) else Arrangement.spacedBy(gap)
        if (vertical) {
            LazyColumn(
                group.fillMaxHeight(),
                state = state,
                contentPadding = PaddingValues(vertical = if (pointer) endPad else gap),
                verticalArrangement = if (pointer) Arrangement.spacedBy(gap, Alignment.CenterVertically) else Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.Start,
                content = content,
            )
        } else {
            LazyRow(
                group.fillMaxWidth(),
                state = state,
                contentPadding = PaddingValues(horizontal = endPad),
                horizontalArrangement = arrangement,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

/**
 * The counter (`--counter`) short compact windows fold the strip into: [previous] and [next] (the
 * `EwmIconButton`s, `caret-left` / `caret-right`, "上一张" / "下一张", disabled at the ends)
 * around "2 / 3" (`value`, pointer `value-sm`; digits always left to right). It never shrinks inside a
 * bar. [showCount] false lets the count give way when the bar runs out of room: the arrows stay and
 * the count is still read out through [contentDescription] of the group ("照片 2，共 3 张").
 */
@Composable
fun EwmFilmstripCounter(
    index: Int,
    count: Int,
    previous: @Composable () -> Unit,
    next: @Composable () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    showCount: Boolean = true,
) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    Row(modifier.semantics { this.contentDescription = contentDescription }, verticalAlignment = Alignment.CenterVertically) {
        previous()
        if (showCount) {
            EwmText(
                "$index\u00A0/\u00A0$count",
                Modifier.widthIn(min = EwmTheme.space.space8 * CounterMinWidthSteps).clearAndSetSemantics {},
                // Digits always left to right: in RTL the no-break spaces would otherwise reorder 2 / 3 into 3 / 2.
                style = (if (pointer) EwmTheme.type.valueSm else EwmTheme.type.value).copy(textDirection = TextDirection.Ltr),
                color = EwmTheme.colors.ink,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
        next()
    }
}

/**
 * [EwmFilmstripCounter] with its specified arrows (Filmstrip `--counter`): `EwmIconButton`s
 * `caret-left` [previousLabel] ("上一张") and `caret-right` [nextLabel] ("下一张"), mirrored in
 * right-to-left, disabled at the ends. [index] is 1-based.
 */
@Composable
fun EwmFilmstripCounter(
    index: Int,
    count: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    previousLabel: String,
    nextLabel: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    showCount: Boolean = true,
) {
    EwmFilmstripCounter(
        index = index,
        count = count,
        previous = { EwmIconButton(EwmIcons.CaretLeft, previousLabel, onPrevious, enabled = index > 1) },
        next = { EwmIconButton(EwmIcons.CaretRight, nextLabel, onNext, enabled = index < count) },
        contentDescription = contentDescription,
        modifier = modifier,
        showCount = showCount,
    )
}

/** The count's minimum width: `4 × space-8` (bundle.css `.ewm-filmstrip__count`). */
private const val CounterMinWidthSteps = 4

private class FilmstripMetrics(val thumb: Dp, val pad: Dp) {
    /** Thumbnail plus the pad on both sides. */
    val cellShort: Dp get() = thumb + pad * 2

    /** Thumbnail plus the pad, and a double pad on the side that carries the bar. */
    val cellLong: Dp get() = thumb + pad * 3
}

private fun filmstripMetrics(density: EwmDensity): FilmstripMetrics = FilmstripMetrics(
    thumb = if (density == EwmDensity.Pointer) EwmTheme.size.thumbPointer else EwmTheme.size.thumbTouch,
    pad = EwmTheme.space.space4,
)

@Composable
private fun FilmstripThumb(size: Dp, status: EwmFilmstripStatus, thumbnail: (@Composable () -> Unit)?) {
    val colors = EwmTheme.colors
    val radius = EwmTheme.radius.radiusXs
    val shape = RoundedCornerShape(radius)
    val pending = status == EwmFilmstripStatus.Pending
    val showBusy = rememberEwmDelayedBusy(pending)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        val dim = Modifier.alpha(if (pending) EwmTheme.opacity.opacityFilmPending else 1f)
        if (thumbnail != null && status != EwmFilmstripStatus.Failed) {
            Box(dim.size(size).clip(shape).contentEdge(colors.swatchEdge, radius), contentAlignment = Alignment.Center) { thumbnail() }
        } else {
            Box(dim.size(size).background(colors.field, shape), contentAlignment = Alignment.Center) {
                if (status == EwmFilmstripStatus.Failed) {
                    EwmIcon(EwmIcons.Failure, LocalEwmDensity.current.iconInline, contentDescription = null, tint = colors.danger)
                }
            }
        }
        if (showBusy) EwmBusyGlyph(LocalEwmDensity.current.iconInline, tint = colors.ink2)
    }
}
