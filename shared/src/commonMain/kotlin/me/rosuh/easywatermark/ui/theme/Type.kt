package me.rosuh.easywatermark.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.geist_mono_medium
import me.rosuh.easywatermark.shared.generated.resources.geist_mono_regular
import org.jetbrains.compose.resources.Font

/**
 * Text styles of design system v21 (`type.groups`, guide 02), one property per style, sizes in
 * sp so they follow the system font scale. Styles carry no colour. Sentences use the platform
 * font ([FontFamily.Default]); only [value] and [valueSm] use the numeric family.
 */
@Immutable
class EwmType(
    val display: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodySm: TextStyle,
    val action: TextStyle,
    val actionSm: TextStyle,
    val label: TextStyle,
    val labelSm: TextStyle,
    val caption: TextStyle,
    val value: TextStyle,
    val valueSm: TextStyle,
)

/**
 * Builds the styles with [numFamily] for `value` / `value-sm`. [EwmTheme] passes
 * [geistMonoFontFamily]; the composition-local default uses [FontFamily.Monospace], which is
 * also guide 02's fallback when the bundled family is missing.
 */
fun ewmType(numFamily: FontFamily): EwmType {
    // Guide 02: no letter spacing except display's -0.01em. Spelled out as 0 so a parent style
    // (Material's defaults carry tracking) cannot leak into these.
    val noTracking = 0.sp
    // Every line takes its whole line height with the glyphs centred in it. Compose's default trims
    // the first and last line to the font's own metrics, so one label would be a different height
    // in Latin and in Chinese.
    val fullLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    fun ui(size: Int, line: Int, weight: Int) = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        lineHeight = line.sp,
        lineHeightStyle = fullLines,
        fontWeight = FontWeight(weight),
        letterSpacing = noTracking,
    )
    fun num(size: Int, line: Int, weight: Int) = TextStyle(
        fontFamily = numFamily,
        fontSize = size.sp,
        lineHeight = line.sp,
        lineHeightStyle = fullLines,
        fontWeight = FontWeight(weight),
        letterSpacing = noTracking,
    )
    return EwmType(
        display = ui(28, 36, 600).copy(letterSpacing = (-0.01).em),
        title = ui(17, 24, 600),
        body = ui(15, 22, 400),
        bodySm = ui(13, 20, 400),
        action = ui(15, 20, 600),
        actionSm = ui(13, 18, 600),
        label = ui(13, 18, 500),
        labelSm = ui(12, 16, 500),
        caption = ui(12, 16, 400),
        value = num(13, 18, 500),
        valueSm = num(12, 16, 500),
    )
}

/**
 * Geist Mono 400 / 500, the Latin subsets the design system ships (`composeResources/font/`).
 *
 * ADR-0042-D7: UI digits only. This family must stay out of the watermark font list (ADR-0035)
 * and out of `CommonWatermarkPipeline`; it is reachable only through [EwmType.value] and
 * [EwmType.valueSm]. Glyphs outside the subset fall back to the platform font.
 */
@Composable
fun geistMonoFontFamily(): FontFamily = FontFamily(
    Font(Res.font.geist_mono_regular, FontWeight.Normal),
    Font(Res.font.geist_mono_medium, FontWeight.Medium),
)
