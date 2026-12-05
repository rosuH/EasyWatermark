package me.rosuh.easywatermark.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * The haptic events of the design system (guide 05 "触感", MotionHaptics; ADR-0044-D9/D10): the
 * whole list. Nothing else vibrates: buttons, switches, checkboxes (the colour already says it);
 * slider steps, ruler ticks, zoom (they would buzz); export results and toasts (the hand is
 * elsewhere); dialogs, sheets, page transitions, cold launch.
 *
 * Each fires only for what a finger is doing (not for keys, programmatic changes or every frame of a
 * drag), and every one has a visible change beside it (guide 10), so a device with haptics off loses
 * nothing. The motion level never mutes them.
 */
enum class EwmHapticEvent {
    /** 换照片: a filmstrip tap, the strip settling on a new photo after a swipe, ‹ › in the counter. */
    PhotoChange,

    /**
     * 吸附: a Single watermark meets a centre line, or its rotation meets 0/90/180/270°; a slider drag
     * meets one of its key positions or the value it started from (owner, 2026-12-05); once per entry.
     */
    Snap,

    /** 进入移除区: the dragged watermark enters "drag here to remove"; once per entry. */
    RemoveZoneEnter,

    /** 长按: a menu, sticker manage mode, the touch tooltip, the gallery's drag-select start. */
    LongPress,

    /** 拖选经过一张: the in-app gallery's drag covers one more photo; callers keep it to one per 45 ms. Android only. */
    DragSelectStep,

    /** 点选一张: a tap selects or deselects one photo in the in-app gallery. Android only. */
    TapSelect,

    /**
     * 选中: a finger tap that changes a single-choice selection (a tool tab, a segment, a chip, a
     * swatch, a sticker, a font); not a tap on the chosen item. Owner 2026-12-05.
     */
    Select,
}

/**
 * Plays [EwmHapticEvent]s with the platform's own feedback, which follows the system haptic setting
 * by itself (Android `performHapticFeedback`, iOS feedback generators): no setting is read here.
 *
 * Hosts provide one per window through [ProvideEwmHaptics]: Android `AndroidEwmHaptics` (`:app`,
 * `HapticFeedbackConstants` per API level), iOS `IosEwmHaptics` (UIKit generators), Desktop [None].
 * Callers read [currentEwmHaptics]; main thread only.
 */
fun interface EwmHaptics {
    fun perform(event: EwmHapticEvent)

    companion object {
        /** Desktop and any window without haptics. */
        val None: EwmHaptics = EwmHaptics { }
    }
}

/** Null where no host provided one: [currentEwmHaptics] then falls back to Compose's own feedback. */
val LocalEwmHaptics = staticCompositionLocalOf<EwmHaptics?> { null }

@Composable
fun ProvideEwmHaptics(haptics: EwmHaptics, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalEwmHaptics provides haptics, content = content)
}

/** The window's haptics: the host's, else [ComposeEwmHaptics] over `LocalHapticFeedback`. */
@Composable
fun currentEwmHaptics(): EwmHaptics {
    val provided = LocalEwmHaptics.current
    val compose = LocalHapticFeedback.current
    return provided ?: remember(compose) { ComposeEwmHaptics(compose) }
}

/** [currentEwmHaptics] for modifier nodes (read at the moment of the event). */
fun CompositionLocalConsumerModifierNode.nodeEwmHaptics(): EwmHaptics =
    currentValueOf(LocalEwmHaptics) ?: ComposeEwmHaptics(currentValueOf(LocalHapticFeedback))

/**
 * Fallback for a composition no host provided (tests, the kit catalog, iOS witness hosts): the
 * Compose types guide 05 names for each event.
 */
class ComposeEwmHaptics(private val feedback: HapticFeedback) : EwmHaptics {
    override fun perform(event: EwmHapticEvent) = feedback.performHapticFeedback(event.composeType)
}

/** Guide 05's Compose column. */
val EwmHapticEvent.composeType: HapticFeedbackType
    get() = when (this) {
        EwmHapticEvent.PhotoChange -> HapticFeedbackType.SegmentTick
        EwmHapticEvent.Snap -> HapticFeedbackType.TextHandleMove
        EwmHapticEvent.RemoveZoneEnter -> HapticFeedbackType.LongPress
        EwmHapticEvent.LongPress -> HapticFeedbackType.LongPress
        EwmHapticEvent.DragSelectStep -> HapticFeedbackType.SegmentFrequentTick
        EwmHapticEvent.TapSelect -> HapticFeedbackType.SegmentTick
        EwmHapticEvent.Select -> HapticFeedbackType.SegmentTick
    }
