package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltip
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.runKitTest

/** One test per finding of the overlays code review; each fails on the code before its fix. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
class EwmOverlaysRegressionUiTest {

    /** 1: keyboard focus on one trigger and hover on another must settle on one bubble, not alternate. */
    @Test
    fun tooltip_twoTriggersWanting_settleOnOneBubble() = runKitTest(
        KitTheme.DarkPointer,
        motion = MotionPolicy.Off,
        content = {
            val modes = LocalInputModeManager.current
            SideEffect { modes.requestInputMode(InputMode.Keyboard) }
            Row {
                EwmTooltip("Alpha") { TestButton("a", "a") }
                EwmTooltip("Beta") { TestButton("b", "b") }
            }
        },
    ) {
        mainClock.autoAdvance = false
        onNodeWithTag("a").performSemanticsAction(SemanticsActions.RequestFocus)
        mainClock.advanceTimeBy(100)
        onAllNodes(hasText("Alpha")).assertCountEquals(1)
        onNodeWithTag("b").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(600)
        repeat(6) {
            mainClock.advanceTimeByFrame()
            onAllNodes(hasText("Beta")).assertCountEquals(1)
            onAllNodes(hasText("Alpha")).assertCountEquals(0)
        }
        // Settled means settled: no state keeps changing frame after frame (the old code handed
        // the owner back and forth on every composition, recomposing both triggers forever).
        var applies = 0
        val observer = Snapshot.registerApplyObserver { _, _ -> applies++ }
        try {
            repeat(6) { mainClock.advanceTimeByFrame() }
        } finally {
            observer.dispose()
        }
        assertEquals(0, applies, "state still changing after the bubble settled")
    }

    /** 2: a control that owns its long press keeps it; the tooltip stays out of touch presses. */
    @Test
    fun tooltip_touchLongPressOff_leavesTheChildsLongPress() {
        var longClicks = 0
        runKitTest(
            KitTheme.LightTouch,
            motion = MotionPolicy.Off,
            content = {
                EwmTooltip("Sticker", touchLongPress = false) {
                    Box(Modifier.testTag("tile").size(64.dp).combinedClickable(onLongClick = { longClicks++ }) {})
                }
            },
        ) {
            mainClock.autoAdvance = false
            onNodeWithTag("tile").performTouchInput { down(center) }
            mainClock.advanceTimeBy(700)
            onAllNodes(hasText("Sticker")).assertCountEquals(0)
            onNodeWithTag("tile").performTouchInput { up() }
            mainClock.advanceTimeBy(100)
            assertEquals(1, longClicks)
        }
    }

    /** 3: a tap on plain text in an unlocked sheet's panel does not reach the scrim. */
    @Test
    fun sheet_tapOnPanelText_doesNotDismiss() {
        var dismissed = 0
        runKitTest(
            KitTheme.DarkTouch,
            motion = MotionPolicy.Off,
            content = {
                EwmSheet(true, { dismissed++ }, "Export", closeButton = { TestButton("Close", "close") }) { EwmText("Format") }
            },
        ) {
            onNodeWithText("Format").performClick()
            onNodeWithText("Export").performClick()
            runOnIdle { assertEquals(0, dismissed) }
        }
    }

    /** 4: a second click on a confirm and an Esc during the exit (Full motion) do nothing. */
    @Test
    fun dialogAndSheet_leaving_takeNoClickAndNoEsc() {
        var open by mutableStateOf(true)
        var confirms = 0
        var backs = 0
        runKitTest(
            KitTheme.DarkTouch,
            content = {
                EwmDialog(
                    open,
                    { backs++ },
                    "Delete this template?",
                    { TestButton("Delete", "confirm") { confirms++; open = false } },
                    { TestButton("Cancel", "cancel") },
                )
            },
        ) {
            mainClock.autoAdvance = false
            mainClock.advanceTimeBy(500)
            onNodeWithTag("confirm").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("confirm", useUnmergedTree = true).performTouchInput { click() }
            mainClock.advanceTimeByFrame()
            assertEquals(1, confirms, "the leaving dialog must not run the confirm again")
        }
        var sheetOpen by mutableStateOf(true)
        var saves = 0
        var sheetDismissed = 0
        runKitTest(
            KitTheme.DarkTouch,
            content = {
                EwmSheet(sheetOpen, { sheetDismissed++ }, "Export", closeButton = { TestButton("Close", "close") }, actions = {
                    TestButton("Save", "save") { saves++; sheetOpen = false }
                }) { EwmText("Format") }
            },
        ) {
            mainClock.autoAdvance = false
            mainClock.advanceTimeBy(600)
            onNodeWithTag("save").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("save", useUnmergedTree = true).performTouchInput { click() }
            onNodeWithText("Format", useUnmergedTree = true).performKeyInput { pressKey(Key.Escape) }
            mainClock.advanceTimeByFrame()
            assertEquals(1, saves)
            assertEquals(0, sheetDismissed)
        }
        assertEquals(0, backs)
    }

    /** 5: Esc used by a focused child (a search field clearing its query) does not close the layer. */
    @Test
    fun popoverAndDialog_escUsedByAChild_doesNotClose() {
        var popoverDismissed = 0
        var cleared = 0
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Box {
                    TestButton("Font", "trigger")
                    EwmPopover(true, { popoverDismissed++ }, "Fonts", header = { EscField("search") { cleared++ } }) { EwmText("Inter") }
                }
            },
        ) {
            onNodeWithTag("search").performKeyInput { pressKey(Key.Escape) }
            runOnIdle {
                assertEquals(1, cleared)
                assertEquals(0, popoverDismissed)
            }
        }
        var backs = 0
        runKitTest(
            KitTheme.DarkTouch,
            motion = MotionPolicy.Off,
            content = {
                EwmDialog(true, { backs++ }, "Title", { TestButton("OK", "ok") }, { EscField("field") { cleared++ } })
            },
        ) {
            onNodeWithTag("field").performKeyInput { pressKey(Key.Escape) }
            runOnIdle {
                assertEquals(2, cleared)
                assertEquals(0, backs)
            }
        }
    }

    /** 6: a second drag that starts while the first settles is not overwritten by the settle. */
    @Test
    fun sheet_secondDragDuringSettle_isNotOverwritten() = runKitTest(
        KitTheme.DarkTouch,
        content = {
            EwmSheet(true, {}, "Export", closeButton = { TestButton("Close", "close") }, actions = { TestButton("Save", "save") }) {
                EwmText("Format")
            }
        },
    ) {
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(600)
        val base = onNodeWithText("Export").getBoundsInRoot().top
        onNodeWithText("Export").performTouchInput { down(center); moveBy(Offset(0f, 20f)); moveBy(Offset(0f, 20f)); up() }
        mainClock.advanceTimeBy(48)
        onNodeWithText("Export").performTouchInput { down(center); moveBy(Offset(0f, 20f)); moveBy(Offset(0f, 20f)) }
        mainClock.advanceTimeBy(500)
        val held = onNodeWithText("Export").getBoundsInRoot().top
        assertTrue(held - base > 20.dp, "the held second drag must keep the panel down (moved ${held - base})")
        onNodeWithText("Export").performTouchInput { up() }
    }

    /** 7: locking while a drag is past the threshold never dismisses; the panel goes back. */
    @Test
    fun sheet_lockedMidDrag_doesNotDismiss_andResets() {
        var locked by mutableStateOf(false)
        var dismissed = 0
        runKitTest(
            KitTheme.DarkTouch,
            motion = MotionPolicy.Off,
            content = {
                EwmSheet(true, { dismissed++ }, "Export", closeButton = { TestButton("Close", "close") }, locked = locked, actions = {
                    TestButton("Save", "save")
                }) { EwmText("Format") }
            },
        ) {
            val base = onNodeWithText("Export").getBoundsInRoot().top
            onNodeWithText("Export").performTouchInput { down(center); moveBy(Offset(0f, 40f)); moveBy(Offset(0f, 200f)) }
            runOnIdle { locked = true }
            onNodeWithText("Export").performTouchInput { up() }
            runOnIdle { assertEquals(0, dismissed) }
            assertEquals(base, onNodeWithText("Export").getBoundsInRoot().top)
            onNodeWithText("Format").assertIsDisplayed()
        }
    }

    /** A focusable field that uses Esc itself (clears), like a search field with a query. */
    @androidx.compose.runtime.Composable
    private fun EscField(tag: String, onClear: () -> Unit) {
        Box(
            Modifier
                .testTag(tag)
                .size(40.dp)
                .onKeyEvent { if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onClear(); true } else it.key == Key.Escape }
                .focusable(),
        )
    }
}
