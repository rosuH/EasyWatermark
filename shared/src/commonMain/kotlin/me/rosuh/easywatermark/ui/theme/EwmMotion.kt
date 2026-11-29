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

    // region Compat — pre-v21 names, delete together with ThemeCompat.kt.
    // Mapped names follow guide 12 ("动效" row); names without a v21 token keep their old value
    // in [EwmMotionTokens] so their call sites behave as before.

    @Deprecated("Not a v21 token; kept for BrandLogo", ReplaceWith("EwmMotionTokens.logoSweepMs"))
    val logoSweepMs: Int get() = EwmMotionTokens.logoSweepMs

    @Deprecated("Not mapped: keeps the About slide at 340 ms", ReplaceWith("EwmMotionTokens.shellMediumMs"))
    val shellMediumMs: Int get() = EwmMotionTokens.shellMediumMs

    @Deprecated("v21: durView", ReplaceWith("durView"))
    val shellShortMs: Int get() = durView

    @Deprecated("Not a v21 token (the 0.97 pop scale)", ReplaceWith("EwmMotionTokens.contentEnterScale"))
    val contentEnterScale: Float get() = EwmMotionTokens.contentEnterScale

    @Deprecated("v21: the progress bar fills over durQuick, linear", ReplaceWith("durQuick"))
    val exportWipeMs: Int get() = durQuick

    @Deprecated("v21: durQuick", ReplaceWith("durQuick"))
    val exportCheckAppearMs: Int get() = durQuick

    @Deprecated("v21: durPanel", ReplaceWith("durPanel"))
    val contentSizeMs: Int get() = durPanel

    @Deprecated("v21 drops the panel slide (panels rise 4 over durPanel)", ReplaceWith("durPanel"))
    val optionPanelSlideMs: Int get() = durPanel

    @Deprecated("v21: durPanel", ReplaceWith("durPanel"))
    val optionPanelFadeMs: Int get() = durPanel

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.dialogHostEnterDelayMs"))
    val dialogHostEnterDelayMs: Int get() = EwmMotionTokens.dialogHostEnterDelayMs

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.dialogHostExitMs"))
    val dialogHostExitMs: Int get() = EwmMotionTokens.dialogHostExitMs

    @Deprecated("v21: durQuick", ReplaceWith("durQuick"))
    val gallerySelectMs: Int get() = durQuick

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.gallerySelectScale"))
    val gallerySelectScale: Float get() = EwmMotionTokens.gallerySelectScale

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.previewCrossfadeMinMs"))
    val previewCrossfadeMinMs: Int get() = EwmMotionTokens.previewCrossfadeMinMs

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.previewCrossfadeMaxMs"))
    val previewCrossfadeMaxMs: Int get() = EwmMotionTokens.previewCrossfadeMaxMs

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.firstPreviewRevealMs"))
    val firstPreviewRevealMs: Int get() = EwmMotionTokens.firstPreviewRevealMs

    @Deprecated("Not a v21 token", ReplaceWith("EwmMotionTokens.textCaretBlinkMs"))
    val textCaretBlinkMs: Int get() = EwmMotionTokens.textCaretBlinkMs

    @Deprecated("Content editor theme only (ADR-0027)", ReplaceWith("EwmMotionTokens.contentThemeTransitionMs"))
    val contentThemeTransitionMs: Int get() = EwmMotionTokens.contentThemeTransitionMs

    // endregion
}
