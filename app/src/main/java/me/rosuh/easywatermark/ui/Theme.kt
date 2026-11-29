package me.rosuh.easywatermark.ui


import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import me.rosuh.easywatermark.ui.theme.AppTheme as SharedAppTheme
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmWallpaperSeed
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.SystemChromeHost


/**
 * Android root theme entry: the shared root theme at Touch density.
 *
 * With [dynamicColor] on (follow-wallpaper preference and system dynamic colour, API 31+) the
 * system's dark- and light-scheme primaries are the wallpaper seed (ADR-0027-A2): only the accent
 * group of each screen's colour set follows the wallpaper; surfaces, text and status colours stay
 * the tokens, on every screen including the editor. [chromeHost] receives the screen on top
 * (ADR-0042-D4); the main product root passes [ActivitySystemBars].
 */
@Composable
fun AppTheme(
    dynamicColor: Boolean = false,
    chromeHost: SystemChromeHost? = null,
    content: @Composable () -> Unit
) {
    val seed = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val darkPrimary = dynamicDarkColorScheme(context).primary
        val lightPrimary = dynamicLightColorScheme(context).primary
        remember(darkPrimary, lightPrimary) { EwmWallpaperSeed(darkPrimary, lightPrimary) }
    } else {
        null
    }
    SharedAppTheme(
        density = EwmDensity.Touch,
        wallpaperSeed = seed,
        chromeHost = chromeHost,
        content = content,
    )
}

/**
 * Status and navigation bar icons follow the screen on top (ADR-0042-D4); the bars stay
 * transparent edge-to-edge. Dark navigation-bar icons need API 26: on API 23–25 a light screen
 * keeps light icons on a dark navigation-bar scrim, the dark `stage` (ADR-0042-D4 open point c;
 * `SystemBarStyle.light` paints its dark scrim there).
 */
class ActivitySystemBars(private val activity: ComponentActivity) : SystemChromeHost {
    override fun apply(chrome: ScreenChrome) {
        val style = systemBarStyleFor(chrome)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    companion object {
        /** Navigation-bar scrim under a light screen where icons cannot turn dark (API 23–25). */
        val LightScreenDarkScrim: Int = EwmDarkColors.stage.toArgb()

        fun systemBarStyleFor(chrome: ScreenChrome): SystemBarStyle {
            val transparent = android.graphics.Color.TRANSPARENT
            return if (chrome.isDark) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, LightScreenDarkScrim)
            }
        }
    }
}
