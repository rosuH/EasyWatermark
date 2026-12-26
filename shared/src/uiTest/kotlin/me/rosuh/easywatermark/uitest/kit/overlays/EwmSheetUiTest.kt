package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.runKitTest

@OptIn(ExperimentalTestApi::class)
class EwmSheetUiTest {

    private fun sheetTest(theme: KitTheme, locked: Boolean, block: androidx.compose.ui.test.ComposeUiTest.(dismissed: () -> Int, reopen: () -> Unit) -> Unit) {
        var open by mutableStateOf(true)
        var dismissed = 0
        var exports = 0
        runKitTest(
            theme,
            motion = MotionPolicy.Off,
            content = {
                EwmSheet(
                    visible = open,
                    onDismissRequest = { dismissed++; open = false },
                    title = "Export",
                    closeButton = { TestButton("Close", "close", enabled = !locked) { dismissed++; open = false } },
                    locked = locked,
                    actions = { TestButton("Save", "export") { exports++ } },
                ) { EwmText("Format") }
            },
        ) {
            onNodeWithText("Export").assertIsDisplayed()
            onNodeWithText("Format").assertIsDisplayed()
            // Focus goes to the first control on open (the close button, unless it is disabled).
            onNodeWithTag(if (locked) "export" else "close").assertIsFocused()
            onNodeWithTag("export").assertClickFires { exports }
            block({ dismissed }, { runOnIdle { open = true } })
        }
    }

    @Test
    fun open_focusesFirstControl_andScrimBackCloseDragAllDismiss_inEveryTheme() {
        KitTheme.entries.forEach { theme ->
            sheetTest(theme, locked = false) { dismissed, reopen ->
                onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(4f, 4f)) }
                runOnIdle { assertEquals(1, dismissed()) }
                onAllNodes(hasText("Format")).assertCountEquals(0)
                reopen()
                onNodeWithTag("close").performKeyInput { pressKey(Key.Escape) }
                runOnIdle { assertEquals(2, dismissed()) }
                reopen()
                onNodeWithTag("close").assertClickFires(dismissed)
                reopen()
                onNodeWithText("Format").assertIsDisplayed()
                onNodeWithText("Export").performTouchInput { swipeDown(startY = centerY, endY = centerY + 400f) }
                runOnIdle { assertEquals(4, dismissed()) }
            }
        }
    }

    @Test
    fun locked_ignoresScrimBackAndDrag() = sheetTest(KitTheme.DarkTouch, locked = true) { dismissed, _ ->
        onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(4f, 4f)) }
        onNodeWithTag("export").performKeyInput { pressKey(Key.Escape) }
        onNodeWithText("Export").performTouchInput { swipeDown(startY = centerY, endY = centerY + 400f) }
        runOnIdle { assertEquals(0, dismissed()) }
        onNodeWithText("Format").assertIsDisplayed()
    }

    /**
     * Sheet page "关闭后焦点回到「导出」", per opening (7-R): a sheet opened by a kit button's own
     * activation gives focus back to that button once it has gone; one opened by anything else (a
     * keyboard shortcut, the host) never sends focus to a button clicked for an earlier opening.
     * The buttons run by semantics click, which does not move focus, so only the restore can put
     * focus on the opener.
     */
    private fun openerTest(block: ComposeUiTest.(open: (Boolean) -> Unit) -> Unit) {
        var open by mutableStateOf(false)
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Column {
                    EwmButton("Other", {}, Modifier.testTag("other"))
                    EwmButton("Export", { open = true }, Modifier.testTag("opener"))
                    EwmSheet(
                        visible = open,
                        onDismissRequest = { open = false },
                        title = "Export sheet",
                        closeButton = { TestButton("Close", "close") { open = false } },
                    ) { EwmText("Format") }
                }
            },
        ) { block { value -> runOnIdle { open = value } } }
    }

    private fun ComposeUiTest.closeSheet() {
        onNodeWithTag("close").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onAllNodes(hasText("Format")).assertCountEquals(0)
    }

    @Test
    fun pointer_focusGoesBackToTheButtonThatOpenedIt() = openerTest { _ ->
        onNodeWithTag("other").performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithTag("other").assertIsFocused()
        onNodeWithTag("opener").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithText("Format").assertIsDisplayed()
        onNodeWithTag("opener").assertIsNotFocused()
        closeSheet()
        onNodeWithTag("opener").assertIsFocused()
    }

    @Test
    fun pointer_aSheetOpenedWithoutTheButtonNeverSendsFocusToAnEarlierOpener() = openerTest { open ->
        // An opening by the button, then one by a shortcut (the host's state) with focus elsewhere.
        onNodeWithTag("opener").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        closeSheet()
        onNodeWithTag("other").performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithTag("other").assertIsFocused()
        open(true)
        waitForIdle()
        onNodeWithText("Format").assertIsDisplayed()
        closeSheet()
        onNodeWithTag("opener").assertIsNotFocused()
        onNodeWithTag("other").assertIsFocused()
    }

    /** The title is a heading, and the close target ends `space-4` from the panel's edge, as in the dock's library header. */
    @Test
    fun header_titleIsAHeading_andCloseEndsWhereTheDocksDoes() = runKitTest(
        KitTheme.DarkTouch,
        motion = MotionPolicy.Off,
        content = {
            EwmSheet(visible = true, onDismissRequest = {}, title = "Export", closeButton = { TestButton("Close", "close") }) {
                Box(Modifier.fillMaxWidth().testTag("content")) { EwmText("Format") }
            }
        },
    ) {
        onNodeWithText("Export").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val panelEnd = onNodeWithTag("content").getBoundsInRoot().right + EwmSpace.Default.space16
        val close = onNodeWithTag("close").getBoundsInRoot()
        assertEquals(EwmSpace.Default.space4.value, (panelEnd - close.right).value, 0.5f)
    }
}
