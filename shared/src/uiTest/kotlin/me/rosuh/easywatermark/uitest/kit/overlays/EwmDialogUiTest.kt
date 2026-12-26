package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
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
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.width
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.runKitTest

@OptIn(ExperimentalTestApi::class)
class EwmDialogUiTest {

    @Test
    fun showsAndRunsButtons_focusesCancel_scrimDoesNotClose_backDoes_inEveryTheme() {
        KitTheme.entries.forEach { theme ->
            var open by mutableStateOf(true)
            var exits = 0
            var backs = 0
            runKitTest(
                theme,
                motion = MotionPolicy.Off,
                content = {
                    EwmDialog(
                        visible = open,
                        onDismissRequest = { backs++; open = false },
                        title = "Leave editing?",
                        confirmButton = { TestButton("Leave", "confirm") { exits++; open = false } },
                        dismissButton = { TestButton("Cancel", "cancel") { open = false } },
                        text = "Selected photos are removed.",
                        icon = EwmIcons.Lock,
                    )
                },
            ) {
                onNodeWithText("Leave editing?").assertIsDisplayed()
                onNodeWithText("Selected photos are removed.").assertIsDisplayed()
                onNodeWithTag("cancel").assertIsFocused()
                // A press on the scrim (the layer's corner) does nothing.
                onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(2f, 2f)) }
                onNodeWithText("Leave editing?").assertIsDisplayed()
                onNodeWithTag("cancel").performKeyInput { pressKey(Key.Escape) }
                runOnIdle { assertEquals(1, backs) }
                onAllNodes(hasText("Leave editing?")).assertCountEquals(0)
                runOnIdle { open = true }
                onNodeWithTag("confirm").assertClickFires { exits }
                onAllNodes(hasText("Leave editing?")).assertCountEquals(0)
            }
        }
    }

    @Test
    fun shortLabels_sitSideBySide_cancelAtTheStart_mirroredInRtl() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            runKitTest(
                KitTheme.DarkTouch,
                motion = MotionPolicy.Off,
                layoutDirection = direction,
                content = {
                    EwmDialog(true, {}, "Delete this template?", { TestButton("Delete", "confirm") }, { TestButton("Cancel", "cancel") })
                },
            ) {
                val confirm = onNodeWithTag("confirm").getBoundsInRoot()
                val cancel = onNodeWithTag("cancel").getBoundsInRoot()
                assertEquals(confirm.top, cancel.top)
                assertEquals(confirm.width, cancel.width, "equal width side by side")
                if (direction == LayoutDirection.Ltr) assertTrue(cancel.left < confirm.left) else assertTrue(confirm.left < cancel.left)
            }
        }
    }

    @Test
    fun longLabel_stacks_confirmOnTop() = runKitTest(
        KitTheme.LightTouch,
        motion = MotionPolicy.Off,
        content = {
            EwmDialog(
                true,
                {},
                "Faster previews",
                { TestButton("Allow access to all photos and continue", "confirm") },
                { TestButton("Choose anyway", "cancel") },
            )
        },
    ) {
        val confirm = onNodeWithTag("confirm").getBoundsInRoot()
        val cancel = onNodeWithTag("cancel").getBoundsInRoot()
        assertTrue(confirm.bottom <= cancel.top, "confirm stacks above cancel")
        assertEquals(confirm.width, cancel.width, "each full width")
    }

    @Test
    fun title_isAHeading() = runKitTest(motion = MotionPolicy.Off, content = {
        EwmDialog(true, {}, "Delete this template?", { TestButton("Delete", "confirm") }, { TestButton("Cancel", "cancel") })
    }) {
        onNodeWithText("Delete this template?").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }
}
