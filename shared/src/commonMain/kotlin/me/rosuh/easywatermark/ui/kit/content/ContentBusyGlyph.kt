package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsDecorativeLoop

/**
 * The turning `busy` glyph (`.ewm-spinner`, guide 05 "加载"): one turn per `dur-spin`, linear. A loop,
 * so it plays only under Full motion; Reduced and Off show the resting frame (still visible: the
 * spinner is a state). Decorative: the owning control states busy in its own semantics.
 *
 * Content group private: the foundation has no spinner yet (reported); move it there when it does.
 */
@Composable
internal fun ContentBusyGlyph(size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val turning = motionAllowsDecorativeLoop(LocalMotionPolicy.current)
    // Read in the layer block, so the turn redraws without recomposing.
    val angle: State<Float> = if (turning) {
        rememberInfiniteTransition(label = "ewm-busy").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                tween(EwmTheme.motion.durSpin, easing = EwmTheme.motion.easeLinear),
                RepeatMode.Restart,
            ),
            label = "ewm-busy-angle",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    EwmIcon(
        EwmIcons.Busy,
        size = size,
        contentDescription = null,
        modifier = modifier.graphicsLayer { rotationZ = angle.value },
        tint = tint,
    )
}

/**
 * Guide 05 `delay-loading`: true once [active] has held for 400 ms, so work that finishes sooner never
 * shows a spinner. A wait, not an animation: no motion policy shortens it.
 */
@Composable
internal fun rememberAfterLoadingDelay(active: Boolean): Boolean {
    var shown by remember { mutableStateOf(false) }
    val wait = EwmTheme.motion.delayLoading
    LaunchedEffect(active) {
        if (active) {
            delay(wait.toLong())
            shown = true
        } else {
            shown = false
        }
    }
    return active && shown
}
