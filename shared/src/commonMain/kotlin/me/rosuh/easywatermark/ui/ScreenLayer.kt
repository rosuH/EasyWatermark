package me.rosuh.easywatermark.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmColors
import me.rosuh.easywatermark.ui.theme.LocalEwmShadow
import me.rosuh.easywatermark.ui.theme.LocalEwmSystemIsDark
import me.rosuh.easywatermark.ui.theme.LocalEwmWallpaperSeed
import me.rosuh.easywatermark.ui.theme.LocalSystemChromeController
import me.rosuh.easywatermark.ui.theme.ewmShadowsFor
import me.rosuh.easywatermark.ui.theme.resolveEwmColors
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionDurationMs

/**
 * Whether a modal layer that brings its own `EwmScreenTheme` (a confirmation outside its screen's
 * subtree, the iOS faster-preview explanation) should be composed: while [visible], and for the
 * layer's exit afterwards ([exitMs] under the motion policy, default the Dialog's `dur-quick`).
 *
 * The layer cannot simply stay composed: every `EwmScreenTheme` reports its chrome to the root
 * controller and the screen entered last wins, so an idle dark layer would pin dark system bars
 * over a light screen. Removing it together with [visible] would cut the exit the layer plays.
 */
@Composable
fun rememberEwmLayerComposed(visible: Boolean, exitMs: Int = EwmTheme.motion.durQuick): Boolean {
    val exit = motionDurationMs(currentMotionPolicy(), exitMs)
    val transition = updateTransition(visible, label = "EwmLayerComposed")
    // A timer only: nothing reads the value; the transition stays on `true` until it has run out.
    transition.animateFloat({ tween(exit) }, label = "EwmLayerExit") { if (it) 1f else 0f }
    return visible || transition.currentState || transition.isRunning
}

/**
 * Gives [content] the colour set of the screen on top, as the root chrome controller knows it,
 * without reporting a screen itself: for window-level layers drawn above whichever screen is
 * showing, such as the toast host (the top screen's set: dark over every product screen today).
 * Outside a root `AppTheme` with a controller, the dark set.
 */
@Composable
fun EwmTopScreenColors(content: @Composable () -> Unit) {
    val dark = LocalSystemChromeController.current?.top?.isDark ?: true
    val colors = resolveEwmColors(
        if (dark) EwmColorMode.Dark else EwmColorMode.FollowSystem,
        LocalEwmSystemIsDark.current,
        LocalEwmWallpaperSeed.current,
    )
    CompositionLocalProvider(
        LocalEwmColors provides colors,
        LocalEwmShadow provides ewmShadowsFor(colors),
        content = content,
    )
}
