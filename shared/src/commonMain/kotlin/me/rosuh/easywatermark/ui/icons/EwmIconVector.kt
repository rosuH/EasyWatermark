package me.rosuh.easywatermark.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path

/**
 * Builders the generated glyph files (`glyphs/`, written by `tools/ewm-icons/generate.py`)
 * call. The viewport equals the master's canvas, as the SVG `viewBox` does.
 */
internal inline fun ewmIconVector(
    name: String,
    master: EwmIconMaster,
    autoMirror: Boolean,
    block: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = "EwmIcons.$name.${master.px}",
    defaultWidth = master.size,
    defaultHeight = master.size,
    viewportWidth = master.px.toFloat(),
    viewportHeight = master.px.toFloat(),
    autoMirror = autoMirror,
).apply(block).build()

/**
 * The SVGs stroke with `currentColor` and fill nothing. The stroke is painted black here and
 * recoloured by the tint [EwmIcon] applies, the same convention as Material icons.
 */
internal inline fun ImageVector.Builder.ewmStrokePath(
    strokeWidth: Float,
    strokeCap: StrokeCap,
    strokeJoin: StrokeJoin,
    strokeMiter: Float,
    pathBuilder: PathBuilder.() -> Unit,
) {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = strokeWidth,
        strokeLineCap = strokeCap,
        strokeLineJoin = strokeJoin,
        strokeLineMiter = strokeMiter,
        pathBuilder = pathBuilder,
    )
}
