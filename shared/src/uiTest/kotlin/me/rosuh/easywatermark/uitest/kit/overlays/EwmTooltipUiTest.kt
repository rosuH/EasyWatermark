package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltip
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmTooltipUiTest {

    @Test
    fun wrapsTheControl_withoutChangingItsClick_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(
            motion = MotionPolicy.Off,
            content = { EwmTooltip("Add photos", shortcut = "⌘O") { TestButton("+", "control") { clicks++ } } },
        ) {
            val before = clicks
            onNodeWithTag("control").performClick()
            assertEquals(before + 1, clicks)
            onAllNodes(hasText("Add photos")).assertCountEquals(0)
        }
    }

    @Test
    fun pointer_showsAfterTheHoverDelay_andHidesOnPress() = runKitTest(
        KitTheme.DarkPointer,
        motion = MotionPolicy.Off,
        content = { EwmTooltip("Add photos", shortcut = "⌘O") { TestButton("+", "control") } },
    ) {
        mainClock.autoAdvance = false
        onNodeWithTag("control").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(400)
        onAllNodes(hasText("Add photos")).assertCountEquals(0)
        mainClock.advanceTimeBy(200)
        onAllNodes(hasText("Add photos")).assertCountEquals(1)
        onAllNodes(hasText("⌘O")).assertCountEquals(1)
        onNodeWithTag("control").performMouseInput { press(); release() }
        mainClock.advanceTimeBy(100)
        onAllNodes(hasText("Add photos")).assertCountEquals(0)
    }

    @Test
    fun touch_noHoverBubble_longPressShowsUntilLift_andSkipsTheClick() {
        var clicks = 0
        runKitTest(
            KitTheme.LightTouch,
            motion = MotionPolicy.Off,
            content = { EwmTooltip("Reset view") { TestButton("o", "control") { clicks++ } } },
        ) {
            mainClock.autoAdvance = false
            onNodeWithTag("control").performTouchInput { down(center) }
            mainClock.advanceTimeBy(300)
            onAllNodes(hasText("Reset view")).assertCountEquals(0)
            mainClock.advanceTimeBy(300)
            onAllNodes(hasText("Reset view")).assertCountEquals(1)
            onNodeWithTag("control").performTouchInput { up() }
            mainClock.advanceTimeBy(100)
            onAllNodes(hasText("Reset view")).assertCountEquals(0)
            assertEquals(0, clicks, "the long press must not run the control")
        }
    }

    @Test
    fun disabled_neverShows() = runKitTest(
        KitTheme.DarkPointer,
        motion = MotionPolicy.Off,
        content = { EwmTooltip("Back", enabled = false) { TestButton("<", "control") } },
    ) {
        mainClock.autoAdvance = false
        onNodeWithTag("control").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(1000)
        onAllNodes(hasText("Back")).assertCountEquals(0)
    }
}
