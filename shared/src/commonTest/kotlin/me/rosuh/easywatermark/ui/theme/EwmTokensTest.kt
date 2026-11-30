@file:Suppress("DEPRECATION")

package me.rosuh.easywatermark.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.ui.compose.DefaultTextColorPalette
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Design system v21 token layer: how the families are reached and how Material and density derive
 * from them. The values
 * themselves are pinned to `docs/design/tokens.json` by `EwmDesignTokensTest` (desktopTest).
 */
class EwmTokensTest {

    @Test
    fun staticFamilies_areTheDefaultInstances() {
        assertSame(EwmSpace.Default, EwmTheme.space)
        assertSame(EwmRadius.Default, EwmTheme.radius)
        assertSame(EwmSize.Default, EwmTheme.size)
        assertSame(EwmBreakpoint.Default, EwmTheme.breakpoint)
        assertSame(EwmMotion.Default, EwmTheme.motion)
        assertSame(EwmOpacity.Default, EwmTheme.opacity)
    }

    @Test
    fun colors_referenceTokensFollowTheirTarget() {
        for (colors in listOf(EwmDarkColors, EwmLightColors)) {
            assertEquals(colors.selected, colors.pressed)
            assertEquals(colors.accentText, colors.focus)
            assertEquals(colors.lineStrong, colors.rulerTick)
        }
    }

    @Test
    fun presets_matchDefaultWatermarkPalette() {
        // Guide 12: DefaultTextColorPalette and preset-* correspond one to one, in order.
        for (colors in listOf(EwmDarkColors, EwmLightColors)) {
            val presets = listOf(
                colors.presetWhite, colors.presetBlack, colors.presetAmber, colors.presetRed,
                colors.presetPink, colors.presetCyan, colors.presetGreen,
            )
            assertEquals(DefaultTextColorPalette.map { Color(it) }, presets)
        }
    }

    @Test
    fun shadows_followTheColourSet() {
        assertSame(EwmDarkShadows, ewmShadowsFor(EwmDarkColors))
        assertSame(EwmLightShadows, ewmShadowsFor(EwmLightColors))
    }

    @Test
    fun density_isBuiltFromSizeRadiusAndSpaceTokens() {
        val size = EwmSize.Default
        with(EwmDensity.Touch) {
            assertEquals(size.targetTouch, target)
            assertEquals(size.rowTouch, row)
            assertEquals(size.iconTouch, icon)
            assertEquals(size.iconInlineTouch, iconInline)
            assertEquals(EwmRadius.Default.radiusMd, radius)
            assertEquals(EwmSpace.Default.space16, gutter)
        }
        with(EwmDensity.Pointer) {
            assertEquals(size.targetPointer, target)
            assertEquals(size.rowPointer, row)
            assertEquals(size.iconPointer, icon)
            assertEquals(size.iconInlinePointer, iconInline)
            assertEquals(EwmRadius.Default.radiusSm, radius)
            assertEquals(EwmSpace.Default.space12, gutter)
        }
    }

    @Test
    fun materialColorScheme_mapsGuide12Roles() {
        for (colors in listOf(EwmDarkColors, EwmLightColors)) {
            val scheme = ewmColorScheme(colors)
            assertEquals(colors.stage, scheme.background)
            assertEquals(colors.surface, scheme.surface)
            assertEquals(colors.field, scheme.surfaceVariant)
            assertEquals(colors.field, scheme.surfaceContainerLowest)
            assertEquals(colors.field, scheme.surfaceContainerLow)
            assertEquals(colors.field, scheme.surfaceContainer)
            assertEquals(colors.field, scheme.surfaceContainerHigh)
            assertEquals(colors.field, scheme.surfaceContainerHighest)
            assertEquals(colors.ink, scheme.onSurface)
            assertEquals(colors.ink2, scheme.onSurfaceVariant)
            assertEquals(colors.accent, scheme.primary)
            assertEquals(colors.onAccent, scheme.onPrimary)
            assertEquals(colors.lineStrong, scheme.outline)
            assertEquals(colors.line, scheme.outlineVariant)
            assertEquals(colors.danger, scheme.error)
            assertEquals(colors.scrim, scheme.scrim)
        }
    }

    @Test
    fun materialTypography_mapsGuide12Roles() {
        val type = ewmType(FontFamily.Monospace)
        val typography = ewmTypography(type)
        assertEquals(type.display, typography.headlineMedium)
        assertEquals(type.title, typography.titleMedium)
        assertEquals(type.body, typography.bodyLarge)
        assertEquals(type.bodySm, typography.bodyMedium)
        assertEquals(type.caption, typography.bodySmall)
        assertEquals(type.action, typography.labelLarge)
        assertEquals(type.label, typography.labelMedium)
        assertEquals(type.labelSm, typography.labelSmall)
    }

    @Test
    fun type_numericFamilyOnlyOnValueStyles() {
        val num = FontFamily.Cursive
        val type = ewmType(num)
        assertSame(num, type.value.fontFamily)
        assertSame(num, type.valueSm.fontFamily)
        listOf(
            type.display, type.title, type.body, type.bodySm, type.action, type.actionSm,
            type.label, type.labelSm, type.caption,
        ).forEach { assertEquals(FontFamily.Default, it.fontFamily) }
    }

    @Test
    fun materialShapes_mapRadiusScale() {
        val r = EwmRadius.Default
        assertEquals(RoundedCornerShape(r.radiusXs), EwmMaterialShapes.extraSmall)
        assertEquals(RoundedCornerShape(r.radiusSm), EwmMaterialShapes.small)
        assertEquals(RoundedCornerShape(r.radiusMd), EwmMaterialShapes.medium)
        assertEquals(RoundedCornerShape(r.radiusLg), EwmMaterialShapes.large)
        assertEquals(RoundedCornerShape(r.radiusXl), EwmMaterialShapes.extraLarge)
    }
}
