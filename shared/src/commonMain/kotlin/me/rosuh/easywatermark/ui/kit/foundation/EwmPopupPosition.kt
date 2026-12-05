package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import me.rosuh.easywatermark.ui.theme.EwmShadowSpec
import me.rosuh.easywatermark.ui.theme.EwmTheme

/** Which side of the anchor a popup tries first (guide 08 "位置"). */
enum class EwmPopupSide {
    /** Popover, Menu, pointer Tooltip. */
    Below,

    /** Touch Tooltip: a finger covers what is below it. */
    Above,
}

/** How a popup lines up with its anchor across the side it opens on. */
enum class EwmPopupAlign {
    /** Popover and Menu: the anchor's start edge (its right edge in right-to-left). */
    Start,

    /** Tooltip: centred on the anchor. */
    Center,
}

/** Pixel insets of the visible box inside the popup's content (shadow room on Android). */
@Immutable
data class EwmPopupInsets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    companion object {
        val None = EwmPopupInsets()
    }
}

/** Where the visible box goes: [offset] of the popup content in the window, and the side used. */
@Immutable
data class EwmPopupPlacement(val offset: IntOffset, val side: EwmPopupSide)

/**
 * Guide 08 placement, pure. The visible box (the popup content minus [insets]) goes [gap] beyond
 * the anchor on [side]; if it does not fit there and the other side has more room, it flips.
 * Across the side it aligns by [align] (Start follows [direction]). Then it is kept inside the
 * window, [margin] from every edge, on both axes; a box larger than the room keeps to the
 * start / top margin.
 */
fun ewmPlacePopup(
    anchor: IntRect,
    window: IntSize,
    content: IntSize,
    direction: LayoutDirection,
    side: EwmPopupSide,
    align: EwmPopupAlign,
    gap: Int,
    margin: Int,
    insets: EwmPopupInsets = EwmPopupInsets.None,
): EwmPopupPlacement = placePopup(anchor, window, content, direction, side, align, gap, margin, insets, EwmPopupInsets.None)

/**
 * [ewmPlacePopup] inside the window minus [unusable] (system bars, cutout and keyboard where the
 * popup window itself is allowed past them, so the shadow can still hang outside the box).
 */
internal fun placePopup(
    anchor: IntRect,
    window: IntSize,
    content: IntSize,
    direction: LayoutDirection,
    side: EwmPopupSide,
    align: EwmPopupAlign,
    gap: Int,
    margin: Int,
    insets: EwmPopupInsets,
    unusable: EwmPopupInsets,
): EwmPopupPlacement {
    val w = (content.width - insets.left - insets.right).coerceAtLeast(0)
    val h = (content.height - insets.top - insets.bottom).coerceAtLeast(0)
    val areaLeft = unusable.left + margin
    val areaTop = unusable.top + margin
    val areaRight = window.width - unusable.right - margin
    val areaBottom = window.height - unusable.bottom - margin

    val below = areaBottom - (anchor.bottom + gap)
    val above = anchor.top - gap - areaTop
    val used = when (side) {
        EwmPopupSide.Below -> if (h <= below || below >= above) EwmPopupSide.Below else EwmPopupSide.Above
        EwmPopupSide.Above -> if (h <= above || above >= below) EwmPopupSide.Above else EwmPopupSide.Below
    }
    val y = if (used == EwmPopupSide.Below) anchor.bottom + gap else anchor.top - gap - h

    val x = when (align) {
        EwmPopupAlign.Center -> anchor.left + (anchor.width - w) / 2
        EwmPopupAlign.Start -> if (direction == LayoutDirection.Ltr) anchor.left else anchor.right - w
    }

    val visible = IntOffset(x.keepWithin(areaLeft, areaRight - w), y.keepWithin(areaTop, areaBottom - h))
    return EwmPopupPlacement(IntOffset(visible.x - insets.left, visible.y - insets.top), used)
}

private fun Int.keepWithin(min: Int, max: Int): Int = if (max < min) min else coerceIn(min, max)

/**
 * The one [PopupPositionProvider] of Tooltip, Popover and Menu ([ewmPlacePopup]). After each
 * placement it exposes the side used and the matching [transformOrigin] for [ewmPopEnter], as
 * snapshot state. Make it with [rememberEwmPopupPositionProvider].
 *
 * The anchor is the layout the `Popup` is placed in, unless [anchorRect] (window coordinates,
 * e.g. from `onGloballyPositioned { it.boundsInWindow() }`) is given. A context menu at the
 * pointer can pass a zero-size rect at the pointer, or place the `Popup` in a zero-size box there.
 *
 * [pointInParent]: a zero-size anchor at this offset from the top-left of the layout the popup is
 * placed in (a context menu at the pointer). [onParentBounds] hears the window bounds of that
 * layout at every placement ([parentShift] added first: skiko hands the anchor shifted by the
 * system bars): the overlays size themselves from it, so they need no probe node of their own
 * in the caller's layout.
 */
@Stable
class EwmPopupPositionProvider internal constructor(
    private val side: EwmPopupSide,
    private val align: EwmPopupAlign,
    private val gap: Int,
    private val margin: Int,
    private val insets: EwmPopupInsets,
    private val anchorRect: IntRect?,
    private val unusable: EwmPopupInsets = EwmPopupInsets.None,
    private val pointInParent: IntOffset? = null,
    private val parentShift: IntOffset = IntOffset.Zero,
) : PopupPositionProvider {
    /** See the class KDoc. Set by the popup's composition; called during the popup's layout. */
    internal var onParentBounds: ((IntRect) -> Unit)? = null

    /** The side the last placement used; [side] until the popup is first placed. */
    var placedSide: EwmPopupSide by mutableStateOf(side)
        private set

    /** The anchor side of the visible box, the origin of its entry scale (guide 05). */
    var transformOrigin: TransformOrigin by mutableStateOf(originFor(side, LayoutDirection.Ltr))
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        onParentBounds?.invoke(anchorBounds.translate(parentShift))
        val anchor = anchorRect ?: pointInParent?.let { IntRect(anchorBounds.topLeft + it, IntSize.Zero) } ?: anchorBounds
        val placement = placePopup(
            anchor = anchor,
            window = windowSize,
            content = popupContentSize,
            direction = layoutDirection,
            side = side,
            align = align,
            gap = gap,
            margin = margin,
            insets = insets,
            unusable = unusable,
        )
        placedSide = placement.side
        transformOrigin = originFor(placement.side, layoutDirection)
        return placement.offset
    }

    private fun originFor(side: EwmPopupSide, direction: LayoutDirection): TransformOrigin {
        val x = when (align) {
            EwmPopupAlign.Center -> 0.5f
            EwmPopupAlign.Start -> if (direction == LayoutDirection.Ltr) 0f else 1f
        }
        return TransformOrigin(x, if (side == EwmPopupSide.Below) 0f else 1f)
    }
}

/**
 * [EwmPopupPositionProvider] with token defaults: [gap] `space-4` from the anchor, [margin]
 * `space-8` from the window edges. Pass the [shadow] the popup draws when its content is padded
 * for it (as [EwmAnchoredPopup] does on platforms whose popup windows clip).
 */
@Composable
fun rememberEwmPopupPositionProvider(
    side: EwmPopupSide = EwmPopupSide.Below,
    align: EwmPopupAlign = EwmPopupAlign.Start,
    gap: Dp = EwmTheme.space.space4,
    margin: Dp = EwmTheme.space.space8,
    shadow: EwmShadowSpec? = null,
    anchorRect: IntRect? = null,
): EwmPopupPositionProvider = rememberPopupPositionProvider(side, align, gap, margin, shadow, anchorRect, EwmPopupInsets.None)

@Composable
internal fun rememberPopupPositionProvider(
    side: EwmPopupSide,
    align: EwmPopupAlign,
    gap: Dp,
    margin: Dp,
    shadow: EwmShadowSpec?,
    anchorRect: IntRect?,
    unusable: EwmPopupInsets,
    pointInParent: IntOffset? = null,
    parentShift: IntOffset = IntOffset.Zero,
): EwmPopupPositionProvider {
    val density = LocalDensity.current
    return remember(side, align, gap, margin, shadow, anchorRect, unusable, pointInParent, parentShift, density) {
        val insets = if (shadow == null) {
            EwmPopupInsets.None
        } else {
            val o = shadow.outsets()
            with(density) { EwmPopupInsets(o.left.roundToPx(), o.top.roundToPx(), o.right.roundToPx(), o.bottom.roundToPx()) }
        }
        with(density) {
            EwmPopupPositionProvider(side, align, gap.roundToPx(), margin.roundToPx(), insets, anchorRect, unusable, pointInParent, parentShift)
        }
    }
}
