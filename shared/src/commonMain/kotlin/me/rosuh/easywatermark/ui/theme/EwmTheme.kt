package me.rosuh.easywatermark.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily

// ADR-0042-D2: product code reads design tokens only through these nine families.
//
// The families that change with the screen are CompositionLocals: colours and shadows (dark or
// light set) and type (the numeric family loads asynchronously from compose resources). Their
// defaults are the dark set, so a subtree outside [EwmTheme] (a test, a preview) still draws the
// editor's values. The other six families are one fixed instance each and are read without a
// composition, so durations, radii and sizes also work in `remember {}` / `LaunchedEffect`
// bodies, top-level shapes and pure tests; what varies per platform among them goes through
// [LocalEwmDensity].

val LocalEwmColors = staticCompositionLocalOf { EwmDarkColors }
val LocalEwmType = staticCompositionLocalOf { ewmType(FontFamily.Monospace) }
val LocalEwmShadow = staticCompositionLocalOf { EwmDarkShadows }

/**
 * Design tokens of design system v21: `EwmTheme.<family>.<camelName>` (guide 12), e.g.
 * `EwmTheme.colors.ink2`, `EwmTheme.size.controlSmTouch`, `EwmTheme.motion.durFast`.
 * Density-dependent values come from [LocalEwmDensity].
 */
object EwmTheme {
    val colors: EwmColors
        @Composable @ReadOnlyComposable get() = LocalEwmColors.current
    val type: EwmType
        @Composable @ReadOnlyComposable get() = LocalEwmType.current
    val shadow: EwmShadow
        @Composable @ReadOnlyComposable get() = LocalEwmShadow.current

    val space: EwmSpace get() = EwmSpace.Default
    val radius: EwmRadius get() = EwmRadius.Default
    val size: EwmSize get() = EwmSize.Default
    val breakpoint: EwmBreakpoint get() = EwmBreakpoint.Default
    val motion: EwmMotion get() = EwmMotion.Default
    val opacity: EwmOpacity get() = EwmOpacity.Default

    // region Compat — pre-v21 families, delete together with ThemeCompat.kt.

    @Deprecated("v21: EwmTheme.radius", ReplaceWith("EwmTheme.radius"))
    val shapes: EwmShapeTokens get() = EwmShapeTokens

    @Deprecated("v21: colors.danger / colors.success, EwmTheme.opacity")
    val state: EwmStateTokens get() = EwmStateTokens

    @Deprecated("v21: colors.surface and radius.radiusXl (sheet top corners, dialog)")
    val panel: EwmPanelTokens get() = EwmPanelTokens

    // endregion
}

/** The shadow set that belongs with [colors]: shadows have a dark and a light value. */
fun ewmShadowsFor(colors: EwmColors): EwmShadow =
    if (colors.isLightSet()) EwmLightShadows else EwmDarkShadows

/**
 * Provides the colour, type, shadow and density locals and one [MaterialTheme] derived from the
 * tokens (fallback for Material components only, guide 12). [colors] is [EwmDarkColors] or
 * [EwmLightColors]; [density] is the platform's input density.
 */
@Composable
fun EwmTheme(
    colors: EwmColors = EwmDarkColors,
    density: EwmDensity = EwmDensity.Touch,
    content: @Composable () -> Unit,
) {
    val numFamily = geistMonoFontFamily()
    val type = remember(numFamily) { ewmType(numFamily) }
    val colorScheme = remember(colors) { ewmColorScheme(colors) }
    val typography = remember(type) { ewmTypography(type) }
    CompositionLocalProvider(
        LocalEwmColors provides colors,
        LocalEwmType provides type,
        LocalEwmShadow provides ewmShadowsFor(colors),
        LocalEwmDensity provides density,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = EwmMaterialShapes,
            content = content,
        )
    }
}
