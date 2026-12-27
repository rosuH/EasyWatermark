package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap

/**
 * The text size at which a sticker is drawn at [scale] times its own pixels on a photo [photoWidth] px wide,
 * for tests of how a cell is made or placed, which need a cell of a known size. May be above the slider's end.
 */
internal fun textSizeForIconScale(scale: Float, photoWidth: Int, iconWidth: Int, iconHeight: Int): Float =
    // A hair more, because pixels are cut off to whole ones and 0.9999999 would lose one.
    scale * 1.00001f / WatermarkGeometry.iconScale(1f, photoWidth, iconWidth, iconHeight)

internal fun textSizeForIconScale(scale: Float, photoWidth: Int, icon: ImageBitmap): Float =
    textSizeForIconScale(scale, photoWidth, icon.width, icon.height)
