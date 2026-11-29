package me.rosuh.easywatermark.ui.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * I3 — pure MotionPolicy duration / decorative-loop contract.
 */
class MotionPolicyTest {

    @Test
    fun duration_fullKeepsValue() {
        assertEquals(340, motionDurationMs(MotionPolicy.Full, 340))
        assertEquals(0, motionDurationMs(MotionPolicy.Full, 0))
        assertEquals(0, motionDurationMs(MotionPolicy.Full, -10))
    }

    @Test
    fun duration_reducedScales() {
        // 0.4 * 340 = 136
        assertEquals(136, motionDurationMs(MotionPolicy.Reduced, 340))
        assertEquals(100, motionDurationMs(MotionPolicy.Reduced, 250, reducedScale = 0.4f))
        assertEquals(0, motionDurationMs(MotionPolicy.Reduced, 0))
    }

    @Test
    fun duration_offIsZero() {
        assertEquals(0, motionDurationMs(MotionPolicy.Off, 400))
        assertEquals(0, motionDurationMs(MotionPolicy.Off, 2500))
    }

    @Test
    fun decorativeLoop_onlyFull() {
        assertTrue(motionAllowsDecorativeLoop(MotionPolicy.Full))
        assertFalse(motionAllowsDecorativeLoop(MotionPolicy.Reduced))
        assertFalse(motionAllowsDecorativeLoop(MotionPolicy.Off))
    }

    @Test
    fun timedAnimation_notOff() {
        assertTrue(motionAllowsTimedAnimation(MotionPolicy.Full))
        assertTrue(motionAllowsTimedAnimation(MotionPolicy.Reduced))
        assertFalse(motionAllowsTimedAnimation(MotionPolicy.Off))
    }

    @Test
    fun animatorScale_mapping() {
        assertEquals(MotionPolicy.Off, motionPolicyFromAnimatorScale(0f))
        assertEquals(MotionPolicy.Off, motionPolicyFromAnimatorScale(-1f))
        assertEquals(MotionPolicy.Reduced, motionPolicyFromAnimatorScale(0.25f))
        assertEquals(MotionPolicy.Full, motionPolicyFromAnimatorScale(0.5f))
        assertEquals(MotionPolicy.Full, motionPolicyFromAnimatorScale(1f))
    }

    @Test
    fun reduceMotionFlag_andResolve() {
        assertEquals(MotionPolicy.Reduced, motionPolicyFromReduceMotionFlag(true))
        assertEquals(MotionPolicy.Full, motionPolicyFromReduceMotionFlag(false))
        // Stricter wins: Off scale + no flag → Off
        assertEquals(MotionPolicy.Off, resolveMotionPolicy(animatorScale = 0f, prefersReducedMotion = false))
        // Full scale + reduce flag → Reduced
        assertEquals(MotionPolicy.Reduced, resolveMotionPolicy(animatorScale = 1f, prefersReducedMotion = true))
        assertEquals(MotionPolicy.Full, resolveMotionPolicy(animatorScale = 1f, prefersReducedMotion = false))
    }

    @Test
    fun travel_onlyFull() {
        // ADR-0044-D2: Reduced keeps fades only; Off is instant.
        assertTrue(motionAllowsTravel(MotionPolicy.Full))
        assertFalse(motionAllowsTravel(MotionPolicy.Reduced))
        assertFalse(motionAllowsTravel(MotionPolicy.Off))
    }

    @Test
    fun tokenDurations_ascendAndScale() {
        val m = EwmTheme.motion
        assertTrue(m.durFast < m.durQuick)
        assertTrue(m.durQuick < m.durPanel)
        assertTrue(m.durPanel < m.durView)
        assertTrue(m.durView < m.durSheet)
        assertEquals(m.durFrameIn + m.durFrameHold + m.durFrameOut, 5900)
        // Off maps all to 0
        assertEquals(0, motionDurationMs(MotionPolicy.Off, m.durSheet))
        assertEquals(64, motionDurationMs(MotionPolicy.Reduced, m.durQuick))
    }

    @Test
    fun easings_endpointsAndNoOvershoot() {
        val m = EwmTheme.motion
        for (easing in listOf(m.easeStandard, m.easeExit, m.easeLinear)) {
            assertEquals(0f, easing.transform(0f), 1e-3f)
            assertEquals(1f, easing.transform(1f), 1e-3f)
            for (i in 1..19) {
                val y = easing.transform(i / 20f)
                assertTrue(y in 0f..1f, "no overshoot or bounce (guide 05)")
            }
        }
        assertEquals(0.5f, m.easeLinear.transform(0.5f), 1e-6f)
    }

    @Suppress("DEPRECATION")
    @Test
    fun compatMotionNames_followGuide12Mapping() {
        val m = EwmTheme.motion
        assertEquals(m.durPanel, m.optionPanelFadeMs)
        assertEquals(m.durPanel, m.contentSizeMs)
        assertEquals(m.durPanel, m.optionPanelSlideMs)
        assertEquals(m.durView, m.shellShortMs)
        // About's full-width slide keeps its 340 ms until ADR-0044-D1 replaces it.
        assertEquals(340, m.shellMediumMs)
        assertEquals(m.durQuick, m.exportCheckAppearMs)
        assertEquals(m.durQuick, m.exportWipeMs)
        assertEquals(m.durQuick, m.gallerySelectMs)
        assertEquals(EwmMotionTokens.shellShortMs, m.shellShortMs)
        assertEquals(EwmMotionTokens.optionPanelFadeMs, m.optionPanelFadeMs)
        // Names v21 has no token for keep their pre-v21 values.
        assertEquals(2500, m.logoSweepMs)
        assertEquals(450, m.firstPreviewRevealMs)
        assertEquals(900, m.textCaretBlinkMs)
        assertEquals(0.8f, m.gallerySelectScale)
        assertTrue(m.previewCrossfadeMaxMs >= m.previewCrossfadeMinMs)
        assertTrue(m.contentThemeTransitionMs <= m.shellShortMs)
    }

    @Suppress("DEPRECATION")
    @Test
    fun dialogAndColdLaunch_shortFamilyDurations() {
        assertEquals(240, EwmTheme.motion.durView)
        assertEquals(EwmTheme.motion.durView, EwmTheme.motion.shellShortMs)
        assertEquals(0.97f, EwmTheme.motion.contentEnterScale)
        assertEquals(240, motionDurationMs(MotionPolicy.Full, EwmTheme.motion.durView))
        assertEquals(96, motionDurationMs(MotionPolicy.Reduced, EwmTheme.motion.durView))
        assertEquals(0, motionDurationMs(MotionPolicy.Off, EwmTheme.motion.durView))
    }

    @Test
    fun previewCrossfade_productHardCut_alwaysZero() {
        // Product 2026-08-12: multi-image switch is hard-cut (no fade settle).
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Off, 0f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Off, 1f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Full, 0f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Full, 1f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Full, 0.5f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Reduced, 1f))
    }
}
