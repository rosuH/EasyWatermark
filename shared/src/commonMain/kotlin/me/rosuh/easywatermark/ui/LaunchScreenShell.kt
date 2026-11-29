package me.rosuh.easywatermark.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter

/** @deprecated Use [LaunchScreen]. DEBUG witness compatibility only. */
@Deprecated(
    "Use LaunchScreen",
    ReplaceWith("LaunchScreen(onPickImageClick, onGoAbout ?: {}, modifier, startLogoAnimation = startLogoAnimation)"),
)
@Composable
fun LaunchScreenShell(
    startLogoAnimation: Boolean,
    logo: @Composable (modifier: Modifier, startLogoAnimation: Boolean) -> Unit,
    onPickImageClick: () -> Unit,
    pickImageLabel: String = "", // ignored; Res inside LaunchScreen (S-i18n-2)
    aboutContentDescription: String? = null,
    aboutIcon: Painter? = null,
    onGoAbout: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Labels, the logo and the About icon now come from LaunchScreen itself (design system v21);
    // [logo], [aboutIcon], [pickImageLabel] and [aboutContentDescription] are ignored.
    LaunchScreen(
        onPickImage = onPickImageClick,
        onGoAbout = onGoAbout ?: {},
        modifier = modifier,
        startLogoAnimation = startLogoAnimation,
    )
}
