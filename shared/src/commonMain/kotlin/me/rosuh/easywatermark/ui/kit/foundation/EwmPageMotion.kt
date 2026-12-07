package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel

/**
 * The one page transition (guide 05 "页面之间", ADR-0044-D1) as positions, so every page moves by
 * the same rule whether it is swapped (Launch ↔ editor) or stays composed under a page drawn over
 * it (About over Launch or the editor, licences over About, the Android in-app gallery).
 * [ewmPageTransform] is the same rule as an `AnimatedContent` transform, for content that is simply
 * swapped.
 *
 * A page's position is a float: [InPlace] (0) is on screen; [Ahead] (+1) is one step towards the
 * end side and transparent; [Behind] (−1) one step towards the start side and transparent. A step
 * is `space-48`. Going forward the arriving page goes [Ahead] → 0 and the leaving page 0 →
 * [Behind]; going back mirrors both. Arriving uses `ease-standard`, leaving `ease-exit`, both
 * `dur-view`. Reduced: the same fades, no travel; Off: instant (both through the policy).
 */
object EwmPageMotion {
    const val InPlace: Float = 0f
    const val Ahead: Float = 1f
    const val Behind: Float = -1f

    /** Where a page waits before it arrives: from the end side going forward, the start side going back. */
    fun arrivesFrom(forward: Boolean): Float = if (forward) Ahead else Behind

    /** Where a page goes when it leaves: towards the start side going forward, the end side going back. */
    fun leavesTo(forward: Boolean): Float = if (forward) Behind else Ahead

    /** The animation of a page's position: [arriving] towards [InPlace], or leaving it. */
    fun spec(policy: MotionPolicy, arriving: Boolean): FiniteAnimationSpec<Float> {
        val motion = EwmMotion.Default
        return ewmTween(policy, motion.durView, if (arriving) motion.easeStandard else motion.easeExit)
    }

    /** Opacity at [position]: 1 in place, 0 a full step away. */
    fun alpha(position: Float): Float = (1f - abs(position)).coerceIn(0f, 1f)

    /**
     * Horizontal offset in whole pixels at [position] (whole pixels, so two opaque grounds that meet
     * at a page edge never blend in an antialiased column). Zero unless the policy allows travel.
     */
    fun offsetPx(position: Float, stepPx: Float, layoutDirection: LayoutDirection, policy: MotionPolicy): Float {
        if (!motionAllowsTravel(policy)) return 0f
        val endSign = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
        return (position * stepPx * endSign).roundToInt().toFloat()
    }
}

/**
 * What a composable needs to draw a page at a position: the step in pixels, the layout direction
 * and the policy, read once in composition so a `graphicsLayer` block can place the page per frame
 * without reading composition locals.
 */
class EwmPagePlacement internal constructor(
    private val stepPx: Float,
    private val layoutDirection: LayoutDirection,
    val policy: MotionPolicy,
) {
    /** [EwmPageMotion.offsetPx] for this placement. */
    fun offsetPx(position: Float): Float = EwmPageMotion.offsetPx(position, stepPx, layoutDirection, policy)

    /** [EwmPageMotion.alpha]. */
    fun alpha(position: Float): Float = EwmPageMotion.alpha(position)

    /** [EwmPageMotion.spec] under this placement's policy. */
    fun spec(arriving: Boolean): FiniteAnimationSpec<Float> = EwmPageMotion.spec(policy, arriving)
}

/** The current [EwmPagePlacement]: `space-48`, the layout direction, the motion policy. */
@Composable
@ReadOnlyComposable
fun ewmPagePlacement(): EwmPagePlacement = EwmPagePlacement(
    stepPx = with(LocalDensity.current) { EwmTheme.space.space48.toPx() },
    layoutDirection = LocalLayoutDirection.current,
    policy = LocalMotionPolicy.current,
)
