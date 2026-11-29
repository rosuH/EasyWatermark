@file:Suppress("DEPRECATION")

package me.rosuh.easywatermark.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// =================================================================================================
// TEMPORARY COMPATIBILITY LAYER (UI refresh, Phase 1a). Delete this file in one go once no call
// site reads it; the only other compat code is the "region Compat" blocks in [EwmTheme] and
// [EwmMotion]. Everything here is the pre-v21 vocabulary (Figma-handoff `Design*`, Material
// Theme Builder `md_theme_*`, `EwmColorTokens` / `EwmShapeTokens` / `EwmSpaceTokens` /
// `EwmMotionTokens` / `EwmStateTokens` / `EwmPanelTokens`, `EditorChromeColor`) re-pointed at
// the design system v21 tokens per guide 12, so existing screens draw the new values unchanged.
// Static names resolve to the dark set: the app is forced-dark until per-screen modes land.
// =================================================================================================

private const val COMPAT = "Pre-v21 theme vocabulary; read EwmTheme instead"

// ---- Figma-handoff constants -------------------------------------------------------------------

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.accent"))
val DesignBrand: Color = EwmDarkColors.accent

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.stage"))
val DesignEditorBg: Color = EwmDarkColors.stage

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.selected"))
val DesignChipSelected: Color = EwmDarkColors.selected

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.field"))
val DesignExportPill: Color = EwmDarkColors.field

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.lineStrong"))
val DesignSliderTrack: Color = EwmDarkColors.lineStrong

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.ink2"))
val DesignNeutralMuted: Color = EwmDarkColors.ink2

/** Was the 2 dp chip radius; guide 12 retires it for `radius-sm`. */
@Deprecated(COMPAT, ReplaceWith("EwmTheme.radius.radiusSm"))
val DesignRadiusSm: Int = EwmRadius.Default.radiusSm.value.toInt()

@Deprecated(COMPAT, ReplaceWith("EwmTheme.radius.radiusMd"))
val DesignRadiusTab: Int = EwmRadius.Default.radiusMd.value.toInt()

// ---- Material colour schemes and their role constants --------------------------------------

@Deprecated(COMPAT, ReplaceWith("ewmColorScheme(EwmDarkColors)"))
internal val DarkColorScheme: ColorScheme = ewmColorScheme(EwmDarkColors)

@Deprecated(COMPAT, ReplaceWith("ewmColorScheme(EwmLightColors)"))
internal val LightColorScheme: ColorScheme = ewmColorScheme(EwmLightColors)

@Deprecated(COMPAT) val md_theme_light_primary = LightColorScheme.primary
@Deprecated(COMPAT) val md_theme_light_onPrimary = LightColorScheme.onPrimary
@Deprecated(COMPAT) val md_theme_light_primaryContainer = LightColorScheme.primaryContainer
@Deprecated(COMPAT) val md_theme_light_onPrimaryContainer = LightColorScheme.onPrimaryContainer
@Deprecated(COMPAT) val md_theme_light_secondary = LightColorScheme.secondary
@Deprecated(COMPAT) val md_theme_light_onSecondary = LightColorScheme.onSecondary
@Deprecated(COMPAT) val md_theme_light_secondaryContainer = LightColorScheme.secondaryContainer
@Deprecated(COMPAT) val md_theme_light_onSecondaryContainer = LightColorScheme.onSecondaryContainer
@Deprecated(COMPAT) val md_theme_light_tertiary = LightColorScheme.tertiary
@Deprecated(COMPAT) val md_theme_light_onTertiary = LightColorScheme.onTertiary
@Deprecated(COMPAT) val md_theme_light_tertiaryContainer = LightColorScheme.tertiaryContainer
@Deprecated(COMPAT) val md_theme_light_onTertiaryContainer = LightColorScheme.onTertiaryContainer
@Deprecated(COMPAT) val md_theme_light_error = LightColorScheme.error
@Deprecated(COMPAT) val md_theme_light_errorContainer = LightColorScheme.errorContainer
@Deprecated(COMPAT) val md_theme_light_onError = LightColorScheme.onError
@Deprecated(COMPAT) val md_theme_light_onErrorContainer = LightColorScheme.onErrorContainer
@Deprecated(COMPAT) val md_theme_light_background = LightColorScheme.background
@Deprecated(COMPAT) val md_theme_light_onBackground = LightColorScheme.onBackground
@Deprecated(COMPAT) val md_theme_light_outline = LightColorScheme.outline
@Deprecated(COMPAT) val md_theme_light_inverseOnSurface = LightColorScheme.inverseOnSurface
@Deprecated(COMPAT) val md_theme_light_inverseSurface = LightColorScheme.inverseSurface
@Deprecated(COMPAT) val md_theme_light_inversePrimary = LightColorScheme.inversePrimary
@Deprecated(COMPAT) val md_theme_light_surfaceTint = LightColorScheme.surfaceTint
@Deprecated(COMPAT) val md_theme_light_outlineVariant = LightColorScheme.outlineVariant
@Deprecated(COMPAT) val md_theme_light_scrim = LightColorScheme.scrim
@Deprecated(COMPAT) val md_theme_light_surface = LightColorScheme.surface
@Deprecated(COMPAT) val md_theme_light_onSurface = LightColorScheme.onSurface
@Deprecated(COMPAT) val md_theme_light_surfaceVariant = LightColorScheme.surfaceVariant
@Deprecated(COMPAT) val md_theme_light_onSurfaceVariant = LightColorScheme.onSurfaceVariant

@Deprecated(COMPAT) val md_theme_dark_primary = DarkColorScheme.primary
@Deprecated(COMPAT) val md_theme_dark_onPrimary = DarkColorScheme.onPrimary
@Deprecated(COMPAT) val md_theme_dark_primaryContainer = DarkColorScheme.primaryContainer
@Deprecated(COMPAT) val md_theme_dark_onPrimaryContainer = DarkColorScheme.onPrimaryContainer
@Deprecated(COMPAT) val md_theme_dark_secondary = DarkColorScheme.secondary
@Deprecated(COMPAT) val md_theme_dark_onSecondary = DarkColorScheme.onSecondary
@Deprecated(COMPAT) val md_theme_dark_secondaryContainer = DarkColorScheme.secondaryContainer
@Deprecated(COMPAT) val md_theme_dark_onSecondaryContainer = DarkColorScheme.onSecondaryContainer
@Deprecated(COMPAT) val md_theme_dark_tertiary = DarkColorScheme.tertiary
@Deprecated(COMPAT) val md_theme_dark_onTertiary = DarkColorScheme.onTertiary
@Deprecated(COMPAT) val md_theme_dark_tertiaryContainer = DarkColorScheme.tertiaryContainer
@Deprecated(COMPAT) val md_theme_dark_onTertiaryContainer = DarkColorScheme.onTertiaryContainer
@Deprecated(COMPAT) val md_theme_dark_error = DarkColorScheme.error
@Deprecated(COMPAT) val md_theme_dark_errorContainer = DarkColorScheme.errorContainer
@Deprecated(COMPAT) val md_theme_dark_onError = DarkColorScheme.onError
@Deprecated(COMPAT) val md_theme_dark_onErrorContainer = DarkColorScheme.onErrorContainer
@Deprecated(COMPAT) val md_theme_dark_background = DarkColorScheme.background
@Deprecated(COMPAT) val md_theme_dark_onBackground = DarkColorScheme.onBackground
@Deprecated(COMPAT) val md_theme_dark_outline = DarkColorScheme.outline
@Deprecated(COMPAT) val md_theme_dark_inverseOnSurface = DarkColorScheme.inverseOnSurface
@Deprecated(COMPAT) val md_theme_dark_inverseSurface = DarkColorScheme.inverseSurface
@Deprecated(COMPAT) val md_theme_dark_inversePrimary = DarkColorScheme.inversePrimary
@Deprecated(COMPAT) val md_theme_dark_surfaceTint = DarkColorScheme.surfaceTint
@Deprecated(COMPAT) val md_theme_dark_outlineVariant = DarkColorScheme.outlineVariant
@Deprecated(COMPAT) val md_theme_dark_scrim = DarkColorScheme.scrim
@Deprecated(COMPAT) val md_theme_dark_surface = DarkColorScheme.surface
@Deprecated(COMPAT) val md_theme_dark_onSurface = DarkColorScheme.onSurface
@Deprecated(COMPAT) val md_theme_dark_surfaceVariant = DarkColorScheme.surfaceVariant
@Deprecated(COMPAT) val md_theme_dark_onSurfaceVariant = DarkColorScheme.onSurfaceVariant

// ---- Pre-v21 EwmTheme families -----------------------------------------------------------------

@Deprecated(COMPAT)
object EwmColorTokens {
    val brand: Color get() = EwmDarkColors.accent
    val editorBackground: Color get() = EwmDarkColors.stage
    val editorChrome: Color
        @Composable
        @ReadOnlyComposable
        get() = editorChromeColor()
    val chipSelected: Color get() = EwmDarkColors.selected
    val exportPill: Color get() = EwmDarkColors.field
    val sliderTrack: Color get() = EwmDarkColors.lineStrong
    val neutralMuted: Color get() = EwmDarkColors.ink2
}

/** Chip radius 2 → `radius-sm`, tab radius → `radius-md` (guide 12 "圆角"). */
@Deprecated(COMPAT, ReplaceWith("EwmTheme.radius"))
object EwmShapeTokens {
    val chipRadiusDp: Dp get() = EwmRadius.Default.radiusSm
    val tabRadiusDp: Dp get() = EwmRadius.Default.radiusMd
    val chipRadiusPx: Int get() = DesignRadiusSm
    val tabRadiusPx: Int get() = DesignRadiusTab
}

/** No v21 token matches these control dimensions; kept at their old values (no readers left). */
@Deprecated(COMPAT, ReplaceWith("EwmTheme.space"))
object EwmSpaceTokens {
    val controlGap: Dp = 10.dp
    val choiceChipMinWidth: Dp = 56.dp
    val sliderTrackHeight: Dp = 2.dp
    val sliderThumbSize: Dp = 20.dp
}

/**
 * Pre-v21 motion names. Mapped names (guide 12 "动效") delegate to [EwmMotion]; names v21 has no
 * token for keep their old values so their call sites behave as before.
 */
@Deprecated(COMPAT, ReplaceWith("EwmTheme.motion"))
object EwmMotionTokens {
    /** Guide 12 keeps it ("logoSweepMs 保留"), but v21 has no token: BrandLogo needs a home. */
    const val logoSweepMs: Int = 2500
    /** Kept at 340: the full-width About transition is replaced in a later phase (ADR-0044-D1). */
    const val shellMediumMs: Int = 340
    val shellShortMs: Int get() = EwmMotion.Default.durView

    /** The 0.97 pop scale of guide 05 (`--ewm-pop`); not a token in tokens.json. */
    const val contentEnterScale: Float = 0.97f
    val exportWipeMs: Int get() = EwmMotion.Default.durQuick
    val exportCheckAppearMs: Int get() = EwmMotion.Default.durQuick
    val contentSizeMs: Int get() = EwmMotion.Default.durPanel
    val optionPanelSlideMs: Int get() = EwmMotion.Default.durPanel
    val optionPanelFadeMs: Int get() = EwmMotion.Default.durPanel
    const val dialogHostEnterDelayMs: Int = 50
    const val dialogHostExitMs: Int = 300
    val gallerySelectMs: Int get() = EwmMotion.Default.durQuick
    const val gallerySelectScale: Float = 0.8f

    /** Historical crossfade range; [previewCrossfadeDurationMs] is always 0 (hard cut). */
    const val previewCrossfadeMinMs: Int = 180
    const val previewCrossfadeMaxMs: Int = 320
    const val firstPreviewRevealMs: Int = 450
    const val textCaretBlinkMs: Int = 900

    /** Content editor theme settle (ADR-0027); goes with ContentEditorTheme. */
    const val contentThemeTransitionMs: Int = 240
}

/** error → `danger`; the export wash → `success`; errorContainer → the scheme's (`field`). */
@Deprecated(COMPAT)
object EwmStateTokens {
    val error: Color get() = EwmDarkColors.danger
    val errorContainer: Color get() = DarkColorScheme.errorContainer
    val exportWashTertiary: Color get() = EwmDarkColors.success
}

/** Panels: container `surface`; sheet top corners and dialogs `radius-xl` (guide 12 "面板"). */
@Deprecated(COMPAT)
object EwmPanelTokens {
    /** Sheet shape: `radius-xl` on the two top corners. */
    val shape: Shape
        get() = RoundedCornerShape(
            topStart = EwmRadius.Default.radiusXl,
            topEnd = EwmRadius.Default.radiusXl,
        )

    /** Dialog shape: `radius-xl`. */
    val dialogShape: Shape get() = RoundedCornerShape(EwmRadius.Default.radiusXl)

    val rectangle: Shape get() = RectangleShape

    val containerColor: Color
        @Composable
        @ReadOnlyComposable
        get() = EwmTheme.colors.surface

    val brandContainerColor: Color get() = EwmDarkColors.surface

    val tonalElevation: Dp = 0.dp
}

// ---- Editor chrome helpers (ADR-0027 option B) ---------------------------------------------
// Guide 12: chrome → `surface`, accent → `accent-text`, selected container → `selected`; the
// editor no longer reads the photo scheme. The ColorScheme parameters stay for source
// compatibility and are ignored.

@Deprecated(COMPAT)
object EditorChromeColor {
    val brand: Color get() = EwmDarkColors.surface

    @Suppress("UNUSED_PARAMETER")
    fun resolve(contentScheme: ColorScheme?): Color = EwmDarkColors.surface

    @Suppress("UNUSED_PARAMETER")
    fun resolveAccent(contentScheme: ColorScheme?): Color = EwmDarkColors.accentText

    @Suppress("UNUSED_PARAMETER")
    fun resolveSelectedContainer(contentScheme: ColorScheme?): Color = EwmDarkColors.selected
}

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.surface"))
@Composable
@ReadOnlyComposable
fun editorChromeColor(): Color = EwmTheme.colors.surface

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.accentText"))
@Composable
@ReadOnlyComposable
fun editorAccentColor(): Color = EwmTheme.colors.accentText

@Deprecated(COMPAT, ReplaceWith("EwmTheme.colors.selected"))
@Composable
@ReadOnlyComposable
fun editorSelectedContainerColor(): Color = EwmTheme.colors.selected
