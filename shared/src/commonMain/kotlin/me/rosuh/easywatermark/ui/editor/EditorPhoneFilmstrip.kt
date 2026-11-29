package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
import me.rosuh.easywatermark.shared.generated.resources.ios_import_remove
import me.rosuh.easywatermark.shared.generated.resources.ios_import_retry
import me.rosuh.easywatermark.ui.EditorFilmstripInteraction
import me.rosuh.easywatermark.ui.EditorMediaSlot
import me.rosuh.easywatermark.ui.EditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.PlatformHaptics
import me.rosuh.easywatermark.ui.centeredItemIndex
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripStatus
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** The filmstrip's height for the density: `filmstrip-touch` 64 / `filmstrip-pointer` 76. */
@Composable
internal fun editorFilmstripHeight() =
    if (LocalEwmDensity.current == EwmDensity.Pointer) EwmTheme.size.filmstripPointer else EwmTheme.size.filmstripTouch

/**
 * The phone shell's filmstrip (design system Filmstrip, kit [EwmFilmstripCell]): the legacy image
 * list, or the progressive import slots when a host injects them. Draws nothing when there is
 * nothing to show (the caller keeps the slot's height).
 */
@Composable
internal fun EditorPhoneFilmstrip(
    imageList: List<ImageInfoUi>,
    selected: ImageInfoUi?,
    progressive: EditorProgressiveSlotPresentation?,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String, modifier: Modifier) -> Unit,
    onImageSelected: (ImageInfoUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (progressive != null && progressive.state.slots.isNotEmpty()) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            ProgressiveFilmstrip(progressive, thumbnail)
        }
    } else if (imageList.isNotEmpty()) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            val count = imageList.size
            EditorPhoneFilmstripScaffold(
                items = imageList,
                keyOf = { it.uri.value },
                selectedKey = selected?.uri?.value,
                canSelect = { true },
                onItemSelected = onImageSelected,
                testTag = "editorPhotoStrip",
            ) { image, index, isSelected, onClick ->
                EwmFilmstripCell(
                    selected = isSelected,
                    onClick = onClick,
                    contentDescription = stringResource(Res.string.editor_photo_position, index + 1, count),
                    thumbnail = { thumbnail(image, "image", Modifier.fillMaxSize()) },
                )
            }
        }
    }
}

@Composable
private fun ProgressiveFilmstrip(
    presentation: EditorProgressiveSlotPresentation,
    thumbnail: @Composable (ImageInfoUi, String, Modifier) -> Unit,
) {
    val slots = presentation.state.slots
    val selectedKey = presentation.state.focusedImportId?.takeIf { presentation.state.slot(it) is EditorMediaSlot.Ready }
    EditorPhoneFilmstripScaffold(
        items = slots,
        keyOf = { it.importId },
        selectedKey = selectedKey,
        // Ready only; a pending cell does nothing, a failed one opens its menu.
        canSelect = { EditorFilmstripInteraction.canSelectSlot(it) },
        onItemSelected = { slot -> (slot as? EditorMediaSlot.Ready)?.let { presentation.onSelectReady(it.importId) } },
        testTag = "progressiveImportFilmstrip",
    ) { slot, index, isSelected, onClick ->
        ProgressiveCell(slot, index, slots.size, isSelected, onClick, presentation, thumbnail)
    }
}

@Composable
private fun ProgressiveCell(
    slot: EditorMediaSlot,
    index: Int,
    count: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    presentation: EditorProgressiveSlotPresentation,
    thumbnail: @Composable (ImageInfoUi, String, Modifier) -> Unit,
) {
    val position = stringResource(Res.string.editor_photo_position, index + 1, count)
    val retryLabel = stringResource(Res.string.ios_import_retry)
    val removeLabel = stringResource(Res.string.ios_import_remove)
    var menu by remember { mutableStateOf<EwmMenuAnchor?>(null) }
    val id = slot.importId
    val actions = buildList {
        if (slot is EditorMediaSlot.Failed) add(CustomAccessibilityAction(retryLabel) { presentation.onRetry(id); true })
        add(CustomAccessibilityAction(removeLabel) { presentation.onRemove(id); true })
    }
    Box {
        EwmFilmstripCell(
            selected = selected,
            onClick = if (slot is EditorMediaSlot.Failed) ({ menu = EwmMenuAnchor.Trigger }) else onSelect,
            contentDescription = position,
            modifier = Modifier
                .testTag("progressiveImportSlot:$id")
                .semantics { customActions = actions },
            status = when (slot) {
                is EditorMediaSlot.Ready -> EwmFilmstripStatus.Ready
                is EditorMediaSlot.Pending -> EwmFilmstripStatus.Pending
                is EditorMediaSlot.Failed -> EwmFilmstripStatus.Failed
            },
            onContextMenu = { menu = EwmMenuAnchor.AtWindow(it) },
            thumbnail = (slot as? EditorMediaSlot.Ready)?.let { ready ->
                {
                    Box(
                        Modifier
                            .fillMaxSize()
                            // Drives the host's 128/160/192 thumbnail buckets, as the old strip did.
                            .onSizeChanged { size -> maxOf(size.width, size.height).takeIf { it > 0 }?.let(presentation.onCellPxMeasured) },
                    ) {
                        thumbnail(ready.image.toUiProjection(), position, Modifier.fillMaxSize())
                    }
                }
            },
        )
        if (slot is EditorMediaSlot.Pending) {
            // Today's strip moves a tapped pending photo to the front of the import queue. The kit
            // cell takes no tap while pending, so a transparent layer above it catches the tap.
            Box(
                Modifier
                    .matchParentSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { presentation.onPrioritize(id) },
            )
        }
        EwmMenu(
            expanded = menu != null,
            onDismissRequest = { menu = null },
            contentDescription = position,
            anchor = menu ?: EwmMenuAnchor.Trigger,
        ) {
            if (slot is EditorMediaSlot.Failed) {
                EwmMenuItem(retryLabel, { presentation.onRetry(id) }, Modifier.testTag("progressiveImportRetry:$id"), icon = EwmIcons.Retry)
            }
            EwmMenuItem(removeLabel, { presentation.onRemove(id) }, Modifier.testTag("progressiveImportRemove:$id"), icon = EwmIcons.Close)
        }
    }
}

/**
 * The centre-locked carousel of the phone filmstrip. The interaction logic is today's
 * `EditorFilmstripScaffold` (`EditorPhotoStrip.kt`), unchanged: the same [EditorFilmstripInteraction]
 * decisions, tap publishes once and scrolls programmatically, a user fling publishes the centred
 * selectable cell when it settles, re-centring on a selection change and on a width change, ← / →
 * while focused, and the same haptics. Only the drawing is new: kit cells (selected fill + bar)
 * instead of a fixed centre frame, the design system's strip height, cell width and gap.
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
    cell: @Composable (item: T, index: Int, selected: Boolean, onClick: () -> Unit) -> Unit,
) {
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val overscroll = rememberOverscrollEffect()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()
    val composeHaptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val gap = EwmTheme.space.space4
    // Cell width across the strip: the thumbnail plus space-4 on both sides (Filmstrip "单元").
    val cellWidth = (if (pointer) EwmTheme.size.thumbPointer else EwmTheme.size.thumbTouch) + gap * 2
    val label = stringResource(Res.string.ewm_content_film_label)
    var stripWidthPx by remember { mutableIntStateOf(0) }
    val stripWidth = with(density) { stripWidthPx.toDp() }
    var lastAppliedKey by remember { mutableStateOf(selectedKey) }
    var programmaticScroll by remember { mutableStateOf(false) }

    val itemsState = rememberUpdatedState(items)
    val keyOfState = rememberUpdatedState(keyOf)
    val canSelectState = rememberUpdatedState(canSelect)
    val onItemSelectedState = rememberUpdatedState(onItemSelected)
    val lastAppliedState = rememberUpdatedState(lastAppliedKey)
    val selectedKeyState = rememberUpdatedState(selectedKey)

    fun applyCenteredSelection(target: T, fromUser: Boolean) {
        val key = keyOfState.value(target)
        if (!EditorFilmstripInteraction.shouldPublishOnTap(canSelectState.value(target), key, lastAppliedKey)) return
        lastAppliedKey = key
        if (fromUser) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            PlatformHaptics.selectionTick()
        }
        onItemSelectedState.value(target)
    }

    suspend fun scrollToIndexProgrammatic(index: Int, animated: Boolean = true) {
        // Mark before scrolling so isScrollInProgress never counts as a user fling.
        programmaticScroll = true
        try {
            if (animated) listState.animateScrollToItem(index) else listState.scrollToItem(index)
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

    // A user fling settles: the centred selectable cell becomes current.
    LaunchedEffect(listState) {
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
                composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                PlatformHaptics.selectionTick()
                onItemSelectedState.value(target)
            }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(editorFilmstripHeight())
            .onGloballyPositioned { if (it.size.width != stripWidthPx) stripWidthPx = it.size.width }
            .testTag(testTag)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val delta = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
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
                applyCenteredSelection(current[nextIndex], fromUser = true)
                coroutineScope.launch { scrollToIndexProgrammatic(nextIndex) }
                true
            },
        contentAlignment = Alignment.Center,
    ) {
        // Half the strip on both ends: any cell can stand in the middle (Filmstrip "排布").
        val endPad = ((stripWidth - cellWidth) / 2).coerceAtLeast(0.dp)
        LazyRow(
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup()
                .semantics { contentDescription = label },
            contentPadding = PaddingValues(start = endPad, end = endPad),
            horizontalArrangement = Arrangement.spacedBy(gap),
            state = listState,
            flingBehavior = snapFling,
            overscrollEffect = overscroll,
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                cell(item, index, keyOf(item) == selectedKey) {
                    if (canSelect(item)) {
                        applyCenteredSelection(item, fromUser = true)
                        coroutineScope.launch { scrollToIndexProgrammatic(index) }
                    }
                }
            }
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
    val composeHaptic = LocalHapticFeedback.current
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
        composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
        PlatformHaptics.selectionTick()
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
