package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * False on a container's first composition, true once it has settled. Content that enters after
 * that is a switch (a new mode, a new bar) and plays its entry; content that is simply there when
 * the container appears does not (guide 05: "only a switch animates, a re-render does not").
 */
@Composable
internal fun rememberEwmSettled(): Boolean {
    var settled by remember { mutableStateOf(false) }
    SideEffect { settled = true }
    return settled
}

/**
 * Plays [enter] when this content enters composition while [animate] is true; never on
 * recomposition. Leaving is immediate (the caller removes it): the level that is left gives way
 * at once.
 */
@Composable
internal fun EwmEnterOnSwitch(
    enter: EnterTransition,
    animate: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val visible = remember { MutableTransitionState(!animate) }
    visible.targetState = true
    AnimatedVisibility(visible, modifier, enter = enter, exit = ExitTransition.None, label = "EwmEnterOnSwitch") { content() }
}
