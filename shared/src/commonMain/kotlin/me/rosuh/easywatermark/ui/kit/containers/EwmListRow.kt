package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/** The optional value of a row: a number in the mono `value` face (a version) or text in `body-sm` (a licence name). */
@Immutable
sealed interface EwmListRowValue {
    val text: String

    /** Digits, read left to right in RTL too: `value` / `value-sm`. */
    data class Number(override val text: String) : EwmListRowValue

    /** Words: `body-sm`. */
    data class Text(override val text: String) : EwmListRowValue
}

/** The trailing mark, chosen by where the row goes (ListRow "末端记号"). */
enum class EwmListRowTrailing {
    /** Acts in place, or hands over to another app of the system (store, mail). */
    None,

    /** `caret-right`: the next page inside the app. */
    Chevron,

    /** `external`: leaves the app (a web page). */
    External,
}

/**
 * One line of a page list (design system v21, ListRow): About, settings, open-source licences.
 * Optional leading [icon] (`ink-2`, the density's icon), the [title] (`body` / pointer `body-sm`,
 * never cut), an optional [value] and a [trailing] mark. Title and value share one wrapping line:
 * the value sits at the end while both fit and drops under the title when they do not.
 *
 * `row-touch` 48 high on touch (padding `space-12`), 36 on pointer (`row-pointer` + `space-8`);
 * it grows with the font size. A row with [onClick] gets the inset hover / pressed fill
 * (`radius-md` / `radius-sm`) and the focus ring; without it, the row only shows. Disabled:
 * everything `ink-3`, no fill. Rows are separated by space, never lines.
 */
@Composable
fun EwmListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: EwmGlyph? = null,
    value: EwmListRowValue? = null,
    trailing: EwmListRowTrailing = EwmListRowTrailing.None,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    val gesture = if (onClick != null) {
        Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
    } else {
        Modifier
    }
    RowFrame(
        modifier = modifier.then(gesture),
        source = source,
        shape = shape,
        interactive = onClick != null && enabled,
        ring = onClick != null,
        enabled = enabled,
        icon = icon,
        title = title,
        value = value,
    ) {
        val glyph = when (trailing) {
            EwmListRowTrailing.None -> null
            EwmListRowTrailing.Chevron -> EwmIcons.CaretRight
            EwmListRowTrailing.External -> EwmIcons.External
        }
        if (glyph != null) {
            EwmIcon(glyph, LocalEwmDensity.current.iconInline, contentDescription = null, tint = secondaryInk(enabled))
        }
    }
}

/**
 * A switch row (ListRow "开关行"): the whole row is one switch named by [title]; a tap anywhere
 * toggles it, Space on pointer. [switch] defaults to the specified one: the kit's `EwmSwitch` with
 * `onCheckedChange = null` (the row handles input) and the row's interaction source, so the switch
 * draws the keyboard focus ring (the row draws none). The row keeps its height: on touch the 32
 * switch overlaps the row's padding by 4 above and below.
 */
@Composable
fun EwmListSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: EwmGlyph? = null,
    enabled: Boolean = true,
    switch: @Composable (interactionSource: MutableInteractionSource) -> Unit = { source ->
        EwmSwitch(checked, onCheckedChange = null, enabled = enabled, interactionSource = source)
    },
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val shape = RoundedCornerShape(density.radius)
    val size = EwmTheme.size
    val space = EwmTheme.space
    // How much the touch switch is taller than the row's content box (row-touch minus its padding).
    val overlap = size.controlSmTouch - (size.rowTouch - space.space12 * 2)
    RowFrame(
        modifier = modifier
            .toggleable(checked, source, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .ewmInteractionGuard(source),
        source = source,
        shape = shape,
        interactive = enabled,
        ring = false,
        enabled = enabled,
        icon = icon,
        title = title,
        value = null,
    ) {
        Box(
            if (density == EwmDensity.Touch) {
                Modifier.layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    val reported = (p.height - overlap.roundToPx()).coerceAtLeast(0)
                    layout(p.width, reported) { p.place(0, (reported - p.height) / 2) }
                }
            } else {
                Modifier
            },
        ) { switch(source) }
    }
}

/**
 * A run of rows with an optional header (ListRowGroup): the [title] in `label` (pointer
 * `label-sm`), `ink-2`, aligned with the rows' icons, and an optional [action] at its end (an
 * IconButton, its name in a Tooltip; never a text button). Put groups `space-16` apart.
 */
@Composable
fun EwmListRowGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val space = EwmTheme.space
    Column(modifier.fillMaxWidth()) {
        if (title != null || action != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = if (pointer) space.space4 else space.space8)
                    .heightIn(min = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlSmTouch)
                    .padding(horizontal = space.space8),
                horizontalArrangement = Arrangement.spacedBy(space.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EwmText(
                    title.orEmpty(),
                    Modifier.weight(1f).semantics { heading() },
                    style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label,
                    color = EwmTheme.colors.ink2,
                )
                action?.invoke()
            }
        }
        content()
    }
}

@Composable
private fun secondaryInk(enabled: Boolean) = if (enabled) EwmTheme.colors.ink2 else EwmTheme.colors.ink3

@Composable
private fun RowFrame(
    modifier: Modifier,
    source: MutableInteractionSource,
    shape: RoundedCornerShape,
    interactive: Boolean,
    ring: Boolean,
    enabled: Boolean,
    icon: EwmGlyph?,
    title: String,
    value: EwmListRowValue?,
    trailing: @Composable () -> Unit,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val space = EwmTheme.space
    val colors = EwmTheme.colors
    val ink = if (enabled) colors.ink else colors.ink3
    Row(
        modifier
            .ewmMinimumTarget()
            .fillMaxWidth()
            .heightIn(min = density.row)
            .then(if (ring) Modifier.ewmFocusRing(source, shape) else Modifier)
            .indication(source, rememberEwmIndication(shape, if (interactive) EwmStateLayer.Neutral else EwmStateLayer.None))
            .padding(horizontal = space.space8, vertical = if (pointer) space.space8 else space.space12),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) space.space12 else space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) EwmIcon(icon, density.icon, contentDescription = null, tint = secondaryInk(enabled))
        CompositionLocalProvider(LocalEwmContentColor provides ink) {
            TitleAndValue(title, value, enabled, Modifier.weight(1f))
        }
        trailing()
    }
}

/**
 * Title and value in one wrapping line box: value at the end on the first line's baseline while
 * both fit at their natural widths; otherwise the title takes the whole width and the value goes
 * under it, at the start.
 */
@Composable
private fun TitleAndValue(title: String, value: EwmListRowValue?, enabled: Boolean, modifier: Modifier) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val type = EwmTheme.type
    val gap = EwmTheme.space.space12
    Layout(
        modifier = modifier,
        content = {
            EwmText(title, style = if (pointer) type.bodySm else type.body)
            if (value != null) {
                val style = when (value) {
                    is EwmListRowValue.Number -> (if (pointer) type.valueSm else type.value).copy(textDirection = TextDirection.Ltr)
                    is EwmListRowValue.Text -> type.bodySm
                }
                EwmText(value.text, style = style, color = secondaryInk(enabled))
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (measurables.size == 1) {
            val t = measurables[0].measure(loose)
            return@Layout layout(t.width.coerceAtLeast(constraints.minWidth), t.height) { t.placeRelative(0, 0) }
        }
        val gapPx = gap.roundToPx()
        val titleNatural = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
        val valueNatural = measurables[1].maxIntrinsicWidth(Constraints.Infinity)
        if (titleNatural + gapPx + valueNatural <= width) {
            val v = measurables[1].measure(loose)
            val t = measurables[0].measure(loose.copy(maxWidth = (width - gapPx - v.width).coerceAtLeast(0)))
            val tb = t[FirstBaseline]
            val vb = v[FirstBaseline]
            val top = maxOf(tb, vb)
            val height = maxOf(top - tb + t.height, top - vb + v.height)
            layout(width, height) {
                t.placeRelative(0, top - tb)
                v.placeRelative(width - v.width, top - vb)
            }
        } else {
            val t = measurables[0].measure(loose)
            val v = measurables[1].measure(loose)
            layout(width, t.height + v.height) {
                t.placeRelative(0, 0)
                v.placeRelative(0, t.height)
            }
        }
    }
}
