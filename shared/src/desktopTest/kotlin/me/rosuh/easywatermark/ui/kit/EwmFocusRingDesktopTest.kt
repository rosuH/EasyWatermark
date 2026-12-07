package me.rosuh.easywatermark.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Desktop input-mode behaviour of [ewmFocusRing]: Tab focus draws the ring outside the control,
 * a mouse click hides it (Compose switches the input mode to Touch on a button press).
 */
@OptIn(ExperimentalTestApi::class)
class EwmFocusRingDesktopTest {
    /** Two focusable controls side by side; the ring is checked on the first. */
    @Composable
    private fun Control() {
        EwmTheme(colors = EwmDarkColors, density = EwmDensity.Pointer) {
            Row(
                Modifier.fillMaxSize().background(EwmTheme.colors.surface),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("control", "other").forEach { tag ->
                    val source = remember { MutableInteractionSource() }
                    val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
                    Box(
                        Modifier
                            .padding(20.dp)
                            .testTag(tag)
                            .size(60.dp)
                            .clickable(source, indication = null) {}
                            .ewmFocusRing(source, shape)
                            .background(EwmTheme.colors.field, shape),
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.ringPixel(): Color {
        val node = onNodeWithTag("control").fetchSemanticsNode()
        val ringX = node.positionInRoot.x - with(density) { 3.dp.toPx() }
        val y = node.positionInRoot.y + node.size.height / 2f
        return onRoot().captureToImage().toPixelMap()[ringX.toInt(), y.toInt()]
    }

    @Test
    fun ring_showsForTabFocus_andHidesAfterAMouseClick() = runComposeUiTest {
        setContent { Control() }
        assertNotEquals(EwmDarkColors.focus, ringPixel(), "no ring before focus")
        onRoot().performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        assertEquals(EwmDarkColors.focus, ringPixel(), "keyboard focus draws the ring")
        onNodeWithTag("control").performMouseInput { click() }
        waitForIdle()
        assertNotEquals(EwmDarkColors.focus, ringPixel(), "a mouse click hides the ring")
    }

    /**
     * A touch carries no button, so Compose (skiko, as on iOS) stays in Keyboard input mode after
     * it: the ring must still go away once a finger touches the focused control.
     */
    @Test
    fun ring_hidesAfterATouch_evenWhenTheInputModeStaysKeyboard() = runComposeUiTest {
        setContent { Control() }
        onRoot().performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        assertEquals(EwmDarkColors.focus, ringPixel(), "keyboard focus draws the ring")
        onNodeWithTag("control").performTouchInput { click() }
        waitForIdle()
        assertNotEquals(EwmDarkColors.focus, ringPixel(), "a touch hides the ring")
        onRoot().performKeyInput { pressKey(Key.Tab) }
        onRoot().performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        assertEquals(EwmDarkColors.focus, ringPixel(), "Tab back to it shows the ring again")
    }
}
