package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

/**
 * The kit control that last ran (Sheet page "关闭后焦点回到「导出」"): a modal layer reads it when
 * it opens and gives focus back to it when it has gone. Compose has no public way to read the
 * focused node from outside its ancestors, and a click on Pointer does not move focus, so the kit's
 * `EwmButton` records itself when it runs instead (a mouse click, a tap, Enter or Space alike).
 */
internal object EwmFocusReturn {
    var trigger: FocusRequester? = null
}

/**
 * A control's side of [EwmFocusReturn]: put the modifier before the control's `clickable` (the
 * requester attaches to the focus target after it) and call the returned function when it runs.
 */
@Composable
internal fun rememberEwmFocusReturnTarget(): Pair<Modifier, () -> Unit> {
    val requester = remember { FocusRequester() }
    DisposableEffect(requester) {
        onDispose { if (EwmFocusReturn.trigger === requester) EwmFocusReturn.trigger = null }
    }
    return remember(requester) { Modifier.focusRequester(requester) to { EwmFocusReturn.trigger = requester } }
}
