package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_back
import me.rosuh.easywatermark.shared.generated.resources.ewm_containers_collapsed
import me.rosuh.easywatermark.shared.generated.resources.ewm_containers_expanded
import me.rosuh.easywatermark.shared.generated.resources.ewm_containers_inspector
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmDrillTransform
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmPanelSwitch
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource

/** The inspector's three widths, picked by the screen from the window width (`bp-inspector-m` 1280, `bp-inspector-l` 1920). */
enum class EwmInspectorWidth {
    /** `inspector-s` 320: windows 600–1279. */
    S,

    /** `inspector-m` 360: 1280–1919. */
    M,

    /** `inspector-l` 400: ≥ 1920. */
    L,
    ;

    val width: Dp
        get() = when (this) {
            S -> EwmTheme.size.inspectorS
            M -> EwmTheme.size.inspectorM
            L -> EwmTheme.size.inspectorL
        }
}

/** One group of the inspector: the caller's tool value, its name and glyph (the same as its tool tab). */
@Immutable
class EwmInspectorSection<out T>(val value: T, val title: String, val icon: EwmGlyph)

/**
 * The settings panel of large windows (design system v21, Inspector): the tools as [sections],
 * all open, in the dock's order with the same names and glyphs; `surface`, a 1 px `line` on the
 * start edge (towards the stage) and between groups, no cards or shadows. Only the body scrolls;
 * it shows the inspector's own scroll mark instead of a native scroll bar.
 *
 * - [collapsible] (windows narrower than `bp-wide` 1440): a group's header is a button that folds
 *   it (Enter and Space too); [isExpanded] / [onExpandedChange] keep the state (the screen keeps it
 *   for the session). Folding is instant; opening fades the content in over `dur-quick` and the
 *   groups below move at once; the caret turns over `dur-quick`. Wide windows: plain headers.
 * - [headerTrailing]: the group's way of working at the end of its title row (内容: 文字 / 贴纸,
 *   平铺: 重复 / 单个 — an `EwmSegmentedControl(fill = false)`); emit nothing for other groups.
 * - [content]: the group's rows ([EwmInspectorRow], [EwmInspectorSubhead], [EwmInspectorList]).
 * - Take-over: while [pageKey] is not null, [page] (an [EwmInspectorPage]: export, or the touch
 *   font list) replaces the groups, coming in `space-16` from the end; back brings the groups in
 *   from the start (`dur-panel`); the level that is left goes at once.
 *
 * [EwmInspectorDefaults] builds the page back button, a subhead's action and the 导出 commit slot.
 *
 * [width] is one of the three; a width in [modifier] wins (the touch tabbed variant uses 320 minus
 * the safe area). [revealScrollMark] shows the scroll mark at rest (static previews only).
 * [groupModifier] goes on each group's own box (title row and rows; the screen tags it and reads
 * where it sits in the scrolling column). [footer], when not null, is pinned under the scrolling
 * groups in an [EwmInspectorFooter] (sticker manage mode's 删除（n）); a page covers it.
 */
@Composable
fun <T> EwmInspector(
    sections: List<EwmInspectorSection<T>>,
    modifier: Modifier = Modifier,
    width: EwmInspectorWidth = EwmInspectorWidth.S,
    collapsible: Boolean = true,
    isExpanded: (T) -> Boolean = { true },
    onExpandedChange: (T, Boolean) -> Unit = { _, _ -> },
    pageKey: Any? = null,
    scrollState: ScrollState = rememberScrollState(),
    revealScrollMark: Boolean = false,
    headerTrailing: @Composable RowScope.(T) -> Unit = {},
    groupModifier: (T) -> Modifier = { Modifier },
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    page: @Composable () -> Unit = {},
    content: @Composable ColumnScope.(T) -> Unit,
) {
    InspectorFrame(modifier, width) { hovered ->
        DrillSwitch(pageKey, page) {
            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .ewmScrollMark(scrollState, hovered, revealScrollMark)
                        .verticalScroll(scrollState),
                ) {
                    sections.forEachIndexed { index, section ->
                        val expanded = !collapsible || isExpanded(section.value)
                        InspectorGroup(
                            section = section,
                            collapsible = collapsible,
                            expanded = expanded,
                            last = index == sections.lastIndex,
                            onExpandedChange = { onExpandedChange(section.value, it) },
                            trailing = { headerTrailing(section.value) },
                            modifier = groupModifier(section.value),
                            content = { content(section.value) },
                        )
                    }
                }
                if (footer != null) EwmInspectorFooter(content = footer)
            }
        }
    }
}

/**
 * The inspector of short windows (height < `bp-short` 560, width ≥ 600; Inspector `--tabbed`):
 * [EwmToolTabs] on top, one tool's [panel] (the group's content without its header; the way of
 * working goes back to the panel's first row, as on the phone), [footer] pinned below (the commit
 * slot: `EwmButton(Primary, Lg, block)` "导出"). A [page] takes the whole column, tabs and footer
 * included. [tabTestTag] tags each tab (the dock's `editorTool-<name>`).
 */
@Composable
fun <T> EwmInspectorTabbed(
    tabs: List<EwmToolTab<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    width: EwmInspectorWidth = EwmInspectorWidth.S,
    pageKey: Any? = null,
    scrollState: ScrollState = rememberScrollState(),
    revealScrollMark: Boolean = false,
    footer: @Composable ColumnScope.() -> Unit = {},
    tabTestTag: ((T) -> String)? = null,
    page: @Composable () -> Unit = {},
    panel: @Composable ColumnScope.(T) -> Unit,
) {
    val panelSwitch = ewmPanelSwitch()
    InspectorFrame(modifier, width) { hovered ->
        DrillSwitch(pageKey, page) {
            Column(Modifier.fillMaxSize()) {
                EwmToolTabs(tabs, selected, onSelect, itemTestTag = tabTestTag)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .ewmScrollMark(scrollState, hovered, revealScrollMark)
                        .verticalScroll(scrollState),
                ) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = { panelSwitch },
                        label = "EwmInspectorTabbedPanel",
                    ) { tool ->
                        // The dock's panel rhythm (rows 0 apart, space-8 above and below): one look in
                        // portrait, split screen and landscape.
                        Column(Modifier.fillMaxWidth().ewmDockPanelPadding()) { panel(tool) }
                    }
                }
                EwmInspectorFooter(content = footer)
            }
        }
    }
}

/**
 * A level of the inspector over its groups (Inspector `__page`): export, or the touch font list.
 * A bar (`bar-touch` 52 / `bar-pointer` 48, `line` below) with [navigation] — the ‹ back,
 * `EwmIconButton(CaretLeft, Strong)`, `aria-disabled` while an export runs (then Esc cancels the
 * export: the host's) — the [title] and [actions] (IconButtons at its end: a list's pencil or +);
 * the scrolling [content] (vertical padding `space-8`; rows bring their own gutter); an optional
 * pinned [footer] (progress, cancel).
 *
 * [titleContent], when not null, takes the place of the title and [actions] (a list's own header,
 * such as the sticker library's manage bar). [contentScrolls] false gives [content] the page's
 * bounded height without the page's scrolling and padding: for content that scrolls itself (a
 * lazy list, a dock list body).
 */
@Composable
fun EwmInspectorPage(
    title: String,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    revealScrollMark: Boolean = false,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleContent: (@Composable RowScope.() -> Unit)? = null,
    contentScrolls: Boolean = true,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalEwmDensity.current
    val space = EwmTheme.space
    val line = EwmTheme.colors.line
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Column(modifier.fillMaxSize().hoverable(source)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (density == EwmDensity.Pointer) EwmTheme.size.barPointer else EwmTheme.size.barTouch)
                .ewmHairline(EwmEdge.Bottom, line)
                // The back icon button sits space-8 from the edge, its glyph on the gutter.
                .padding(start = if (navigation != null) space.space8 else density.gutter, end = space.space4),
            horizontalArrangement = Arrangement.spacedBy(space.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navigation?.invoke()
            if (titleContent != null) {
                titleContent()
            } else {
                EwmText(title, Modifier.weight(1f).semantics { heading() }, style = EwmTheme.type.title)
                actions()
            }
        }
        if (contentScrolls) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .ewmScrollMark(scrollState, hovered, revealScrollMark)
                    .verticalScroll(scrollState)
                    .padding(vertical = space.space8),
                content = content,
            )
        } else {
            Column(Modifier.fillMaxWidth().weight(1f), content = content)
        }
        if (footer != null) EwmInspectorFooter(content = footer)
    }
}

/** The specified buttons of the inspector's slots (Inspector page). */
object EwmInspectorDefaults {
    /**
     * [EwmInspectorPage.navigation]: ‹ back, `EwmIconButton(caret-left, Strong)`; [enabled] false
     * while an export runs (then Esc cancels the export: the host's).
     */
    @Composable
    fun PageBackButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: String = stringResource(Res.string.cd_back)) {
        EwmIconButton(EwmIcons.CaretLeft, label, onClick, modifier, variant = EwmIconButtonVariant.Strong, enabled = enabled)
    }

    /** [EwmInspectorSubhead.action]: an `EwmIconButton` `--small` ("添加模板" with `plus`). */
    @Composable
    fun SubheadButton(icon: EwmGlyph, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
        EwmIconButton(icon, label, onClick, modifier, size = EwmIconButtonSize.Small)
    }

    /** The commit slot of [EwmInspectorTabbed.footer] and of an export page: 导出, a primary lg block `EwmButton` with its icon. */
    @Composable
    fun ExportButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shortcut: String? = null) {
        EwmButton(
            text,
            onClick,
            modifier,
            variant = EwmButtonVariant.Primary,
            size = EwmButtonSize.Lg,
            fill = true,
            icon = EwmIcons.Export,
            enabled = enabled,
            shortcut = shortcut,
        )
    }
}

/** The inspector's pinned bottom (export progress and cancel, the short window's 导出): `line` above, `space-12` top, gutter elsewhere, items `space-12` apart. */
@Composable
fun EwmInspectorFooter(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val gutter = LocalEwmDensity.current.gutter
    val space = EwmTheme.space
    val line = EwmTheme.colors.line
    Column(
        modifier
            .fillMaxWidth()
            .ewmHairline(EwmEdge.Top, line)
            .padding(start = gutter, end = gutter, top = space.space12, bottom = gutter),
        verticalArrangement = Arrangement.spacedBy(space.space12),
        content = content,
    )
}

/**
 * One control row of an inspector group: at least the density's row (48 / 32), items `space-8`
 * apart. Controls that bring their name fill it with `weight(1f)`; a control without one follows
 * an [EwmInspectorLabel]. A button in a row keeps its one-line label; the row's text gives way.
 */
@Composable
fun EwmInspectorRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = LocalEwmDensity.current.row),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The label column of a row whose control has none: `inspector-label` 64 wide (the Slider's label column too), `label-sm`, `ink-2`, wraps. */
@Composable
fun EwmInspectorLabel(text: String, modifier: Modifier = Modifier) {
    EwmText(text, modifier.width(EwmTheme.size.inspectorLabel), style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2)
}

/** A heading inside a group (模板列表) with an optional [action] at its end (`EwmIconButton(Plus, small)` "添加模板"). */
@Composable
fun EwmInspectorSubhead(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = EwmTheme.space.space4)
            .heightIn(min = LocalEwmDensity.current.row),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmText(title, Modifier.weight(1f).semantics { heading() }, style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2)
        action?.invoke()
    }
}

/**
 * A list inside a group (the template list): shows at most [maxVisibleRows] rows (a two-line row
 * counts as one and is never squeezed); a longer list scrolls inside that height with the
 * inspector's scroll mark. Children are the rows, stacked.
 */
@Composable
fun EwmInspectorList(
    modifier: Modifier = Modifier,
    maxVisibleRows: Int = InspectorListRows,
    scrollState: ScrollState = rememberScrollState(),
    revealScrollMark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .hoverable(source)
            .ewmScrollMark(scrollState, hovered, revealScrollMark),
        content = {
            Layout(content, Modifier.verticalScroll(scrollState), remember(maxVisibleRows) { CappedRowsPolicy(maxVisibleRows) })
        },
    ) { measurables, constraints ->
        val list = measurables.first()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else list.maxIntrinsicWidth(Constraints.Infinity)
        // CappedRowsPolicy answers its min intrinsic height with the first rows' heights: the viewport.
        val cap = list.minIntrinsicHeight(width)
        val viewport = minOf(cap, constraints.maxHeight).coerceAtLeast(constraints.minHeight)
        val p = list.measure(constraints.copy(minHeight = minOf(constraints.minHeight, viewport), maxHeight = viewport))
        layout(p.width, p.height) { p.place(0, 0) }
    }
}

/** Inspector page, private: the template list shows five rows. */
private const val InspectorListRows = 5

/** Rows stacked like a Column; its min intrinsic height is the first [rows] rows (the capped viewport). */
private class CappedRowsPolicy(private val rows: Int) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val child = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(child) }
        val width = (placeables.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = placeables.sumOf { it.height }.coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(width, height) {
            var y = 0
            placeables.forEach {
                it.placeRelative(0, y)
                y += it.height
            }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables.take(rows).sumOf { it.maxIntrinsicHeight(width) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables.sumOf { it.maxIntrinsicHeight(width) }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(Constraints.Infinity) } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
}

/** The inspector's own box: width, `surface`, the start-edge `line`, hover tracking for the scroll mark. */
@Composable
private fun InspectorFrame(modifier: Modifier, width: EwmInspectorWidth, content: @Composable (hovered: Boolean) -> Unit) {
    val colors = EwmTheme.colors
    val line = colors.line
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val label = stringResource(Res.string.ewm_containers_inspector)
    Box(
        modifier
            .width(width.width)
            .fillMaxHeight()
            .semantics { contentDescription = label }
            .hoverable(source)
            .background(colors.surface)
            .ewmHairline(EwmEdge.Start, line)
            .padding(start = EwmHairlineWidth),
    ) { content(hovered) }
}

/**
 * The groups, or a page over them. The incoming level fades in moving `space-16` (from the end
 * going in, from the start coming back); the level that is left disappears at once.
 */
@Composable
private fun DrillSwitch(pageKey: Any?, page: @Composable () -> Unit, groups: @Composable () -> Unit) {
    val forward = ewmDrillTransform(forward = true)
    val back = ewmDrillTransform(forward = false)
    AnimatedContent(
        targetState = pageKey,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { if (targetState != null) forward else back },
        label = "EwmInspectorDrill",
    ) { key ->
        if (key != null) page() else groups()
    }
}

@Composable
private fun <T> InspectorGroup(
    section: EwmInspectorSection<T>,
    collapsible: Boolean,
    expanded: Boolean,
    last: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    trailing: @Composable RowScope.() -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val space = EwmTheme.space
    val line = EwmTheme.colors.line
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (last) {
                    Modifier
                } else {
                    Modifier.ewmHairline(EwmEdge.Bottom, line)
                },
            )
            .padding(bottom = if (!expanded) 0.dp else if (pointer) space.space12 else space.space16),
    ) {
        GroupHeader(
            toggle = { GroupToggle(section, collapsible, expanded, onExpandedChange, Modifier.fillMaxWidth()) },
            trailing = { Row(verticalAlignment = Alignment.CenterVertically, content = trailing) },
        )
        AnimatedVisibility(visible = expanded, enter = ewmFadeIn(), exit = ExitTransition.None, label = "EwmInspectorGroup") {
            Column(
                // Pointer: a way of working fills the title row to 2 dp from its bottom; without the
                // room it runs into a field of the same fill below it.
                Modifier.fillMaxWidth().padding(start = density.gutter, end = density.gutter, top = if (pointer) space.space4 else 0.dp),
                verticalArrangement = Arrangement.spacedBy(space.space4),
                content = content,
            )
        }
    }
}

/**
 * A group's title row: the toggle fills it up to `space-4` from the end; a way of working, when
 * there is one, follows `space-4` after the toggle and ends on the content's edge (gutter).
 */
@Composable
private fun GroupHeader(toggle: @Composable () -> Unit, trailing: @Composable () -> Unit) {
    val space = EwmTheme.space
    val gutter = LocalEwmDensity.current.gutter
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box { toggle() }
            Box { trailing() }
        },
    ) { measurables, constraints ->
        val padEnd = space.space4.roundToPx()
        val width = constraints.maxWidth
        val end = measurables[1].measure(Constraints(maxWidth = (width - padEnd).coerceAtLeast(0), maxHeight = constraints.maxHeight))
        val gap = space.space4.roundToPx()
        val extra = if (end.width > 0) gap + (gutter - space.space4).roundToPx() else 0
        val toggleWidth = (width - padEnd - end.width - extra).coerceAtLeast(0)
        val start = measurables[0].measure(Constraints(minWidth = toggleWidth, maxWidth = toggleWidth, maxHeight = constraints.maxHeight))
        val height = maxOf(start.height, end.height)
        layout(width, height) {
            start.placeRelative(0, (height - start.height) / 2)
            end.placeRelative(toggleWidth + gap, (height - end.height) / 2)
        }
    }
}

/** Test tag on a collapsible group header's caret (inside its rotation layer). */
internal const val EwmInspectorCaretTag = "ewm-inspector-caret"

@Composable
private fun <T> GroupToggle(
    section: EwmInspectorSection<T>,
    collapsible: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val space = EwmTheme.space
    val colors = EwmTheme.colors
    val source = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(0.dp) }
    val ink = ewmInteractionColor(source, rest = colors.ink2, hovered = colors.ink, enabled = collapsible)
    val expandedLabel = stringResource(Res.string.ewm_containers_expanded)
    val collapsedLabel = stringResource(Res.string.ewm_containers_collapsed)
    val interactive = if (collapsible) {
        Modifier
            .toggleable(expanded, source, indication = null, role = Role.Button, onValueChange = onExpandedChange)
            .ewmInteractionGuard(source)
            .semantics { stateDescription = if (expanded) expandedLabel else collapsedLabel }
            .ewmMinimumTarget()
    } else {
        Modifier
    }
    Row(
        modifier
            .then(interactive)
            .heightIn(min = density.row)
            .ewmFocusRing(source, shape, inset = true)
            .indication(source, rememberEwmIndication(shape, if (collapsible) EwmStateLayer.Neutral else EwmStateLayer.None))
            .padding(horizontal = density.gutter, vertical = space.space4),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) space.space12 else space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmIcon(section.icon, if (pointer) EwmTheme.size.iconPointer else EwmTheme.size.iconInlineTouch, contentDescription = null, tint = ink)
        EwmText(section.title, Modifier.weight(1f).semantics { heading() }, style = EwmTheme.type.labelSm, color = ink)
        if (collapsible) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val folded = if (rtl) 90f else -90f
            val target = if (expanded) 0f else folded
            // The turn is travel (guide 05, ADR-0044): under Reduced and Off the caret stands at
            // its target from the frame the state changes, not a frame later through the animation.
            val travel = motionAllowsTravel(LocalMotionPolicy.current)
            val angle by animateFloatAsState(
                target,
                if (travel) ewmTween(EwmTheme.motion.durQuick) else snap(),
                label = "ewm-inspector-caret",
            )
            EwmIcon(
                EwmIcons.CaretDown,
                EwmTheme.size.iconBadge,
                contentDescription = null,
                // The tag sits inside the layer, so the caret's bounds in root follow its turn.
                modifier = Modifier
                    .graphicsLayer { rotationZ = if (travel) angle else target }
                    .testTag(EwmInspectorCaretTag),
                tint = ink,
            )
        }
    }
}
