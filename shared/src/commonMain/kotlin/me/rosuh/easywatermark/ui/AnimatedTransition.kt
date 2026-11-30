package me.rosuh.easywatermark.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.kit.foundation.EwmPageMotion
import me.rosuh.easywatermark.ui.kit.foundation.ewmPagePlacement
import me.rosuh.easywatermark.ui.theme.EwmMotionTokens
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.motionDurationMs

class AnimatedTransitionDialogHelper(
    private val coroutineScope: CoroutineScope,
    private val onDismissFlow: MutableSharedFlow<Any>,
) {
    /**
     * Leaves with the page transition, then dismisses: back (towards the end side) by default;
     * [forward] (towards the start side) when the page hands over to the next one (the gallery's
     * choice opening the editor).
     */
    fun triggerDismiss(forward: Boolean = false) {
        coroutineScope.launch {
            onDismissFlow.emit(forward)
        }
    }
}

/**
 * A page hosted in its own window (the Android in-app gallery). It arrives and leaves by the one
 * page transition ([EwmPageMotion], ADR-0044-D1): in from the end side, out towards it on back or
 * towards the start side when it hands over going forward, `dur-view`; [onDismissRequest] runs
 * once the leaving has played. The page under the window does not move: it is another window.
 */
@Composable
fun AnimatedTransitionHost(
    onDismissRequest: () -> Unit,
    contentAlignment: Alignment = Alignment.Center,
    backHandler: @Composable (onBack: () -> Unit) -> Unit = {},
    content: @Composable (AnimatedTransitionDialogHelper) -> Unit,
) {
    val placement = ewmPagePlacement()
    // Not ruled by the design system (ADR-0044 Consequences): the host's short wait before the
    // page enters stays as shipped.
    @Suppress("DEPRECATION")
    val enterDelayMs = motionDurationMs(placement.policy, EwmMotionTokens.dialogHostEnterDelayMs)
    val exitMs = motionDurationMs(placement.policy, EwmTheme.motion.durView)

    val shown = remember { MutableTransitionState(false) }
    var leavesForward by remember { mutableStateOf(false) }
    val onDismissSharedFlow: MutableSharedFlow<Any> = remember { MutableSharedFlow() }
    val coroutineScope: CoroutineScope = rememberCoroutineScope()
    suspend fun leave(forward: Boolean) {
        leavesForward = forward
        shown.targetState = false
        delay(exitMs.toLong().coerceAtLeast(0L))
        onDismissRequest()
    }
    LaunchedEffect(enterDelayMs) {
        launch {
            delay(enterDelayMs.toLong())
            shown.targetState = true
        }
        launch {
            onDismissSharedFlow.asSharedFlow().collectLatest { leave(it == true) }
        }
    }
    val scope = rememberCoroutineScope()
    val dismissWithAnimation: () -> Unit = {
        scope.launch { leave(forward = false) }
    }
    backHandler(dismissWithAnimation)
    val transition = rememberTransition(shown, label = "AnimatedTransitionHost")
    val position = transition.animateFloat(
        transitionSpec = { placement.spec(arriving = targetState) },
        label = "pagePosition",
    ) { visible ->
        // Before it arrives it waits on the end side (a page going forward), which is also where it
        // goes back to; handing over forward it leaves towards the start side.
        if (visible) EwmPageMotion.InPlace else EwmPageMotion.leavesTo(leavesForward)
    }
    val present = transition.currentState || transition.targetState
    Box(contentAlignment = contentAlignment, modifier = Modifier.fillMaxSize()) {
        if (present) {
            Box(
                Modifier.graphicsLayer {
                    val p = position.value
                    translationX = placement.offsetPx(p)
                    alpha = placement.alpha(p)
                },
            ) {
                content(AnimatedTransitionDialogHelper(coroutineScope, onDismissSharedFlow))
            }
        }
    }
}
