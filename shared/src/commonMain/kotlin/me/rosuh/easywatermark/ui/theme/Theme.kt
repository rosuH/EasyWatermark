package me.rosuh.easywatermark.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance

// Material 3 fallback derived from the design-system tokens (design system v21, guide 12
// "token 落到哪里"). Product UI reads [EwmTheme]; these exist only so stock Material components
// (dialogs, sheets, switches, text fields) still draw in the token colours, type and radii.
// Platform-neutral: no Android imports, compiled for Android, Desktop and iOS.

internal fun EwmColors.isLightSet(): Boolean = stage.luminance() > 0.5f

/**
 * [ColorScheme] for Material components only. The roles guide 12 names map 1:1; the rest are
 * this module's choice, kept neutral so no baseline purple can reach a Material component:
 * containers are `selected` / `field`, `secondary` is `ink-2`, `tertiary` is `success`, the
 * inverse pair swaps `ink` and `surface`, and `surfaceTint` is `surface` so tonal elevation adds
 * no tint. The fixed roles follow the same pattern.
 */
fun ewmColorScheme(colors: EwmColors): ColorScheme =
    // Every role is set, so the dark/light builder defaults never apply; darkColorScheme is just
    // the constructor that accepts all of them.
    darkColorScheme(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        primaryContainer = colors.selected,
        onPrimaryContainer = colors.accentText,
        inversePrimary = colors.accentText,
        secondary = colors.ink2,
        onSecondary = colors.surface,
        secondaryContainer = colors.selected,
        onSecondaryContainer = colors.ink,
        tertiary = colors.success,
        onTertiary = colors.surface,
        tertiaryContainer = colors.field,
        onTertiaryContainer = colors.success,
        background = colors.stage,
        onBackground = colors.ink,
        surface = colors.surface,
        onSurface = colors.ink,
        surfaceVariant = colors.field,
        onSurfaceVariant = colors.ink2,
        surfaceTint = colors.surface,
        inverseSurface = colors.ink,
        inverseOnSurface = colors.surface,
        error = colors.danger,
        onError = colors.surface,
        errorContainer = colors.field,
        onErrorContainer = colors.danger,
        outline = colors.lineStrong,
        outlineVariant = colors.line,
        scrim = colors.scrim,
        surfaceBright = colors.surface,
        surfaceContainer = colors.field,
        surfaceContainerHigh = colors.field,
        surfaceContainerHighest = colors.field,
        surfaceContainerLow = colors.field,
        surfaceContainerLowest = colors.field,
        surfaceDim = colors.stage,
        primaryFixed = colors.accent,
        primaryFixedDim = colors.accentPressed,
        onPrimaryFixed = colors.onAccent,
        onPrimaryFixedVariant = colors.onAccent,
        secondaryFixed = colors.selected,
        secondaryFixedDim = colors.field,
        onSecondaryFixed = colors.ink,
        onSecondaryFixedVariant = colors.ink2,
        tertiaryFixed = colors.field,
        tertiaryFixedDim = colors.field,
        onTertiaryFixed = colors.success,
        onTertiaryFixedVariant = colors.success,
    )

/** Material [Typography] fallback: the eight roles guide 12 maps; `value*` stay in [EwmType]. */
fun ewmTypography(type: EwmType): Typography = Typography(
    headlineMedium = type.display,
    titleMedium = type.title,
    bodyLarge = type.body,
    bodyMedium = type.bodySm,
    bodySmall = type.caption,
    labelLarge = type.action,
    labelMedium = type.label,
    labelSmall = type.labelSm,
)

/**
 * Material [Shapes] fallback: extraSmall … extraLarge = `radius-xs` … `radius-xl`. Replaces the
 * pre-v21 2 dp chips and square panels.
 */
val EwmMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(EwmRadius.Default.radiusXs),
    small = RoundedCornerShape(EwmRadius.Default.radiusSm),
    medium = RoundedCornerShape(EwmRadius.Default.radiusMd),
    large = RoundedCornerShape(EwmRadius.Default.radiusLg),
    extraLarge = RoundedCornerShape(EwmRadius.Default.radiusXl),
)

/**
 * The root entry the hosts call (`:app` `Theme.kt`, `DesktopWindow`, `IosProductRootHost`). It
 * does not choose the colour set for screens: each screen does that with [EwmScreenTheme]
 * (ADR-0042-D3). It supplies what screens resolve against through locals: the system appearance
 * ([systemIsDark]; tests override it), the Android wallpaper seed and the [SystemChromeController]
 * that [chromeHost] (the platform's system chrome) follows. [density] is the platform's input
 * density (Android and iOS Touch, Desktop Pointer; guide 04).
 *
 * Anything composed outside a screen (host-level sheets and dialogs, tests) draws with the dark
 * set, the wallpaper accent applied.
 */
@Composable
fun AppTheme(
    density: EwmDensity = EwmDensity.Touch,
    systemIsDark: Boolean = isSystemInDarkTheme(),
    wallpaperSeed: EwmWallpaperSeed? = null,
    chromeController: SystemChromeController = remember { SystemChromeController() },
    chromeHost: SystemChromeHost? = null,
    content: @Composable () -> Unit,
) {
    val rootColors = remember(wallpaperSeed) {
        resolveEwmColors(EwmColorMode.Dark, systemIsDark = true, seed = wallpaperSeed)
    }
    CompositionLocalProvider(
        LocalEwmSystemIsDark provides systemIsDark,
        LocalEwmWallpaperSeed provides wallpaperSeed,
        LocalSystemChromeController provides chromeController,
    ) {
        if (chromeHost != null) ApplySystemChrome(chromeController, chromeHost)
        EwmTheme(colors = rootColors, density = density, content = content)
    }
}
