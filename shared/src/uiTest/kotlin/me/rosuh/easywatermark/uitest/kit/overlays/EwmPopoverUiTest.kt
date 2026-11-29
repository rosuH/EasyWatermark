package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.runKitTest

@OptIn(ExperimentalTestApi::class)
class EwmPopoverUiTest {

    @Test
    fun opensWithItsParts_atLeastAnchorWide_focusesFirstControl_escDismisses_inEveryTheme() {
        KitTheme.entries.forEach { theme ->
            var open by mutableStateOf(false)
            var dismissed = 0
            runKitTest(
                theme,
                motion = MotionPolicy.Off,
                content = {
                    Box {
                        Box(Modifier.width(300.dp)) { TestButton("Font", "trigger") { open = true } }
                        EwmPopover(
                            expanded = open,
                            onDismissRequest = { dismissed++; open = false },
                            contentDescription = "Fonts",
                            modifier = Modifier.testTag("popover"),
                            header = { TestButton("Search", "search") },
                            footer = { TestButton("Import", "import") },
                        ) { EwmText("Inter") }
                    }
                },
            ) {
                onAllNodes(hasText("Inter")).assertCountEquals(0)
                onNodeWithTag("trigger").performClick()
                onNodeWithText("Inter").assertIsDisplayed()
                onNodeWithTag("import").assertIsDisplayed()
                onNodeWithTag("popover").assertWidthIsAtLeast(300.dp)
                onNodeWithTag("search").assertIsFocused()
                onNodeWithTag("search").performKeyInput { pressKey(Key.Escape) }
                runOnIdle { assertEquals(1, dismissed) }
                onAllNodes(hasText("Inter")).assertCountEquals(0)
            }
        }
    }

    @Test
    fun confirm_focusesCancel_andRunsTheButtons() {
        var open by mutableStateOf(true)
        var deletes = 0
        runKitTest(
            KitTheme.LightPointer,
            motion = MotionPolicy.Off,
            content = {
                Box {
                    TestButton("Delete template", "trigger")
                    EwmConfirmPopover(
                        expanded = open,
                        onDismissRequest = { open = false },
                        title = "Delete this template?",
                        confirmButton = { TestButton("Delete", "confirm") { deletes++; open = false } },
                        dismissButton = { TestButton("Cancel", "cancel") { open = false } },
                        text = "This cannot be undone.",
                    )
                }
            },
        ) {
            onNodeWithText("Delete this template?").assertIsDisplayed()
            onNodeWithText("This cannot be undone.").assertIsDisplayed()
            onNodeWithTag("cancel").assertIsFocused()
            onNodeWithTag("confirm").assertClickFires { deletes }
            onAllNodes(hasText("Delete this template?")).assertCountEquals(0)
        }
    }
}
