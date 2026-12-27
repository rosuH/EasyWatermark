package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.toUiProjection
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_photo_next
import me.rosuh.easywatermark.shared.generated.resources.editor_photo_position
import me.rosuh.easywatermark.shared.generated.resources.editor_photo_previous
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_label
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_pending
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_remove
import me.rosuh.easywatermark.shared.generated.resources.ios_import_remove
import me.rosuh.easywatermark.shared.generated.resources.ios_import_retry
import me.rosuh.easywatermark.ui.EditorFilmstripInteraction
import me.rosuh.easywatermark.ui.EditorMediaSlot
import me.rosuh.easywatermark.ui.EditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.centeredItemIndex
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripStatus
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmScrollToItem
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import org.jetbrains.compose.resources.stringResource

/**
 * The photo cells' right-click Menu (EditorDesktopMenus 右键菜单): Remove, with its key hint
 * [shortcut] (`Delete`), takes that photo out of the batch through [onRemove]. The shell passes one
 * only where the Menu is offered (Pointer, more than one photo, no export running).
 */
@Immutable
internal class EditorFilmstripRemove(val onRemove: (ImageInfoUi) -> Unit, val shortcut: String?)

/** The filmstrip's height for the density: `filmstrip-touch` 64 / `filmstrip-pointer` 76. */
@Composable
internal fun editorFilmstripHeight() =
    if (LocalEwmDensity.current == EwmDensity.Pointer) EwmTheme.size.filmstripPointer else EwmTheme.size.filmstripTouch

/**
 * The editor shells' filmstrip (design system Filmstrip, kit [EwmFilmstripCell]): the legacy image
 * list, or the progressive import slots when a host injects them. Draws nothing when there is
 * nothing to show (the caller keeps the slot's room).
 *
 * The phone dock and the inspector's stage column use it [Orientation.Horizontal]; the short
 * window's start-edge rail [Orientation.Vertical] with the add cell as [trailing] (Filmstrip
 * `--vertical`, EditorLandscape). [centerLocked]: Touch keeps the current cell in the middle and a
 * settled fling picks the centred photo; false (Pointer, and the rail on both densities) lets only
 * a tap or click pick: horizontally the cells are centred while they fit and scroll from the start
 * when they do not; the rail lists them from the top. [keysEnabled] false lets the arrow keys
 * pass on (a selected Single watermark takes them).
 */
@Composable
internal fun EditorPhoneFilmstrip(
    inputs: EditorShellInputs,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    onImageSelected: (ImageInfoUi) -> Unit,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Horizontal,
    centerLocked: Boolean = true,
    keysEnabled: () -> Boolean = { true },
    remove: EditorFilmstripRemove? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val progressive = inputs.progressiveSlots
    val imageList = inputs.imageList
    if (progressive != null && progressive.state.slots.isNotEmpty()) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            ProgressiveFilmstrip(progressive, thumbnail, orientation, centerLocked, keysEnabled, trailing)
        }
    } else if (imageList.isNotEmpty()) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            val count = imageList.size
            EditorPhoneFilmstripScaffold(
                items = imageList,
                keyOf = { it.uri.value },
                selectedKey = inputs.selected?.uri?.value,
                canSelect = { true },
                onItemSelected = onImageSelected,
                testTag = "editorPhotoStrip",
                orientation = orientation,
                centerLocked = centerLocked,
                keysEnabled = keysEnabled,
                trailing = trailing,
            ) { image, index, isSelected, onClick ->
                PhotoCell(image, index, count, isSelected, onClick, thumbnail, orientation, remove)
            }
        }
    } else if (trailing != null) {
        Box(modifier) { trailing() }
    }
}

@Composable
private fun PhotoCell(
    image: ImageInfoUi,
    index: Int,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    orientation: Orientation,
    remove: EditorFilmstripRemove?,
) {
    val position = stringResource(Res.string.editor_photo_position, index + 1, count)
    var menu by remember { mutableStateOf<EwmMenuAnchor?>(null) }
    Box {
        EwmFilmstripCell(
            selected = selected,
            onClick = onClick,
            contentDescription = position,
            orientation = orientation,
            onContextMenu = if (remove != null) ({ menu = EwmMenuAnchor.AtWindow(it) }) else null,
            thumbnail = { thumbnail(image, null, Modifier.fillMaxSize()) },
        )
        if (remove != null) {
            EwmMenu(
                expanded = menu != null,
                onDismissRequest = { menu = null },
                contentDescription = position,
                // The key the item shows: Delete or Backspace in the open menu is a click on
                // Remove for this photo (before the menu's type-ahead sees the key).
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (!isRemovePhotoKey(event)) return@onPreviewKeyEvent false
                    remove.onRemove(image)
                    menu = null
                    true
                },
                anchor = menu ?: EwmMenuAnchor.Trigger,
            ) {
                EwmMenuItem(
                    stringResource(Res.string.ewm_content_film_remove),
                    { remove.onRemove(image) },
                    Modifier.testTag("editorFilmstripRemove:$index"),
                    icon = EwmIcons.Close,
                    shortcut = remove.shortcut,
                )
            }
        }
    }
}

@Composable
private fun ProgressiveFilmstrip(
    presentation: EditorProgressiveSlotPresentation,
    thumbnail: @Composable (ImageInfoUi, String?, Modifier) -> Unit,
    orientation: Orientation,
    centerLocked: Boolean,
    keysEnabled: () -> Boolean,
    trailing: (@Composable () -> Unit)?,
) {
    // The cells call the latest callbacks through this: an import tick changes the presentation, not every cell.
    val latest = rememberUpdatedState(presentation)
    val slots = presentation.state.slots
    val selectedKey = presentation.state.focusedImportId?.takeIf { presentation.state.slot(it) is EditorMediaSlot.Ready }
    EditorPhoneFilmstripScaffold(
        items = slots,
        keyOf = { it.importId },
        selectedKey = selectedKey,
        // Ready only; a pending cell does nothing, a failed one opens its menu.
        canSelect = { EditorFilmstripInteraction.canSelectSlot(it) },
        onItemSelected = { slot -> (slot as? EditorMediaSlot.Ready)?.let { latest.value.onSelectReady(it.importId) } },
        testTag = "progressiveImportFilmstrip",
        orientation = orientation,
        centerLocked = centerLocked,
        keysEnabled = keysEnabled,
        trailing = trailing,
    ) { slot, index, isSelected, onClick ->
        ProgressiveCell(slot, index, slots.size, isSelected, onClick, latest, thumbnail, orientation)
    }
}

@Composable
private fun ProgressiveCell(
    slot: EditorMediaSlot,
    index: Int,
    count: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    presentation: State<EditorProgressiveSlotPresentation>,
    thumbnail: @Composable (ImageInfoUi, String?, Modifier) -> Unit,
    orientation: Orientation,
) {
    val position = stringResource(Res.string.editor_photo_position, index + 1, count)
    val retryLabel = stringResource(Res.string.ios_import_retry)
    val removeLabel = stringResource(Res.string.ios_import_remove)
    var menu by remember { mutableStateOf<EwmMenuAnchor?>(null) }
    val id = slot.importId
    val slotTag = "progressiveImportSlot:$id"
    val pendingState = stringResource(Res.string.ewm_content_film_pending)
    val actions = buildList {
        if (slot is EditorMediaSlot.Failed) add(CustomAccessibilityAction(retryLabel) { presentation.value.onRetry(id); true })
        add(CustomAccessibilityAction(removeLabel) { presentation.value.onRemove(id); true })
    }
    Box {
        EwmFilmstripCell(
            selected = selected,
            onClick = if (slot is EditorMediaSlot.Failed) ({ menu = EwmMenuAnchor.Trigger }) else onSelect,
            contentDescription = position,
            // A pending cell is covered by the tap layer below, which speaks for it.
            modifier = if (slot is EditorMediaSlot.Pending) Modifier.clearAndSetSemantics { testTag = slotTag } else Modifier.testTag(slotTag),
            status = when (slot) {
                is EditorMediaSlot.Ready -> EwmFilmstripStatus.Ready
                is EditorMediaSlot.Pending -> EwmFilmstripStatus.Pending
                is EditorMediaSlot.Failed -> EwmFilmstripStatus.Failed
            },
            onContextMenu = { menu = EwmMenuAnchor.AtWindow(it) },
            orientation = orientation,
            thumbnail = (slot as? EditorMediaSlot.Ready)?.let { ready ->
                {
                    Box(
                        Modifier
                            .fillMaxSize()
                            // Drives the host's 128/160/192 thumbnail buckets, as the old strip did.
                            .onSizeChanged { size -> maxOf(size.width, size.height).takeIf { it > 0 }?.let { presentation.value.onCellPxMeasured(it) } },
                    ) {
                        thumbnail(ready.image.toUiProjection(), null, Modifier.fillMaxSize())
                    }
                }
            },
            customActions = actions,
        )
        if (slot is EditorMediaSlot.Pending) {
            // Today's strip moves a tapped pending photo to the front of the import queue. The kit
            // cell takes no tap while pending, so a transparent layer above it catches the tap. A
            // screen reader stops on the layer, not on what it covers: it carries the cell's name,
            // state and actions.
            Box(
                Modifier
                    .matchParentSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { presentation.value.onPrioritize(id) }
                    .semantics {
                        contentDescription = position
                        stateDescription = pendingState
                        customActions = actions
                    },
            )
        }
        EwmMenu(
            expanded = menu != null,
            onDismissRequest = { menu = null },
            contentDescription = position,
            anchor = menu ?: EwmMenuAnchor.Trigger,
        ) {
            if (slot is EditorMediaSlot.Failed) {
                EwmMenuItem(retryLabel, { presentation.value.onRetry(id) }, Modifier.testTag("progressiveImportRetry:$id"), icon = EwmIcons.Retry)
            }
            EwmMenuItem(removeLabel, { presentation.value.onRemove(id) }, Modifier.testTag("progressiveImportRemove:$id"), icon = EwmIcons.Close)
        }
    }
}

/**
 * The centre-locked carousel of the phone filmstrip. The interaction logic is the old filmstrip's,
 * unchanged: the same [EditorFilmstripInteraction]
 * decisions, tap publishes once and scrolls programmatically, a user fling publishes the centred
 * selectable cell when it settles, re-centring on a selection change and on a width change, ← / →
 * while focused, and the same haptics. Only the drawing is new: kit cells (selected fill + bar)
 * instead of a fixed centre frame, the design system's strip height, cell width and gap.
 *
 * Phase 5: [orientation] Vertical lays the same strip out as a column (↑ / ↓ while focused) for
 * the short window's rail; [centerLocked] false is the Pointer strip (no snapping, no pick on
 * settle, cells centred while they fit, a selection change scrolls its cell into view only when it
 * is not); [keysEnabled] false lets the arrows pass on; [trailing] adds the add cell after the photos.
 *
 * Pointer: the strip is one Tab stop with its own ring (guide 10); its photos take no focus, and a
 * click on one focuses the strip so the arrows go on from it. A failed import keeps its own stop: the
 * arrows skip it and only a press opens its Retry / Remove menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun <T> EditorPhoneFilmstripScaffold(
    items: List<T>,
    keyOf: (T) -> String,
    selectedKey: String?,
    canSelect: (T) -> Boolean,
    onItemSelected: (T) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Horizontal,
    centerLocked: Boolean = true,
    keysEnabled: () -> Boolean = { true },
    trailing: (@Composable () -> Unit)? = null,
    cell: @Composable (item: T, index: Int, selected: Boolean, onClick: () -> Unit) -> Unit,
) {
    val vertical = orientation == Orientation.Vertical
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val focusSource = remember { MutableInteractionSource() }
    val overscroll = rememberOverscrollEffect()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()
    val haptics by rememberUpdatedState(currentEwmHaptics())
    val density = LocalDensity.current
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val motionPolicy = currentMotionPolicy()
    val gap = EwmTheme.space.space4
    // Cell width across the strip: the thumbnail plus space-4 on both sides (Filmstrip "单元").
    val cellWidth = (if (pointer) EwmTheme.size.thumbPointer else EwmTheme.size.thumbTouch) + gap * 2
    val label = stringResource(Res.string.ewm_content_film_label)
    // The strip's length along its axis (width, or height when vertical).
    var stripWidthPx by remember { mutableIntStateOf(0) }
    val stripWidth = with(density) { stripWidthPx.toDp() }
    val keysOn by rememberUpdatedState(keysEnabled)
    var lastAppliedKey by remember { mutableStateOf(selectedKey) }
    var programmaticScroll by remember { mutableStateOf(false) }

    val itemsState = rememberUpdatedState(items)
    val keyOfState = rememberUpdatedState(keyOf)
    val canSelectState = rememberUpdatedState(canSelect)
    val onItemSelectedState = rememberUpdatedState(onItemSelected)
    val lastAppliedState = rememberUpdatedState(lastAppliedKey)
    val selectedKeyState = rememberUpdatedState(selectedKey)

    // [tick]: a finger picked it (tap); keys and programmatic changes switch silently (guide 05 换照片).
    fun applyCenteredSelection(target: T, tick: Boolean) {
        val key = keyOfState.value(target)
        if (!EditorFilmstripInteraction.shouldPublishOnTap(canSelectState.value(target), key, lastAppliedKey)) return
        lastAppliedKey = key
        if (tick) haptics.perform(EwmHapticEvent.PhotoChange)
        onItemSelectedState.value(target)
    }

    suspend fun scrollToIndexProgrammatic(index: Int, animated: Boolean = true) {
        // Pointer: a cell already in full view stays where it is; others come in, centred.
        val target = if (centerLocked) {
            index to 0
        } else {
            val info = listState.layoutInfo
            val seen = info.visibleItemsInfo.firstOrNull { it.index == index }
            if (seen != null && seen.offset >= info.viewportStartOffset && seen.offset + seen.size <= info.viewportEndOffset) return
            val span = info.viewportEndOffset - info.viewportStartOffset
            index to -((span - (seen?.size ?: info.visibleItemsInfo.firstOrNull()?.size ?: 0)) / 2).coerceAtLeast(0)
        }
        // Mark before scrolling so isScrollInProgress never counts as a user fling.
        programmaticScroll = true
        try {
            // ADR-0044-D7: a dur-view tween, not the default spring; a jump under Reduced and Off.
            if (animated) listState.ewmScrollToItem(target.first, target.second, motionPolicy) else listState.scrollToItem(target.first, target.second)
        } finally {
            programmaticScroll = false
        }
    }

    // Re-centre on a selection change only; list growth (add more) must not yank the scroll.
    LaunchedEffect(EditorFilmstripInteraction.recenterEffectKey(selectedKey)) {
        val current = itemsState.value
        if (current.isEmpty() || selectedKey == null) return@LaunchedEffect
        val index = current.indexOfFirst { keyOfState.value(it) == selectedKey }
        if (index < 0) return@LaunchedEffect
        val centerIdx = centeredItemIndex(listState)
        val atCenter = centerIdx != null && current.getOrNull(centerIdx)?.let { keyOfState.value(it) } == selectedKey
        val userScrollInProgress = listState.isScrollInProgress && !programmaticScroll
        val needsRecenter = EditorFilmstripInteraction.shouldProgrammaticRecenter(selectedKey, lastAppliedKey, atCenter, userScrollInProgress)
        lastAppliedKey = selectedKey
        if (needsRecenter) scrollToIndexProgrammatic(index, animated = true)
    }

    // A width change moves the centring padding: re-snap the selection at once.
    var lastStripWidthPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(stripWidthPx) {
        val previous = lastStripWidthPx
        lastStripWidthPx = stripWidthPx
        val key = selectedKeyState.value
        val userScrollInProgress = listState.isScrollInProgress && !programmaticScroll
        if (!EditorFilmstripInteraction.shouldRecenterOnViewportResize(key, previous, stripWidthPx, userScrollInProgress)) return@LaunchedEffect
        val current = itemsState.value
        if (current.isEmpty() || key == null) return@LaunchedEffect
        val index = current.indexOfFirst { keyOfState.value(it) == key }
        if (index < 0) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        lastAppliedKey = key
        scrollToIndexProgrammatic(index, animated = false)
    }

    // A user fling settles: the centred selectable cell becomes current (Touch only: on Pointer
    // scrolling never picks, a click does).
    if (centerLocked) LaunchedEffect(listState) {
        var wasUserScrolling = false
        snapshotFlow { listState.isScrollInProgress to programmaticScroll }
            .distinctUntilChanged()
            .collect { (scrolling, programmatic) ->
                if (programmatic) {
                    wasUserScrolling = false
                    return@collect
                }
                if (scrolling) {
                    wasUserScrolling = true
                    return@collect
                }
                if (!wasUserScrolling) return@collect
                wasUserScrolling = false
                withFrameNanos { }
                withFrameNanos { }
                val current = itemsState.value
                if (current.isEmpty()) return@collect
                val idx = centeredItemIndex(listState) ?: return@collect
                val target = current.getOrNull(idx) ?: return@collect
                val key = keyOfState.value(target)
                if (!EditorFilmstripInteraction.shouldPublishOnSettle(true, false, canSelectState.value(target), key, lastAppliedState.value)) {
                    return@collect
                }
                lastAppliedKey = key
                haptics.perform(EwmHapticEvent.PhotoChange)
                onItemSelectedState.value(target)
            }
    }

    val thickness = editorFilmstripHeight()
    Box(
        modifier = modifier
            .then(if (vertical) Modifier.fillMaxHeight().width(thickness) else Modifier.fillMaxWidth().height(thickness))
            .onGloballyPositioned {
                val length = if (vertical) it.size.height else it.size.width
                if (length != stripWidthPx) stripWidthPx = length
            }
            .testTag(testTag)
            .focusRequester(focusRequester)
            .focusable(interactionSource = focusSource)
            .then(if (pointer) Modifier.ewmFocusRing(focusSource, RoundedCornerShape(EwmTheme.radius.radiusMd), inset = true) else Modifier)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !keysOn()) return@onPreviewKeyEvent false
                val delta = when (event.key) {
                    if (vertical) Key.DirectionUp else Key.DirectionLeft -> -1
                    if (vertical) Key.DirectionDown else Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                val current = itemsState.value
                if (current.isEmpty()) return@onPreviewKeyEvent false
                val nextIndex = EditorFilmstripInteraction.adjacentSelectableIndex(
                    items = current,
                    keyOf = keyOfState.value,
                    canSelect = canSelectState.value,
                    selectedKey = selectedKeyState.value,
                    delta = delta,
                ) ?: return@onPreviewKeyEvent true
                applyCenteredSelection(current[nextIndex], tick = false)
                coroutineScope.launch { scrollToIndexProgrammatic(nextIndex) }
                true
            },
        contentAlignment = Alignment.Center,
    ) {
        // Touch: half the strip on both ends, so any cell can stand in the middle; Pointer: space-12
        // and the cells centred while they fit (Filmstrip "排布").
        val endPad = if (centerLocked) ((stripWidth - cellWidth) / 2).coerceAtLeast(0.dp) else EwmTheme.space.space12
        val content: LazyListScope.() -> Unit = {
            itemsIndexed(
                items = items,
                key = { _, item -> keyOf(item) },
                contentType = { _, item ->
                    when (item) {
                        is EditorMediaSlot.Ready -> "filmstrip_ready"
                        is EditorMediaSlot.Pending -> "filmstrip_pending"
                        is EditorMediaSlot.Failed -> "filmstrip_failed"
                        else -> "filmstrip_cell"
                    }
                },
            ) { index, item ->
                Box(if (pointer && item !is EditorMediaSlot.Failed) Modifier.focusProperties { canFocus = false } else Modifier) {
                    cell(item, index, keyOf(item) == selectedKey) {
                        if (pointer) focusRequester.requestFocus()
                        if (canSelect(item)) {
                            applyCenteredSelection(item, tick = true)
                            coroutineScope.launch { scrollToIndexProgrammatic(index) }
                        }
                    }
                }
            }
            if (trailing != null) item(key = "editorFilmstripTrailing", contentType = "filmstrip_trailing") { trailing() }
        }
        val group = Modifier
            .fillMaxSize()
            .selectableGroup()
            .semantics { contentDescription = label }
        if (vertical) {
            // The rail's strip runs from the top (EditorLandscape: back, then the photos, then the add cell).
            LazyColumn(
                modifier = group,
                contentPadding = PaddingValues(top = if (centerLocked) endPad else gap, bottom = if (centerLocked) endPad else gap),
                verticalArrangement = Arrangement.spacedBy(gap),
                state = listState,
                flingBehavior = if (centerLocked) snapFling else ScrollableDefaults.flingBehavior(),
                overscrollEffect = overscroll,
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        } else {
            LazyRow(
                modifier = group,
                contentPadding = PaddingValues(start = endPad, end = endPad),
                horizontalArrangement = if (centerLocked) Arrangement.spacedBy(gap) else Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                state = listState,
                flingBehavior = if (centerLocked) snapFling else ScrollableDefaults.flingBehavior(),
                overscrollEffect = overscroll,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

/**
 * Compact short windows fold the filmstrip into the top bar (Filmstrip `--counter`): ‹ n / m › over
 * the photos that can be shown (pending and failed ones are skipped), with the same switch haptics.
 */
@Composable
internal fun EditorPhoneFilmstripCounter(
    imageList: List<ImageInfoUi>,
    selected: ImageInfoUi?,
    progressive: EditorProgressiveSlotPresentation?,
    onImageSelected: (ImageInfoUi) -> Unit,
    showCount: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = currentEwmHaptics()
    val slots = progressive?.state?.slots.orEmpty()
    val focusedId = progressive?.state?.focusedImportId
    val readySlots = slots.filterIsInstance<EditorMediaSlot.Ready>()
    val useSlots = slots.isNotEmpty()
    val count = if (useSlots) readySlots.size else imageList.size
    if (count == 0) return
    val index = if (useSlots) {
        readySlots.indexOfFirst { it.importId == focusedId }
    } else {
        imageList.indexOfFirst { it.uri.value == selected?.uri?.value }
    }.coerceAtLeast(0)
    fun go(to: Int) {
        if (to !in 0 until count || to == index) return
        haptics.perform(EwmHapticEvent.PhotoChange)
        val ready = readySlots.getOrNull(to)
        if (useSlots && ready != null) progressive?.onSelectReady(ready.importId) else if (!useSlots) onImageSelected(imageList[to])
    }
    EwmFilmstripCounter(
        index = index + 1,
        count = count,
        onPrevious = { go(index - 1) },
        onNext = { go(index + 1) },
        previousLabel = stringResource(Res.string.editor_photo_previous),
        nextLabel = stringResource(Res.string.editor_photo_next),
        contentDescription = stringResource(Res.string.editor_photo_position, index + 1, count),
        // The top bar composes both forms and places one: tag them apart.
        modifier = modifier.testTag(if (showCount) EditorTestTags.FilmstripCounter else EditorTestTags.FilmstripCounter + "Compact"),
        showCount = showCount,
    )
}
