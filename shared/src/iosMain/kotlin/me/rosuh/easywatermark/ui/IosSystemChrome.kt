package me.rosuh.easywatermark.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.uikit.LocalUIViewController
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.SystemChromeHost
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIScreen
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow

// ADR-0042-D4 on iOS. The appearance is set on the product window, not only on the Compose view
// controller: PHPicker and the icon PhotosPicker are SwiftUI sheets of the root hosting controller
// and the share sheet / document picker are presented from the window's root, so a child
// controller's override would not reach them. The window override covers the Compose controller,
// every presentation and the status bar style (the root controller's default style follows its
// interface style).

/**
 * The window's interface style for the screen on top: Dark screens pin dark; FollowSystem leaves
 * the system in charge (unspecified), which also keeps the system reading below unaffected. Every
 * product screen declares Dark today (ADR-0042-D3 as amended), so the window is pinned dark once
 * the first screen reports; the FollowSystem branch stays for a screen that follows the system.
 */
internal fun iosInterfaceStyleFor(chrome: ScreenChrome): UIUserInterfaceStyle =
    when (chrome.mode) {
        EwmColorMode.Dark -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        EwmColorMode.FollowSystem -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
    }

/** Applies the screen on top to the window that holds [viewController] once it has one. */
internal class IosWindowChromeHost(
    private val viewController: () -> UIViewController?,
) : SystemChromeHost {
    var pending: ScreenChrome? = null
        private set

    override fun apply(chrome: ScreenChrome) {
        val window = viewController()?.viewIfLoaded?.window
        if (window == null) {
            // Not attached yet (first composition): [applyPending] retries on the next frames.
            pending = chrome
            return
        }
        pending = null
        applyTo(window, chrome)
    }

    fun applyPending() {
        pending?.let { apply(it) }
    }

    private fun applyTo(window: UIWindow, chrome: ScreenChrome) {
        val style = iosInterfaceStyleFor(chrome)
        if (window.overrideUserInterfaceStyle != style) {
            window.overrideUserInterfaceStyle = style
            window.rootViewController?.setNeedsStatusBarAppearanceUpdate()
        }
    }
}

/** [IosWindowChromeHost] for the Compose controller of this composition. */
@Composable
internal fun rememberIosWindowChromeHost(): IosWindowChromeHost {
    val viewController = LocalUIViewController.current
    val host = remember(viewController) { IosWindowChromeHost { viewController } }
    LaunchedEffect(host) {
        // The controller joins the window after the first frames; the first apply waits for it.
        var frames = 0
        while (host.pending != null || frames == 0) {
            withFrameNanos { }
            host.applyPending()
            if (++frames > MAX_WINDOW_WAIT_FRAMES) break
        }
    }
    return host
}

/**
 * Whether the system appearance is dark, read from the window scene (or screen) rather than the
 * Compose controller: the window override pins the controller's traits to the top screen, so
 * `isSystemInDarkTheme()` would report the editor's dark instead of the system.
 */
@Composable
internal fun rememberIosSystemIsDark(): Boolean {
    val viewController = LocalUIViewController.current
    var dark by remember { mutableStateOf(iosSystemIsDark(viewController)) }
    // Controller trait changes (system switch while a FollowSystem screen is on top) and
    // returning to the app (Control Centre, Settings) are when the system setting can change.
    val controllerDark = isSystemInDarkTheme()
    LaunchedEffect(controllerDark) { dark = iosSystemIsDark(viewController) }
    DisposableEffect(viewController) {
        val center = NSNotificationCenter.defaultCenter
        val token = center.addObserverForName(
            UIApplicationDidBecomeActiveNotification,
            null,
            null,
        ) { _ -> dark = iosSystemIsDark(viewController) }
        onDispose { center.removeObserver(token) }
    }
    return dark
}

private fun iosSystemIsDark(viewController: UIViewController): Boolean {
    val traits: UITraitCollection = viewController.viewIfLoaded?.window?.windowScene?.traitCollection
        ?: UIScreen.mainScreen.traitCollection
    return traits.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
}

private const val MAX_WINDOW_WAIT_FRAMES = 120
