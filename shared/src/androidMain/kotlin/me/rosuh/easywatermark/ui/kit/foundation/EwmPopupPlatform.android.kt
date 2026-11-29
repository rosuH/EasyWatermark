package me.rosuh.easywatermark.ui.kit.foundation

import android.view.WindowManager
import androidx.compose.ui.window.PopupProperties

// A Compose Popup on Android is its own window sized to its content: drawing outside is cut off.
internal actual val ewmPopupClipsToContent: Boolean = true

// Android hands the provider the anchor in window coordinates, unshifted.
internal actual val ewmPopupAnchorExcludesSystemBars: Boolean = false

// The flags the boolean constructor builds (AndroidPopup.android.kt `createFlags`), with
// FLAG_LAYOUT_NO_LIMITS always on (clippingEnabled = false: the padded window may hang past the
// screen edge; placement keeps clear of bars and keyboard itself) and FLAG_NOT_TOUCHABLE for a
// layer that must not take touches. Positional arguments: flags, inheritSecurePolicy,
// dismissOnBackPress, dismissOnClickOutside, excludeFromSystemGesture, usePlatformDefaultWidth.
internal actual fun ewmPopupProperties(focusable: Boolean, dismissible: Boolean, touchable: Boolean): PopupProperties {
    var flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    return PopupProperties(flags, true, dismissible, dismissible, true, false)
}
