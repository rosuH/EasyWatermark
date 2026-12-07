package me.rosuh.easywatermark.ui.kit.overlays

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.isLightSet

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
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        // The colour set the layer is drawn in (its caller's EwmScreenTheme): the window's own bars
        // follow it, since EwmScreenTheme styles the Activity window, not this one (ADR-0042-D4).
        val light = EwmTheme.colors.isLightSet()
        SideEffect {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
            window?.let { applyEwmModalBars(it, light) }
        }
        content()
    }
}

/**
 * Bars of a full-window modal layer, like the Activity's (`ActivitySystemBars`): transparent, icons
 * dark on a light set and light on a dark one. Dark navigation icons need API 26: below it a light
 * layer keeps light icons on a dark navigation-bar scrim (the dark `stage`). Public for the
 * Android host tests only.
 */
@Suppress("DEPRECATION")
fun applyEwmModalBars(window: Window, light: Boolean) {
    val transparent = android.graphics.Color.TRANSPARENT
    window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    window.clearFlags(
        WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
    )
    val darkNavIcons = light && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
    window.statusBarColor = transparent
    window.navigationBarColor = if (light && !darkNavIcons) EwmDarkColors.stage.toArgb() else transparent
    // androidx.core is not on this module's classpath: the platform calls WindowInsetsControllerCompat
    // makes, including its API 30 workaround of setting the legacy flags as well.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        window.insetsController?.let { controller ->
            val status = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val nav = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance((if (light) status else 0) or (if (darkNavIcons) nav else 0), status or nav)
        }
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        val decor = window.decorView
        var flags = decor.systemUiVisibility
        flags = if (light) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val navFlag = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            flags = if (darkNavIcons) flags or navFlag else flags and navFlag.inv()
        }
        decor.systemUiVisibility = flags
    }
}
