package me.rosuh.easywatermark.platform

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.EwmHaptics

/**
 * Android column of guide 05's haptic table on [view] (the window's Compose view).
 * `View.performHapticFeedback` without flags honours the system haptic setting and the view's own,
 * so nothing is read here. Some OEM builds throw [SecurityException] without the VIBRATE
 * permission (the app holds none): that event is dropped.
 */
class AndroidEwmHaptics(
    private val view: View,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) : EwmHaptics {
    override fun perform(event: EwmHapticEvent) {
        try {
            view.performHapticFeedback(androidHapticConstant(event, sdkInt))
        } catch (_: SecurityException) {
            // Dropped: see the class comment.
        }
    }
}

/**
 * The constant for [event] on API [sdkInt], down to minSdk 23. The table's constants where the API
 * has them; below that the substitutes androidx.core's `HapticFeedbackConstantsCompat` uses (what
 * Compose played until now), except [EwmHapticEvent.Snap], which androidx drops below API 27 and
 * this keeps as a `CLOCK_TICK` so the snap is felt on every supported version.
 */
fun androidHapticConstant(event: EwmHapticEvent, sdkInt: Int): Int = when (event) {
    // SEGMENT_TICK is API 34; androidx falls back to CONTEXT_CLICK (API 23). Select (a single-choice
    // tap) is the same tick as a photo change, never stronger.
    EwmHapticEvent.PhotoChange, EwmHapticEvent.TapSelect, EwmHapticEvent.Select ->
        if (sdkInt >= 34) SEGMENT_TICK else HapticFeedbackConstants.CONTEXT_CLICK
    // SEGMENT_FREQUENT_TICK is API 34; androidx falls back to CLOCK_TICK (API 21).
    EwmHapticEvent.DragSelectStep ->
        if (sdkInt >= 34) SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    // TEXT_HANDLE_MOVE is API 27.
    EwmHapticEvent.Snap ->
        if (sdkInt >= 27) TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK
    EwmHapticEvent.RemoveZoneEnter, EwmHapticEvent.LongPress -> HapticFeedbackConstants.LONG_PRESS
}

// Values of HapticFeedbackConstants fields newer than minSdk (inlined by the compiler anyway).
private const val TEXT_HANDLE_MOVE = 9 // API 27
private const val SEGMENT_TICK = 26 // API 34
private const val SEGMENT_FREQUENT_TICK = 27 // API 34
