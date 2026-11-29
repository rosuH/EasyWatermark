package me.rosuh.easywatermark.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

/**
 * Values that follow the device's main input rather than the window (design system v21,
 * guide 04 "密度", guide 12). Touch covers Android and iOS, tablets included; Pointer covers
 * desktop, touch-screen computers included. Every value is an existing size / radius / space
 * token, never a new number.
 */
@Immutable
class EwmDensity private constructor(
    /** Smallest hit area: `target-touch` / `target-pointer`. */
    val target: Dp,
    /** Control row height: `row-touch` / `row-pointer`. */
    val row: Dp,
    /** Standalone icon: `icon-touch` / `icon-pointer`. */
    val icon: Dp,
    /** Icon that follows text: `icon-inline-touch` / `icon-inline-pointer`. */
    val iconInline: Dp,
    /** Field and segmented-track corner: `radius-md` / `radius-sm` (guide 03). */
    val radius: Dp,
    /** Panel padding: `space-16` / `space-12` (guide 04). */
    val gutter: Dp,
    private val name: String,
) {
    override fun toString(): String = "EwmDensity.$name"

    companion object {
        val Touch = EwmDensity(
            target = EwmSize.Default.targetTouch,
            row = EwmSize.Default.rowTouch,
            icon = EwmSize.Default.iconTouch,
            iconInline = EwmSize.Default.iconInlineTouch,
            radius = EwmRadius.Default.radiusMd,
            gutter = EwmSpace.Default.space16,
            name = "Touch",
        )

        val Pointer = EwmDensity(
            target = EwmSize.Default.targetPointer,
            row = EwmSize.Default.rowPointer,
            icon = EwmSize.Default.iconPointer,
            iconInline = EwmSize.Default.iconInlinePointer,
            radius = EwmRadius.Default.radiusSm,
            gutter = EwmSpace.Default.space12,
            name = "Pointer",
        )
    }
}

/**
 * Input density of the subtree. Each platform entry provides its value through [AppTheme] /
 * [EwmTheme]: Android and iOS Touch, Desktop Pointer. The default (Touch) covers subtrees outside
 * a theme entry, such as tests.
 */
val LocalEwmDensity = staticCompositionLocalOf { EwmDensity.Touch }
