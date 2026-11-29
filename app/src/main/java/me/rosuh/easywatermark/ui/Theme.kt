package me.rosuh.easywatermark.ui


import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rosuh.easywatermark.ui.theme.AppTheme as SharedAppTheme
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.WallpaperAccent


/**
 * Android theme entry: the shared token theme at Touch density.
 *
 * With [dynamicColor] on (follow-wallpaper preference and system dynamic colour, API 31+) only the
 * accent group of the dark set follows the wallpaper (ADR-0027-A2): the system's dark-scheme
 * primary is the seed for [WallpaperAccent]; surfaces, text and status colours stay the tokens,
 * on every screen including the editor. The light set (not used while the app is forced dark,
 * ADR-0011) gets no wallpaper accent in this slice.
 */
@Composable
fun AppTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    if (darkTheme && dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val seed = dynamicDarkColorScheme(LocalContext.current).primary
        val colors = remember(seed) { WallpaperAccent.colorsFor(seed, EwmDarkColors) }
        EwmTheme(colors = colors, density = EwmDensity.Touch, content = content)
    } else {
        SharedAppTheme(darkTheme = darkTheme, density = EwmDensity.Touch, content = content)
    }
}
