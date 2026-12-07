package me.rosuh.easywatermark.ui.kit

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.kit.foundation.ewmDrillTransform
import me.rosuh.easywatermark.ui.theme.EwmTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Guide 05 "检查器下钻": the leaving level gives way at once; only the incoming one animates. */
@OptIn(ExperimentalTestApi::class)
class EwmContentTransformDesktopTest {
    @Test
    fun drill_oldLevelIsGoneOnTheFirstFrame() = runComposeUiTest {
        var level by mutableStateOf(0)
        val background = Color.White
        setContent {
            EwmTheme {
                val transform = ewmDrillTransform(forward = true)
                Box(Modifier.testTag("host").size(100.dp).background(background)) {
                    AnimatedContent(level, transitionSpec = { transform }, label = "drill") { l ->
                        // Level 0 red; level 1 draws nothing, so any red left is the old level.
                        Box(Modifier.size(100.dp).then(if (l == 0) Modifier.background(Color.Red) else Modifier))
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        runOnIdle { level = 1 }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        val map = onNodeWithTag("host").captureToImage().toPixelMap()
        assertEquals(background, map[map.width / 2, map.height / 2], "the old level must not stay drawn")
        mainClock.autoAdvance = true
    }
}
