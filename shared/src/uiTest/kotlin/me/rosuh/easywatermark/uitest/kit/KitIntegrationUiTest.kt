@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmListSwitchRow
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmStageTools
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManageBar
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmTargetOverhang
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/** The integration layer of the kit: the hit area without layout and the compound defaults. */
class KitIntegrationUiTest {

    @Test
    fun targetOverhang_keepsTheVisibleSize_andTakesPressesInTheOverhang() {
        KitTheme.entries.forEach { theme ->
            var clicks = 0
            runKitTest(theme, content = {
                // The host reports the layout size the control takes (its node bounds are the hit area).
                Box(Modifier.testTag("host")) {
                    Box(
                        Modifier
                            .testTag("glyph")
                            .ewmTargetOverhang()
                            .clickable { clicks++ }
                            .ewmMinimumTarget()
                            .size(EwmSize.Default.iconBadge),
                    )
                }
            }) {
                val badge = EwmSize.Default.iconBadge
                onNodeWithTag("host").assertWidthIsEqualTo(badge).assertHeightIsEqualTo(badge)
                onNodeWithTag("glyph").assertMinimumTarget(theme.density)
                // A press just outside the 16 box but inside the target lands on the control.
                onNodeWithTag("host").performTouchInput {
                    val reach = (theme.density.target - badge).toPx() / 2f
                    click(Offset(-reach + 2f, height / 2f))
                }
                assertEquals(1, clicks, "a press in the overhang must click the control ($theme)")
            }
        }
    }

    @Test
    fun button_smallTier_doesNotGrowItsRow_iconOnlyKeepsItsName() = runKitTest(KitTheme.DarkTouch, content = {
        Column {
            Box(Modifier.testTag("sm")) { EwmButton("Retry failed", {}, size = EwmButtonSize.Sm) }
            Box(Modifier.testTag("icon")) {
                EwmButton("Export", {}, Modifier.testTag("iconButton"), variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, iconOnly = true)
            }
        }
    }) {
        onNodeWithTag("sm").assertHeightIsEqualTo(EwmSize.Default.controlSmTouch)
        onNodeWithTag("icon").assertWidthIsEqualTo(EwmSize.Default.controlMdTouch)
        onNodeWithTag("iconButton").assertRole(Role.Button)
        onNodeWithContentDescription("Export").assertExists()
    }

    @Test
    fun overhangingControls_reportTheirVisibleSizeAsIntrinsics() = runKitTest(KitTheme.DarkTouch, content = {
        // A bar that measures intrinsics to decide what gives way must see the 40 box, not the 48 target.
        Box(Modifier.width(IntrinsicSize.Max).testTag("host")) { EwmIconButton(EwmIcons.AddPhotos, "Add photos", {}) }
    }) {
        onNodeWithTag("host").assertWidthIsEqualTo(EwmSize.Default.controlMdTouch)
    }

    @Test
    fun dialog_withTexts_buildsCancelThenConfirm_andRunsEach() {
        var confirmed = 0
        var dismissed = 0
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
            EwmDialog(
                visible = true,
                onDismissRequest = { dismissed++ },
                title = "Delete this template?",
                confirmText = "Delete",
                onConfirm = { confirmed++ },
                dismissText = "Cancel",
            )
        }) {
            val cancel = onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
            val delete = onNodeWithText("Delete").fetchSemanticsNode().boundsInRoot
            // ADR-0046-D10: cancel at the start, the action at the end, on every platform.
            assertTrue(cancel.left < delete.left, "cancel must come first: $cancel vs $delete")
            onNodeWithText("Delete").performClick()
            onNodeWithText("Cancel").performClick()
            assertEquals(1, confirmed)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun confirmPopover_withTexts_buildsBothButtons() {
        var confirmed = 0
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Off, content = {
            Box {
                EwmConfirmPopover(
                    expanded = true,
                    onDismissRequest = {},
                    title = "Delete 2 stickers?",
                    confirmText = "Delete",
                    onConfirm = { confirmed++ },
                    dismissText = "Cancel",
                )
            }
        }) {
            onNodeWithText("Cancel").assertExists()
            onNodeWithText("Delete").performClick()
            assertEquals(1, confirmed)
        }
    }

    @Test
    fun sheet_defaultCloseButton_isNamed_andDisabledWhileLocked() {
        var locked by mutableStateOf(false)
        var dismissed = 0
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
            EwmSheet(true, { dismissed++ }, "Export", locked = locked) {}
        }) {
            onNode(hasContentDescription("Close")).assertIsEnabled().performClick()
            assertEquals(1, dismissed)
            locked = true
            waitForIdle()
            onNode(hasContentDescription("Close")).assertIsNotEnabled()
        }
    }

    @Test
    fun listSwitchRow_defaultSwitch_followsTheRow() {
        var on by mutableStateOf(false)
        runKitTest(content = {
            EwmListSwitchRow("Follow wallpaper colour", checked = on, onCheckedChange = { on = it }, modifier = Modifier.testTag("row"))
        }) {
            onNodeWithTag("row").assertIsOff().performClick()
            onNodeWithTag("row").assertIsOn()
        }
    }

    @Test
    fun topBarDefaults_buildTheSpecifiedButtons() = runKitTest(KitTheme.DarkTouch, content = {
        EwmTopBar(
            EwmTopBarVariant.Editor,
            navigation = { EwmTopBarDefaults.BackButton({}) },
            action = { EwmTopBarDefaults.AddPhotosIconButton("Add photos", {}) },
            primaryAction = { Box(Modifier.testTag("export")) { EwmTopBarDefaults.ExportButton("Export", {}, iconOnly = it) } },
        )
    }) {
        onNode(hasContentDescription("Back")).assertRole(Role.Button)
        onNode(hasContentDescription("Add photos")).assertRole(Role.Button)
        onNodeWithTag("export").assertHeightIsEqualTo(EwmSize.Default.controlMdTouch)
    }

    @Test
    fun filmstripCounter_arrowsDisableAtTheEnds() = runKitTest(content = {
        EwmFilmstripCounter(1, 3, {}, {}, "Previous", "Next", "Photo 1 of 3")
    }) {
        onNode(hasContentDescription("Previous")).assertIsNotEnabled()
        onNode(hasContentDescription("Next")).assertIsEnabled()
    }

    @Test
    fun stageTools_andManageBar_buildTheirButtons() {
        var reset = 0
        var done = 0
        runKitTest(content = {
            Column {
                EwmStageTools(showReset = true, showDone = true, onReset = { reset++ }, onDone = {}, resetLabel = "Reset view", doneLabel = "Done")
                EwmStickerManageBar(
                    count = "2 selected",
                    selectAll = ToggleableState.Indeterminate,
                    onSelectAll = {},
                    selectAllLabel = "Select all",
                    onDone = { done++ },
                    doneLabel = "Done managing",
                    modifier = Modifier.size(EwmSize.Default.inspectorS, EwmSize.Default.controlTouch + EwmSpace.Default.space8),
                )
            }
        }) {
            onNode(hasContentDescription("Reset view")).performClick()
            onNode(hasContentDescription("Select all")).assertRole(Role.Checkbox)
            onNode(hasContentDescription("Done managing")).performClick()
            assertEquals(1, reset)
            assertEquals(1, done)
        }
    }
}
