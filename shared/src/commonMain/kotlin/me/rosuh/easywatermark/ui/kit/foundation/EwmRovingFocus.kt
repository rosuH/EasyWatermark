package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs

// Guide 10 "焦点", the core's `data-ewm="choice"`: a one-of-many group (SegmentedControl,
// ChoiceChips, ToolTabs, ColorSwatches, the sticker grid, the filmstrip) is ONE Tab stop: the
// chosen item, else the first reachable one. Arrows move focus by screen position and choose at
// once, Home / End go to the ends, ← → swap in right-to-left. Items the group rejects (disabled,
// pending, inert) are passed over. The one implementation of the kit.

/** Where an item sits on screen: row and column in its group's layout, in reading order. */
@Immutable
internal data class EwmGridPos(val row: Int, val col: Int)

/** [count] items side by side in one row (a segmented control, chips, tool tabs, a horizontal strip). */
internal fun ewmRowPositions(count: Int): List<EwmGridPos> = List(count) { EwmGridPos(0, it) }

/** [count] items stacked in one column (a vertical strip). */
internal fun ewmColumnPositions(count: Int): List<EwmGridPos> = List(count) { EwmGridPos(it, 0) }

internal enum class EwmNavKey { Left, Right, Up, Down, Home, End }

internal fun KeyEvent.toEwmNavKey(): EwmNavKey? = when (key) {
    Key.DirectionLeft -> EwmNavKey.Left
    Key.DirectionRight -> EwmNavKey.Right
    Key.DirectionUp -> EwmNavKey.Up
    Key.DirectionDown -> EwmNavKey.Down
    Key.MoveHome -> EwmNavKey.Home
    Key.MoveEnd -> EwmNavKey.End
    else -> null
}

/**
 * The item [key] moves to from [from], pure (unit-tested):
 * - null: not this group's key, so focus may move on (Up / Down in a single row, Left / Right in a
 *   single column);
 * - [from]: the group's key with nowhere to go (an edge): consumed, nothing moves;
 * - otherwise the target. Left / Right step through reading order by screen position (Left is the
 *   previous item in LTR, the next in RTL); Up / Down go to the nearest column of the nearest row
 *   that has a reachable item; Home / End to the first / last reachable item. [skip] items are
 *   passed over.
 */
internal fun ewmRovingTarget(
    key: EwmNavKey,
    from: Int,
    positions: List<EwmGridPos>,
    rtl: Boolean,
    skip: (Int) -> Boolean = { false },
): Int? {
    if (positions.isEmpty()) return null
    val indices = positions.indices
    val oneRow = positions.all { it.row == positions[0].row }
    val oneColumn = positions.all { it.col == positions[0].col }
    return when (key) {
        EwmNavKey.Home -> indices.firstOrNull { !skip(it) } ?: from
        EwmNavKey.End -> indices.lastOrNull { !skip(it) } ?: from
        EwmNavKey.Left, EwmNavKey.Right -> {
            if (oneColumn && positions.size > 1) return null
            val step = if ((key == EwmNavKey.Right) != rtl) 1 else -1
            var i = from + step
            while (i in indices && skip(i)) i += step
            if (i in indices) i else from
        }
        EwmNavKey.Up, EwmNavKey.Down -> {
            if (oneRow) return null
            val origin = positions.getOrNull(from) ?: return from
            val rows = positions.map { it.row }.distinct().sorted()
            val ahead = if (key == EwmNavKey.Down) rows.filter { it > origin.row } else rows.filter { it < origin.row }.reversed()
            for (row in ahead) {
                val best = indices
                    .filter { positions[it].row == row && !skip(it) }
                    .minByOrNull { abs(positions[it].col - origin.col) }
                if (best != null) return best
            }
            from
        }
    }
}

/** The resting Tab stop: [selected] when it can take focus, else the first item [skip] lets through, else -1. */
internal fun ewmRovingAnchor(selected: Int, count: Int, skip: (Int) -> Boolean = { false }): Int =
    if (selected in 0 until count && !skip(selected)) selected else (0 until count).firstOrNull { !skip(it) } ?: -1

/**
 * The focus state of one group. Its Tab stop is the [anchor] (the selected item) until an arrow
 * moves focus elsewhere; every other item is skipped by Tab but still clickable. An arrow moves
 * focus at once and the group chooses the target.
 */
@Stable
internal class EwmRovingFocus(val count: Int) {
    val requesters: List<FocusRequester> = List(count) { FocusRequester() }
    var anchor by mutableIntStateOf(0)
    private var moved by mutableIntStateOf(-1)

    /** The item focused inside the group, or -1. */
    internal var focused by mutableIntStateOf(-1)

    val tabStop: Int get() = if (moved in 0 until count) moved else anchor.coerceIn(0, (count - 1).coerceAtLeast(0))

    /**
     * An item asked for focus that could not take it yet: in a lazy list (the filmstrip) the
     * target of End may not be composed until the host scrolls to it. It takes focus when it is
     * composed, as long as focus is still in the group; focus leaving the group, or another item
     * taking it, cancels the request.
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

/** An [EwmRovingFocus] for [count] items whose resting Tab stop is [anchor] (see [ewmRovingAnchor]). */
@Composable
internal fun rememberEwmRovingFocus(count: Int, anchor: Int): EwmRovingFocus {
    val roving = remember(count) { EwmRovingFocus(count) }
    SideEffect {
        if (roving.anchor != anchor) {
            roving.anchor = anchor
            roving.resetMove()
        }
    }
    return roving
}

/**
 * Makes item [index] part of [roving]: the group's one Tab stop, arrows / Home / End move focus to
 * the [ewmRovingTarget] and call [onMove] with it (the group chooses it). [onKey] sees other key
 * downs first (the filmstrip's Delete). Put it on the item before its gesture modifier.
 */
@Composable
internal fun Modifier.ewmRovingItem(
    roving: EwmRovingFocus,
    index: Int,
    positions: List<EwmGridPos>,
    skip: (Int) -> Boolean = { false },
    onMove: (Int) -> Unit,
    onKey: ((KeyEvent) -> Boolean)? = null,
): Modifier {
    if (index !in 0 until roving.count) return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnMove by rememberUpdatedState(onMove)
    val currentSkip by rememberUpdatedState(skip)
    val currentOnKey by rememberUpdatedState(onKey)
    val currentPositions by rememberUpdatedState(positions)
    if (roving.pending == index) {
        LaunchedEffect(roving, index) {
            // One frame, so the newly composed item is placed before it is asked.
            withFrameNanos { }
            if (roving.pending == index && roving.focused != -1) runCatching { roving.requesters[index].requestFocus() }
        }
    }
    return this
        .onFocusChanged { state ->
            if (state.isFocused) {
                roving.focused = index
                if (roving.pending != -1) roving.pending = -1
            } else if (roving.focused == index) {
                // Focus left this item and no other item has taken it (yet): the user went elsewhere.
                roving.focused = -1
                roving.pending = -1
            }
        }
        .focusRequester(roving.requesters[index])
        .focusProperties { canFocus = roving.tabStop == index || roving.focused == index }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (currentOnKey?.invoke(event) == true) return@onPreviewKeyEvent true
            val nav = event.toEwmNavKey() ?: return@onPreviewKeyEvent false
            val target = ewmRovingTarget(nav, index, currentPositions, rtl, currentSkip) ?: return@onPreviewKeyEvent false
            if (target != index) {
                roving.moveTo(target)
                currentOnMove(target)
            }
            true
        }
}
