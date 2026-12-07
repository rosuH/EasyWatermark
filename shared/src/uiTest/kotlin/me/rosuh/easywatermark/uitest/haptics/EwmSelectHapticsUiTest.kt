@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.haptics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.EwmHaptics
import me.rosuh.easywatermark.ui.haptics.ProvideEwmHaptics
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabs
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManage
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/** Records what the window's haptics were asked to play. */
private class SelectRecordingHaptics : EwmHaptics {
    val events = mutableListOf<EwmHapticEvent>()
    override fun perform(event: EwmHapticEvent) {
        events += event
    }
}

/** Records Compose's own haptics: anything here bypassed [EwmHaptics]. */
private class SelectRecordingComposeHaptics : HapticFeedback {
    val types = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        types += hapticFeedbackType
    }
}

/**
 * Owner 2026-12-05 「加上轻触感」: a finger tap that changes a single-choice selection plays
 * [EwmHapticEvent.Select] once, through the window's [EwmHaptics]. A tap on the chosen item, the
 * host moving the selection, and arrow keys stay silent; so do the sticker row's Import / All
 * actions, manage mode, chips whose host asks first, and the empty custom well.
 */
class EwmSelectHapticsUiTest {
    private val haptics = SelectRecordingHaptics()
    private val compose = SelectRecordingComposeHaptics()

    @Composable
    private fun Recorded(size: DpSize = DpSize(480.dp, 480.dp), content: @Composable () -> Unit) {
        KitTestHost(KitTheme.DarkTouch, size) {
            CompositionLocalProvider(LocalHapticFeedback provides compose) {
                ProvideEwmHaptics(haptics, content)
            }
        }
    }

    private fun assertNoComposeHaptics() = assertEquals(emptyList(), compose.types, "Compose's own haptics bypass EwmHaptics")

    private val select = listOf(EwmHapticEvent.Select)

    @Test
    fun toolTabs_tapOnAnotherTabTicksOnce_chosenTabHostAndArrowsAreSilent() = runComposeUiTest {
        val tabs = listOf(
            EwmToolTab("content", "Content", EwmIcons.ContentText),
            EwmToolTab("font", "Font", EwmIcons.Font),
            EwmToolTab("color", "Color", EwmIcons.Color),
        )
        var selected by mutableStateOf<String?>("content")
        var picks = 0
        setContent {
            Recorded {
                EwmToolTabs(tabs, selected, { selected = it; picks++ }, itemTestTag = { "tab-$it" })
            }
        }
        onNodeWithTag("tab-font").performTouchInput { click() }
        runOnIdle {
            assertEquals("font", selected)
            assertEquals(select, haptics.events)
        }
        // The chosen tab again: the host hears it, nothing changes, nothing ticks.
        onNodeWithTag("tab-font").performTouchInput { click() }
        runOnIdle {
            assertEquals(2, picks)
            assertEquals(select, haptics.events)
        }
        // The host moves the selection: silent.
        runOnIdle { selected = "color" }
        waitForIdle()
        runOnIdle { assertEquals(select, haptics.events) }
        // Arrows select at once, but they are not a finger.
        onNodeWithTag("tab-color").requestFocus()
        onNodeWithTag("tab-color").performKeyInput { pressKey(Key.DirectionLeft) }
        runOnIdle {
            assertEquals("font", selected)
            assertEquals(select, haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun segmentedControl_tapOnAnotherSegmentTicksOnce_chosenSegmentHostAndArrowsAreSilent() = runComposeUiTest {
        var segment by mutableStateOf("a")
        var picks = 0
        setContent {
            Recorded {
                EwmSegmentedControl(
                    items = listOf(EwmSegment("a", "Text"), EwmSegment("b", "Sticker"), EwmSegment("c", "Image")),
                    selected = segment,
                    onSelect = { segment = it; picks++ },
                    contentDescription = "Mode",
                    itemTestTag = { "seg-$it" },
                )
            }
        }
        onNodeWithTag("seg-b").performTouchInput { click() }
        runOnIdle {
            assertEquals("b", segment)
            assertEquals(select, haptics.events)
        }
        onNodeWithTag("seg-b").performTouchInput { click() }
        runOnIdle {
            assertEquals(2, picks)
            assertEquals(select, haptics.events, "the chosen segment does not tick")
        }
        runOnIdle { segment = "c" }
        waitForIdle()
        runOnIdle { assertEquals(select, haptics.events, "a programmatic change does not tick") }
        onNodeWithTag("seg-c").requestFocus()
        onNodeWithTag("seg-c").performKeyInput { pressKey(Key.DirectionLeft) }
        runOnIdle {
            assertEquals("b", segment)
            assertEquals(select, haptics.events, "arrow keys do not tick")
        }
        // A second finger change ticks again.
        onNodeWithTag("seg-a").performTouchInput { click() }
        runOnIdle {
            assertEquals("a", segment)
            assertEquals(listOf(EwmHapticEvent.Select, EwmHapticEvent.Select), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun swatches_tapOnAnotherColourTicksOnce_chosenHostArrowsAndEmptyWellAreSilent() = runComposeUiTest {
        var selected by mutableStateOf<EwmSwatch?>(EwmSwatch.Preset(1))
        var picks = 0
        setContent {
            Recorded {
                EwmColorSwatches(selected, null, { selected = it; picks++ })
            }
        }
        onNodeWithContentDescription("Cyan").performTouchInput { click() }
        runOnIdle {
            assertEquals(EwmSwatch.Preset(5), selected)
            assertEquals(select, haptics.events)
        }
        onNodeWithContentDescription("Cyan").performTouchInput { click() }
        runOnIdle {
            assertEquals(2, picks)
            assertEquals(select, haptics.events, "the chosen colour does not tick")
        }
        runOnIdle { selected = EwmSwatch.Preset(2) }
        waitForIdle()
        runOnIdle { assertEquals(select, haptics.events, "a programmatic change does not tick") }
        onNodeWithContentDescription("Amber").requestFocus()
        onNodeWithContentDescription("Amber").performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle {
            assertEquals(EwmSwatch.Preset(3), selected)
            assertEquals(select, haptics.events, "arrow keys do not tick")
        }
        // The empty custom well has no colour to pick: the host hears the tap, nothing ticks.
        onNodeWithContentDescription("Custom color").performTouchInput { click() }
        runOnIdle {
            assertEquals(EwmSwatch.Custom, selected)
            assertEquals(select, haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun stickers_pickingAStickerOrNoneTicks_actionsManageAndTheAppliedOneDoNot() = runComposeUiTest {
        var applied by mutableStateOf<String?>("a")
        var manage by mutableStateOf(EwmStickerManage.Off)
        val actions = mutableListOf<String>()
        setContent {
            Recorded {
                Row {
                    EwmStickerActionTile(
                        EwmStickerActionKind.None, "None", { applied = null },
                        Modifier.size(80.dp).testTag("none"), selected = applied == null,
                    )
                    EwmStickerTile(null, "A", applied == "a", { applied = "a" }, Modifier.size(80.dp).testTag("a"), manage = manage)
                    EwmStickerTile(null, "B", applied == "b", { applied = "b" }, Modifier.size(80.dp).testTag("b"), manage = manage)
                    EwmStickerActionTile(EwmStickerActionKind.Import, "Import", { actions += "import" }, Modifier.size(80.dp).testTag("import"))
                    EwmStickerActionTile(EwmStickerActionKind.All, "All", { actions += "all" }, Modifier.size(80.dp).testTag("all"))
                }
            }
        }
        onNodeWithTag("b").performTouchInput { click() }
        runOnIdle {
            assertEquals("b", applied)
            assertEquals(select, haptics.events)
        }
        onNodeWithTag("b").performTouchInput { click() }
        runOnIdle { assertEquals(select, haptics.events, "the applied sticker does not tick") }
        onNodeWithTag("none").performTouchInput { click() }
        runOnIdle {
            assertEquals(null, applied)
            assertEquals(listOf(EwmHapticEvent.Select, EwmHapticEvent.Select), haptics.events, "None is a pick")
        }
        runOnIdle { applied = "a" }
        waitForIdle()
        onNodeWithTag("import").performTouchInput { click() }
        onNodeWithTag("all").performTouchInput { click() }
        runOnIdle {
            assertEquals(listOf("import", "all"), actions)
            assertEquals(2, haptics.events.size, "a programmatic change and the Import / All actions do not tick")
        }
        // Manage mode: the tiles are checkboxes, a tap ticks them off, not a pick.
        runOnIdle { manage = EwmStickerManage.Unchecked }
        waitForIdle()
        onNodeWithTag("b").performTouchInput { click() }
        runOnIdle { assertEquals(2, haptics.events.size, "manage mode does not tick") }
        assertNoComposeHaptics()
    }

    @Test
    fun chips_tickWhenATapChooses_notWhenTheHostAsksFirst() = runComposeUiTest {
        var free by mutableStateOf<String?>("x")
        var asked by mutableStateOf<String?>(null)
        setContent {
            Recorded {
                Column {
                    EwmChoiceChips(
                        items = listOf(EwmChoiceChip("x", "Draft"), EwmChoiceChip("y", "Final")),
                        selected = free,
                        onSelect = { free = it },
                        contentDescription = "Free",
                        itemTestTag = { "free-$it" },
                    )
                    EwmChoiceChips(
                        items = listOf(EwmChoiceChip("p", "Mine"), EwmChoiceChip("q", "Yours")),
                        selected = null,
                        onSelect = { asked = it },
                        contentDescription = "Asked",
                        itemTestTag = { "asked-$it" },
                        selectOnFocus = false,
                    )
                }
            }
        }
        onNodeWithTag("free-y").performTouchInput { click() }
        runOnIdle {
            assertEquals("y", free)
            assertEquals(select, haptics.events)
        }
        onNodeWithTag("free-y").performTouchInput { click() }
        runOnIdle { assertEquals(select, haptics.events, "the chosen chip does not tick") }
        // The phone's template chips confirm before they replace the text: the tap only asks.
        onNodeWithTag("asked-q").performTouchInput { click() }
        runOnIdle {
            assertEquals("q", asked)
            assertEquals(select, haptics.events, "a chip whose host asks first does not tick")
        }
        assertNoComposeHaptics()
    }
}
