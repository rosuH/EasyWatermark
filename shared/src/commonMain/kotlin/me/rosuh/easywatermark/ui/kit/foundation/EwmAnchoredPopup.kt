package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.offset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import me.rosuh.easywatermark.ui.theme.EwmShadowSpec
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import me.rosuh.easywatermark.ui.theme.motionDurationMs

/**
 * Whether a `Popup`'s content is cut off at its bounds on this platform, so a shadow needs room
 * inside the popup (Android: the popup is its own window).
 */
internal expect val ewmPopupClipsToContent: Boolean

/**
 * Whether the platform `Popup` hands its position provider an anchor already shifted by the
 * system-bar insets (skiko's `usePlatformInsets`), so a window-coordinate anchor must be shifted
 * the same way.
 */
internal expect val ewmPopupAnchorExcludesSystemBars: Boolean

/**
 * Popup window properties. [touchable] false: the popup lets every touch through to what is under
 * it (Android `FLAG_NOT_TOUCHABLE`), for display-only layers and for a layer that is leaving.
 * Where [ewmPopupClipsToContent], the window may also extend past the screen edge so the shadow
 * room never pushes the visible box inward.
 */
internal expect fun ewmPopupProperties(focusable: Boolean, dismissible: Boolean, touchable: Boolean): PopupProperties

/**
 * The anchored layer under Tooltip, Popover and Menu (guide 08): a `Popup` placed by
 * [EwmPopupPositionProvider], a visible box of [shape] and [color] with the [shadow] token, which
 * enters as [ewmPopEnter] (fade in and grow from 0.97 on the anchor side, `dur-quick`) and leaves
 * as [ewmPopExit] (fade out, `dur-fast`). It stays composed until the exit fade ends, so drive it
 * with [visible] rather than adding and removing it. From the moment [visible] turns false it
 * takes no input, focus or dismissal: only the fade remains.
 *
 * - [onDismissRequest]: Esc / system back and a press outside close it (Popover, Menu). Null
 *   for a display-only layer (Tooltip): it takes no focus and, on Android, no touches.
 * - [modifier] applies to the visible box (width limits, semantics, test tags); the content is
 *   clipped to [shape]; content colour inside is `ink`.
 * - Place it inside the anchor's layout, or pass [anchorRect] in window coordinates, or
 *   [anchorPoint] (a zero-size anchor at that offset inside the layout it is placed in).
 * - [onAnchorBounds] hears the window bounds of the layout it is placed in at each placement, for
 *   sizing against the anchor (Popover, Menu) without a probe node of the caller's own.
 * - While closed (and its exit has ended) it emits no layout node at all, so it never takes part in
 *   the arrangement of the layout it is placed in (a zero-size child inside `spacedBy` adds a gap).
 *   While open, the platform `Popup` keeps one zero-size node there; place it beside its trigger.
 *
 * Where popups clip (Android) the popup is padded by the shadow's outsets, a tap in that padding
 * counts as outside, and placement keeps clear of the system bars and the keyboard. Focus in and
 * out (first control, back to the trigger) and the component's own keys stay with the component.
 */
@Composable
fun EwmAnchoredPopup(
    visible: Boolean,
    onDismissRequest: (() -> Unit)?,
    shape: RoundedCornerShape,
    color: Color,
    modifier: Modifier = Modifier,
    side: EwmPopupSide = EwmPopupSide.Below,
    align: EwmPopupAlign = EwmPopupAlign.Start,
    gap: Dp = EwmTheme.space.space4,
    anchorRect: IntRect? = null,
    focusable: Boolean = onDismissRequest != null,
    shadow: EwmShadowSpec = EwmTheme.shadow.shadowPopover,
    anchorPoint: IntOffset? = null,
    onAnchorBounds: ((IntRect) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    if (!state.currentState && !state.targetState && state.isIdle) return
    // A layer that can be dismissed (Popover, Menu) holds the keyboard while shown; a Tooltip never.
    EwmModalLayerMark(visible && onDismissRequest != null)

    val padded = ewmPopupClipsToContent
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    // The popup window may extend past the bars and the keyboard (for the shadow), so placement
    // is limited to what the platform would have allowed with clipping on.
    val unusable = if (padded) {
        val safe = WindowInsets.safeDrawing
        EwmPopupInsets(
            safe.getLeft(density, direction),
            safe.getTop(density),
            safe.getRight(density, direction),
            safe.getBottom(density),
        )
    } else {
        EwmPopupInsets.None
    }
    val barsShift = if (ewmPopupAnchorExcludesSystemBars) {
        val bars = WindowInsets.systemBars
        IntOffset(bars.getLeft(density, direction), bars.getTop(density))
    } else {
        IntOffset.Zero
    }
    val anchor = anchorRect?.translate(-barsShift.x, -barsShift.y)
    val provider = rememberPopupPositionProvider(
        side = side,
        align = align,
        gap = gap,
        margin = EwmTheme.space.space8,
        shadow = if (padded) shadow else null,
        anchorRect = anchor,
        unusable = unusable,
        pointInParent = anchorPoint,
        parentShift = barsShift,
    )
    provider.onParentBounds = onAnchorBounds
    val leaving = rememberUpdatedState(!visible)
    val dismiss = rememberUpdatedState(onDismissRequest)
    val dismissible = onDismissRequest != null && visible
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = if (dismissible) ({ dismiss.value?.invoke() }) else null,
        properties = ewmPopupProperties(
            focusable = focusable && visible,
            dismissible = dismissible,
            touchable = onDismissRequest != null && visible,
        ),
    ) {
        val policy = LocalMotionPolicy.current
        val motion = EwmTheme.motion
        val transition = rememberTransition(state, label = "EwmAnchoredPopup")
        val alpha by transition.animateFloat(
            transitionSpec = {
                if (targetState) {
                    ewmTween(policy, motion.durQuick, motion.easeStandard)
                } else {
                    ewmTween(policy, motion.durFast, motion.easeExit)
                }
            },
            label = "alpha",
        ) { if (it) 1f else 0f }
        // Grows from 0.97 on entry only; leaving does not scale, so the reset to 0.97 waits until
        // the fade-out is over.
        val travel = motionAllowsTravel(policy)
        val scale by transition.animateFloat(
            transitionSpec = {
                if (targetState) {
                    ewmTween(policy, motion.durQuick, motion.easeStandard)
                } else {
                    snap(delayMillis = motionDurationMs(policy, motion.durFast))
                }
            },
            label = "scale",
        ) { if (it || !travel) 1f else PopScale }

        val outsets = shadow.outsets()
        val room = if (padded) {
            Modifier
                .then(if (onDismissRequest != null) Modifier.dismissOnTapOutside(outsets, dismiss, leaving) else Modifier)
                .absolutePadding(outsets.left, outsets.top, outsets.right, outsets.bottom)
        } else {
            Modifier
        }
        Box(room) {
            CompositionLocalProvider(LocalEwmContentColor provides EwmTheme.colors.ink) {
                Box(
                    Modifier
                        // The fade and scale layer spans the shadow too: a layer with alpha below 1
                        // is composited offscreen at its own bounds (Android and skiko alike), so a
                        // shadow outside them would vanish during the fade. The popup still only
                        // sees the visible box's size.
                        .overhang(outsets)
                        .graphicsLayer {
                            this.alpha = alpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = provider.transformOrigin.within(outsets, size, this)
                        }
                        .absolutePadding(outsets.left, outsets.top, outsets.right, outsets.bottom),
                ) {
                    Box(
                        modifier
                            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
                            .ignoreInputWhile(leaving)
                            .ewmShadow(shadow, shape)
                            .background(color, shape)
                            .clip(shape),
                    ) { content() }
                }
            }
        }
    }
}

/**
 * Lays out the rest of the chain [room] larger on each side but reports only the inner size to
 * the parent, placing it so the inner box stays where it would be: drawing room without layout room.
 */
private fun Modifier.overhang(room: EwmShadowOutsets): Modifier = layout { measurable, constraints ->
    val l = room.left.roundToPx()
    val t = room.top.roundToPx()
    val r = room.right.roundToPx()
    val b = room.bottom.roundToPx()
    val placeable = measurable.measure(constraints.offset(l + r, t + b))
    val width = (placeable.width - l - r).coerceAtLeast(0)
    val height = (placeable.height - t - b).coerceAtLeast(0)
    layout(width, height) { placeable.place(-l, -t) }
}

/** [this] origin, given as a fraction of the visible box, as a fraction of the larger layer [size]. */
private fun TransformOrigin.within(room: EwmShadowOutsets, size: Size, density: Density): TransformOrigin {
    if (size.width <= 0f || size.height <= 0f) return this
    with(density) {
        val l = room.left.toPx()
        val t = room.top.toPx()
        val w = size.width - l - room.right.toPx()
        val h = size.height - t - room.bottom.toPx()
        return TransformOrigin((l + pivotFractionX * w) / size.width, (t + pivotFractionY * h) / size.height)
    }
}

/** While [leaving], every pointer event and key inside is swallowed before the content sees it. */
private fun Modifier.ignoreInputWhile(leaving: State<Boolean>): Modifier = this
    .onPreviewKeyEvent { leaving.value }
    .pointerInput(leaving) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (leaving.value) event.changes.forEach { it.consume() }
            }
        }
    }

/** Taps in the shadow padding around the visible box (it fills the rest) dismiss the layer. */
private fun Modifier.dismissOnTapOutside(
    room: EwmShadowOutsets,
    dismiss: State<(() -> Unit)?>,
    leaving: State<Boolean>,
): Modifier = pointerInput(room) {
    val left = room.left.toPx()
    val top = room.top.toPx()
    val right = room.right.toPx()
    val bottom = room.bottom.toPx()
    detectTapGestures { at ->
        val inBox = at.x >= left && at.x <= size.width - right && at.y >= top && at.y <= size.height - bottom
        if (!inBox && !leaving.value) dismiss.value?.invoke()
    }
}
