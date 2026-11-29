package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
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
}
