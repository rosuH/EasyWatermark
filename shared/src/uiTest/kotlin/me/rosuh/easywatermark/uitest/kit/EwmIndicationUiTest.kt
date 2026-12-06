package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.foundation.EwmIndication
import me.rosuh.easywatermark.ui.theme.MotionPolicy

@OptIn(ExperimentalTestApi::class)
class EwmIndicationUiTest {
    private val ground = Color(0xFF000000)
    private val pressed = Color(0xFF0000FF)

    private fun centrePixel(test: androidx.compose.ui.test.ComposeUiTest): Color {
        val map = test.onNodeWithTag("box").captureToImage().toPixelMap()
        return map[map.width / 2, map.height / 2]
    }

    /** A quick tap: Press and Release reach the indication back to back, before any frame. */
    @Test
    fun pressThenReleaseWithNoFrameBetween_endsAtRest_underEveryPolicy() {
        MotionPolicy.entries.forEach { policy ->
            val source = MutableInteractionSource()
            runKitTest(
                motion = policy,
                content = {
                    Box(
                        Modifier
                            .testTag("box")
                            .size(40.dp)
                            .background(ground)
                            .indication(source, EwmIndication(RectangleShape, Color.Unspecified, pressed)),
                    )
                },
            ) {
                waitForIdle()
                runOnIdle {
                    val press = PressInteraction.Press(Offset.Zero)
                    check(source.tryEmit(press))
                    check(source.tryEmit(PressInteraction.Release(press)))
                }
                waitForIdle()
                assertEquals(ground, centrePixel(this), "$policy: a released press must not stay painted")
            }
        }
    }

    /** A held press shows the pressed ground. */
    @Test
    fun heldPress_showsPressedGround() {
        val source = MutableInteractionSource()
        runKitTest(
            motion = MotionPolicy.Off,
            content = {
                Box(
                    Modifier
                        .testTag("box")
                        .size(40.dp)
                        .background(ground)
                        .indication(source, EwmIndication(RectangleShape, Color.Unspecified, pressed)),
                )
            },
        ) {
            waitForIdle()
            runOnIdle { check(source.tryEmit(PressInteraction.Press(Offset.Zero))) }
            waitForIdle()
            assertEquals(pressed, centrePixel(this))
        }
    }
}
