package me.rosuh.easywatermark.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Colour tokens of design system v21 (`docs/design/tokens.json`, `color.tokens`), one property
 * per token. Two instances: [EwmDarkColors] and [EwmLightColors]. Read through
 * [EwmTheme.colors]; `EwmDesignTokensTest` pins both instances to the vendored table.
 *
 * Tokens whose table value is a reference (`pressed` = `{selected}`, `focus` = `{accent-text}`,
 * `ruler-tick` = `{line-strong}`) are derived getters, so a later override of the target (the
 * Android wallpaper accent replaces `accent-text`) carries the alias with it.
 */
@Immutable
class EwmColors(
    val stage: Color,
    val surface: Color,
    val field: Color,
    val hover: Color,
    val selected: Color,
    val line: Color,
    val lineStrong: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val accent: Color,
    val accentHover: Color,
    val accentPressed: Color,
    val onAccent: Color,
    val accentText: Color,
    val textSelection: Color,
    val danger: Color,
    val success: Color,
    val scrim: Color,
    val cropMark: Color,
    val launchFramedShade: Color,
    val swatchEdge: Color,
    val canvasUi: Color,
    val canvasHalo: Color,
    val presetWhite: Color,
    val presetBlack: Color,
    val presetAmber: Color,
    val presetRed: Color,
    val presetPink: Color,
    val presetCyan: Color,
    val presetGreen: Color,
) {
    /** `{selected}`: holding an option looks like the option once selected. */
    val pressed: Color get() = selected

    /** `{accent-text}`. */
    val focus: Color get() = accentText

    /** `{line-strong}`. */
    val rulerTick: Color get() = lineStrong
}

/** The dark colour set (`暗场`): the editor always, other screens under a dark system setting. */
val EwmDarkColors = EwmColors(
    stage = Color(0xFF151515),
    surface = Color(0xFF1F1F1F),
    field = Color(0xFF2A2A2A),
    hover = Color(0xFF333333),
    selected = Color(0xFF3C3C3C),
    line = Color(0xFF2E2E2E),
    lineStrong = Color(0xFF787878),
    ink = Color(0xFFF2F2F2),
    ink2 = Color(0xFFA7A7A7),
    ink3 = Color(0xFF757575),
    accent = Color(0xFFFFB800),
    accentHover = Color(0xFFF0AD00),
    accentPressed = Color(0xFFDB9D00),
    onAccent = Color(0xFF161616),
    accentText = Color(0xFFFFB800),
    textSelection = Color(0x59FFB800),
    danger = Color(0xFFFF8274),
    success = Color(0xFF5CCF8B),
    scrim = Color(0xA8000000),
    cropMark = Color(0xFF666666),
    launchFramedShade = Color(0x00000000),
    swatchEdge = Color(0x73FFFFFF),
    canvasUi = Color(0xFFFFFFFF),
    canvasHalo = Color(0x80000000),
    presetWhite = Color(0xFFFFFFFF),
    presetBlack = Color(0xFF000000),
    presetAmber = Color(0xFFFFB800),
    presetRed = Color(0xFFFF3535),
    presetPink = Color(0xFFFF008A),
    presetCyan = Color(0xFF00D1FF),
    presetGreen = Color(0xFF1BFF3F),
)

/** The light colour set (`亮场`): screens outside the editor under a light system setting. */
val EwmLightColors = EwmColors(
    stage = Color(0xFFEBEBEB),
    surface = Color(0xFFF8F8F8),
    field = Color(0xFFECECEC),
    hover = Color(0xFFE3E3E3),
    selected = Color(0xFFD9D9D9),
    line = Color(0xFFE0E0E0),
    lineStrong = Color(0xFF808080),
    ink = Color(0xFF161616),
    ink2 = Color(0xFF5A5A5A),
    ink3 = Color(0xFF888888),
    accent = Color(0xFFFFB800),
    accentHover = Color(0xFFF0AD00),
    accentPressed = Color(0xFFDB9D00),
    onAccent = Color(0xFF161616),
    accentText = Color(0xFF7A4F00),
    textSelection = Color(0x59FFB800),
    danger = Color(0xFFB3261E),
    success = Color(0xFF18763F),
    scrim = Color(0x66000000),
    cropMark = Color(0xFF858585),
    launchFramedShade = Color(0x66000000),
    swatchEdge = Color(0x79000000),
    canvasUi = Color(0xFFFFFFFF),
    canvasHalo = Color(0x80000000),
    presetWhite = Color(0xFFFFFFFF),
    presetBlack = Color(0xFF000000),
    presetAmber = Color(0xFFFFB800),
    presetRed = Color(0xFFFF3535),
    presetPink = Color(0xFFFF008A),
    presetCyan = Color(0xFF00D1FF),
    presetGreen = Color(0xFF1BFF3F),
)
