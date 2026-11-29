package me.rosuh.easywatermark.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.EwmTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * What EwmAnchoredPopup draws: its box and shadow appear, and the shadow is there during the
 * fade (a fade layer composites at its own bounds, so the shadow must be inside them).
 */
@OptIn(ExperimentalTestApi::class)
class EwmAnchoredPopupDesktopTest {
    private val stage = EwmLightColors.stage

    /** Box centre and a point in the shadow below it, read from the popup layer. */
    private fun ComposeUiTest.sample(): Pair<Color, Color> {
        val node = onNodeWithTag("box").fetchSemanticsNode()
        val roots = onAllNodes(isRoot())
        val map = roots[roots.fetchSemanticsNodes().size - 1].captureToImage().toPixelMap()
        val b = node.boundsInRoot
        val shadowY = (b.bottom + with(density) { 12.dp.toPx() }).toInt()
        return map[b.center.x.toInt(), b.center.y.toInt()] to map[b.center.x.toInt(), shadowY]
    }

    @Test
    fun box_andShadow_showOpen_andTheShadowIsThereMidFade() = runComposeUiTest {
        var open by mutableStateOf(false)
        setContent {
            EwmTheme(colors = EwmLightColors) {
                Box(Modifier.fillMaxSize().background(EwmTheme.colors.stage).padding(start = 100.dp, top = 100.dp)) {
                    Box(Modifier.size(40.dp))
                    EwmAnchoredPopup(
                        visible = open,
                        onDismissRequest = {},
                        shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
                        color = EwmTheme.colors.surface,
                        modifier = Modifier.testTag("box"),
                    ) { Box(Modifier.size(200.dp, 120.dp)) }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        runOnIdle { open = true }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(64)
        val (midBox, midShadow) = sample()
        assertNotEquals(stage, midBox, "the box is fading in")
        assertNotEquals(stage, midShadow, "the shadow fades in with the box, not after it")
        mainClock.autoAdvance = true
        waitForIdle()
        val (box, shadow) = sample()
        assertEquals(EwmLightColors.surface, box, "fully open: the box is drawn opaque")
        assertNotEquals(stage, shadow, "fully open: the shadow is drawn")
    }
}
