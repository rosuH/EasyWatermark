package me.rosuh.easywatermark.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Non-colour token families of design system v21 (`docs/design/tokens.json`). One property per
// token, named by guide 12 (`control-sm-touch` → `controlSmTouch`); the constructor defaults are
// the table values and `Default` is the instance [EwmTheme] returns. `EwmDesignTokensTest` pins
// every family to the vendored table, in both directions. Values that change with the input
// density are picked through [LocalEwmDensity], not here.

/** `spacing`: multiples of 4; 2 only inside icons and segmented tracks. */
@Immutable
class EwmSpace(
    val space2: Dp = 2.dp,
    val space4: Dp = 4.dp,
    val space8: Dp = 8.dp,
    val space12: Dp = 12.dp,
    val space16: Dp = 16.dp,
    val space20: Dp = 20.dp,
    val space24: Dp = 24.dp,
    val space32: Dp = 32.dp,
    val space48: Dp = 48.dp,
) {
    companion object {
        val Default = EwmSpace()
    }
}

/** `radius`: controls 6–8, containers 12–16, thumbs and switches full; photos never round. */
@Immutable
class EwmRadius(
    val radiusXs: Dp = 4.dp,
    val radiusSm: Dp = 6.dp,
    val radiusMd: Dp = 8.dp,
    val radiusLg: Dp = 12.dp,
    val radiusXl: Dp = 16.dp,
    val radiusFull: Dp = 999.dp,
) {
    companion object {
        val Default = EwmRadius()
    }
}

/** One layer of a CSS `box-shadow` in the token table: `x y blur spread color`. */
@Immutable
data class EwmShadowLayer(
    val offsetX: Dp,
    val offsetY: Dp,
    val blur: Dp,
    val spread: Dp,
    val color: Color,
)

/** A shadow token: its layers in table order (the first paints on top, as in CSS). */
@Immutable
data class EwmShadowSpec(val layers: List<EwmShadowLayer>)

/**
 * `shadow`: only popovers, sheets and dialogs float; other levels come from the colour steps.
 * Values differ per colour set, so there are two instances, [EwmDarkShadows] and
 * [EwmLightShadows], chosen with the colours in [EwmTheme].
 */
@Immutable
class EwmShadow(
    val shadowPopover: EwmShadowSpec,
    val shadowSheet: EwmShadowSpec,
    val shadowDialog: EwmShadowSpec,
    /** Shadow spelling of the focus ring, only where an outline cannot be drawn. */
    val focusRing: EwmShadowSpec,
)

private fun layer(x: Int, y: Int, blur: Int, spread: Int, color: Color) =
    EwmShadowLayer(x.dp, y.dp, blur.dp, spread.dp, color)

val EwmDarkShadows = EwmShadow(
    shadowPopover = EwmShadowSpec(
        listOf(layer(0, 12, 32, 0, Color(0xB3000000)), layer(0, 0, 0, 1, Color(0x14FFFFFF))),
    ),
    shadowSheet = EwmShadowSpec(listOf(layer(0, -8, 32, 0, Color(0x99000000)))),
    shadowDialog = EwmShadowSpec(listOf(layer(0, 24, 64, 0, Color(0xCC000000)))),
    focusRing = EwmShadowSpec(
        listOf(layer(0, 0, 0, 2, Color(0xFF151515)), layer(0, 0, 0, 4, Color(0xFFFFB800))),
    ),
)

val EwmLightShadows = EwmShadow(
    shadowPopover = EwmShadowSpec(
        listOf(layer(0, 12, 32, 0, Color(0x2E000000)), layer(0, 0, 0, 1, Color(0x0F000000))),
    ),
    shadowSheet = EwmShadowSpec(listOf(layer(0, -8, 32, 0, Color(0x26000000)))),
    shadowDialog = EwmShadowSpec(listOf(layer(0, 24, 64, 0, Color(0x40000000)))),
    focusRing = EwmShadowSpec(
        listOf(layer(0, 0, 0, 2, Color(0xFFF8F8F8)), layer(0, 0, 0, 4, Color(0xFF7A4F00))),
    ),
)

/** `size`: both densities' component sizes, bars, icons, layout caps. Ratios are plain floats. */
@Immutable
class EwmSize(
    val targetTouch: Dp = 48.dp,
    val targetIos: Dp = 44.dp,
    val targetPointer: Dp = 28.dp,
    val rowTouch: Dp = 48.dp,
    val rowPointer: Dp = 32.dp,
    val controlTouch: Dp = 48.dp,
    val controlMdTouch: Dp = 40.dp,
    val controlSmTouch: Dp = 32.dp,
    val controlLgPointer: Dp = 40.dp,
    val controlPointer: Dp = 32.dp,
    val controlSmPointer: Dp = 28.dp,
    val barTouch: Dp = 52.dp,
    val barPointer: Dp = 48.dp,
    val tooltabs: Dp = 60.dp,
    val dockPanel: Dp = 160.dp,
    val dockMax: Dp = 560.dp,
    val dockExpandedMax: Dp = 440.dp,
    val dockExpandedRatio: Float = 0.48f,
    val filmstripTouch: Dp = 64.dp,
    val filmstripPointer: Dp = 76.dp,
    val thumbTouch: Dp = 44.dp,
    val thumbPointer: Dp = 52.dp,
    val iconTouch: Dp = 24.dp,
    val iconPointer: Dp = 20.dp,
    val iconInlineTouch: Dp = 20.dp,
    val iconInlinePointer: Dp = 16.dp,
    val iconHero: Dp = 24.dp,
    val iconBadge: Dp = 16.dp,
    val swatchTouch: Dp = 32.dp,
    val swatchPointer: Dp = 24.dp,
    val stickerCell: Dp = 80.dp,
    val inspectorS: Dp = 320.dp,
    val inspectorM: Dp = 360.dp,
    val inspectorL: Dp = 400.dp,
    val inspectorLabel: Dp = 64.dp,
    val focusWidth: Dp = 2.dp,
    val focusOffset: Dp = 2.dp,
    val cropMarkArm: Dp = 12.dp,
    val cropMarkGap: Dp = 4.dp,
    val pageMax: Dp = 840.dp,
    val proseMax: Dp = 520.dp,
    val galleryCellMin: Dp = 80.dp,
    val stageHandle: Dp = 24.dp,
    val logoLaunch: Dp = 72.dp,
    val dialogMax: Dp = 400.dp,
    val popoverMax: Dp = 360.dp,
    val popoverMaxHeight: Dp = 480.dp,
    val toastMax: Dp = 480.dp,
) {
    companion object {
        val Default = EwmSize()
    }
}

/** `breakpoint`: layout follows the window's width and height, never the platform. */
@Immutable
class EwmBreakpoint(
    val bpMedium: Dp = 600.dp,
    val bpExpanded: Dp = 800.dp,
    val bpInspectorM: Dp = 1280.dp,
    val bpWide: Dp = 1440.dp,
    val bpInspectorL: Dp = 1920.dp,
    val bpShort: Dp = 560.dp,
    /** Height-to-width ratio above which a 600–799 wide window keeps the dock. */
    val bpTallRatio: Float = 1.3f,
) {
    companion object {
        val Default = EwmBreakpoint()
    }
}

/** `opacity`: whole-element alphas; disabled text and icons use `ink-3` instead. */
@Immutable
class EwmOpacity(
    val opacityDisabled: Float = 0.38f,
    val opacityInert: Float = 0.3f,
    val opacityFilmPending: Float = 0.5f,
    val opacityLaunchPattern: Float = 0.16f,
    val opacityLaunchPatternFar: Float = 0.08f,
    val opacityLaunchFramed: Float = 0.6f,
    val opacityLaunchRecede: Float = 0.06f,
) {
    companion object {
        val Default = EwmOpacity()
    }
}
