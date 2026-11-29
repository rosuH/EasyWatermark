package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs

// Keyboard and pointer plumbing the content group's choice groups share (guide 10 "焦点"): one Tab
// stop per group, arrows move and select by screen position, Home / End to the ends. Content group
// private for now; the foundation has no roving-focus helper (reported).

/** Where an item sits on screen: row and column in its group's layout, in reading order. */
internal data class GridPos(val row: Int, val col: Int)

internal enum class NavKey { Left, Right, Up, Down, Home, End }

internal fun KeyEvent.toNavKey(): NavKey? = when (key) {
    Key.DirectionLeft -> NavKey.Left
    Key.DirectionRight -> NavKey.Right
    Key.DirectionUp -> NavKey.Up
    Key.DirectionDown -> NavKey.Down
    Key.MoveHome -> NavKey.Home
    Key.MoveEnd -> NavKey.End
    else -> null
}

/**
 * The item an arrow, Home or End moves to from [from], or null when there is none. Left / Right step
 * through reading order (Left is the previous item in LTR, the next in RTL: screen position); they do
 * nothing in a single column. Up / Down go to the nearest column of the nearest row that has a
 * reachable item. [skip] items (pending, inert) are passed over.
 */
internal fun gridNavTarget(
    key: NavKey,
    from: Int,
    positions: List<GridPos>,
    rtl: Boolean,
    skip: (Int) -> Boolean = { false },
): Int? {
    if (positions.isEmpty()) return null
    val indices = positions.indices
    return when (key) {
        NavKey.Home -> indices.firstOrNull { !skip(it) }
        NavKey.End -> indices.lastOrNull { !skip(it) }
        NavKey.Left, NavKey.Right -> {
            if (positions.all { it.col == positions[0].col }) return null
            val step = if ((key == NavKey.Right) != rtl) 1 else -1
            var i = from + step
            while (i in indices && skip(i)) i += step
            i.takeIf { it in indices }
        }
        NavKey.Up, NavKey.Down -> {
            val origin = positions.getOrNull(from) ?: return null
            val rows = positions.map { it.row }.distinct().sorted()
            val ahead = if (key == NavKey.Down) rows.filter { it > origin.row } else rows.filter { it < origin.row }.reversed()
            for (row in ahead) {
                val best = indices
                    .filter { positions[it].row == row && !skip(it) }
                    .minByOrNull { abs(positions[it].col - origin.col) }
                if (best != null) return best
            }
            null
        }
    }
}

/**
 * The Tab stop of a choice group. [tabStop] is the selected item ([anchor]) until an arrow moves focus
 * elsewhere; every other item is skipped by Tab but still clickable.
 */
@Stable
internal class ContentRovingFocus(val count: Int) {
    val requesters: List<FocusRequester> = List(count) { FocusRequester() }
    var anchor by mutableIntStateOf(0)
    private var moved by mutableIntStateOf(-1)
    val tabStop: Int get() = if (moved in 0 until count) moved else anchor.coerceIn(0, (count - 1).coerceAtLeast(0))

    /**
     * An item asked for focus that could not take it yet: in a lazy list (the filmstrip) the target of
     * End may not be composed until the host scrolls to it. It takes focus when it is composed; any
     * other item gaining focus first cancels it.
     */
    var pending by mutableIntStateOf(-1)

    fun moveTo(index: Int) {
        moved = index
        pending = index
        // focusProperties are read when focus is requested, so the new stop can take focus at once
        // when it is attached; an unattached requester fails, and the item retries once composed.
        runCatching { requesters[index].requestFocus() }
    }

    fun resetMove() {
        moved = -1
    }
}

/** A [ContentRovingFocus] for [count] items whose resting Tab stop is [anchor] (the selected one, else the first reachable). */
@Composable
internal fun rememberContentRovingFocus(count: Int, anchor: Int): ContentRovingFocus {
    val roving = remember(count) { ContentRovingFocus(count) }
    SideEffect {
        if (roving.anchor != anchor) {
            roving.anchor = anchor
            roving.resetMove()
        }
    }
    return roving
}

/**
 * Makes item [index] part of [roving]: one Tab stop for the group, arrows / Home / End move focus to
 * the target from [gridNavTarget] and call [onMove] with it (the group selects it). [onKey] sees other
 * keys first (Filmstrip's Delete).
 */
@Composable
internal fun Modifier.contentRovingItem(
    roving: ContentRovingFocus,
    index: Int,
    positions: List<GridPos>,
    skip: (Int) -> Boolean = { false },
    onMove: (Int) -> Unit,
    onKey: ((KeyEvent) -> Boolean)? = null,
): Modifier {
    if (index !in 0 until roving.count) return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnMove by rememberUpdatedState(onMove)
    val currentSkip by rememberUpdatedState(skip)
    val currentOnKey by rememberUpdatedState(onKey)
    if (roving.pending == index) {
        LaunchedEffect(roving, index) {
            // One frame, so the newly composed item is placed before it is asked.
            withFrameNanos { }
            if (roving.pending == index) runCatching { roving.requesters[index].requestFocus() }
        }
    }
    return this
        .onFocusChanged { if (it.isFocused && roving.pending != -1) roving.pending = -1 }
        .focusRequester(roving.requesters[index])
        .focusProperties { canFocus = roving.tabStop == index }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (currentOnKey?.invoke(event) == true) return@onPreviewKeyEvent true
            val nav = event.toNavKey() ?: return@onPreviewKeyEvent false
            // At an edge the key is still the group's: focus does not wander out on an arrow.
            val target = gridNavTarget(nav, index, positions, rtl, currentSkip) ?: return@onPreviewKeyEvent true
            if (target != index) {
                roving.moveTo(target)
                currentOnMove(target)
            }
            true
        }
}

/**
 * A secondary (right) mouse press opens the caller's context Menu (guide 08; StickerTile, TemplateRow,
 * Filmstrip). Consumed before the item's own click sees it. Touch and keyboard reach the same Menu
 * through long-press and the item's own actions.
 */
@Composable
internal fun Modifier.contentContextClick(onContextClick: (() -> Unit)?): Modifier {
    if (onContextClick == null) return this
    val current by rememberUpdatedState(onContextClick)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                    event.changes.forEach { it.consume() }
                    current()
                }
            }
        }
    }
}
