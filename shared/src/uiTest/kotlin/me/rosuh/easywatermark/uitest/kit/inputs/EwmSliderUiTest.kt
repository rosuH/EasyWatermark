package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeRight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmValueField
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmSliderUiTest {

    /** The slider's control: the node that takes `setProgress` (the label and value are not separate targets). */
    private val control = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
    private val disabledControl = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun slider_bothVariants_renderInEveryTheme_withRangeAndState() {
        runKitTestInEveryTheme(content = {
            Column(Modifier.width(EwmTheme.size.inspectorM)) {
                EwmSlider("角度", 315f, {}, valueRange = 0f..360f, unit = "°", variant = EwmSliderVariant.Ruler)
                EwmSlider("大小", 14f, {}, valueRange = 1f..100f, enabled = false)
            }
        }) { theme ->
            onAllNodes(control).onFirst()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "315°"))
                .assertMinimumTarget(theme.density)
            onAllNodes(disabledControl)[1].assertIsNotEnabled()
        }
    }

    @Test
    fun slider_setProgress_snapsToStep_andFinishes() {
        var value = 80f
        var finished = 0
        runKitTestInEveryTheme(content = {
            EwmSlider("质量", value, { value = it }, Modifier.width(EwmTheme.size.inspectorM), { finished++ }, 20f..100f, step = 20f)
        }) {
            onAllNodes(control).onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(67f) }
            assertEquals(60f, value)
            assertTrue(finished > 0)
            value = 80f
        }
    }

    @Test
    fun slider_tapJumps_andDragFollows() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(0f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
    }) {
        onAllNodes(control).onFirst().performTouchInput { click(center) }
        val afterTap = stateValue()
        assertTrue(afterTap in 30f..70f, "a tap in the middle jumps near the middle, got $afterTap")
        onAllNodes(control).onFirst().performTouchInput { swipeRight() }
        assertTrue(stateValue() > afterTap, "dragging right raises the value")
    }

    @Test
    fun slider_keys_stepAndJump() = runKitTest(theme = KitTheme.DarkPointer, content = {
        var v by remember { mutableFloatStateOf(50f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
    }) {
        val node = onAllNodes(control).onFirst()
        node.requestFocus()
        node.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(51f, stateValue())
        node.performKeyInput { pressKey(Key.PageDown) }
        assertEquals(41f, stateValue())
        node.performKeyInput { pressKey(Key.MoveEnd) }
        assertEquals(100f, stateValue())
    }

    @Test
    fun slider_disabled_ignoresSetProgressAndKeys() {
        var value = 50f
        runKitTest(content = {
            EwmSlider("大小", value, { value = it }, Modifier.width(EwmTheme.size.inspectorM), enabled = false)
        }) {
            onAllNodes(control).assertCountEquals0()
            onAllNodes(disabledControl).onFirst().assertIsNotEnabled()
            assertEquals(50f, value)
        }
    }

    @Test
    fun valueField_correctsOnCommit_andEscRestores() {
        var degree = 315f
        runKitTestInEveryTheme(content = {
            EwmValueField(degree, { degree = it }, "角度", valueRange = 0f..360f, unit = "°")
        }) {
            val field = onNodeWithContentDescription("角度")
            field.requestFocus()
            field.performTextReplacement("420")
            field.performImeAction()
            assertEquals(360f, degree)
            field.performTextReplacement("12")
            field.performKeyInput { pressKey(Key.Escape) }
            // Esc restored the committed text; nothing new was committed.
            assertEquals(360f, degree)
            degree = 315f
        }
    }

    @Test
    fun valueField_arrowsStepAndCommit() = runKitTest(theme = KitTheme.LightPointer, content = {
        var v by remember { mutableFloatStateOf(80f) }
        EwmValueField(v, { v = it }, "质量", valueRange = 20f..100f, step = 20f)
        lastValue = v
    }) {
        val field = onNodeWithContentDescription("质量")
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        assertEquals(100f, lastValue)
    }

    @Test
    fun hexField_expandsShortHex_andIgnoresGarbage() {
        var color = Color(0xFFFFB800)
        var toggles = 0
        runKitTestInEveryTheme(content = {
            EwmHexField(color, { color = it }, "色值", chip = EwmHexChip.Toggle(false) { toggles++ })
        }) {
            val field = onAllNodes(hasSetTextAction()).onFirst()
            field.requestFocus()
            field.performTextReplacement("3a7")
            field.performImeAction()
            assertEquals(Color(0xFF33AA77), color)
            field.performTextReplacement("zzz")
            field.performImeAction()
            assertEquals(Color(0xFF33AA77), color)
            color = Color(0xFFFFB800)
        }
    }

    private companion object {
        var lastValue = 0f
    }

    private fun androidx.compose.ui.test.ComposeUiTest.stateValue(): Float {
        val info = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        return info.current
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEquals0() {
        assertEquals(0, fetchSemanticsNodes().size, "a disabled slider offers no setProgress")
    }
}
