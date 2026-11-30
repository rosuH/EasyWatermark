package me.rosuh.easywatermark.ui.haptics

import kotlin.test.Test
import kotlin.test.assertEquals

/** Guide 05's iOS column (ADR-0044-D9: the photo change is a selection tick, not a light impact). */
class IosEwmHapticsTest {
    @Test
    fun eachEventPlaysTheTablesGenerator() {
        assertEquals(IosHapticFeedback.Selection, iosHapticFeedback(EwmHapticEvent.PhotoChange))
        assertEquals(IosHapticFeedback.Selection, iosHapticFeedback(EwmHapticEvent.Snap))
        assertEquals(IosHapticFeedback.ImpactMedium, iosHapticFeedback(EwmHapticEvent.RemoveZoneEnter))
        assertEquals(IosHapticFeedback.ImpactMedium, iosHapticFeedback(EwmHapticEvent.LongPress))
        // The in-app gallery is Android only.
        assertEquals(IosHapticFeedback.None, iosHapticFeedback(EwmHapticEvent.DragSelectStep))
        assertEquals(IosHapticFeedback.None, iosHapticFeedback(EwmHapticEvent.TapSelect))
    }
}
