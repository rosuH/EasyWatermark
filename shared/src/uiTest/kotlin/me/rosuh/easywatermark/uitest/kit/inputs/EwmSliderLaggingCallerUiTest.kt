package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.InjectionScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderHoldTimeoutMs
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * The thumb and the readout follow the finger, not the caller's value, while a host writes and
 * repaints before handing the value back (owner, 2026-12-06: Size / Angle sweeps "掉帧" on iPhone,
 * where the slider's value is the config store's echo, one write and paint at a time).
 */
@OptIn(ExperimentalTestApi::class)
class EwmSliderLaggingCallerUiTest {

    private val control = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private fun InjectionScope.xOf(value: Float): Float = width * value / 100f

    private fun ComposeUiTest.shownValue(): Float =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun ComposeUiTest.shownText(): String =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    @Test
    fun drag_showsTheSentValue_whileTheCallerLags_andHandsBackOnceItCatchesUp() {
        val caller = mutableFloatStateOf(20f)
        val sent = mutableListOf<Float>()
        runKitTest(content = {
            EwmSlider("大小", caller.floatValue, { sent += it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
        }) {
            val node = onAllNodes(control).onFirst()
            node.performTouchInput {
                down(Offset(xOf(20f), centerY))
                moveTo(Offset(xOf(60f), centerY))
            }
            assertTrue(sent.isNotEmpty() && sent.last() > 50f, "the drag sent values: $sent")
            assertEquals(sent.last(), shownValue(), "the thumb is where the finger is, not at the caller's 20")
            assertEquals("${sent.last().toInt()}", shownText(), "and so is the readout")
            node.performTouchInput { moveTo(Offset(xOf(85f), centerY)) }
            val atRelease = sent.last()
            assertEquals(atRelease, shownValue())

            // The caller's late echo of an earlier value does not pull the thumb back, during the
            // drag or after it.
            caller.floatValue = sent.first()
            waitForIdle()
            assertEquals(atRelease, shownValue())
            node.performTouchInput { up() }
            waitForIdle()
            assertEquals(atRelease, shownValue(), "released before the caller caught up: still the sent value")
            caller.floatValue = sent[sent.size / 2]
            waitForIdle()
            assertEquals(atRelease, shownValue())

            // Caught up: the caller's value is shown again, so an outside change shows at once.
            caller.floatValue = atRelease
            waitForIdle()
            assertEquals(atRelease, shownValue())
            caller.floatValue = 5f
            waitForIdle()
            assertEquals(5f, shownValue(), "an outside change after the hold shows at once")
        }
    }

    @Test
    fun aCallerThatNeverTakesTheValue_getsItsOwnValueBackAfterTheHold() {
        val sent = mutableListOf<Float>()
        runKitTest(content = {
            EwmSlider("大小", 20f, { sent += it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
        }) {
            val node = onAllNodes(control).onFirst()
            mainClock.autoAdvance = false
            node.performTouchInput {
                down(Offset(xOf(20f), centerY))
                moveTo(Offset(xOf(70f), centerY))
                up()
            }
            mainClock.advanceTimeByFrame()
            assertEquals(sent.last(), shownValue())
            mainClock.advanceTimeBy(EwmSliderHoldTimeoutMs + 100)
            assertEquals(20f, shownValue(), "the caller kept 20: the slider shows 20 again")
            mainClock.autoAdvance = true
        }
    }

    @Test
    fun anOutsideChangeWhileIdle_showsAtOnce() {
        val caller = mutableFloatStateOf(30f)
        runKitTest(content = {
            EwmSlider("大小", caller.floatValue, { caller.floatValue = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
        }) {
            assertEquals(30f, shownValue())
            caller.floatValue = 70f
            waitForIdle()
            assertEquals(70f, shownValue())
            // An in-step caller: the drag's values come straight back, nothing is held.
            onAllNodes(control).onFirst().performTouchInput {
                down(Offset(xOf(70f), centerY))
                moveTo(Offset(xOf(40f), centerY))
                up()
            }
            waitForIdle()
            assertEquals(caller.floatValue, shownValue())
            caller.floatValue = 90f
            waitForIdle()
            assertEquals(90f, shownValue())
        }
    }
}
