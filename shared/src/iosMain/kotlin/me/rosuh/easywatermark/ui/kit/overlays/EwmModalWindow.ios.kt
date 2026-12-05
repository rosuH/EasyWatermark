package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Skiko: the dialog is a layer of the same window. Its own scrim and fade are switched off and it
// ignores the platform insets, so the kit's scrim covers the whole window and guide-05 motion is
// the only motion; the content handles insets itself.
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun EwmPlatformModalWindow(onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    val back = rememberUpdatedState(onBack)
    Dialog(
        onDismissRequest = { back.value?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = onBack != null,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            usePlatformInsets = false,
            scrimColor = Color.Transparent,
            animateTransition = false,
        ),
        content = content,
    )
}
