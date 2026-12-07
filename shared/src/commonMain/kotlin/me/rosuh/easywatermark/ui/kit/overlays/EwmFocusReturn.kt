package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One kit control that a modal layer can give focus back to (Sheet page "关闭后焦点回到「导出」").
 * [requester] is null once the control has left the composition, so a layer that outlives its opener
 * never holds the removed control.
 */
internal class EwmFocusReturnTarget(requester: FocusRequester) {
    var requester: FocusRequester? = requester
        private set

    internal fun detach() {
        requester = null
    }
}

/**
 * The kit control whose activation is being handled right now. Compose has no public way to read the
 * focused node from outside its ancestors, and not every activation moves focus to the control (a
 * tap, an accessibility click), so the kit's `EwmButton` offers itself as it runs (a mouse click, a
 * tap, Enter or Space alike). A modal layer that opens in response to that same activation takes it
 * ([take]); otherwise it is dropped a couple of frames later, so a layer opened afterwards by
 * something else (a keyboard shortcut, a menu) never gives focus to a control clicked earlier.
 */
internal object EwmFocusReturn {
    private var pending: EwmFocusReturnTarget? = null

    /** The control that caused the opening now under way, if any; it is no longer offered after this. */
    fun take(): EwmFocusReturnTarget? = pending.also { pending = null }

    internal fun offer(target: EwmFocusReturnTarget, scope: CoroutineScope) {
        pending = target
        // The opening it causes composes in the next frame (a layer inside a subcomposition, during
        // that frame's layout): drop the offer once that frame has fully passed.
        scope.launch {
            withFrameNanos { }
            withFrameNanos { }
            if (pending === target) pending = null
        }
    }

    internal fun drop(target: EwmFocusReturnTarget) {
        if (pending === target) pending = null
    }
}

/**
 * A control's side of [EwmFocusReturn]: put the modifier before the control's `clickable` (the
 * requester attaches to the focus target after it) and call the returned function when it runs.
 */
@Composable
internal fun rememberEwmFocusReturnTarget(): Pair<Modifier, () -> Unit> {
    val requester = remember { FocusRequester() }
    val target = remember(requester) { EwmFocusReturnTarget(requester) }
    val scope = rememberCoroutineScope()
    DisposableEffect(target) {
        onDispose {
            target.detach()
            EwmFocusReturn.drop(target)
        }
    }
    return remember(target, scope) { Modifier.focusRequester(requester) to { EwmFocusReturn.offer(target, scope) } }
}
