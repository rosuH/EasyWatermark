package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * The short `accent-text` selection bar under a selected cell (ColorSwatches, StickerTile, Filmstrip):
 * [length] × 2, `radius-full`, fading with the selection over `dur-quick` (guide 05: selection changes
 * colour, nothing moves). [vertical] stands it on end (the vertical filmstrip).
 */
@Composable
internal fun ContentSelectionBar(visible: Boolean, length: Dp, modifier: Modifier = Modifier, vertical: Boolean = false) {
    val accent = EwmTheme.colors.accentText
    val color by animateEwmColorAsState(if (visible) accent else accent.copy(alpha = 0f), EwmTheme.motion.durQuick)
    val thickness = ContentGeometry.BarThickness
    Box(
        modifier
            .size(if (vertical) thickness else length, if (vertical) length else thickness)
            .background(color, RoundedCornerShape(EwmTheme.radius.radiusFull)),
    )
}

/**
 * A 1 dp [color] line just inside the edge of a box with corner [radius], drawn over its content: the
 * `swatch-edge` content edge that keeps white and black chips and thumbnails visible on any ground
 * (guide 03 "线与边框"). It never means a state.
 */
internal fun Modifier.contentEdge(color: Color, radius: Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = EwmHairlineWidth.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius((radius.toPx() - stroke / 2f).coerceAtLeast(0f)),
        style = Stroke(stroke),
    )
}

/**
 * The small disc the pages put on a corner of a cell (StickerTile delete, Filmstrip remove and export
 * mark): `icon-pointer` 20, `surface`, a 1 dp `swatch-edge` ring just outside it, its glyph centred.
 */
@Composable
internal fun ContentBadgeDisc(modifier: Modifier = Modifier, ground: Color = EwmTheme.colors.surface, content: @Composable BoxScope.() -> Unit) {
    val edge = EwmTheme.colors.swatchEdge
    Box(
        modifier
            .size(EwmTheme.size.iconPointer)
            .drawBehind {
                val ring = EwmHairlineWidth.toPx()
                drawCircle(edge, radius = size.minDimension / 2f + ring / 2f, style = Stroke(ring))
            }
            .background(ground, CircleShape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * The pointer-only remove badge (StickerTile `delete`, Filmstrip `close`): a [ContentBadgeDisc] with a
 * `target-pointer` 28 hit area; hovered it takes `hover` and the glyph turns `danger`. It is not a Tab
 * stop: the keyboard and screen readers reach the same action another way (the page says which).
 */
@Composable
internal fun ContentRemoveBadge(
    glyph: EwmGlyph,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val colors = EwmTheme.colors
    val ground by animateEwmColorAsState(if (hovered) colors.hover else colors.surface)
    val ink by animateEwmColorAsState(if (hovered) colors.danger else colors.ink)
    Box(
        modifier
            // tabindex="-1" in the page: never a Tab stop.
            .focusProperties { canFocus = false }
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget(),
        contentAlignment = Alignment.Center,
    ) {
        ContentBadgeDisc(ground = ground) {
            EwmIcon(glyph, EwmTheme.size.iconBadge, contentDescription = contentDescription, tint = ink)
        }
    }
}
