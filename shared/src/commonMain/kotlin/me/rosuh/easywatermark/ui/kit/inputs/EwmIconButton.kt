package me.rosuh.easywatermark.ui.kit.inputs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectableColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmTargetOverhang
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltipPopup
import me.rosuh.easywatermark.ui.kit.overlays.ewmTooltipTrigger
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmTooltipState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * IconButton look: [Plain] (`ink-2`: toolbars, row ends, sheets), [Strong] (`ink`: the way out, 返回 and
 * 关闭, and the editor bars' icon actions beside back, 添加图片 and 关于, so the bar reads in one ink),
 * [Filled] (no panel behind it: stage, beside a text field).
 */
enum class EwmIconButtonVariant { Plain, Strong, Filled }

/** [Small] (28 box, 16 icon) exists only on Pointer density, for actions inside rows; on Touch it draws as [Regular]. */
enum class EwmIconButtonSize { Regular, Small }

/**
 * One icon that performs an action or flips a state (IconButton page). [label] is the accessible
 * name and the tooltip text; it must not change with [checked].
 *
 * - [checked]: non-null makes it a toggle (`Role.Switch`, on = `selected` ground and `accent-text`
 *   glyph, hover and press no longer change it); [onClick] flips the caller's state.
 * - [expanded]: the panel it opens is open; looks like on.
 * - Disabled keeps its own ground (filled stays `field`, on stays `selected`), glyph `ink-3`.
 *
 * It shows its own tooltip ([label], then [shortcut] such as `⌘O` in `ink-2`): on Pointer after
 * `delay-tooltip` of hover or at once on keyboard focus; on Touch while a long press holds, and that
 * press does not run [onClick]. Do not wrap it in `EwmTooltip`. [tooltip] false leaves it out, for
 * a button whose name is already written beside it. The hit area reaches the density's target
 * without growing the layout (the page's `::after`): 40 boxes `space-8` apart in a bar keep
 * targets that touch but do not overlap.
 */
@Composable
fun EwmIconButton(
    icon: EwmGlyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: EwmIconButtonVariant = EwmIconButtonVariant.Plain,
    size: EwmIconButtonSize = EwmIconButtonSize.Regular,
    checked: Boolean? = null,
    expanded: Boolean = false,
    enabled: Boolean = true,
    shortcut: String? = null,
    tooltip: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val metrics = iconButtonMetrics(size, LocalEwmDensity.current)
    val shape = RoundedCornerShape(metrics.radius)
    val on = checked == true || expanded

    // Off: its own ground (field when Filled); on (checked or its menu open): the `selected` ground,
    // painted by the indication so the press hands over to it without a dip. Only a toggle expects
    // its click to turn it on and holds the released press for that.
    val ground = if (variant == EwmIconButtonVariant.Filled) colors.field else Color.Transparent
    val ink = ewmSelectableColor(
        source,
        on,
        rest = if (variant == EwmIconButtonVariant.Strong) colors.ink else colors.ink2,
        active = colors.ink,
        selectedColor = colors.accentText,
        enabled = enabled,
        disabledColor = colors.ink3,
        holdOnRelease = checked != null,
    )
    val indication = rememberEwmSelectableIndication(
        shape,
        on,
        if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None,
        holdOnRelease = checked != null,
    )

    val gesture = if (checked != null) {
        Modifier.toggleable(checked, source, indication = null, enabled = enabled, role = Role.Switch) { onClick() }
            .ewmInteractionGuard(source)
    } else {
        Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
    }
    val tip = if (tooltip) rememberEwmTooltipState(enabled) else null
    Box(
        modifier
            .semantics { contentDescription = label }
            .ewmTargetOverhang()
            .then(if (tip != null) Modifier.ewmTooltipTrigger(tip, enabled, touchLongPress = true) else Modifier)
            .then(gesture)
            .ewmMinimumTarget()
            .size(metrics.box)
            .ewmFocusRing(source, shape)
            .background(animateEwmColorAsState(ground).value, shape)
            .indication(source, indication),
        contentAlignment = Alignment.Center,
    ) {
        EwmIcon(icon, metrics.icon, contentDescription = null, tint = ink)
        if (tip != null) EwmTooltipPopup(tip, label, shortcut)
    }
}

private class IconButtonMetrics(val box: Dp, val icon: Dp, val radius: Dp)

/** IconButton page "尺寸": the radius follows the height (40 and 32 → `radius-md`, 28 → `radius-sm`). */
@Composable
private fun iconButtonMetrics(size: EwmIconButtonSize, density: EwmDensity): IconButtonMetrics {
    val s = EwmTheme.size
    val r = EwmTheme.radius
    return when {
        density != EwmDensity.Pointer -> IconButtonMetrics(s.controlMdTouch, s.iconTouch, r.radiusMd)
        size == EwmIconButtonSize.Small -> IconButtonMetrics(s.controlSmPointer, s.iconInlinePointer, r.radiusSm)
        else -> IconButtonMetrics(s.controlPointer, s.iconPointer, r.radiusMd)
    }
}
