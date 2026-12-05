package me.rosuh.easywatermark.ui.haptics

import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UISelectionFeedbackGenerator

/**
 * iOS column of guide 05's haptic table, straight to UIKit (Compose's own iOS mapping was never
 * checked against the table: ADR-0044-D9 open point b). The generators follow the system haptic
 * setting themselves. The in-app gallery's events are Android only. Main thread only; the
 * generators are kept and prepared before each use, as UIKit asks.
 */
internal class IosEwmHaptics : EwmHaptics {
    private val selection by lazy { UISelectionFeedbackGenerator() }
    private val impact by lazy { UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium) }

    override fun perform(event: EwmHapticEvent) {
        when (iosHapticFeedback(event)) {
            IosHapticFeedback.Selection -> selection.run {
                prepare()
                selectionChanged()
            }
            IosHapticFeedback.ImpactMedium -> impact.run {
                prepare()
                impactOccurred()
            }
            IosHapticFeedback.None -> Unit
        }
    }
}

internal enum class IosHapticFeedback { Selection, ImpactMedium, None }

/** Guide 05's iOS column. */
internal fun iosHapticFeedback(event: EwmHapticEvent): IosHapticFeedback = when (event) {
    EwmHapticEvent.PhotoChange, EwmHapticEvent.Snap, EwmHapticEvent.Select -> IosHapticFeedback.Selection
    EwmHapticEvent.RemoveZoneEnter, EwmHapticEvent.LongPress -> IosHapticFeedback.ImpactMedium
    EwmHapticEvent.DragSelectStep, EwmHapticEvent.TapSelect -> IosHapticFeedback.None
}
