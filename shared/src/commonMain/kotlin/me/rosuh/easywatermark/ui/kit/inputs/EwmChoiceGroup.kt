package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

// Keyboard model shared by the one-of-many groups (SegmentedControl, ChoiceChips), the core's
// `data-ewm="choice"`: the whole group is one Tab stop (the chosen item, else the first enabled
// one); ← → move and choose at once, Home / End jump to the ends, and ← → swap in right-to-left.

/**
 * The item a key moves to from [current] among [count] items, skipping those [enabled] rejects,
 * or null when the key is not a group key or there is nowhere to go. Pure, so it is unit-tested.
 */
internal fun ewmChoiceKeyTarget(
    key: Key,
    current: Int,
    count: Int,
    rtl: Boolean,
    enabled: (Int) -> Boolean,
): Int? {
    if (count <= 0) return null
    val forward = when (key) {
        Key.DirectionRight -> !rtl
        Key.DirectionLeft -> rtl
        Key.MoveHome -> return (0 until count).firstOrNull(enabled)
        Key.MoveEnd -> return (count - 1 downTo 0).firstOrNull(enabled)
        else -> return null
    }
    val range = if (forward) (current + 1 until count) else (current - 1 downTo 0)
    return range.firstOrNull(enabled)
}

/** The Tab stop of a group: the chosen item when it can take focus, else the first enabled one. */
internal fun ewmChoiceTabStop(selectedIndex: Int, count: Int, enabled: (Int) -> Boolean): Int =
    if (selectedIndex in 0 until count && enabled(selectedIndex)) {
        selectedIndex
    } else {
        (0 until count).firstOrNull(enabled) ?: -1
    }

/**
 * Focus plumbing of one group. A key chooses the target item through the caller's callback; the
 * chosen item becomes the Tab stop when the choice lands, and focus follows it there. If the
 * caller does not take the choice, focus stays where it was.
 *
 * The request ([pending]) lives only while focus is still in the group: a choice accepted later,
 * after the user has tabbed away, must not pull focus back. The focused item stays focusable
 * until focus moves on, so the hand-over within the group never drops focus in between.
 */
@Stable
internal class EwmChoiceGroupFocus(count: Int) {
    val requesters: List<FocusRequester> = List(count) { FocusRequester() }
    var pending: Int? by mutableStateOf(null)
    var focused: Int by mutableIntStateOf(-1)
}

@Composable
internal fun rememberEwmChoiceGroupFocus(count: Int, selectedIndex: Int): EwmChoiceGroupFocus {
    val group = remember(count) { EwmChoiceGroupFocus(count) }
    LaunchedEffect(group, group.pending, selectedIndex) {
        val target = group.pending
        if (target != null && target == selectedIndex && target in group.requesters.indices) {
            group.requesters[target].requestFocus()
            group.pending = null
        }
    }
    return group
}

/**
 * One item of a choice group: focusable only while it is the group's [tabStop], and the group
 * keys while it holds focus. [onChoose] receives the target index.
 */
internal fun Modifier.ewmChoiceItem(
    group: EwmChoiceGroupFocus,
    index: Int,
    tabStop: Boolean,
    count: Int,
    rtl: Boolean,
    enabled: (Int) -> Boolean,
    onChoose: (Int) -> Unit,
): Modifier = this
    .focusRequester(group.requesters[index])
    .onFocusChanged { state ->
        if (state.isFocused) {
            group.focused = index
        } else if (group.focused == index) {
            // Focus left this item and no other item took it (yet): drop any request still open.
            group.focused = -1
            group.pending = null
        }
    }
    .focusProperties { canFocus = tabStop || group.focused == index }
    .onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val target = ewmChoiceKeyTarget(event.key, index, count, rtl, enabled) ?: return@onPreviewKeyEvent false
        if (target != index) {
            group.pending = target
            onChoose(target)
        }
        true
    }
