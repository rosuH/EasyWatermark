package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_containers_tools
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.ewmRowPositions
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** One tool of [EwmToolTabs]: the caller's value, its name (always shown) and its glyph. */
@Immutable
class EwmToolTab<out T>(val value: T, val label: String, val icon: EwmGlyph)

/**
 * The tool tabs (design system v21, ToolTabs): the phone dock's bottom bar and the top of a short
 * window's inspector. Every tab is a fifth of the bar, so three tabs (sticker mode) keep the same
 * width and sit centred; tools that do not apply are left out of [tabs], never disabled.
 *
 * Selection follows focus: arrows (in reading direction), Home and End select at once. The group
 * is one Tab stop. [selected] null shows no selected tab (the dock's float mode with its panel
 * closed). Read as tabs with "n of m". The selected tab changes colour over `dur-quick` and never
 * slides. [itemTestTag] tags each tab (the editor's `editorTool-<name>`).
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
    val selectedIndex = tabs.indexOfFirst { it.value == selected }
    // The one tab that takes keyboard focus: the selected one, or the first when none is.
    val positions = remember(tabs.size) { ewmRowPositions(tabs.size) }
    val roving = rememberEwmRovingFocus(tabs.size, ewmRovingAnchor(selectedIndex, tabs.size))
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (density == EwmDensity.Pointer) EwmTheme.size.barPointer else EwmTheme.size.tooltabs),
        contentAlignment = Alignment.Center,
    ) {
        val fifth = (maxWidth - space.space4 * 2) / ToolTabsSlots
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = space.space4)
                .semantics {
                    this.contentDescription = contentDescription
                    collectionInfo = CollectionInfo(rowCount = 1, columnCount = tabs.size)
                }
                .selectableGroup(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                EwmToolTabItem(
                    label = tab.label,
                    icon = tab.icon,
                    selected = index == selectedIndex,
                    onClick = { onSelect(tab.value) },
                    modifier = Modifier
                        .then(if (itemTestTag != null) Modifier.testTag(itemTestTag(tab.value)) else Modifier)
                        .width(fifth)
                        .ewmRovingItem(roving, index, positions, onMove = { onSelect(tabs[it].value) })
                        .semantics {
                            collectionItemInfo = CollectionItemInfo(
                                rowIndex = 0,
                                rowSpan = 1,
                                columnIndex = index,
                                columnSpan = 1,
                            )
                        },
                )
            }
        }
    }
}

/**
 * One tab of [EwmToolTabs] on its own (the state matrix in the catalog): the glyph in its
 * indicator block over the name. Give it its width through [modifier] (a fifth of the bar).
 */
@Composable
fun EwmToolTabItem(
    label: String,
    icon: EwmGlyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val radius = if (pointer) EwmTheme.radius.radiusSm else EwmTheme.radius.radiusMd
    val shape = RoundedCornerShape(radius)
    val iconSize = density.icon
    val pillWidth = iconSize + (if (pointer) space.space12 else space.space16) * 2
    val pillHeight = iconSize + space.space2 * 2
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val ink by animateEwmColorAsState(
        when {
            selected -> colors.accentText
            hovered || pressed -> colors.ink
            else -> colors.ink2
        },
        EwmTheme.motion.durQuick,
    )
    val ground by animateEwmColorAsState(if (selected) colors.selected else Color.Transparent, EwmTheme.motion.durQuick)
    Column(
        modifier
            .selectable(selected, source, indication = null, role = Role.Tab, onClick = onClick)
            .ewmInteractionGuard(source)
            .ewmMinimumTarget()
            .heightIn(min = density.target)
            .ewmFocusRing(source, shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (pointer) space.space2 else space.space4, Alignment.CenterVertically),
    ) {
        Box(
            Modifier
                .size(pillWidth, pillHeight)
                .background(ground, shape)
                .indication(source, rememberEwmIndication(shape, if (selected) EwmStateLayer.None else EwmStateLayer.Neutral)),
            contentAlignment = Alignment.Center,
        ) {
            EwmIcon(icon, iconSize, contentDescription = null, tint = ink)
        }
        FitLabel(label, EwmTheme.type.labelSm, ink)
    }
}

/** Tab slots per bar: a tab is always a fifth, whatever the number of tools. */
private const val ToolTabsSlots = 5

/**
 * ToolTabs page: a label too long for its fifth shrinks one step at a time down to this size. The
 * sticker row's special tiles reuse the same floor and step (their names share a dock-wide cell).
 */
internal val LabelMinFontSize = 10.sp
internal val LabelFontStep = 1.sp

/**
 * The tab name: one line at `label-sm`, stepping down to [LabelMinFontSize] while it does not fit
 * its tab (never cut with "…", never wrapped).
 */
@Composable
private fun FitLabel(text: String, style: TextStyle, color: Color) {
    EwmText(
        text,
        // space-2 each side: neighbouring names stay at least 4 apart in long languages.
        Modifier.fillMaxWidth().padding(horizontal = EwmTheme.space.space2),
        style = style,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        autoSize = TextAutoSize.StepBased(minFontSize = LabelMinFontSize, maxFontSize = style.fontSize, stepSize = LabelFontStep),
    )
}
