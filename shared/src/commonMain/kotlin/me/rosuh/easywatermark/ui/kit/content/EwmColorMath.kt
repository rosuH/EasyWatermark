package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A colour as the ColorPicker edits it: hue 0–360 (360 excluded), saturation and value 0–1. No alpha:
 * the watermark's opacity has its own slider (ColorPicker page).
 */
@Immutable
data class EwmHsv(val hue: Float, val saturation: Float, val value: Float) {
    /** The opaque colour this stands for, rounded to 8-bit channels as #RRGGBB stores it. */
    fun toColor(): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(channel(r + m), channel(g + m), channel(b + m))
    }

    companion object {
        /** [color]'s hue, saturation and value; alpha is ignored. A grey has hue 0. */
        fun of(color: Color): EwmHsv {
            val r = color.red
            val g = color.green
            val b = color.blue
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val h = when {
                delta == 0f -> 0f
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }
            val s = if (max == 0f) 0f else delta / max
            return EwmHsv(h, s, max)
        }

        /**
         * The picker's new position when its colour becomes [color] from outside (a preset chosen, a
         * hex typed): the same as [previous] if [previous] already stands for [color], so a drag never
         * jumps on its own echo. A grey keeps the previous hue, and black keeps the previous
         * saturation too: they carry no hue to read back (the ColorPicker page, "灰色时保留上一次的色相").
         */
        fun reconcile(previous: EwmHsv, color: Color): EwmHsv {
            if (previous.toColor().sameRgb(color)) return previous
            val next = of(color)
            return when {
                next.value == 0f -> next.copy(hue = previous.hue, saturation = previous.saturation)
                next.saturation == 0f -> next.copy(hue = previous.hue)
                else -> next
            }
        }
    }
}

private fun channel(unit: Float): Int = (unit * 255f).roundToInt().coerceIn(0, 255)

private fun Color.sameRgb(other: Color): Boolean =
    channel(red) == channel(other.red) && channel(green) == channel(other.green) && channel(blue) == channel(other.blue)

/** `RRGGBB`, upper case, no `#` (the ColorPicker page: "色值用等宽数字，统一大写"). */
fun ewmHexOf(color: Color): String {
    val rgb = (channel(color.red) shl 16) or (channel(color.green) shl 8) or channel(color.blue)
    return rgb.toString(16).uppercase().padStart(6, '0')
}

/** Parses six or three hex digits, with or without `#`; null when it is not one (ValueField restores it). */
fun ewmParseHex(text: String): Color? {
    val digits = text.trim().removePrefix("#")
    val full = when (digits.length) {
        3 -> digits.map { "$it$it" }.joinToString("")
        6 -> digits
        else -> return null
    }
    if (!full.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
    val rgb = full.toInt(16)
    return Color((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
}
