package me.rosuh.easywatermark.ui

import androidx.compose.foundation.lazy.LazyListState
import kotlin.math.abs

/**
 * The filmstrip's interaction decisions (`EditorPhoneFilmstrip` calls them), so unit tests exercise
 * the real gate.
 */
internal object EditorFilmstripInteraction {
    /** Tap publishes once when the cell is selectable and not already applied. */
    fun shouldPublishOnTap(
        canSelect: Boolean,
        itemKey: String,
        lastAppliedKey: String?,
    ): Boolean = canSelect && itemKey != lastAppliedKey

    /**
     * ←/→ when filmstrip focused: next/prev selectable index, or null if none.
     * [delta] is typically -1 or +1.
     */
    fun <T> adjacentSelectableIndex(
        items: List<T>,
        keyOf: (T) -> String,
        canSelect: (T) -> Boolean,
        selectedKey: String?,
        delta: Int,
    ): Int? {
        if (items.isEmpty() || delta == 0) return null
        val selectedIndex = items.indexOfFirst { keyOf(it) == selectedKey }
        return adjacentSelectableIndex(
            count = items.size,
            selectedIndex = selectedIndex,
            delta = delta,
            canSelectAt = { idx -> canSelect(items[idx]) },
        )
    }

    /** Index form used by unit tests and simple hosts. */
    fun adjacentSelectableIndex(
        count: Int,
        selectedIndex: Int,
        delta: Int,
        canSelectAt: (Int) -> Boolean,
    ): Int? {
        if (count <= 0 || delta == 0) return null
        val start = selectedIndex.coerceIn(-1, count - 1)
        var i = start + delta
        while (i in 0 until count) {
            if (canSelectAt(i)) return i
            i += delta
        }
        return null
    }

    /**
     * User fling/drag settle publishes only after real user scroll ends on a selectable
     * center cell whose key differs from the last applied selection.
     */
    fun shouldPublishOnSettle(
        wasUserScrolling: Boolean,
        programmatic: Boolean,
        canSelect: Boolean,
        centeredKey: String?,
        lastAppliedKey: String?,
    ): Boolean =
        wasUserScrolling &&
            !programmatic &&
            canSelect &&
            centeredKey != null &&
            centeredKey != lastAppliedKey

    /**
     * Programmatic re-center runs when selection key is off-center and the user is not
     * mid-fling. Mere list append (same selectedKey) never requests a recenter.
     */
    fun shouldProgrammaticRecenter(
        selectedKey: String?,
        lastAppliedKey: String?,
        atCenter: Boolean,
        userScrollInProgress: Boolean,
    ): Boolean {
        if (selectedKey == null) return false
        if (userScrollInProgress) return false
        if (selectedKey == lastAppliedKey && atCenter) return false
        return !atCenter
    }

    /**
     * Viewport width change (window resize) invalidates center contentPadding alignment.
     * Always re-snap the current selection under the fixed frame when width actually changes
     * after the first measure; ignore the initial 0 → W measure so selection effect owns first paint.
     */
    fun shouldRecenterOnViewportResize(
        selectedKey: String?,
        previousWidthPx: Int,
        newWidthPx: Int,
        userScrollInProgress: Boolean,
    ): Boolean {
        if (selectedKey == null) return false
        if (userScrollInProgress) return false
        if (newWidthPx <= 0) return false
        if (previousWidthPx <= 0) return false
        return previousWidthPx != newWidthPx
    }

    /** Effect key is selection only — list size must not yank scroll on append. */
    fun recenterEffectKey(selectedKey: String?): String? = selectedKey

    /** Progressive slots: only Ready may become a Session selection. */
    fun canSelectSlot(slot: EditorMediaSlot): Boolean = slot is EditorMediaSlot.Ready
}

/**
 * Whether item [index] stands in the middle of the viewport. Being the nearest one
 * ([centeredItemIndex]) is not enough to skip a re-center: a scroll may only be passing it.
 */
internal fun isItemCentered(listState: LazyListState, index: Int): Boolean {
    val layout = listState.layoutInfo
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    return abs(item.offset + item.size / 2 - viewportCenter) <= 1 // px: both halves round
}

/**
 * Index of the visible item whose center is closest to the viewport center.
 * Correct with large start/end [contentPadding] (center-aligned filmstrip); [LazyListState.firstVisibleItemIndex]
 * alone points at the *leading* cell, not the one under the fixed center frame.
 */
internal fun centeredItemIndex(listState: LazyListState): Int? {
    val layout = listState.layoutInfo
    val visible = layout.visibleItemsInfo
    if (visible.isEmpty()) return null
    val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    return visible.minByOrNull { item ->
        abs(item.offset + item.size / 2 - viewportCenter)
    }?.index
}
