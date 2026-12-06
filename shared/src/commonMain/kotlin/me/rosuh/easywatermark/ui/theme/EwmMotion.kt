package me.rosuh.easywatermark.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Immutable

/**
 * `duration` and `easing` tokens of design system v21 (guide 05), in full-motion milliseconds.
 * Durations go through [motionDurationMs] at the call site; travel (slides, scales) goes through
 * [motionAllowsTravel]. The `delay-*` tokens and `dur-toast` are waits, not animations: no
 * [MotionPolicy] shortens them. There is no spring and no overshoot curve.
 */
@Immutable
class EwmMotion(
    val durFast: Int = 100,
    val durQuick: Int = 160,
    val durPanel: Int = 200,
    val durView: Int = 240,
    val durSheet: Int = 280,
    val durSpin: Int = 800,
    val delayTooltip: Int = 500,
    val durToast: Int = 4000,
    val delayLoading: Int = 400,
    val delayLongPress: Int = 500,
    val durDriftNear: Int = 36000,
    val durDriftFar: Int = 40000,
    val durFrameIn: Int = 800,
    val durFrameHold: Int = 4200,
    val durFrameOut: Int = 900,
    val easeStandard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
    val easeExit: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f),
    val easeLinear: Easing = LinearEasing,
) {
    companion object {
        val Default = EwmMotion()
    }
}
