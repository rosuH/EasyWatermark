package me.rosuh.easywatermark.ui.kit

import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.ProductShellTransitions
import me.rosuh.easywatermark.ui.kit.foundation.EwmPageMotion
import me.rosuh.easywatermark.ui.launch.launchBackdropRuns
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/** The one page transition (guide 05 "页面之间", ADR-0044-D1 / D2) as pure numbers. */
class EwmPageMotionTest {

    @Test
    fun forward_arrivesFromTheEnd_andLeavesTowardsTheStart_backMirrors() {
        assertEquals(EwmPageMotion.Ahead, EwmPageMotion.arrivesFrom(forward = true))
        assertEquals(EwmPageMotion.Behind, EwmPageMotion.leavesTo(forward = true))
        assertEquals(EwmPageMotion.Behind, EwmPageMotion.arrivesFrom(forward = false))
        assertEquals(EwmPageMotion.Ahead, EwmPageMotion.leavesTo(forward = false))
    }

    @Test
    fun offset_isOneStepToTheEndSide_inWholePixels_mirroredInRtl() {
        val step = 48f * 2.625f
        assertEquals(126f, EwmPageMotion.offsetPx(1f, step, LayoutDirection.Ltr, MotionPolicy.Full))
        assertEquals(-126f, EwmPageMotion.offsetPx(1f, step, LayoutDirection.Rtl, MotionPolicy.Full))
        assertEquals(-126f, EwmPageMotion.offsetPx(-1f, step, LayoutDirection.Ltr, MotionPolicy.Full))
        val mid = EwmPageMotion.offsetPx(0.333f, step, LayoutDirection.Ltr, MotionPolicy.Full)
        assertEquals(mid, kotlin.math.round(mid), "whole pixels: grounds never blend in an antialiased column")
    }

    @Test
    fun reducedAndOff_neverTravel_butKeepTheFade() {
        listOf(MotionPolicy.Reduced, MotionPolicy.Off).forEach { policy ->
            assertEquals(0f, EwmPageMotion.offsetPx(1f, 48f, LayoutDirection.Ltr, policy))
            assertEquals(0f, EwmPageMotion.offsetPx(-0.5f, 48f, LayoutDirection.Rtl, policy))
        }
        assertEquals(1f, EwmPageMotion.alpha(0f))
        assertEquals(0.5f, EwmPageMotion.alpha(-0.5f))
        assertEquals(0f, EwmPageMotion.alpha(1f))
    }

    @Test
    fun spec_isDurView_standardIn_exitOut_scaledByThePolicy() {
        val motion = EwmMotion.Default
        val arriving = EwmPageMotion.spec(MotionPolicy.Full, arriving = true) as TweenSpec<Float>
        val leaving = EwmPageMotion.spec(MotionPolicy.Full, arriving = false) as TweenSpec<Float>
        assertEquals(motion.durView, arriving.durationMillis)
        assertEquals(motion.easeStandard, arriving.easing)
        assertEquals(motion.durView, leaving.durationMillis)
        assertEquals(motion.easeExit, leaving.easing)
        assertEquals((motion.durView * 0.4f).toInt(), (EwmPageMotion.spec(MotionPolicy.Reduced, true) as TweenSpec<Float>).durationMillis)
        assertEquals(0, (EwmPageMotion.spec(MotionPolicy.Off, true) as TweenSpec<Float>).durationMillis)
    }

    @Test
    fun shell_forwardIsLaunchToEditorToAbout() {
        assertTrue(ProductShellTransitions.isForward(ProductShellNav.Route.Launch, ProductShellNav.Route.Editor))
        assertTrue(ProductShellTransitions.isForward(ProductShellNav.Route.Editor, ProductShellNav.Route.About))
        assertTrue(ProductShellTransitions.isForward(ProductShellNav.Route.Launch, ProductShellNav.Route.About))
        assertFalse(ProductShellTransitions.isForward(ProductShellNav.Route.Editor, ProductShellNav.Route.Launch))
        assertFalse(ProductShellTransitions.isForward(ProductShellNav.Route.About, ProductShellNav.Route.Editor))
    }

    @Test
    fun launchDriftAndFraming_runOnlyUnderFull_resumed_uncovered() {
        assertTrue(launchBackdropRuns(ready = true, MotionPolicy.Full, resumed = true, covered = false))
        assertFalse(launchBackdropRuns(ready = true, MotionPolicy.Reduced, resumed = true, covered = false))
        assertFalse(launchBackdropRuns(ready = true, MotionPolicy.Off, resumed = true, covered = false))
        assertFalse(launchBackdropRuns(ready = true, MotionPolicy.Full, resumed = false, covered = false))
        assertFalse(launchBackdropRuns(ready = true, MotionPolicy.Full, resumed = true, covered = true))
        assertFalse(launchBackdropRuns(ready = false, MotionPolicy.Full, resumed = true, covered = false))
    }
}
