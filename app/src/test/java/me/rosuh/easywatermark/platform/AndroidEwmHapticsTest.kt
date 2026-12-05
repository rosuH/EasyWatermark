package me.rosuh.easywatermark.platform

import android.app.Application
import android.view.HapticFeedbackConstants
import android.view.View
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Guide 05's Android column, per API level down to minSdk 23 (ADR-0044-D9/D10). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidEwmHapticsTest {

    @Test
    fun tableConstantsFromTheApiThatHasThem() {
        for (sdk in listOf(34, 35, 36, 37)) {
            assertEquals(HapticFeedbackConstants.SEGMENT_TICK, androidHapticConstant(EwmHapticEvent.PhotoChange, sdk))
            assertEquals(HapticFeedbackConstants.SEGMENT_TICK, androidHapticConstant(EwmHapticEvent.TapSelect, sdk))
            assertEquals(HapticFeedbackConstants.SEGMENT_TICK, androidHapticConstant(EwmHapticEvent.Select, sdk))
            assertEquals(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK, androidHapticConstant(EwmHapticEvent.DragSelectStep, sdk))
        }
        for (sdk in 27..37) {
            assertEquals(HapticFeedbackConstants.TEXT_HANDLE_MOVE, androidHapticConstant(EwmHapticEvent.Snap, sdk))
        }
        for (sdk in 23..37) {
            assertEquals(HapticFeedbackConstants.LONG_PRESS, androidHapticConstant(EwmHapticEvent.LongPress, sdk))
            assertEquals(HapticFeedbackConstants.LONG_PRESS, androidHapticConstant(EwmHapticEvent.RemoveZoneEnter, sdk))
        }
    }

    @Test
    fun olderApisGetConstantsTheyHave() {
        // Below 34: what androidx.core's HapticFeedbackConstantsCompat substitutes.
        for (sdk in 23..33) {
            assertEquals(HapticFeedbackConstants.CONTEXT_CLICK, androidHapticConstant(EwmHapticEvent.PhotoChange, sdk))
            assertEquals(HapticFeedbackConstants.CONTEXT_CLICK, androidHapticConstant(EwmHapticEvent.TapSelect, sdk))
            assertEquals(HapticFeedbackConstants.CONTEXT_CLICK, androidHapticConstant(EwmHapticEvent.Select, sdk))
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, androidHapticConstant(EwmHapticEvent.DragSelectStep, sdk))
        }
        // Below 27 androidx plays nothing for TEXT_HANDLE_MOVE; the snap keeps a tick.
        for (sdk in 23..26) {
            assertEquals(HapticFeedbackConstants.CLOCK_TICK, androidHapticConstant(EwmHapticEvent.Snap, sdk))
        }
    }

    @Test
    fun everyEventMapsToAConstantOfItsApiLevel() {
        // Introduced in: LONG_PRESS 3, CLOCK_TICK 21, CONTEXT_CLICK 23, TEXT_HANDLE_MOVE 27, SEGMENT_* 34.
        val introduced = mapOf(
            HapticFeedbackConstants.LONG_PRESS to 3,
            HapticFeedbackConstants.CLOCK_TICK to 21,
            HapticFeedbackConstants.CONTEXT_CLICK to 23,
            HapticFeedbackConstants.TEXT_HANDLE_MOVE to 27,
            HapticFeedbackConstants.SEGMENT_TICK to 34,
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK to 34,
        )
        for (sdk in 23..37) {
            for (event in EwmHapticEvent.entries) {
                val constant = androidHapticConstant(event, sdk)
                val since = introduced[constant] ?: error("$event on $sdk maps to unknown constant $constant")
                assertTrue("$event on API $sdk uses constant $constant from API $since", since <= sdk)
            }
        }
    }

    @Test
    fun selectIsNeverStrongerThanAPhotoChange() {
        // Owner 2026-12-05: a single-choice tap is a light tick, the photo change's own, never a long press.
        for (sdk in 23..37) {
            assertEquals(androidHapticConstant(EwmHapticEvent.PhotoChange, sdk), androidHapticConstant(EwmHapticEvent.Select, sdk))
            assertTrue(androidHapticConstant(EwmHapticEvent.Select, sdk) != HapticFeedbackConstants.LONG_PRESS)
        }
        val view = View(RuntimeEnvironment.getApplication())
        AndroidEwmHaptics(view, sdkInt = 34).perform(EwmHapticEvent.Select)
        assertEquals(HapticFeedbackConstants.SEGMENT_TICK, shadowOf(view).lastHapticFeedbackPerformed())
        AndroidEwmHaptics(view, sdkInt = 26).perform(EwmHapticEvent.Select)
        assertEquals(HapticFeedbackConstants.CONTEXT_CLICK, shadowOf(view).lastHapticFeedbackPerformed())
    }

    @Test
    fun performPlaysTheMappedConstantOnTheView() {
        val view = View(RuntimeEnvironment.getApplication())
        AndroidEwmHaptics(view, sdkInt = 34).perform(EwmHapticEvent.PhotoChange)
        assertEquals(HapticFeedbackConstants.SEGMENT_TICK, shadowOf(view).lastHapticFeedbackPerformed())
        AndroidEwmHaptics(view, sdkInt = 30).perform(EwmHapticEvent.PhotoChange)
        assertEquals(HapticFeedbackConstants.CONTEXT_CLICK, shadowOf(view).lastHapticFeedbackPerformed())
        AndroidEwmHaptics(view, sdkInt = 34).perform(EwmHapticEvent.Snap)
        assertEquals(HapticFeedbackConstants.TEXT_HANDLE_MOVE, shadowOf(view).lastHapticFeedbackPerformed())
        AndroidEwmHaptics(view, sdkInt = 34).perform(EwmHapticEvent.RemoveZoneEnter)
        assertEquals(HapticFeedbackConstants.LONG_PRESS, shadowOf(view).lastHapticFeedbackPerformed())
    }
}
