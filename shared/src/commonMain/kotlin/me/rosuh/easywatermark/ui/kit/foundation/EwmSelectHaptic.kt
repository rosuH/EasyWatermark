package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics

/**
 * The click of one item of a single choice (a tool tab, a segment, a chip, a swatch, a sticker, a
 * font): [onClick] as it is, except that a tap on an item not yet [selected] first plays
 * [EwmHapticEvent.Select] (owner 2026-12-05), so it ticks at the tap beside the colour change the
 * tap makes. A tap on the chosen item stays silent, and so does everything that does not go
 * through this click: arrows and Home / End (the roving focus's `onMove`), and the host's own
 * changes. [haptic] false hands [onClick] back untouched, for a tap that does not choose (one that
 * asks first, or picks nothing).
 *
 * Give the result to the item's gesture modifier (`selectable`, `combinedClickable`) as its
 * `onClick`. It never delays or changes [onClick].
 */
@Composable
fun ewmSelectClick(selected: Boolean, haptic: Boolean = true, onClick: () -> Unit): () -> Unit {
    val haptics = currentEwmHaptics()
    val ticks = haptic && !selected
    return remember(ticks, haptics, onClick) {
        if (ticks) {
            {
                haptics.perform(EwmHapticEvent.Select)
                onClick()
            }
        } else {
            onClick
        }
    }
}
