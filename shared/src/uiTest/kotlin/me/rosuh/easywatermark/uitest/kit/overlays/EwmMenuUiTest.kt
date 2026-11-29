package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuSeparator
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest

@OptIn(ExperimentalTestApi::class)
class EwmMenuUiTest {

    @Test
    fun items_fireAndClose_disabledIgnored_targetAndRoles_inEveryTheme() {
        KitTheme.entries.forEach { theme ->
            var open by mutableStateOf(true)
            var edits = 0
            var copies = 0
            var deletes = 0
            runKitTest(
                theme,
                motion = MotionPolicy.Off,
                content = {
                    Box {
                        TestButton("Menu", "trigger") { open = true }
                        EwmMenu(open, { open = false }, contentDescription = "Template") {
                            EwmMenuItem("Edit", { edits++ }, Modifier.testTag("edit"), icon = EwmIcons.Edit, shortcut = "⌘E")
                            EwmMenuItem("Copy", { copies++ }, Modifier.testTag("copy"), enabled = false)
                            EwmMenuSeparator()
                            EwmMenuItem("Delete", { deletes++ }, Modifier.testTag("delete"), icon = EwmIcons.Delete, danger = true)
                        }
                    }
                },
            ) {
                onNodeWithTag("edit").assertMinimumTarget(theme.density).assertRole(Role.Button).assertWidthIsAtLeast(150.dp)
                onNodeWithTag("copy").assertClickIgnored { copies }
                onNodeWithTag("delete").assertClickFires { deletes }
                // Choosing an item closes the menu.
                onAllNodes(hasText("Edit")).assertCountEquals(0)
                runOnIdle { open = true }
                onNodeWithTag("edit").assertClickFires { edits }
                assertEquals(false, open)
            }
        }
    }

    @Test
    fun dropdown_checkedOption_isSelectedRadio_andFocusedOnOpen() = runKitTest(
        KitTheme.DarkPointer,
        motion = MotionPolicy.Off,
        content = {
            Box {
                TestButton("Format", "trigger")
                EwmMenu(true, {}, contentDescription = "Format") {
                    EwmMenuItem("JPEG", {}, Modifier.testTag("jpeg"), checked = false)
                    EwmMenuItem("PNG", {}, Modifier.testTag("png"), checked = true)
                }
            }
        },
    ) {
        onNodeWithTag("png").assertRole(Role.RadioButton).assertIsSelected().assertIsFocused()
        onNodeWithTag("jpeg").assertIsNotSelected()
    }

    @Test
    fun keyboard_arrowsWrap_homeEnd_typeAhead_skipDisabled_escCloses() {
        var open by mutableStateOf(true)
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Box {
                    TestButton("Menu", "trigger")
                    EwmMenu(open, { open = false }, contentDescription = "Photo") {
                        EwmMenuItem("Retry", {}, Modifier.testTag("retry"))
                        EwmMenuItem("Copy", {}, Modifier.testTag("copy"), enabled = false)
                        EwmMenuItem("Remove", {}, Modifier.testTag("remove"))
                        EwmMenuItem("Delete", {}, Modifier.testTag("delete"))
                    }
                }
            },
        ) {
            onNodeWithTag("retry").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithTag("remove").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.MoveEnd) }
            onNodeWithTag("delete").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithTag("retry").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
            onNodeWithTag("delete").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.MoveHome) }
            onNodeWithTag("retry").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.D) }
            onNodeWithTag("delete").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
            runOnIdle { assertEquals(false, open) }
        }
    }

    @Test
    fun contextTrigger_rightClickOpensAtThePointer() {
        var at by mutableStateOf<EwmMenuAnchor?>(null)
        runKitTest(
            KitTheme.DarkPointer,
            motion = MotionPolicy.Off,
            content = {
                Box(Modifier.testTag("area").size(200.dp).ewmContextMenuTrigger { at = EwmMenuAnchor.At(it) }) {
                    EwmMenu(at != null, { at = null }, contentDescription = "Photo", anchor = at ?: EwmMenuAnchor.Trigger) {
                        EwmMenuItem("Remove", {})
                    }
                }
            },
        ) {
            onNodeWithTag("area").performMouseInput { rightClick(center) }
            onNodeWithText("Remove").assertIsDisplayed()
        }
    }

    @Test
    fun contextTrigger_touchLongPressOpens_andSkipsTheInnerClick() {
        var open by mutableStateOf(false)
        var clicks = 0
        runKitTest(
            KitTheme.LightTouch,
            motion = MotionPolicy.Off,
            content = {
                Box(Modifier.ewmContextMenuTrigger { open = true }) {
                    TestButton("Photo 2", "cell") { clicks++ }
                    EwmMenu(open, { open = false }, contentDescription = "Photo 2") { EwmMenuItem("Remove", {}) }
                }
            },
        ) {
            mainClock.autoAdvance = false
            onNodeWithTag("cell").performTouchInput { down(center) }
            mainClock.advanceTimeBy(600)
            onNodeWithTag("cell").performTouchInput { up() }
            mainClock.advanceTimeBy(100)
            onNodeWithText("Remove").assertIsDisplayed()
            assertEquals(0, clicks)
        }
    }
}
