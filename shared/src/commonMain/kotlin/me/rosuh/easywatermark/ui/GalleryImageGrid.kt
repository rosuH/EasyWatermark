package me.rosuh.easywatermark.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_selected
import me.rosuh.easywatermark.shared.generated.resources.cd_unselected
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.inputs.EwmSelectionMark
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource
import kotlin.time.TimeSource.Monotonic.ValueTimeMark

private const val NANOS_PER_SECOND: Double = 1_000_000_000.0

/**
 * Gesture-session bookkeeping for long-press drag select.
 *
 * Deliberately plain (not Snapshot state): the drag callbacks and the auto-scroll frame loop
 * write these ~60×/s and nothing reads them during composition, so keeping them off the
 * snapshot system means a drag never invalidates the grid.
 */
private class GalleryDragSession {
    var anchor: Int = -1
    var extent: Int = -1
    var pointer: Offset = Offset.Unspecified
    var viewportHeight: Float = 0f
    var edgePx: Float = 0f
    var maxSpeedPxPerSec: Float = 0f
    var autoScroll: Job? = null
    private var lastTick: ValueTimeMark? = null

    /** True at most once per [GalleryDragAutoScroll.MIN_TICK_INTERVAL]. */
    fun shouldTick(): Boolean {
        val now = TimeSource.Monotonic.markNow()
        val previous = lastTick
        if (previous != null && now - previous < GalleryDragAutoScroll.MIN_TICK_INTERVAL) {
            return false
        }
        lastTick = now
        return true
    }

    fun stopAutoScroll() {
        autoScroll?.cancel()
        autoScroll = null
    }

    fun reset() {
        stopAutoScroll()
        anchor = -1
        extent = -1
        pointer = Offset.Unspecified
        viewportHeight = 0f
        lastTick = null
    }
}

/**
 * The in-app gallery's grid (design system v21, Gallery): square cells at least
 * `gallery-cell-min` ([minCellSize]) wide, `space-4` apart, edge to edge; the column count follows
 * the width (about 4 at 390, 9 at 834).
 *
 * Selection is driven by [isSelected] / [onSetSelected] (local Snapshot state). A tap toggles one
 * cell. **Long-press + drag** (iOS Photos / legacy MultiSelectRv): after a long press, sliding
 * without lifting the finger selects the run from the anchor cell to the cell under the finger in
 * reading order; dragging back shrinks the run. Holding the finger in the top/bottom band keeps the
 * grid scrolling and keeps selecting the rows that come into view ([GalleryDragAutoScroll]).
 * Moving before the long press scrolls.
 */
@Composable
fun GalleryImageGrid(
    images: List<Image>,
    isSelected: (Image) -> Boolean,
    onSetSelected: (Image, Int, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    minCellSize: Dp = EwmTheme.size.galleryCellMin,
    contentPadding: PaddingValues = PaddingValues(),
    thumbnail: @Composable (image: Image, contentDescription: String, modifier: Modifier) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var dragActive by remember { mutableStateOf(false) }
    // P3: freeze the list identity for the drag session so a host rebuild of [images]
    // mid-paint (e.g. an undecodable row being pruned) cannot re-key the grid or restart
    // range arithmetic.
    var dragFrozenImages by remember { mutableStateOf<List<Image>?>(null) }
    val listForGesture = dragFrozenImages ?: images
    val displayImages = if (dragActive) listForGesture else images

    val imagesState = rememberUpdatedState(listForGesture)
    val onSetSelectedState = rememberUpdatedState(onSetSelected)
    val drag = remember { GalleryDragSession() }

    // Cell chrome hoisted out of the item scope: these were resolved per visible cell on
    // every recomposition, which is thousands of lookups across a library-sized grid.
    val selectedPhrase = stringResource(Res.string.cd_selected)
    val unselectedPhrase = stringResource(Res.string.cd_unselected)
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    // Gallery page: the inset and the fill change over dur-quick; Reduced and Off switch at once.
    val insetSpec: FiniteAnimationSpec<Dp> = if (motionAllowsTravel(currentMotionPolicy())) {
        ewmTween(EwmTheme.motion.durQuick)
    } else {
        snap()
    }

    fun hitIndex(pos: Offset): Int? {
        val info = gridState.layoutInfo
        val x = pos.x
        val y = pos.y
        val hit = info.visibleItemsInfo.firstOrNull { item ->
            val left = item.offset.x.toFloat()
            val top = item.offset.y.toFloat()
            val right = left + item.size.width
            val bottom = top + item.size.height
            x >= left && x < right && y >= top && y < bottom
        }
        return hit?.index
    }

    fun paintRangeTo(target: Int) {
        val list = imagesState.value
        if (list.isEmpty() || drag.anchor !in list.indices) return
        val next = target.coerceIn(0, list.lastIndex)
        val previous = drag.extent.coerceIn(0, list.lastIndex)
        if (next == previous) return
        drag.extent = next
        forEachDragRangeDelta(drag.anchor, previous, next) { index, selected ->
            onSetSelectedState.value(list[index], index, selected)
        }
        if (drag.shouldTick()) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    fun startAutoScroll() {
        if (drag.autoScroll?.isActive == true) return
        drag.autoScroll = scope.launch {
            var lastFrame = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                val seconds = ((now - lastFrame) / NANOS_PER_SECOND).toFloat()
                    .coerceIn(0f, GalleryDragAutoScroll.MAX_FRAME_SECONDS)
                lastFrame = now
                val pointer = drag.pointer
                if (pointer.isUnspecified) continue
                val fraction = GalleryDragAutoScroll.speedFraction(
                    pointerY = pointer.y,
                    viewportHeight = drag.viewportHeight,
                    edgePx = drag.edgePx,
                )
                if (fraction == 0f) continue
                gridState.scrollBy(fraction * drag.maxSpeedPxPerSec * seconds)
                // The finger may be parked: keep painting the rows scrolling under it.
                hitIndex(pointer)?.let(::paintRangeTo)
            }
        }
    }

    fun endDrag() {
        drag.reset()
        dragActive = false
        dragFrozenImages = null
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minCellSize),
        modifier = modifier
            // Keyed on Unit: the list is read through [imagesState], and re-keying on
            // size would cancel an in-flight drag whenever the host prunes a row.
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        val list = imagesState.value
                        val idx = hitIndex(offset) ?: return@detectDragGesturesAfterLongPress
                        if (idx !in list.indices) return@detectDragGesturesAfterLongPress
                        dragFrozenImages = list
                        dragActive = true
                        drag.anchor = idx
                        drag.extent = idx
                        drag.pointer = offset
                        drag.viewportHeight = size.height.toFloat()
                        drag.edgePx = GalleryDragAutoScroll.EDGE_DP.dp.toPx()
                        drag.maxSpeedPxPerSec =
                            GalleryDragAutoScroll.MAX_SPEED_DP_PER_SEC.dp.toPx()
                        onSetSelectedState.value(list[idx], idx, true)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        PlatformHaptics.selectionTick()
                        startAutoScroll()
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (!dragActive) return@detectDragGesturesAfterLongPress
                        drag.pointer = change.position
                        hitIndex(change.position)?.let(::paintRangeTo)
                    },
                    onDragEnd = { endDrag() },
                    onDragCancel = { endDrag() },
                )
            },
        state = gridState,
        contentPadding = contentPadding,
        userScrollEnabled = !dragActive,
        horizontalArrangement = Arrangement.spacedBy(space.space4),
        verticalArrangement = Arrangement.spacedBy(space.space4),
    ) {
        itemsIndexed(
            items = displayImages,
            key = { _: Int, item: Image -> item.id },
            contentType = { _, _ -> "gallery_cell" },
        ) { index, image ->
            val selected = isSelected(image)
            GalleryImageCell(
                image = image,
                selected = selected,
                insetSpec = insetSpec,
                field = colors.field,
                selectedFill = colors.selected,
                markInset = space.space8,
                selectedPhrase = selectedPhrase,
                unselectedPhrase = unselectedPhrase,
                haptic = haptic,
                onToggle = {
                    onSetSelected(image, index, !selected)
                },
                thumbnail = thumbnail,
            )
        }
    }
}

/**
 * One photo cell: the square thumbnail on `field` (shown until it loads), never rounded, never
 * outlined. Selected (ADR-0044-D8): the photo insets `space-8` on the `selected` fill and the round
 * mark appears in the top end corner, `space-8` in; no outline. The cell is the checkbox; the mark
 * only draws its state.
 */
@Composable
private fun GalleryImageCell(
    image: Image,
    selected: Boolean,
    insetSpec: FiniteAnimationSpec<Dp>,
    field: Color,
    selectedFill: Color,
    markInset: Dp,
    selectedPhrase: String,
    unselectedPhrase: String,
    haptic: HapticFeedback,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: @Composable (image: Image, contentDescription: String, modifier: Modifier) -> Unit,
) {
    val cardCd = remember(image.name, selected, selectedPhrase, unselectedPhrase) {
        AccessibilitySemantics.galleryImageContentDescription(
            imageName = image.name,
            selected = selected,
            selectedPhrase = selectedPhrase,
            unselectedPhrase = unselectedPhrase,
        )
    }
    val inset: State<Dp> = animateDpAsState(if (selected) markInset else 0.dp, insetSpec, label = "galleryInset")
    val ground: State<Color> = animateEwmColorAsState(if (selected) selectedFill else field, EwmTheme.motion.durQuick)
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            // I2: name + selected + checkbox role (not color-only selection).
            .semantics {
                contentDescription = cardCd
                this.selected = selected
                stateDescription = if (selected) selectedPhrase else unselectedPhrase
                role = Role.Checkbox
            }
            .testTag("galleryImageCard")
            .toggleable(
                value = selected,
                interactionSource = source,
                indication = null,
                role = Role.Checkbox,
                onValueChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onToggle()
                },
            )
            .ewmFocusRing(source, CellShape, inset = true)
            // Read in draw / layout only, so the inset animation never recomposes the cell.
            .drawBehind { drawRect(ground.value) },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val pad = inset.value.roundToPx()
                    val placeable = measurable.measure(constraints.offset(-2 * pad, -2 * pad))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(pad, pad) }
                }
                .clipToBounds(),
        ) {
            thumbnail(image, image.name, Modifier.fillMaxSize())
        }
        // The whole page selects many: an empty ring on every photo would only cover them, so the
        // mark is composed for selected cells only and fades in.
        AnimatedVisibility(
            visible = selected,
            modifier = Modifier.align(Alignment.TopEnd).padding(markInset),
            enter = ewmFadeIn(),
            exit = ExitTransition.None,
        ) {
            EwmSelectionMark(checked = true)
        }
    }
}

/** Cells are square-cornered; the keyboard ring follows that. */
private val CellShape = RoundedCornerShape(0.dp)
