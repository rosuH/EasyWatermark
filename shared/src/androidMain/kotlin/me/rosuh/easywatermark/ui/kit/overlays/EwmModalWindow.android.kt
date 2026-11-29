package me.rosuh.easywatermark.ui.kit.overlays

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

// Android: the dialog is its own window. decorFitsSystemWindows = false makes it cover the screen
// edge to edge (the scrim reaches under the bars); the theme's dim and window animation are
// switched off so only the kit's scrim and guide-05 motion show.
@Composable
internal actual fun EwmPlatformModalWindow(onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    val back = rememberUpdatedState(onBack)
    Dialog(
        onDismissRequest = { back.value?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = onBack != null,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
        }
        content()
    }
}
