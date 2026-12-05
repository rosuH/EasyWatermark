package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_containers_tools
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmRowPositions
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectClick
import me.rosuh.easywatermark.ui.kit.foundation.ewmSelectableColor
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** One tool of [EwmToolTabs]: the caller's value, its name (always shown) and its glyph. */
@Immutable
class EwmToolTab<out T>(val value: T, val label: String, val icon: EwmGlyph)

/**
 * The tool tabs (design system v21, ToolTabs): the phone dock's bottom bar and the top of a short
 * window's inspector. Each tab is a fill (icon over name); the selected one is the whole fill in
 * `selected` with `accent-text` ink. The bar keeps the panel's gutter at both ends (density
 * `gutter`: `space-16` touch, `space-12` pointer), so the first and last fill line up with the
 * controls above; fills stand `space-4` apart and `space-4` clear of the bar's top and bottom. A
 * fill is a fifth of what is left after the gutters and the four gaps, so three tabs (sticker mode)
 * keep the same width and sit centred; tools that do not apply are left out of [tabs], never
 * disabled.
 *
 * Every tab's hit area is its whole slot: the fill, half the gap on each side and the bar's full
 * height; the first and last slot run out to the bar's edges, so nothing on the bar is dead.
 *
 * Selection follows focus: arrows (in reading direction), Home and End select at once. The group
 * is one Tab stop. [selected] null shows no selected tab (the dock's float mode with its panel
 * closed). Read as tabs with "n of m". A fill changes colour over `dur-quick` and never slides.
 * [itemTestTag] tags each tab's slot (the editor's `editorTool-<name>`).
 */
@Composable
fun <T> EwmToolTabs(
    tabs: List<EwmToolTab<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(Res.string.ewm_containers_tools),
    itemTestTag: ((T) -> String)? = null,
) {
    val density = LocalEwmDensity.current
    val space = EwmTheme.space
    val bar = if (density == EwmDensity.Pointer) EwmTheme.size.barPointer else EwmTheme.size.tooltabs
    val selectedIndex = tabs.indexOfFirst { it.value == selected }
    // The one tab that takes keyboard focus: the selected one, or the first when none is.
    val positions = remember(tabs.size) { ewmRowPositions(tabs.size) }
    val roving = rememberEwmRovingFocus(tabs.size, ewmRovingAnchor(selectedIndex, tabs.size))
    val dockMax = EwmTheme.size.dockMax
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .heightIn(min = bar),
        contentAlignment = Alignment.Center,
    ) {
        val px = LocalDensity.current
        val barWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else with(px) { dockMax.roundToPx() }
        val slots = with(px) { toolTabSlots(barWidth, tabs.size, density.gutter.toPx(), space.space4.toPx()) }
        Row(
            Modifier
                .fillMaxWidth()
                .semantics {
                    this.contentDescription = contentDescription
                    collectionInfo = CollectionInfo(rowCount = 1, columnCount = tabs.size)
                }
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                val slot = slots[index]
                EwmToolTabItem(
                    label = tab.label,
                    icon = tab.icon,
                    selected = index == selectedIndex,
                    onClick = { onSelect(tab.value) },
                    modifier = Modifier
                        .then(if (itemTestTag != null) Modifier.testTag(itemTestTag(tab.value)) else Modifier)
                        .width(with(px) { slot.width.toDp() })
                        .ewmRovingItem(roving, index, positions, onMove = { onSelect(tabs[it].value) })
                        .semantics {
                            collectionItemInfo = CollectionItemInfo(
                                rowIndex = 0,
                                rowSpan = 1,
                                columnIndex = index,
                                columnSpan = 1,
                            )
                        },
                    insetStart = with(px) { slot.fillStart.toDp() },
                    insetEnd = with(px) { slot.fillEnd.toDp() },
                )
            }
        }
    }
}

/**
 * One tab of [EwmToolTabs] on its own (the state matrix in the catalog). This is the tab's slot,
 * its hit area: give it its width through [modifier]. The fill stands [insetStart] and [insetEnd]
 * inside the slot (half the gap, `space-2`, by default; the bar's outermost tabs also take the
 * gutter) and `space-4` clear of its top and bottom.
 *
 * The fill is what the selectable indication paints: rest transparent with `ink-2`; hover (pointer
 * only) `hover` and pressed `pressed` with `ink`; selected `selected` with `accent-text`, unchanged by
 * hover and press. A tap hands the pressed fill to the selected one in one continuous colour. The
 * keyboard focus ring is drawn on the inside of the fill's edge, following its radius, so it never
 * fills the gap to a neighbour. Touch: a 52-high fill (`radius-lg`) holding `space-4`, the 24 icon,
 * `space-2`, the name and `space-4` + `space-2`. Pointer: 40 high (`radius-md`), `space-2`, the 20
 * icon, the name, `space-2`.
 */
@Composable
fun EwmToolTabItem(
    label: String,
    icon: EwmGlyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    insetStart: Dp = EwmTheme.space.space2,
    insetEnd: Dp = EwmTheme.space.space2,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val bar = if (pointer) EwmTheme.size.barPointer else EwmTheme.size.tooltabs
    val shape = RoundedCornerShape(if (pointer) EwmTheme.radius.radiusMd else EwmTheme.radius.radiusLg)
    // The ink follows the fill: one continuous colour through a tap (pressed, then selected).
    val ink = ewmSelectableColor(source, selected, rest = colors.ink2, active = colors.ink, selectedColor = colors.accentText)
    Box(
        modifier
            .selectable(selected, source, indication = null, role = Role.Tab, onClick = ewmSelectClick(selected, onClick = onClick))
            .ewmInteractionGuard(source)
            .ewmMinimumTarget()
            .heightIn(min = bar)
            .padding(start = insetStart, end = insetEnd, top = space.space4, bottom = space.space4),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .testTag(EwmToolTabFillTag)
                .fillMaxWidth()
                .heightIn(min = bar - space.space4 * 2)
                .ewmFocusRing(source, shape, inset = true)
                .indication(source, rememberEwmSelectableIndication(shape, selected))
                // The name keeps at least space-2 clear of the fill's sides.
                .padding(
                    start = space.space2,
                    end = space.space2,
                    top = if (pointer) space.space2 else space.space4,
                    bottom = if (pointer) space.space2 else space.space4 + space.space2,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EwmIcon(icon, density.icon, contentDescription = null, Modifier.testTag(EwmToolTabIconTag), tint = ink)
            if (!pointer) Spacer(Modifier.height(space.space2))
            FitLabel(label, EwmTheme.type.labelSm, ink)
        }
    }
}

/** Test tag on each tab's fill (the painted block inside the slot). */
internal const val EwmToolTabFillTag = "ewm-tool-tab-fill"

/** Test tag on each tab's icon. */
internal const val EwmToolTabIconTag = "ewm-tool-tab-icon"

/** Fills per bar: a fill is always a fifth of the room after the gutters and gaps, whatever the number of tools. */
private const val ToolTabsSlots = 5

/** One tab's slot in pixels: its width and how far its fill stands inside it at the start and the end. */
@Immutable
internal class ToolTabSlot(val width: Int, val fillStart: Int, val fillEnd: Int)

/**
 * The slots of [count] tabs across a bar [width] px wide, in reading order. Fills are
 * (width - 2 × [gutter] - 4 × [gap]) / 5 and [gap] apart, the group centred (with five tabs its
 * outer edges are on the gutters). Each fill edge is rounded to a pixel on its own, so the last
 * fill ends exactly on the gutter. Neighbouring slots meet in the middle of the gap; the first and
 * last run out to the bar's edges.
 */
internal fun toolTabSlots(width: Int, count: Int, gutter: Float, gap: Float): List<ToolTabSlot> {
    if (count <= 0) return emptyList()
    val fill = ((width - 2 * gutter - (ToolTabsSlots - 1) * gap) / ToolTabsSlots).coerceAtLeast(0f)
    val first = (width - (count * fill + (count - 1) * gap)) / 2f
    fun fillStart(index: Int) = first + index * (fill + gap)
    val bounds = IntArray(count + 1) { i ->
        when (i) {
            0 -> 0
            count -> width
            else -> (fillStart(i) - gap / 2f).roundToInt()
        }
    }
    return List(count) { i ->
        val start = fillStart(i).roundToInt()
        val end = (fillStart(i) + fill).roundToInt()
        ToolTabSlot(
            width = bounds[i + 1] - bounds[i],
            fillStart = (start - bounds[i]).coerceAtLeast(0),
            fillEnd = (bounds[i + 1] - end).coerceAtLeast(0),
        )
    }
}

/**
 * ToolTabs page: a label too long for its fill shrinks one step at a time down to this size. The
 * sticker row's special tiles reuse the same floor and step (their names share a dock-wide cell).
 */
internal val LabelMinFontSize = 10.sp
internal val LabelFontStep = 1.sp

/** The name's line box stays `label-sm`'s 16 whatever the step, so a shrunk name does not move. */
private val LabelLineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/**
 * The tab name: one line at `label-sm`, centred, stepping down to [LabelMinFontSize] while it does
 * not fit the fill's inner width; still too long there, it ends in "…" inside the fill (never
 * wrapped, never past the fill). The full name stays the tab's accessible text.
 */
@Composable
private fun FitLabel(text: String, style: TextStyle, color: Color) {
    EwmText(
        text,
        Modifier.fillMaxWidth(),
        style = style.copy(lineHeightStyle = LabelLineHeightStyle),
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = LabelMinFontSize, maxFontSize = style.fontSize, stepSize = LabelFontStep),
    )
}
