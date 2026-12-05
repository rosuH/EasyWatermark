package me.rosuh.easywatermark.ui.about

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.ewmTestTagsAsResourceId
import me.rosuh.easywatermark.ui.kit.foundation.EwmPageMotion
import me.rosuh.easywatermark.ui.kit.foundation.ewmPagePlacement

/**
 * Shared About→Open Source overlay. Hosts must keep this composed (not `if (visible)`)
 * so exit can play. It moves by the one page transition ([EwmPageMotion], ADR-0044-D1): in from
 * the end side going forward, out towards it going back; About underneath moves with it
 * ([me.rosuh.easywatermark.ui.ProductShellHost]'s `openSourceOpen`).
 * [topBarStartInset] is the room the window keeps at the bar's start (macOS traffic lights);
 * [topBarTopInset] lowers the bar onto the lights' row.
 */
@Composable
fun OpenSourceOverlayHost(
    visible: Boolean,
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    topBarStartInset: Dp = 0.dp,
    topBarTopInset: Dp = 0.dp,
) {
    val placement = ewmPagePlacement()
    AnimatedVisibility(
        visible = visible,
        // The page position below carries the motion; the visibility only keeps it composed.
        enter = EnterTransition.None,
        exit = ExitTransition.None,
        modifier = modifier
            .fillMaxSize()
            .ewmTestTagsAsResourceId(),
    ) {
        val position = transition.animateFloat(
            transitionSpec = { placement.spec(arriving = targetState == EnterExitState.Visible) },
            label = "openSourcePosition",
        ) { state -> if (state == EnterExitState.Visible) EwmPageMotion.InPlace else EwmPageMotion.Ahead }
        // Gap taps cannot pop About: OpenSourceScreen's page root absorbs hits
        // so they never reach the page underneath, and About's back is disarmed
        // while this overlay is open. A clickable scrim would merge the title
        // into a fullscreen a11y node.
        OpenSourceScreen(
            onBack = { if (visible) onBack() },
            onOpenLink = { if (visible) onOpenLink(it) },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = position.value
                    translationX = placement.offsetPx(p)
                    alpha = placement.alpha(p)
                },
            topBarStartInset = topBarStartInset,
            topBarTopInset = topBarTopInset,
        )
    }
}
