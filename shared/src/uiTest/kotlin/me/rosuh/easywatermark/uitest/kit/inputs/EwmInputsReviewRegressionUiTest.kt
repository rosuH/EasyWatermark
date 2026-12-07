package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmValueField
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/** Regressions from the inputs review round: each fails on the code before its fix. */
@OptIn(ExperimentalTestApi::class)
class EwmInputsReviewRegressionUiTest {

    private val control = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private fun androidx.compose.ui.test.ComposeUiTest.sliderValue(): Float =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    // region 1 — a focused, untouched field must not commit a stale value on blur

    @Test
    fun valueField_untouchedDraft_followsTheParameter_andBlurCommitsNothing() {
        var value by mutableFloatStateOf(20f)
        val commits = mutableListOf<Float>()
        runKitTest(theme = KitTheme.DarkPointer, content = {
            Column {
                EwmValueField(value, { commits += it; value = it }, "大小", valueRange = 0f..100f)
                Box(Modifier.testTag("other").size(EwmTheme.size.targetPointer).focusable())
            }
        }) {
            onNodeWithContentDescription("大小").requestFocus()
            value = 80f // the slider moved while the field had focus
            waitForIdle()
            onNodeWithTag("other").requestFocus()
            waitForIdle()
            assertEquals(80f, value)
            assertTrue(commits.isEmpty(), "blur committed $commits")
        }
    }

    @Test
    fun valueField_typedDraft_isStillCommittedOnBlur() {
        var value by mutableFloatStateOf(20f)
        runKitTest(theme = KitTheme.DarkPointer, content = {
            Column {
                EwmValueField(value, { value = it }, "大小", valueRange = 0f..100f)
                Box(Modifier.testTag("other").size(EwmTheme.size.targetPointer).focusable())
            }
        }) {
            val field = onNodeWithContentDescription("大小")
            field.requestFocus()
            field.performTextReplacement("33")
            onNodeWithTag("other").requestFocus()
            waitForIdle()
            assertEquals(33f, value)
        }
    }

    @Test
    fun hexField_untouchedDraft_followsAPresetChange() {
        var color by mutableStateOf(Color(0xFFFFB800))
        val commits = mutableListOf<Color>()
        runKitTest(theme = KitTheme.DarkPointer, content = {
            Column {
                EwmHexField(color, { commits += it; color = it }, "色值")
                Box(Modifier.testTag("other").size(EwmTheme.size.targetPointer).focusable())
            }
        }) {
            onAllNodes(hasSetTextAction()).onFirst().requestFocus()
            color = Color(0xFF00D1FF) // a preset swatch was chosen
            waitForIdle()
            onNodeWithTag("other").requestFocus()
            waitForIdle()
            assertEquals(Color(0xFF00D1FF), color)
            assertTrue(commits.isEmpty(), "blur committed $commits")
        }
    }

    // endregion

    // region 2 — Touch: no change before the intent is known; a cancelled drag changes nothing

    @Test
    fun slider_verticalSwipeInAScrollingPanel_leavesTheValueAlone() {
        var value by mutableFloatStateOf(10f)
        var changes = 0
        var finishes = 0
        runKitTest(content = {
            Column(Modifier.size(EwmTheme.size.inspectorM, EwmTheme.size.dockPanel).verticalScroll(rememberScrollState())) {
                EwmSlider("大小", value, { value = it; changes++ }, Modifier.width(EwmTheme.size.inspectorM), { finishes++ })
                Box(Modifier.size(EwmTheme.size.dockPanel, EwmTheme.size.pageMax))
            }
        }) {
            onAllNodes(control).onFirst().performTouchInput {
                swipe(start = center, end = center - Offset(0f, 120f), durationMillis = 200)
            }
            waitForIdle()
            assertEquals(0, changes, "a vertical swipe changed the value")
            assertEquals(0, finishes)
            assertEquals(10f, value)
        }
    }

    @Test
    fun slider_cancelledDrag_restoresTheValue_andDoesNotFinish() {
        var value by mutableFloatStateOf(10f)
        var enabled by mutableStateOf(true)
        var finishes = 0
        runKitTest(content = {
            EwmSlider("大小", value, { value = it }, Modifier.width(EwmTheme.size.inspectorM), { finishes++ }, enabled = enabled)
        }) {
            onAllNodes(control).onFirst().performTouchInput {
                down(centerLeft + Offset(4f, 0f))
                moveBy(Offset(width / 2f, 0f))
            }
            waitForIdle()
            assertTrue(value > 10f, "the drag moved the value ($value)")
            // The gesture is cancelled under the finger: the slider is disabled mid-drag, which resets
            // its pointer handler (the desktop test harness's touch cancel() does not reach handlers).
            enabled = false
            waitForIdle()
            assertEquals(10f, value, "a cancelled drag puts the value back")
            assertEquals(0, finishes, "a cancelled drag commits nothing")
        }
    }

    // endregion

    // region 3 — both ends are legal values even when the last interval is shorter than the step

    @Test
    fun slider_endIsReachable_whenTheRangeIsNotAMultipleOfTheStep() {
        var value by mutableFloatStateOf(90f)
        runKitTest(theme = KitTheme.DarkPointer, content = {
            EwmSlider("步长", value, { value = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, step = 30f)
        }) {
            val node = onAllNodes(control).onFirst()
            node.requestFocus()
            node.performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(100f, sliderValue(), "stepping up from 90")
            node.performKeyInput { pressKey(Key.DirectionLeft) }
            assertEquals(90f, sliderValue())
            node.performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
            assertEquals(100f, sliderValue(), "setProgress(100)")
            node.performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
            node.performTouchInput { down(centerRight - Offset(1f, 0f)); up() }
            assertEquals(100f, sliderValue(), "pressing the far end")
        }
    }

    @Test
    fun valueField_commitsTheEnd_whenTheRangeIsNotAMultipleOfTheStep() {
        var value by mutableFloatStateOf(60f)
        runKitTest(theme = KitTheme.DarkPointer, content = {
            EwmValueField(value, { value = it }, "步长", valueRange = 0f..100f, step = 30f)
        }) {
            val field = onNodeWithContentDescription("步长")
            field.requestFocus()
            field.performTextReplacement("100")
            field.performImeAction()
            assertEquals(100f, value)
        }
    }

    // endregion

    // region 4 — the wheel reads the current step, not the one from its first composition

    @Test
    fun slider_wheelUsesTheCurrentStep() {
        var value by mutableFloatStateOf(50f)
        var step by mutableFloatStateOf(1f)
        runKitTest(theme = KitTheme.DarkPointer, content = {
            EwmSlider("大小", value, { value = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, step = step)
        }) {
            step = 10f
            waitForIdle()
            onAllNodes(control).onFirst().performMouseInput { moveTo(center); scroll(-1f) }
            waitForIdle()
            assertEquals(60f, value, "one wheel notch up is one current step")
        }
    }

    // endregion

    // region 5 — a choice accepted after focus has left the group does not pull focus back

    @Test
    fun choiceGroup_lateAcceptance_afterTabbingAway_keepsFocusOutside() {
        var selected by mutableStateOf(0)
        var requested: Int? = null
        runKitTest(content = {
            Column {
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "a"), EwmSegment(1, "b")),
                    selected,
                    onSelect = { requested = it }, // accepted later, asynchronously
                    contentDescription = "late",
                    modifier = Modifier.width(EwmTheme.size.inspectorS),
                    itemTestTag = { "late$it" },
                )
                Box(Modifier.testTag("other").size(EwmTheme.size.targetTouch).focusable())
            }
        }) {
            onNodeWithTag("late0").requestFocus()
            onNodeWithTag("late0").performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(1, requested)
            onNodeWithTag("other").requestFocus()
            waitForIdle()
            selected = requested!! // the choice lands after the user moved on
            waitForIdle()
            onNodeWithTag("other").assertIsFocused()
        }
    }

    @Test
    fun choiceGroup_promptAcceptance_stillMovesFocus() {
        var selected by mutableStateOf(0)
        runKitTest(content = {
            EwmSegmentedControl(
                listOf(EwmSegment(0, "a"), EwmSegment(1, "b")),
                selected,
                onSelect = { selected = it },
                contentDescription = "prompt",
                modifier = Modifier.width(EwmTheme.size.inspectorS),
                itemTestTag = { "p$it" },
            )
        }) {
            onNodeWithTag("p0").requestFocus()
            onNodeWithTag("p0").performKeyInput { pressKey(Key.DirectionRight) }
            waitForIdle()
            onNodeWithTag("p1").assertIsFocused()
        }
    }

    // endregion

    // region 6 — the soft keyboard's Done commits and lets the keyboard go; Enter and a rejected value keep focus

    private fun androidx.compose.ui.test.ComposeUiTest.hexInput() = onAllNodes(hasSetTextAction()).onFirst()

    @Test
    fun hexField_done_withAValidValue_commitsAndReleasesFocus() {
        var color by mutableStateOf(Color(0xFFFFB800))
        val commits = mutableListOf<Color>()
        runKitTest(content = {
            EwmHexField(color, { commits += it; color = it }, "色值")
        }) {
            hexInput().requestFocus()
            hexInput().performTextReplacement("00D1FF")
            hexInput().performImeAction()
            waitForIdle()
            assertEquals(listOf(Color(0xFF00D1FF)), commits)
            hexInput().assertIsNotFocused()
            assertEquals("00D1FF", hexInput().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        }
    }

    @Test
    fun hexField_done_withARejectedValue_keepsFocus_andTheCommittedColourSelected() {
        var color by mutableStateOf(Color(0xFFFFB800))
        val commits = mutableListOf<Color>()
        runKitTest(content = {
            EwmHexField(color, { commits += it; color = it }, "色值")
        }) {
            hexInput().requestFocus()
            hexInput().performTextReplacement("zzz")
            hexInput().performImeAction()
            waitForIdle()
            assertTrue(commits.isEmpty(), "a rejected value committed $commits")
            assertEquals(Color(0xFFFFB800), color)
            hexInput().assertIsFocused()
            val config = hexInput().fetchSemanticsNode().config
            assertEquals("FFB800", config[SemanticsProperties.EditableText].text)
            assertEquals(TextRange(0, 6), config[SemanticsProperties.TextSelectionRange])
        }
    }

    @Test
    fun hexField_hardwareEnter_commitsAndKeepsFocusForTheNextEntry() {
        var color by mutableStateOf(Color(0xFFFFB800))
        runKitTest(theme = KitTheme.DarkPointer, content = {
            EwmHexField(color, { color = it }, "色值")
        }) {
            hexInput().requestFocus()
            hexInput().performTextReplacement("00D1FF")
            hexInput().performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(Color(0xFF00D1FF), color)
            hexInput().assertIsFocused()
            assertEquals(TextRange(0, 6), hexInput().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        }
    }

    @Test
    fun valueField_done_commitsAndReleasesFocus() {
        var value by mutableFloatStateOf(20f)
        runKitTest(content = {
            EwmValueField(value, { value = it }, "大小", valueRange = 0f..100f)
        }) {
            val field = onNodeWithContentDescription("大小")
            field.requestFocus()
            field.performTextReplacement("140")
            field.performImeAction()
            waitForIdle()
            assertEquals(100f, value)
            field.assertIsNotFocused()
        }
    }

    // endregion
}
