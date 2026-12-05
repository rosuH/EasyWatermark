package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.ui.window.PopupProperties

// Desktop popups are layers on the window's own canvas (`compose.layers.type` default SAME_CANVAS).
internal actual val ewmPopupClipsToContent: Boolean = false

// Popup.skiko.kt (usePlatformInsets): the anchor reaches the provider shifted by -systemBars.
internal actual val ewmPopupAnchorExcludesSystemBars: Boolean = true

// No padding here, so nothing transparent covers the anchor; a leaving layer swallows its own
// input in EwmAnchoredPopup. [touchable] has no window flag to map to.
internal actual fun ewmPopupProperties(focusable: Boolean, dismissible: Boolean, touchable: Boolean): PopupProperties =
    PopupProperties(focusable = focusable, dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible)
