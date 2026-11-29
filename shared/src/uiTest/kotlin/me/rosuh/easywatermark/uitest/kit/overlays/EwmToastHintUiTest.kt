package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import kotlin.test.Test
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmToast
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmToastHintUiTest {

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test
    fun toast_everyKind_politeLiveRegion_controlHeight_inEveryTheme() = runKitTestInEveryTheme(
        motion = MotionPolicy.Off,
        content = {
            Column {
                EwmToast("Copied", Modifier.testTag("neutral"))
                EwmToast("Saved as a.jpg", Modifier.testTag("success"), kind = EwmToastKind.Success)
                EwmToast("Could not open this image. Try another.", Modifier.testTag("failure"), kind = EwmToastKind.Failure)
            }
        },
    ) { theme ->
        val min = if (theme.density == EwmDensity.Pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlTouch
        listOf("neutral", "success", "failure").forEach { onNodeWithTag(it).assert(polite).assertHeightIsAtLeast(min) }
    }

    @Test
    fun toastHost_showsForDurToast_andANewOneReplacesIt() {
        val state = EwmToastState()
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = { EwmToastHost(state) }) {
            mainClock.autoAdvance = false
            runOnIdle { state.show("Copied") }
            mainClock.advanceTimeByFrame()
            onNodeWithText("Copied").assertIsDisplayed()
            mainClock.advanceTimeBy(2000)
            runOnIdle { state.show("Saved", EwmToastKind.Success) }
            mainClock.advanceTimeBy(100)
            onAllNodes(hasText("Copied")).assertCountEquals(0)
            onNodeWithText("Saved").assertIsDisplayed()
            // A fresh dur-toast for the new one: still there after the first one's time is up.
            mainClock.advanceTimeBy(EwmTheme.motion.durToast - 1000L)
            onNodeWithText("Saved").assertIsDisplayed()
            mainClock.advanceTimeBy(1200)
            onAllNodes(hasText("Saved")).assertCountEquals(0)
        }
    }

    @Test
    fun hint_dismiss_isALabelledButtonWithTheFullTarget_inEveryTheme() {
        var dismissed = 0
        runKitTestInEveryTheme(
            motion = MotionPolicy.Off,
            content = {
                Column {
                    EwmHint("Only the basic system families are listed.", icon = EwmIcons.Note, onDismissRequest = { dismissed++ })
                    EwmHint("Low-resolution source · 640 × 480", Modifier.testTag("stage"), variant = EwmHintVariant.Stage, icon = EwmIcons.Warning)
                }
            },
        ) { theme ->
            onNodeWithText("Only the basic system families are listed.").assertIsDisplayed()
            onNodeWithContentDescription("Close")
                .assertRole(Role.Button)
                .assertMinimumTarget(theme.density)
                .assertClickFires { dismissed }
            onNodeWithText("Low-resolution source · 640 × 480").assertIsDisplayed()
        }
    }

    @Test
    fun hint_hidden_takesNoSpaceAndLeaves() {
        var visible by mutableStateOf(true)
        runKitTest(
            KitTheme.LightPointer,
            motion = MotionPolicy.Off,
            content = { EwmHint("Target: Photos", visible = visible) },
        ) {
            onNodeWithText("Target: Photos").assertIsDisplayed()
            runOnIdle { visible = false }
            onAllNodes(hasText("Target: Photos")).assertCountEquals(0)
        }
    }
}
