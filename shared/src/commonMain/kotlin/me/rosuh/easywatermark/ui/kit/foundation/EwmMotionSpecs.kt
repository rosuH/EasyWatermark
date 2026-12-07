package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import me.rosuh.easywatermark.ui.theme.motionDurationMs

// Guide 05, encoded once. Every timed transition in the kit comes from here: durations are
// tokens passed through motionDurationMs (Reduced × 0.4, Off 0); travel (slides, the 0.97 pop)
// only when motionAllowsTravel — under Reduced the same call returns the fade alone. Enter uses
// ease-standard; leaving uses the same duration token with ease-exit, except popped layers,
// which only fade out over dur-fast. No springs, no overshoot.

/** Guide 05 `--ewm-pop`: a layer's entry scale. Not a token; the spec fixes it at 0.97. */
internal const val PopScale = 0.97f

private val motion: EwmMotion get() = EwmMotion.Default

/** A token duration through [policy]: `tween(motionDurationMs(policy, durationMs), easing)`. */
fun <T> ewmTween(
    policy: MotionPolicy,
    durationMs: Int,
    easing: Easing = EwmMotion.Default.easeStandard,
): TweenSpec<T> = tween(durationMillis = motionDurationMs(policy, durationMs), easing = easing)

/** [ewmTween] under the current [LocalMotionPolicy]. [durationMs] is a token: `EwmTheme.motion.durQuick`. */
@Composable
@ReadOnlyComposable
fun <T> ewmTween(durationMs: Int, easing: Easing = EwmTheme.motion.easeStandard): TweenSpec<T> =
    ewmTween(LocalMotionPolicy.current, durationMs, easing)

/** A duration scale that leaves the specs as they are: the policy already scaled them. */
private object EwmPolicyTimed : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/**
 * Runs this transition to [target] with the specs its animations carry, timed by [MotionPolicy]
 * alone when the platform would make it instant. The specs already went through the policy
 * (Reduced: fade only, × 0.4; Off: 0 ms), but Compose Multiplatform 1.12 on iOS also sets the
 * composition's `MotionDurationScale` to 0 while Reduce Motion is on, which ended every transition
 * on its first frame: the Reduced fade of the Sheet and Dialog never showed (ADR-0044-D2). A
 * positive platform scale (Android's animator scale) still applies.
 */
suspend fun <S> SeekableTransitionState<S>.ewmAnimateTo(target: S) {
    val platform = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    if (platform > 0f) animateTo(target) else withContext(EwmPolicyTimed) { animateTo(target) }
}

/**
 * Moves this animatable along a path that counts as travel (reset view, filmstrip scroll):
 * animates over [durationMs] with [easing] under Full, jumps to [target] under Reduced and Off.
 */
suspend fun <T, V : AnimationVector> Animatable<T, V>.ewmAnimateTravelTo(
    target: T,
    policy: MotionPolicy,
    durationMs: Int,
    easing: Easing = EwmMotion.Default.easeStandard,
) {
    if (motionAllowsTravel(policy)) animateTo(target, ewmTween(policy, durationMs, easing)) else snapTo(target)
}

/**
 * Scrolls a lazy list so [index] lands at [scrollOffset] (as [LazyListState.scrollToItem] takes it)
 * along a path that counts as travel (the filmstrip to the current photo, guide 05 / ADR-0044-D7):
 * a [durationMs] tween with [easing] under Full, never the default spring; a jump under Reduced and
 * Off. An item out of view is reached on an estimate from the visible items' pitch, then placed
 * exactly.
 */
suspend fun LazyListState.ewmScrollToItem(
    index: Int,
    scrollOffset: Int,
    policy: MotionPolicy,
    durationMs: Int = EwmMotion.Default.durView,
    easing: Easing = EwmMotion.Default.easeStandard,
) {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull { it.index == firstVisibleItemIndex }
    if (!motionAllowsTravel(policy) || first == null) {
        scrollToItem(index, scrollOffset)
        return
    }
    // Where items sit when the list's first visible item is scrolled to its start.
    val base = first.offset + firstVisibleItemScrollOffset
    val seen = info.visibleItemsInfo.firstOrNull { it.index == index }
    val delta = if (seen != null) {
        seen.offset - (base - scrollOffset)
    } else {
        val items = info.visibleItemsInfo
        val pitch = if (items.size > 1) {
            (items.last().offset - items.first().offset) / (items.last().index - items.first().index).coerceAtLeast(1)
        } else {
            first.size
        }
        (index - firstVisibleItemIndex) * pitch - firstVisibleItemScrollOffset + scrollOffset
    }
    if (delta != 0) animateScrollBy(delta.toFloat(), ewmTween(policy, durationMs, easing))
    // Lands exactly (a no-op when the tween already did; corrects an estimate).
    scrollToItem(index, scrollOffset)
}

// region Fades (Hint, inspector group content, filmstrip, export check, empty state)

/** Fade in over [durationMs] (default `dur-quick`). */
@Composable
@ReadOnlyComposable
fun ewmFadeIn(durationMs: Int = EwmTheme.motion.durQuick): EnterTransition =
    fadeIn(ewmTween(durationMs, motion.easeStandard))

/** Fade out in place over [durationMs] (default `dur-fast`) with `ease-exit`. */
@Composable
@ReadOnlyComposable
fun ewmFadeOut(durationMs: Int = EwmTheme.motion.durFast): ExitTransition =
    fadeOut(ewmTween(durationMs, motion.easeExit))

// endregion

// region Popped layers: Tooltip, Popover, Menu, the short-window floating panel; Toast

/**
 * Tooltip, Popover, Menu, the short-window floating panel: fade in and grow from 0.97 about
 * [transformOrigin] (the anchor side, see [EwmPopupPositionProvider.transformOrigin]) over
 * `dur-quick`. Reduced: the fade alone.
 */
@Composable
@ReadOnlyComposable
fun ewmPopEnter(transformOrigin: TransformOrigin = TransformOrigin.Center): EnterTransition {
    val policy = LocalMotionPolicy.current
    val fade = fadeIn(ewmTween(policy, motion.durQuick, motion.easeStandard))
    return if (motionAllowsTravel(policy)) {
        fade + scaleIn(ewmTween(policy, motion.durQuick, motion.easeStandard), PopScale, transformOrigin)
    } else {
        fade
    }
}

/** Every popped layer leaves the same way: fade out in place, `dur-fast`, `ease-exit`. No scale, no travel. */
@Composable
@ReadOnlyComposable
fun ewmPopExit(): ExitTransition = fadeOut(ewmTween(motion.durFast, motion.easeExit))

/** Toast: fade in rising `space-8` over `dur-quick`; leaves with [ewmPopExit]. Reduced: the fade alone. */
@Composable
@ReadOnlyComposable
fun ewmToastEnter(): EnterTransition = fadeIn(ewmTween(motion.durQuick, motion.easeStandard)) +
    ewmRise(EwmTheme.space.space8, motion.durQuick)

// endregion

// region Dialog and Sheet (and their scrim)

/** Dialog panel: fade in and grow from 0.97 about the centre, `dur-quick`. */
@Composable
@ReadOnlyComposable
fun ewmDialogEnter(): EnterTransition = ewmPopEnter(TransformOrigin.Center)

/** Dialog panel: the way it came, `dur-quick` with `ease-exit`, shrinking back to 0.97. */
@Composable
@ReadOnlyComposable
fun ewmDialogExit(): ExitTransition {
    val policy = LocalMotionPolicy.current
    val fade = fadeOut(ewmTween(policy, motion.durQuick, motion.easeExit))
    return if (motionAllowsTravel(policy)) {
        fade + scaleOut(ewmTween(policy, motion.durQuick, motion.easeExit), PopScale)
    } else {
        fade
    }
}

/** Sheet: slides up from the bottom edge, `dur-sheet`. Reduced: fades in over the same duration. */
@Composable
@ReadOnlyComposable
fun ewmSheetEnter(): EnterTransition {
    val policy = LocalMotionPolicy.current
    return if (motionAllowsTravel(policy)) {
        slideInVertically(ewmTween(policy, motion.durSheet, motion.easeStandard)) { it }
    } else {
        fadeIn(ewmTween(policy, motion.durSheet, motion.easeStandard))
    }
}

/** Sheet: slides back down, `dur-sheet`, `ease-exit`. Reduced: fades out over the same duration. */
@Composable
@ReadOnlyComposable
fun ewmSheetExit(): ExitTransition {
    val policy = LocalMotionPolicy.current
    return if (motionAllowsTravel(policy)) {
        slideOutVertically(ewmTween(policy, motion.durSheet, motion.easeExit)) { it }
    } else {
        fadeOut(ewmTween(policy, motion.durSheet, motion.easeExit))
    }
}

/** The scrim under a Sheet or Dialog fades with its layer: pass the layer's token (`durSheet` / `durQuick`). */
@Composable
@ReadOnlyComposable
fun ewmScrimEnter(durationMs: Int): EnterTransition = fadeIn(ewmTween(durationMs, motion.easeStandard))

@Composable
@ReadOnlyComposable
fun ewmScrimExit(durationMs: Int): ExitTransition = fadeOut(ewmTween(durationMs, motion.easeExit))

// endregion

// region Content swaps in one place (AnimatedContent): tool panels, inspector drill-in, pages

/**
 * Phone tool panel switch: the new panel fades in rising `space-4` over `dur-panel`, the old one
 * fades out in place over `dur-fast`; size is not clipped. Compute it in composition and return it
 * from `AnimatedContent(transitionSpec = { switch })`, which is not a composable scope.
 */
@Composable
@ReadOnlyComposable
fun ewmPanelSwitch(): ContentTransform = ContentTransform(
    targetContentEnter = fadeIn(ewmTween(motion.durPanel, motion.easeStandard)) + ewmRise(EwmTheme.space.space4, motion.durPanel),
    initialContentExit = fadeOut(ewmTween(motion.durFast, motion.easeExit)),
    sizeTransform = ewmSizeTransform(clip = false, durationMs = motion.durPanel),
)

/**
 * Inspector drill-in ([forward]: the new page comes in `space-16` from the end) and back (the
 * groups come in `space-16` from the start), fading in over `dur-panel`. Only the incoming layer
 * moves; the leaving one gives way at once: it disappears on the first frame (an
 * `ExitTransition.None` would keep it fully drawn under the incoming one until the swap ends).
 */
@Composable
@ReadOnlyComposable
fun ewmDrillTransform(forward: Boolean): ContentTransform = ContentTransform(
    targetContentEnter = fadeIn(ewmTween(motion.durPanel, motion.easeStandard)) +
        ewmSlideIn(EwmTheme.space.space16, fromEnd = forward, durationMs = motion.durPanel),
    initialContentExit = fadeOut(snap()),
    sizeTransform = ewmSizeTransform(clip = true, durationMs = motion.durPanel),
)

/**
 * Page transition ([forward]: Launch → editor, → About, → Licenses, → gallery; back reverses):
 * the incoming page fades in moving `space-48` in from the end side (`ease-standard`), the leaving
 * page fades out moving `space-48` towards the start (`ease-exit`), both `dur-view`; back mirrors
 * both. Reduced: fades only.
 */
@Composable
@ReadOnlyComposable
fun ewmPageTransform(forward: Boolean): ContentTransform {
    val distance = EwmTheme.space.space48
    return ContentTransform(
        targetContentEnter = fadeIn(ewmTween(motion.durView, motion.easeStandard)) +
            ewmSlideIn(distance, fromEnd = forward, durationMs = motion.durView),
        initialContentExit = fadeOut(ewmTween(motion.durView, motion.easeExit)) +
            ewmSlideOut(distance, toEnd = !forward, durationMs = motion.durView),
        sizeTransform = ewmSizeTransform(clip = true, durationMs = motion.durView),
    )
}

// endregion

/**
 * The container's size change in a content swap. Compose's default is a spring, which guide 05
 * rules out and which ignores the policy: here a token tween under Full, a jump otherwise.
 */
@Composable
@ReadOnlyComposable
private fun ewmSizeTransform(clip: Boolean, durationMs: Int): SizeTransform {
    val policy = LocalMotionPolicy.current
    val spec: FiniteAnimationSpec<IntSize> =
        if (motionAllowsTravel(policy)) ewmTween(policy, durationMs, motion.easeStandard) else snap()
    return SizeTransform(clip) { _, _ -> spec }
}

/** Rise into place from [distance] below, or nothing when travel is off. */
@Composable
@ReadOnlyComposable
private fun ewmRise(distance: Dp, durationMs: Int): EnterTransition {
    val policy = LocalMotionPolicy.current
    if (!motionAllowsTravel(policy)) return EnterTransition.None
    val px = with(LocalDensity.current) { distance.roundToPx() }
    return slideInVertically(ewmTween(policy, durationMs, motion.easeStandard)) { px }
}

/** Enter from [distance] on the end side ([fromEnd]) or the start side, or nothing when travel is off. */
@Composable
@ReadOnlyComposable
private fun ewmSlideIn(distance: Dp, fromEnd: Boolean, durationMs: Int): EnterTransition {
    val policy = LocalMotionPolicy.current
    if (!motionAllowsTravel(policy)) return EnterTransition.None
    val offset = sideOffsetPx(distance, fromEnd)
    return slideInHorizontally(ewmTween(policy, durationMs, motion.easeStandard)) { offset }
}

/** Leave towards [distance] on the end side ([toEnd]) or the start side, or nothing when travel is off. */
@Composable
@ReadOnlyComposable
private fun ewmSlideOut(distance: Dp, toEnd: Boolean, durationMs: Int): ExitTransition {
    val policy = LocalMotionPolicy.current
    if (!motionAllowsTravel(policy)) return ExitTransition.None
    val offset = sideOffsetPx(distance, toEnd)
    return slideOutHorizontally(ewmTween(policy, durationMs, motion.easeExit)) { offset }
}

/** Slide offsets are absolute x: the end side is +x in LTR and -x in RTL. */
@Composable
@ReadOnlyComposable
private fun sideOffsetPx(distance: Dp, endSide: Boolean): Int {
    val px = with(LocalDensity.current) { distance.roundToPx() }
    val endIsRight = LocalLayoutDirection.current == LayoutDirection.Ltr
    return if (endSide == endIsRight) px else -px
}
