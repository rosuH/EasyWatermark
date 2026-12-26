@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit.content

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.content.EwmColorPicker
import me.rosuh.easywatermark.ui.kit.content.EwmColorPickerLayout
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmHsv
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

class KitContentColorUiTest {

    @Test
    fun swatches_everyTheme_eightRadiosWithTargetsAndNames() = runKitTestInEveryTheme(
        content = { EwmColorSwatches(EwmSwatch.Preset(2), Color(0xFF3A7BD5), {}) },
    ) { theme ->
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(8)
        onNodeWithContentDescription("Amber").assertIsSelected().assertRole(Role.RadioButton).assertMinimumTarget(theme.density)
        onNodeWithContentDescription("Custom color #3A7BD5").assertMinimumTarget(theme.density)
    }

    @Test
    fun swatches_clickSelects_disabledIgnores() {
        var picked: EwmSwatch? = null
        runKitTest(content = { EwmColorSwatches(EwmSwatch.Preset(2), null, { picked = it }) }) {
            onNodeWithContentDescription("Cyan").performClick()
            assertEquals(EwmSwatch.Preset(5), picked)
            onNodeWithContentDescription("Custom color").performClick()
            assertEquals(EwmSwatch.Custom, picked)
        }
        var count = 0
        runKitTest(content = { EwmColorSwatches(EwmSwatch.Preset(2), null, { count++ }, enabled = false) }) {
            onNodeWithContentDescription("Red").assertClickIgnored { count }
        }
    }

    @Test
    fun swatches_arrowsMoveAndSelectByScreenPosition() {
        runKitTest(KitTheme.DarkTouch, content = {
            var selected by remember { mutableStateOf<EwmSwatch?>(EwmSwatch.Preset(1)) }
            EwmColorSwatches(selected, null, { selected = it })
        }) {
            onNodeWithContentDescription("Black").requestFocus().assertIsFocused()
            onNodeWithContentDescription("Black").performKeyInput { pressKey(Key.DirectionDown) }
            // Touch: two rows of four; below black (index 1) is cyan (index 5).
            onNodeWithContentDescription("Cyan").assertIsSelected().assertIsFocused()
            onNodeWithContentDescription("Cyan").performKeyInput { pressKey(Key.MoveEnd) }
            onNodeWithContentDescription("Custom color").assertIsSelected()
        }
    }

    @Test
    fun picker_everyTheme_bothLayoutsRender_hueKnobIsASlider() = runKitTestInEveryTheme(
        content = {
            EwmColorPicker(Color(0xFF3A7BD5), {}, {}, Modifier.width(300.dp), layout = EwmColorPickerLayout.Dock)
            EwmColorPicker(Color(0xFF3A7BD5), {}, {}, Modifier.width(300.dp))
        },
    ) {
        onAllNodesWithContentDescription("Hue").assertCountEquals(2)
        onAllNodesWithContentDescription("Saturation and brightness").assertCountEquals(2)
        val hues = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(2)
        // VoiceOver divides the range by the steps: 0 would send every swipe to an end.
        hues.fetchSemanticsNodes().forEach { assertEquals(35, it.config[SemanticsProperties.ProgressBarRangeInfo].steps) }
    }

    @Test
    fun picker_pressingTheFieldJumps_andReleasingCommits() {
        var color = Color(0xFF3A7BD5)
        var finished = 0
        runKitTest(content = {
            EwmColorPicker(color, { color = it }, { finished++ }, Modifier.width(300.dp).testTag("picker"))
        }) {
            // Top-left corner of the field: saturation 0, value 1 → white.
            onNodeWithTag("picker").performTouchInput { click(androidx.compose.ui.geometry.Offset(1f, 1f)) }
            assertEquals(1, finished)
            val hsv = EwmHsv.of(color)
            assertTrue(hsv.saturation < 0.05f && hsv.value > 0.95f, "expected near white, got $hsv")
        }
    }

    @Test
    fun picker_hueKeys_stepOneDegree_shiftTen() {
        var color = EwmHsv(100f, 1f, 1f).toColor()
        runKitTest(content = {
            var c by remember { mutableStateOf(color) }
            EwmColorPicker(c, { c = it; color = it }, {}, Modifier.width(300.dp))
        }) {
            onNodeWithContentDescription("Hue").requestFocus()
            onNodeWithContentDescription("Hue").performKeyInput { pressKey(Key.DirectionRight) }
            assertTrue(abs(EwmHsv.of(color).hue - 101f) < 1f, "hue ${EwmHsv.of(color).hue}")
            onNodeWithContentDescription("Hue").performKeyInput { pressKey(Key.DirectionLeft) }
            assertTrue(abs(EwmHsv.of(color).hue - 100f) < 1f, "hue ${EwmHsv.of(color).hue}")
        }
    }

    @Test
    fun picker_fieldOffersScreenReaderAdjustmentsForBothAxes() {
        var color = EwmHsv(200f, 0.5f, 0.5f).toColor()
        var finished = 0
        runKitTest(content = {
            var c by remember { mutableStateOf(color) }
            EwmColorPicker(c, { c = it; color = it }, { finished++ }, Modifier.width(300.dp))
        }) {
            val field = onNodeWithContentDescription("Saturation and brightness")
            fun run(label: String) {
                val action = field.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
                runOnIdle { action.action() }
            }
            run("More saturation")
            assertTrue(abs(EwmHsv.of(color).saturation - 0.6f) < 0.02f, "saturation ${EwmHsv.of(color)}")
            run("Darker")
            assertTrue(abs(EwmHsv.of(color).value - 0.4f) < 0.02f, "value ${EwmHsv.of(color)}")
            run("Less saturation")
            run("Brighter")
            assertTrue(abs(EwmHsv.of(color).saturation - 0.5f) < 0.02f && abs(EwmHsv.of(color).value - 0.5f) < 0.02f)
            assertEquals(4, finished)
        }
    }

    /** A swipe moves about 10°, so single degrees are custom actions; they stop at the strip's ends. */
    @Test
    fun picker_hueOffersSingleDegreeSteps() {
        var color = EwmHsv(100f, 1f, 1f).toColor()
        var shown by mutableStateOf(color)
        var finished = 0
        runKitTest(content = {
            EwmColorPicker(shown, { shown = it; color = it }, { finished++ }, Modifier.width(300.dp))
        }) {
            fun run(label: String) {
                val action = onNodeWithContentDescription("Hue").fetchSemanticsNode()
                    .config[SemanticsActions.CustomActions].first { it.label == label }
                runOnIdle { assertTrue(action.action()) }
                waitForIdle()
            }
            fun range() = onNodeWithContentDescription("Hue").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
            run("Increase by one step")
            assertTrue(abs(EwmHsv.of(color).hue - 101f) < 0.5f, "hue ${EwmHsv.of(color).hue}")
            run("Decrease by one step")
            run("Decrease by one step")
            assertTrue(abs(EwmHsv.of(color).hue - 99f) < 0.5f, "hue ${EwmHsv.of(color).hue}")
            assertEquals(3, finished, "each action commits")

            runOnIdle { shown = Color.Red }
            waitForIdle()
            run("Decrease by one step")
            assertEquals(0f, range().current, "stops at the start")
            onNodeWithContentDescription("Hue").requestFocus().performKeyInput { pressKey(Key.MoveEnd) }
            run("Increase by one step")
            assertEquals(range().range.endInclusive, range().current, "stops at the end, never back to 0")
        }
    }

    @Test
    fun picker_knobGrowsWithoutAnimationUnderReducedMotion() = runKitTest(
        motion = MotionPolicy.Reduced,
        content = { EwmColorPicker(Color(0xFF3A7BD5), {}, {}, Modifier.width(300.dp).testTag("picker")) },
    ) {
        mainClock.autoAdvance = false
        onNodeWithTag("picker").performTouchInput { down(androidx.compose.ui.geometry.Offset(150f, 80f)) }
        // Two frames: a timed grow (even at Reduced's 0.4 x dur-fast) would still be under way.
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        // Touch knob 20 + space-4 while dragged.
        onNodeWithContentDescription("Saturation and brightness").assertWidthIsEqualTo(24.dp)
        onNodeWithTag("picker").performTouchInput { up() }
    }

    private fun abs(x: Float) = kotlin.math.abs(x)
}
