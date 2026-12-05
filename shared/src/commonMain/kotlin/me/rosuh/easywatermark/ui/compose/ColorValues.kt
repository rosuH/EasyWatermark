package me.rosuh.easywatermark.ui.compose

/** Production v2.10.0 ColorFragment presets (the Color tool's preset swatches). */
val DefaultTextColorPalette: List<Int> = listOf(
    0xFFFFFFFF.toInt(),
    0xFF000000.toInt(),
    0xFFFFB800.toInt(),
    0xFFFF3535.toInt(),
    0xFFFF008A.toInt(),
    0xFF00D1FF.toInt(),
    0xFF1BFF3F.toInt(),
)

fun formatArgbHexColor(color: Int): String {
    val unsigned = color.toLong() and 0xFFFFFFFFL
    return "#" + unsigned.toString(16).uppercase().padStart(8, '0')
}

/**
 * Normalize pasted HEX before parse: strip `#` / `0x`, spaces, keep hex digits only (F3).
 * Returns uppercase hex body without `#` (may be empty).
 */
fun normalizeArgbHexInput(text: String): String {
    var raw = text.trim()
    if (raw.startsWith("#")) raw = raw.substring(1)
    if (raw.startsWith("0x", ignoreCase = true) || raw.startsWith("0X")) {
        raw = raw.substring(2)
    }
    return buildString(raw.length) {
        for (c in raw) {
            if (c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F') append(c.uppercaseChar())
        }
    }
}

fun parseArgbHexColor(text: String): Int? {
    val raw = normalizeArgbHexInput(text)
    if (raw.isEmpty()) return null
    return when (raw.length) {
        3 -> {
            // #RGB → #RRGGBB opaque
            val r = raw[0]; val g = raw[1]; val b = raw[2]
            val expanded = "$r$r$g$g$b$b"
            expanded.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
        }
        6 -> raw.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
        8 -> raw.toLongOrNull(16)?.toInt()
        else -> null
    }
}
