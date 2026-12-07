package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.about.AboutPageFrame
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy

/**
 * About and Open source licences drag vertically (owner: "about 页面无法上下拖动，没有 bouns 效果").
 * Both pages are [AboutPageFrame]. Compose hands a drag to the overscroll effect only while the
 * scroll state can scroll, so a page whose content fits had no range: the drag did nothing and the
 * iOS rubber band never started. These tests stand a recording effect in for the platform one
 * (Desktop has none) and check what reaches it; the iOS bounce itself (CupertinoOverscrollEffect's
 * spring and the content moving under the finger) needs a device.
 */
@OptIn(ExperimentalTestApi::class)
class AboutPageScrollUiTest {

    /** Counts the drag that reaches the effect past what the scroll itself took. */
    private class RecordingOverscroll : OverscrollEffect {
        var pulledPx = 0f

        override fun applyToScroll(
            delta: Offset,
            source: NestedScrollSource,
            performScroll: (Offset) -> Offset,
        ): Offset {
            val consumed = performScroll(delta)
            pulledPx += abs((delta - consumed).y)
            return delta
        }

        override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
            performFling(velocity)
        }

        override val isInProgress: Boolean get() = false
    }

    private class RecordingFactory(val effect: RecordingOverscroll) : OverscrollFactory {
        override fun createOverscrollEffect(): OverscrollEffect = effect
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = effect.hashCode()
    }

    @Composable
    private fun Page(effect: RecordingOverscroll, alwaysBounce: Boolean, contentHeight: Dp) {
        ProvideMotionPolicy(MotionPolicy.Off) {
            AppTheme(systemIsDark = false) {
                CompositionLocalProvider(LocalOverscrollFactory provides RecordingFactory(effect)) {
                    Box(Modifier.size(390.dp, 844.dp)) {
                        AboutPageFrame(
                            title = "About",
                            onBack = {},
                            backTestTag = "pageBack",
                            columnTestTag = { "pageColumn" },
                            modifier = Modifier.testTag("page"),
                            alwaysBounce = alwaysBounce,
                        ) {
                            Spacer(Modifier.height(contentHeight).testTag("pageContent"))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun alwaysBounce_shortPage_pullReachesTheOverscrollEffect() = runComposeUiTest {
        val effect = RecordingOverscroll()
        setContent { Page(effect, alwaysBounce = true, contentHeight = 120.dp) }
        onNodeWithTag("page").performTouchInput { swipe(center, center + Offset(0f, 400f), 300) }
        waitForIdle()
        assertTrue(effect.pulledPx > 0f, "a pull down on a page that fits reaches the bounce")
        val pulledDown = effect.pulledPx
        onNodeWithTag("page").performTouchInput { swipe(center, center - Offset(0f, 400f), 300) }
        waitForIdle()
        assertTrue(effect.pulledPx > pulledDown, "a push up on a page that fits reaches the bounce")
    }

    @Test
    fun noAlwaysBounce_shortPage_staysPut() = runComposeUiTest {
        // Android and Desktop: no range, no overscroll (Android stretches only content that scrolls).
        val effect = RecordingOverscroll()
        setContent { Page(effect, alwaysBounce = false, contentHeight = 120.dp) }
        val top = onNodeWithTag("pageContent", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        onNodeWithTag("page").performTouchInput { swipe(center, center + Offset(0f, 400f), 300) }
        waitForIdle()
        assertEquals(0f, effect.pulledPx)
        assertEquals(top, onNodeWithTag("pageContent", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y)
    }

    @Test
    fun tallPage_scrollsUnderTheFinger_eitherWay() {
        for (alwaysBounce in listOf(true, false)) {
            runComposeUiTest {
                val effect = RecordingOverscroll()
                setContent { Page(effect, alwaysBounce = alwaysBounce, contentHeight = 3000.dp) }
                val node = onNodeWithTag("pageContent", useUnmergedTree = true)
                val top = node.fetchSemanticsNode().positionInRoot.y
                onNodeWithTag("page").performTouchInput { swipe(center, center - Offset(0f, 300f), 300) }
                waitForIdle()
                val moved = top - node.fetchSemanticsNode().positionInRoot.y
                assertTrue(moved > 100f, "content moves up with the finger (alwaysBounce=$alwaysBounce, moved=$moved)")
            }
        }
    }
}
