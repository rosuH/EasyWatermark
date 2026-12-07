package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/** The foundation on a trivial clickable box: the pattern every kit control follows. */
@OptIn(ExperimentalTestApi::class)
class KitFoundationUiTest {

    /** 16 dp visible: smaller than either density's target, so the minimum target must grow it. */
    @Composable
    private fun TinyButton(enabled: Boolean, onClick: () -> Unit) {
        val source = remember { MutableInteractionSource() }
        val shape = RoundedCornerShape(EwmTheme.radius.radiusSm)
        Box(
            Modifier
                .testTag("tiny")
                .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .ewmMinimumTarget()
                .size(16.dp)
                .ewmFocusRing(source, shape)
                .background(EwmTheme.colors.field, shape)
                .indication(source, rememberEwmIndication(shape)),
        )
    }

    @Test
    fun clickableBox_meetsTargetRoleAndClick_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = { TinyButton(enabled = true) { clicks++ } }) { theme ->
            onNodeWithTag("tiny")
                .assertMinimumTarget(theme.density)
                .assertRole(Role.Button)
                .assertClickFires { clicks }
        }
    }

    @Test
    fun disabledBox_ignoresClick_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = { TinyButton(enabled = false) { clicks++ } }) { theme ->
            onNodeWithTag("tiny").assertMinimumTarget(theme.density).assertClickIgnored { clicks }
        }
    }

    @Test
    fun minimumTarget_keepsAFillingControlFilling() = runKitTest(
        content = {
            Row(Modifier.size(200.dp, 100.dp)) {
                Box(Modifier.testTag("wide").fillMaxWidth().clickable {}.ewmMinimumTarget())
            }
        },
    ) {
        // Fills the 200 dp row and grows to the 48 dp touch target in height only.
        onNodeWithTag("wide").assertWidthIsEqualTo(200.dp).assertHeightIsEqualTo(48.dp)
    }

    @Test
    fun anchoredPopup_staysComposedWhileVisible_andLeavesWhenHidden_inEveryTheme() {
        KitTheme.entries.forEach { theme ->
            var open by mutableStateOf(false)
            runKitTest(
                theme,
                motion = MotionPolicy.Off,
                content = {
                    Box {
                        Box(Modifier.testTag("trigger").size(40.dp).clickable { open = true })
                        EwmAnchoredPopup(
                            visible = open,
                            onDismissRequest = { open = false },
                            shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
                            color = EwmTheme.colors.surface,
                        ) { EwmText("layer") }
                    }
                },
            ) {
                onAllNodes(hasText("layer")).assertCountEquals(0)
                onNodeWithTag("trigger").performClick()
                onNodeWithText("layer").assertIsDisplayed()
                runOnIdle { open = false }
                onAllNodes(hasText("layer")).assertCountEquals(0)
            }
        }
    }

    @Test
    fun anchoredPopup_takesNoInputOnceClosing_whileItFadesOut() {
        var open by mutableStateOf(true)
        var actions = 0
        runKitTest(
            motion = MotionPolicy.Full,
            content = {
                Box {
                    Box(Modifier.size(40.dp))
                    EwmAnchoredPopup(
                        visible = open,
                        onDismissRequest = { open = false },
                        shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
                        color = EwmTheme.colors.surface,
                    ) { Box(Modifier.testTag("act").size(80.dp).clickable { actions++ }) }
                }
            },
        ) {
            onNodeWithTag("act").assertClickFires { actions }
            val bounds = onNodeWithTag("act").fetchSemanticsNode().boundsInRoot
            mainClock.autoAdvance = false
            runOnIdle { open = false }
            mainClock.advanceTimeByFrame()
            // Mid-fade: gone from semantics, and a tap where it is still drawn does nothing.
            onAllNodes(hasTestTag("act")).assertCountEquals(0)
            onAllNodes(isRoot()).onLast().performTouchInput { click(bounds.center) }
            mainClock.advanceTimeByFrame()
            assertEquals(1, actions, "a closing layer must not act on a tap")
            mainClock.autoAdvance = true
            waitForIdle()
        }
    }
}
