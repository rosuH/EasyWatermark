package me.rosuh.easywatermark.ui.icons

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.ui.kit.foundation.currentEwmContentColor

/**
 * Draws [icon] with the master for [size] (guide 06). [size] should be an icon size token
 * (`icon-touch`, `icon-pointer`, `icon-inline-*`, `icon-hero`, `icon-badge`); any other value
 * resolves to a master by [EwmIconMaster.forSize] and is drawn at that master's own size,
 * never scaled. Reading-direction glyphs mirror in RTL through the vector's `autoMirror`.
 *
 * The icon is a single colour: [tint], by default the kit content colour ([currentEwmContentColor]). A null
 * [contentDescription] marks the icon decorative; icon-only controls must label themselves.
 */
@Composable
fun EwmIcon(
    icon: EwmGlyph,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = currentEwmContentColor(),
) {
    val master = EwmIconMaster.forSize(size)
    val painter = rememberVectorPainter(icon[master])
    val colorFilter = remember(tint) { if (tint.isSpecified) ColorFilter.tint(tint) else null }
    val semantics = if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    } else {
        Modifier
    }
    // ContentScale.None: if a parent squeezes the box, the master still draws at its own size.
    Box(
        modifier
            .then(semantics)
            .size(master.size)
            .paint(painter, colorFilter = colorFilter, contentScale = ContentScale.None),
    )
}
