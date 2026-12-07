package me.rosuh.easywatermark.ui.launch

import me.rosuh.easywatermark.ui.theme.EwmBreakpoint

/**
 * Which Launch a window gets (design system v21, guide 04 "窗口尺寸"; LaunchPhone, LaunchTablet,
 * LaunchDesktop). Layout follows the window's size, never the platform.
 */
enum class LaunchLayout {
    /** LaunchPhone: the Lockup centred between the bar and the thumb zone, the button at the bottom. */
    Column,

    /** LaunchTablet / LaunchDesktop: a crop-marked drop area centred in the window. */
    DropArea,
}

/**
 * Compact (< `bp-medium`), short (< `bp-short` tall, any width) and medium tall windows (600–799
 * wide and taller than `bp-tall-ratio` × the width) keep the phone column; medium, expanded and
 * wide windows get the drop area. Non-finite or non-positive sizes are a phone.
 */
fun launchLayoutFor(
    widthDp: Float,
    heightDp: Float,
    breakpoint: EwmBreakpoint = EwmBreakpoint.Default,
): LaunchLayout {
    if (!widthDp.isFinite() || !heightDp.isFinite() || widthDp <= 0f || heightDp <= 0f) return LaunchLayout.Column
    val compact = widthDp < breakpoint.bpMedium.value
    val short = heightDp < breakpoint.bpShort.value
    val mediumTall = widthDp < breakpoint.bpExpanded.value && heightDp > breakpoint.bpTallRatio * widthDp
    return if (compact || short || mediumTall) LaunchLayout.Column else LaunchLayout.DropArea
}
