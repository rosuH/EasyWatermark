package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Guide 03 "线与边框": every line the kit draws (a container's edge, the content edge of a chip or
 * thumbnail, crop marks, a menu separator) is 1 px. Not a token: the guide fixes it.
 */
internal val EwmHairlineWidth = 1.dp

/** Which edge of a box [ewmHairline] draws on. Start and End follow the layout direction. */
internal enum class EwmEdge { Top, Bottom, Start, End }

/**
 * A 1 px [color] line along [edge], just inside the box, drawn behind the content (the TopBar's
 * lower edge, the dock's top, the inspector's start edge and group separators). It takes no
 * layout space: pad the content by [EwmHairlineWidth] where it must not overlap the line.
 */
internal fun Modifier.ewmHairline(edge: EwmEdge, color: Color): Modifier = drawBehind {
    val w = EwmHairlineWidth.toPx()
    val half = w / 2f
    val ltr = layoutDirection == LayoutDirection.Ltr
    when (edge) {
        EwmEdge.Top -> drawLine(color, Offset(0f, half), Offset(size.width, half), w)
        EwmEdge.Bottom -> drawLine(color, Offset(0f, size.height - half), Offset(size.width, size.height - half), w)
        EwmEdge.Start, EwmEdge.End -> {
            val left = (edge == EwmEdge.Start) == ltr
            val x = if (left) half else size.width - half
            drawLine(color, Offset(x, 0f), Offset(x, size.height), w)
        }
    }
}
