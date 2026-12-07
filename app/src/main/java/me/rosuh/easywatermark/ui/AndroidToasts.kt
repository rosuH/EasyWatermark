package me.rosuh.easywatermark.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmToastState

/**
 * Where Android's short messages go (design system v21, Toast): the kit toast of the window's one
 * [EwmToastState] host, attached by [rememberAndroidToastHost] (the product root, or the recovery
 * page in recovery mode).
 *
 * While another window covers the Activity's (a dialog or sheet window, system UI) the message
 * goes to the platform toast, which draws above every window; guide 08 puts toasts above sheets.
 *
 * With no host composed the message falls back to the platform toast, so it is never lost: recovery
 * mode's "closed" note shown right before `recreate()` tears the content down, or a share-in / decode
 * failure reported while the activity has no content (between `setContent` passes, or after its
 * composition has gone). Main thread only, like [EwmToastState].
 */
object AndroidToasts {
    private var host: EwmToastState? = null

    fun show(context: Context, message: String, kind: EwmToastKind = EwmToastKind.Neutral) {
        val target = host
        // The host draws in the Activity window. A dialog or sheet window over it (the export
        // sheet, a confirmation, the gallery), or system UI, takes that window's focus and would
        // hide the toast: the platform toast is drawn above every window instead.
        val covered = context.findActivity()?.hasWindowFocus() == false
        if (target != null && !covered) {
            target.show(message, kind)
        } else {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /** Sends later messages to the platform toast (the host is about to go away). */
    fun detachAll() {
        host = null
    }

    internal fun attach(state: EwmToastState) {
        host = state
    }

    internal fun detach(state: EwmToastState) {
        if (host === state) host = null
    }
}

/** The window's toast state, registered with [AndroidToasts] while composed. Place it in an `EwmToastHost`. */
@Composable
fun rememberAndroidToastHost(): EwmToastState {
    val state = rememberEwmToastState()
    DisposableEffect(state) {
        AndroidToasts.attach(state)
        onDispose { AndroidToasts.detach(state) }
    }
    return state
}
