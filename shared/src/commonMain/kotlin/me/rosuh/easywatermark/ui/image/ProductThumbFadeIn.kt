package me.rosuh.easywatermark.ui.image

import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.motionDurationMs

// A product thumb fades in over whatever its well shows while it loads (`dur-quick`,
// `ease-standard`, through MotionPolicy: Reduced × 0.4, Off a hard cut). Only a real load fades:
// a memory-cache hit (Lazy recycle, scrolling back, a recomposition, a filmstrip switch) is drawn
// at once, because Coil resolves it before the first frame (deferred dispatch), either as the
// Success itself or as the cached placeholder of the Loading before it. Coil's own crossfade is not
// used: its CrossfadePainter times itself on a wall clock, linearly, outside the frame clock and the
// motion policy. Opacity is a draw-time layer, so size and layout never change.

/** What a thumb's Coil state means for its opacity. */
enum class ProductThumbLoadEvent {
    /** No request yet: nothing is drawn. */
    Empty,

    /** Loading with nothing to show: the well shows through. */
    LoadingBlank,

    /** Loading that already draws the memory-cached pixels (the placeholder key). */
    LoadingFromCache,

    /** Pixels that were read and decoded for this request. */
    Loaded,

    /** Pixels straight from the memory cache. */
    LoadedFromMemoryCache,

    /** Error: nothing is drawn (the retry policy may start another load). */
    Failed,
}

enum class ProductThumbFadeStep {
    /** Leave the opacity as it is. */
    Keep,

    /** Opacity 0 at once (nothing is drawn yet, so this is unseen). */
    Hide,

    /** Opacity 1 at once. */
    Show,

    /** Animate 0 → 1. */
    FadeIn,
}

/** The pure part of the thumb fade, kept apart so it is testable without a real load. */
object ProductThumbFadePolicy {

    /**
     * The step for [event]. [blankShown]: the last Loading of this thumb had nothing to draw, so
     * the well was showing. [fadeMs]: the fade's duration after the motion policy (0 under Off).
     * A thumb fades only when a [ProductThumbLoadEvent.Loaded] follows a blank Loading and the
     * policy leaves time for it; anything already visible, or from the memory cache, shows at once.
     */
    fun step(event: ProductThumbLoadEvent, blankShown: Boolean, fadeMs: Int): ProductThumbFadeStep = when (event) {
        ProductThumbLoadEvent.Empty -> ProductThumbFadeStep.Keep
        ProductThumbLoadEvent.LoadingBlank -> ProductThumbFadeStep.Hide
        ProductThumbLoadEvent.LoadingFromCache,
        ProductThumbLoadEvent.LoadedFromMemoryCache,
        ProductThumbLoadEvent.Failed,
        -> ProductThumbFadeStep.Show
        ProductThumbLoadEvent.Loaded ->
            if (blankShown && fadeMs > 0) ProductThumbFadeStep.FadeIn else ProductThumbFadeStep.Show
    }

    /** The fade's duration under [policy]: `dur-quick` through [motionDurationMs]. */
    fun durationMs(policy: MotionPolicy): Int =
        motionDurationMs(policy, EwmMotion.Default.durQuick)

    fun event(state: AsyncImagePainter.State): ProductThumbLoadEvent = when (state) {
        is AsyncImagePainter.State.Empty -> ProductThumbLoadEvent.Empty
        is AsyncImagePainter.State.Loading ->
            if (state.painter == null) ProductThumbLoadEvent.LoadingBlank else ProductThumbLoadEvent.LoadingFromCache
        is AsyncImagePainter.State.Success ->
            if (state.result.dataSource == DataSource.MEMORY_CACHE) {
                ProductThumbLoadEvent.LoadedFromMemoryCache
            } else {
                ProductThumbLoadEvent.Loaded
            }
        is AsyncImagePainter.State.Error -> ProductThumbLoadEvent.Failed
    }
}

/**
 * The opacity of one product thumb, fed by its Coil states through [onState]. Read [alpha] at draw
 * time only ([Modifier.productThumbFade], [rememberProductThumbFadePainter]) so a fade redraws
 * without recomposing. Snaps are written synchronously, so a memory-cache hit resolved before the
 * first frame is drawn opaque on it.
 */
@Stable
class ProductThumbFade internal constructor(private val scope: CoroutineScope) {
    /** Kept current by [rememberProductThumbFade]; read when a state arrives. */
    internal var policy: MotionPolicy = MotionPolicy.Full

    var alpha: Float by mutableFloatStateOf(1f)
        private set

    private var blankShown = false
    private var job: Job? = null

    fun onState(state: AsyncImagePainter.State) {
        val policyNow = policy
        val fadeMs = ProductThumbFadePolicy.durationMs(policyNow)
        when (ProductThumbFadePolicy.step(ProductThumbFadePolicy.event(state), blankShown, fadeMs)) {
            ProductThumbFadeStep.Keep -> Unit
            ProductThumbFadeStep.Hide -> {
                job?.cancel()
                alpha = 0f
                blankShown = true
            }
            ProductThumbFadeStep.Show -> {
                job?.cancel()
                alpha = 1f
                blankShown = false
            }
            ProductThumbFadeStep.FadeIn -> {
                job?.cancel()
                blankShown = false
                alpha = 0f
                val spec = ewmTween<Float>(policyNow, EwmMotion.Default.durQuick, EwmMotion.Default.easeStandard)
                // A later state cancels this and sets its own opacity.
                job = scope.launch {
                    animate(0f, 1f, animationSpec = spec) { value, _ -> alpha = value }
                    alpha = 1f
                }
            }
        }
    }
}

/** A [ProductThumbFade] under the current [LocalMotionPolicy]. */
@Composable
fun rememberProductThumbFade(): ProductThumbFade {
    val scope = rememberCoroutineScope()
    val policy = LocalMotionPolicy.current
    return remember(scope) { ProductThumbFade(scope) }.apply { this.policy = policy }
}

/** Draws this node's content at [fade]'s opacity. Append it last so a caller's ground stays opaque. */
fun Modifier.productThumbFade(fade: ProductThumbFade): Modifier = graphicsLayer { alpha = fade.alpha }

/** [painter] drawn at [fade]'s opacity, for surfaces that take a [Painter] (sticker tiles). */
@Composable
fun rememberProductThumbFadePainter(painter: Painter, fade: ProductThumbFade): Painter =
    remember(painter, fade) { ProductThumbFadePainter(painter, fade) }

private class ProductThumbFadePainter(
    private val inner: Painter,
    private val fade: ProductThumbFade,
) : Painter() {
    private var outerAlpha = DefaultAlpha
    private var colorFilter: ColorFilter? = null

    override val intrinsicSize: Size get() = inner.intrinsicSize

    override fun applyAlpha(alpha: Float): Boolean {
        outerAlpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        with(inner) { draw(size, outerAlpha * fade.alpha, colorFilter) }
    }
}
