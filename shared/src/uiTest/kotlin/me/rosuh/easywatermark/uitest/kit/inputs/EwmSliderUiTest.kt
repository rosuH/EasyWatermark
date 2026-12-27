package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.InjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.EwmHaptics
import me.rosuh.easywatermark.ui.haptics.ProvideEwmHaptics
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderOriginTag
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderSnapRadius
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmValueField
import me.rosuh.easywatermark.ui.theme.EwmSpace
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

    /**
     * Guide 10: nothing is cut at 200 %. The Touch value column is 48 at font scale 1 and holds
     * "100%" and "315°" with space-4 before them at 2, the same width in every row so the tracks stay aligned.
     */
    @Test
    fun touch_valueColumnHoldsFourDigitsAtALargeFontScale_andTracksStayAligned() {
        listOf(1f, 2f).forEach { fontScale ->
            var widestPx = 0
            runKitTest(content = {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    val measurer = rememberTextMeasurer()
                    val style = EwmTheme.type.value
                    widestPx = listOf("100%", "315°").maxOf { measurer.measure(it, style).size.width }
                    Column(Modifier.width(EwmTheme.size.inspectorM)) {
                        EwmSlider("角度", 315f, {}, Modifier.testTag("angle"), valueRange = 0f..360f, unit = "°", variant = EwmSliderVariant.Ruler)
                        EwmSlider("大小", 14f, {}, Modifier.testTag("size"), valueRange = 1f..100f)
                    }
                }
            }) {
                val rows = listOf("angle", "size").map { onNodeWithTag(it).getBoundsInRoot() }
                val tracks = listOf(0, 1).map { onAllNodes(control)[it].getBoundsInRoot() }
                assertEquals(tracks[0].left, tracks[1].left, "tracks start together at $fontScale")
                assertEquals(tracks[0].right, tracks[1].right, "tracks end together at $fontScale")
                val column = rows[0].right - tracks[0].right - EwmSpace.Default.space12
                val widest = with(onNodeWithTag("angle").fetchSemanticsNode().layoutInfo.density) { widestPx.toDp() }
                val needed = widest + EwmSpace.Default.space4
                assertTrue(column.value >= needed.value - 0.01f, "the column $column holds $widest and its air at $fontScale")
                if (fontScale == 1f) assertEquals(48f, column.value, 0.01f, "the page's column at font scale 1")
            }
        }
    }

    @Test
    fun contentDescription_replacesTheLabelAsTheName_inEveryTheme() = runKitTestInEveryTheme(content = {
        EwmSlider("Horizontal", 0f, {}, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..500f, contentDescription = "Horizontal gap")
    }) {
        onAllNodes(control).onFirst()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Horizontal gap")))
        assertEquals(0, onAllNodes(hasContentDescription("Horizontal")).fetchSemanticsNodes().size, "the label is not a second name")
    }

    /** A long range swipes in tens or fives, so single steps are custom actions; quality keeps its three steps and has none. */
    @Test
    fun screenReader_longRangesReportCoarseSteps_andOfferSingleSteps() = runKitTest(content = {
        var angle by remember { mutableFloatStateOf(315f) }
        Column(Modifier.width(EwmTheme.size.inspectorM)) {
            EwmSlider("角度", angle, { angle = it }, onValueChangeFinished = { finishes++ }, valueRange = 0f..360f, unit = "°")
            EwmSlider("质量", 80f, {}, valueRange = 20f..100f, step = 20f)
        }
    }) {
        finishes = 0
        fun config(index: Int) = onAllNodes(control)[index].fetchSemanticsNode().config
        assertEquals(35, config(0)[SemanticsProperties.ProgressBarRangeInfo].steps)
        assertEquals(3, config(1)[SemanticsProperties.ProgressBarRangeInfo].steps)
        assertEquals(false, config(1).contains(SemanticsActions.CustomActions))
        fun run(label: String) {
            val action = config(0)[SemanticsActions.CustomActions].first { it.label == label }
            runOnIdle { action.action() }
        }
        run("Increase by one step")
        assertEquals(316f, stateValue())
        run("Decrease by one step")
        run("Decrease by one step")
        assertEquals(314f, stateValue())
        assertEquals(3, finishes, "each action commits")
    }

    // region Drag origin ring and key-position snapping (owner, 2026-12-05)

    private val origin = hasTestTag(EwmSliderOriginTag)

    /** x in the control (left to right) where [value] of 0..100 sits. */
    private fun InjectionScope.xOf(value: Float): Float = width * value / 100f

    private fun ComposeUiTest.assertOriginRingAt(value: Float) {
        val control = onAllNodes(control).onFirst().getBoundsInRoot()
        val ring = onNode(origin, useUnmergedTree = true).getBoundsInRoot()
        val centre = (ring.left + ring.right) / 2
        val expected = control.left + (control.right - control.left) * (value / 100f)
        assertTrue(abs((centre - expected).value) <= 1f, "the ring sits at $value: centre $centre, expected $expected")
        assertTrue(ring.right - ring.left < 16.dp, "the ring is smaller than the thumb, got ${ring.right - ring.left}")
    }

    @Test
    fun originRing_showsDuringATravellingDrag_atThePreDragValue_andLeavesOnRelease() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(20f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
    }) {
        val node = onAllNodes(control).onFirst()
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
        // A touch that has not moved changes nothing yet and shows no ring.
        node.performTouchInput { down(Offset(xOf(20f), centerY)) }
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
        node.performTouchInput { moveTo(Offset(xOf(60f), centerY)) }
        assertTrue(stateValue() in 55f..65f, "the drag moved the value, got ${stateValue()}")
        assertOriginRingAt(20f)
        node.performTouchInput { moveTo(Offset(xOf(75f), centerY)) }
        assertOriginRingAt(20f)
        node.performTouchInput { up() }
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun originRing_notForATapKeysOrProgrammaticChanges() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(20f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
        programmatic = { v = it }
    }) {
        val node = onAllNodes(control).onFirst()
        node.performTouchInput { click(Offset(xOf(70f), centerY)) }
        assertTrue(stateValue() in 65f..75f, "the tap jumped, got ${stateValue()}")
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
        node.requestFocus()
        node.performKeyInput { pressKey(Key.PageDown) }
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
        runOnIdle { programmatic(5f) }
        onNode(origin, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun originRing_pointerPressJumpsWithoutRing_thenDragShowsItAtTheValueBeforeTheJump() =
        runKitTest(theme = KitTheme.DarkPointer, content = {
            var v by remember { mutableFloatStateOf(20f) }
            EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
            }) {
            val node = onAllNodes(control).onFirst()
            node.performMouseInput { moveTo(Offset(xOf(70f), centerY)); press() }
            assertTrue(stateValue() in 65f..75f, "the press jumped, got ${stateValue()}")
            onNode(origin, useUnmergedTree = true).assertDoesNotExist()
            node.performMouseInput { moveTo(Offset(xOf(80f), centerY)) }
            assertOriginRingAt(20f)
            node.performMouseInput { release() }
            onNode(origin, useUnmergedTree = true).assertDoesNotExist()
        }

    @Test
    fun snap_landsExactlyOnAKeyPositionWithinTheRadius_notOutside() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(10f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
    }) {
        val node = onAllNodes(control).onFirst()
        node.performTouchInput { down(Offset(xOf(10f), centerY)); moveTo(Offset(xOf(30f), centerY)) }
        node.performTouchInput { moveTo(Offset(xOf(50f) + (EwmSliderSnapRadius - 1.dp).toPx(), centerY)) }
        assertEquals(50f, stateValue(), "within the radius the value lands on the point")
        node.performTouchInput { moveTo(Offset(xOf(50f) - (EwmSliderSnapRadius - 1.dp).toPx(), centerY)) }
        assertEquals(50f, stateValue())
        node.performTouchInput { moveTo(Offset(xOf(50f) + EwmSliderSnapRadius.toPx() * 1.6f, centerY)) }
        assertTrue(stateValue() > 50f, "beyond the radius the drag is free again, got ${stateValue()}")
        assertEquals(stateValue().roundToInt().toFloat(), stateValue(), "still on the step grid")
        node.performTouchInput { up() }
    }

    @Test
    fun snap_theValueTheDragStartedFromIsAKeyPosition() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(30f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f)
    }) {
        val node = onAllNodes(control).onFirst()
        node.performTouchInput { down(Offset(xOf(30f), centerY)); moveTo(Offset(xOf(70f), centerY)) }
        assertTrue(stateValue() in 65f..75f)
        node.performTouchInput { moveTo(Offset(xOf(30f) + (EwmSliderSnapRadius - 1.dp).toPx(), centerY)) }
        assertEquals(30f, stateValue(), "back near the start the value lands on it exactly")
        node.performTouchInput { up() }
        assertEquals(30f, stateValue())
    }

    @Test
    fun snap_keysStayExact_andSilent() {
        val haptics = RecordingSliderHaptics()
        runKitTest(theme = KitTheme.DarkPointer, content = {
            ProvideEwmHaptics(haptics) {
                var v by remember { mutableFloatStateOf(47f) }
                EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
                    }
        }) {
            val node = onAllNodes(control).onFirst()
            node.requestFocus()
            node.performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(48f, stateValue())
            node.performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(49f, stateValue())
            node.performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(50f, stateValue())
            node.performKeyInput { pressKey(Key.DirectionRight) }
            assertEquals(51f, stateValue())
            assertEquals(emptyList(), haptics.events)
        }
    }

    @Test
    fun snap_hapticFiresOncePerEntry_notPerFrame_notOnTheFirstFrame() {
        val haptics = RecordingSliderHaptics()
        runKitTest(content = {
            ProvideEwmHaptics(haptics) {
                var v by remember { mutableFloatStateOf(10f) }
                EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
                    }
        }) {
            val node = onAllNodes(control).onFirst()
            // The claiming frame lands on the drag's own start: resting there is not an entry.
            node.performTouchInput { down(Offset(xOf(30f), centerY)); moveTo(Offset(xOf(10f), centerY)) }
            assertEquals(10f, stateValue())
            assertEquals(0, haptics.events.size)
            node.performTouchInput { moveTo(Offset(xOf(30f), centerY)) }
            assertEquals(0, haptics.events.size)
            val inside = (EwmSliderSnapRadius - 1.dp)
            node.performTouchInput { moveTo(Offset(xOf(50f) + inside.toPx(), centerY)) }
            node.performTouchInput { moveTo(Offset(xOf(50f), centerY)) }
            node.performTouchInput { moveTo(Offset(xOf(50f) - inside.toPx(), centerY)) }
            assertEquals(listOf(EwmHapticEvent.Snap), haptics.events, "one entry, one snap")
            node.performTouchInput { moveTo(Offset(xOf(80f), centerY)) }
            node.performTouchInput { moveTo(Offset(xOf(50f), centerY)) }
            assertEquals(2, haptics.events.size, "leaving and coming back is a new entry")
            // Back to the start (also a key position): a third entry.
            node.performTouchInput { moveTo(Offset(xOf(10f), centerY)) }
            assertEquals(3, haptics.events.size)
            node.performTouchInput { up() }
            assertEquals(3, haptics.events.size)
        }
    }

    // Owner, 2026-12-06 on an iPhone: "seekbar 在拖动过程中很卡". Every drag began held by its own
    // start value (and by a key it rested on), and each key was a wide dead band.

    /** The legal value (0..100 by 1) under [x] of the control. */
    private fun InjectionScope.valueAt(x: Float): Float = (x / width * 100f).roundToInt().coerceIn(0, 100).toFloat()

    @Test
    fun drag_followsTheFingerFromTheFirstFrame_notHeldByItsStartOrTheKeyItRestsOn() {
        val haptics = RecordingSliderHaptics()
        runKitTest(content = {
            ProvideEwmHaptics(haptics) {
                var v by remember { mutableFloatStateOf(50f) }
                EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
            }
        }) {
            val node = onAllNodes(control).onFirst()
            var expected = 0f
            node.performTouchInput {
                // Just past the touch slop: inside the arm distance, which a touch widens past the slop.
                val x = xOf(50f) + viewConfiguration.touchSlop + 1.dp.toPx()
                expected = valueAt(x)
                down(Offset(xOf(50f), centerY))
                moveTo(Offset(x, centerY))
            }
            assertTrue(expected > 50f)
            assertEquals(expected, stateValue(), "the claiming frame already follows the finger")
            // The small correction back towards the start is not pulled onto it (nor onto the key).
            node.performTouchInput {
                val x = xOf(50f) + 3.dp.toPx()
                expected = valueAt(x)
                moveTo(Offset(x, centerY))
            }
            assertTrue(expected > 50f)
            assertEquals(expected, stateValue())
            node.performTouchInput {
                val x = xOf(50f) - 3.dp.toPx()
                expected = valueAt(x)
                moveTo(Offset(x, centerY))
            }
            assertTrue(expected < 50f)
            assertEquals(expected, stateValue())
            assertEquals(emptyList(), haptics.events)
            node.performTouchInput { up() }
        }
    }

    @Test
    fun drag_startingOnAKey_doesNotHold_withAPointer() {
        val haptics = RecordingSliderHaptics()
        runKitTest(theme = KitTheme.DarkPointer, content = {
            ProvideEwmHaptics(haptics) {
                var v by remember { mutableFloatStateOf(20f) }
                EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
            }
        }) {
            val node = onAllNodes(control).onFirst()
            // The press is a tap: it lands on the key in reach.
            node.performMouseInput { moveTo(Offset(xOf(50f) + 1.dp.toPx(), centerY)); press() }
            assertEquals(50f, stateValue())
            var expected = 0f
            for (d in listOf(2, 3, 4)) {
                node.performMouseInput {
                    val x = xOf(50f) + d.dp.toPx()
                    expected = valueAt(x)
                    moveTo(Offset(x, centerY))
                }
                assertEquals(expected, stateValue(), "a drag that began on the key moves freely (+$d dp)")
            }
            assertTrue(expected > 50f)
            node.performMouseInput { release() }
            assertEquals(emptyList(), haptics.events)
        }
    }

    @Test
    fun drag_aCaughtKeyLetsGoOutsideTheRadius_andCatchesAgainOnReentry() {
        val haptics = RecordingSliderHaptics()
        runKitTest(content = {
            ProvideEwmHaptics(haptics) {
                var v by remember { mutableFloatStateOf(10f) }
                EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(50f))
            }
        }) {
            val node = onAllNodes(control).onFirst()
            val inside = EwmSliderSnapRadius - 1.dp
            node.performTouchInput { down(Offset(xOf(10f), centerY)); moveTo(Offset(xOf(30f), centerY)) }
            node.performTouchInput { moveTo(Offset(xOf(50f) - inside.toPx(), centerY)) }
            assertEquals(50f, stateValue())
            assertEquals(listOf(EwmHapticEvent.Snap), haptics.events)
            // Just past the radius: the thumb follows the finger at once.
            var expected = 0f
            node.performTouchInput {
                val x = xOf(50f) + (EwmSliderSnapRadius + 1.dp).toPx()
                expected = valueAt(x)
                moveTo(Offset(x, centerY))
            }
            assertTrue(expected > 50f)
            assertEquals(expected, stateValue())
            node.performTouchInput { moveTo(Offset(xOf(50f) + inside.toPx(), centerY)) }
            assertEquals(50f, stateValue(), "re-entering lands exactly")
            assertEquals(2, haptics.events.size, "and snaps once more")
            node.performTouchInput { up() }
            assertEquals(50f, stateValue())
        }
    }

    @Test
    fun tap_isNeverPulledToTheValueBeforeIt_butStillLandsOnAKeyInReach() = runKitTest(content = {
        var v by remember { mutableFloatStateOf(30f) }
        EwmSlider("大小", v, { v = it }, Modifier.width(EwmTheme.size.inspectorM), valueRange = 0f..100f, snapPoints = listOf(70f))
    }) {
        val node = onAllNodes(control).onFirst()
        var expected = 0f
        node.performTouchInput {
            val x = xOf(30f) + 3.dp.toPx()
            expected = valueAt(x)
            click(Offset(x, centerY))
        }
        assertTrue(expected > 30f)
        assertEquals(expected, stateValue())
        node.performTouchInput { click(Offset(xOf(70f) + 3.dp.toPx(), centerY)) }
        assertEquals(70f, stateValue())
    }

    // endregion

    private class RecordingSliderHaptics : EwmHaptics {
        val events = mutableListOf<EwmHapticEvent>()
        override fun perform(event: EwmHapticEvent) {
            events += event
        }
    }

    private companion object {
        var lastValue = 0f
        var programmatic: (Float) -> Unit = {}
        var finishes = 0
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
