package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeOut
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.kit.foundation.ewmPanelSwitch
import me.rosuh.easywatermark.ui.kit.foundation.ewmPopEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmPopExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel

/** What the dock shows (Dock "状态"). */
@Immutable
sealed interface EwmDockState {
    /** The current tool's fixed panel over the tool tabs. */
    data object Rest : EwmDockState

    /** The library (stickers, fonts, templates) grown upward in place of the panel; the tabs stay. */
    data object Expanded : EwmDockState

    /** One input bar on the keyboard; panel and tabs hidden. [templatesOpen]: the template list stands where the keyboard was. */
    data class Typing(val templatesOpen: Boolean = false) : EwmDockState
}

/**
 * The phone editor's bottom container (design system v21, Dock): one fixed panel (`dock-panel`
 * 160: three 48 rows + `space-8` above and below; it grows with the system font size, never
 * clips) over [EwmToolTabs], so switching tools never moves the photo. `surface`, a 1 px `line`
 * on top, square, no shadow, no scrim; content at most `dock-max` 560 wide, centred.
 *
 * - [panel]: the rows of [selected]'s panel, at most three [EwmDockRow]s (the same controls as
 *   the inspector). A switch fades the new panel in rising 4 (`dur-panel`) while the old one
 *   fades out in place (`dur-fast`); a re-composition never replays it.
 * - [EwmDockState.Expanded]: [library] in place of the panel, under a header with
 *   [libraryTitle], [libraryActions] (IconButtons: the sticker pencil, the template +) and
 *   [libraryClose] (`EwmIconButton(Close, Strong)` "收起…"). Its height is
 *   [ewmDockLibraryHeight] of [windowHeight]; the top edge travels over `dur-sheet`. [library]
 *   must scroll itself (a lazy grid or list, or a `verticalScroll` column): it gets a bounded
 *   height. [libraryManage] gives the body's bottom padding to StickerGrid's pinned delete foot.
 *   [libraryHeader], when not null, replaces the whole header row (title, actions and close) in
 *   the same `bar-touch` frame: the sticker library's manage bar (ADR-0041-A6: select-all
 *   Checkbox, "n selected", the check that leaves the mode).
 * - [EwmDockState.Typing]: [templatesToggle] (`EwmIconButton(TemplateList)` toggle, pressed while
 *   the list is open) and [input] (the TextField) on one bar; with `templatesOpen` the
 *   [templates] (TemplateRows, scrolled here) take [keyboardHeight] where the keyboard was.
 * - [float]: the stage cannot hold the panel (split screen): only the tabs stay; while [selected]
 *   is not null its panel rises over the stage above the tabs (`radius-xl` top corners,
 *   `shadow-sheet`, no scrim). The screen closes it (selected = null) on a second tap of the
 *   current tab, a tap on the stage or Esc.
 *
 * [EwmDockDefaults] builds the library close and the template toggle as specified.
 *
 * [safeBottom] is the navigation bar / home indicator inset (not applied while typing: the bar
 * sits on the keyboard). Esc and system back are the screen's to handle. [tabTestTag] tags each
 * tool tab ([EwmToolTabs]' `itemTestTag`).
 */
@Composable
fun <T> EwmDock(
    tabs: List<EwmToolTab<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    panel: @Composable ColumnScope.(T) -> Unit,
    modifier: Modifier = Modifier,
    state: EwmDockState = EwmDockState.Rest,
    float: Boolean = false,
    windowHeight: Dp = Dp.Unspecified,
    safeBottom: Dp = 0.dp,
    keyboardHeight: Dp = 0.dp,
    libraryTitle: String = "",
    libraryManage: Boolean = false,
    libraryActions: @Composable RowScope.() -> Unit = {},
    libraryClose: @Composable () -> Unit = {},
    library: @Composable ColumnScope.() -> Unit = {},
    templatesToggle: @Composable () -> Unit = {},
    input: @Composable () -> Unit = {},
    templates: @Composable ColumnScope.() -> Unit = {},
    tabTestTag: ((T) -> String)? = null,
    libraryHeader: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = EwmTheme.colors
    val motion = EwmTheme.motion
    val travel = motionAllowsTravel(LocalMotionPolicy.current)
    val expanded = state == EwmDockState.Expanded
    val typing = state is EwmDockState.Typing
    // The top edge travels between the panel and the library: up with ease-standard, down with
    // ease-exit, both dur-sheet. Reduced and Off: the height jumps and only the content fades.
    val sizeSpec = ewmTween<IntSize>(motion.durSheet, if (expanded) motion.easeStandard else motion.easeExit)
    val line = colors.line
    val dock = Modifier
        .fillMaxWidth()
        .background(colors.surface)
        .ewmHairline(EwmEdge.Top, line)
        .padding(top = EwmHairlineWidth)
        .then(if (travel && !float) Modifier.animateContentSize(sizeSpec, alignment = Alignment.BottomCenter) else Modifier)
        .padding(bottom = if (typing) 0.dp else safeBottom)
    val tabsBar: @Composable () -> Unit = {
        EwmToolTabs(tabs, selected, onSelect, Modifier.widthIn(max = EwmTheme.size.dockMax), itemTestTag = tabTestTag)
    }
    if (float && !typing) {
        FloatDock(modifier, dock, selected, panel, tabsBar)
        return
    }
    val panelSwitch = ewmPanelSwitch()
    val libraryIn = ewmFadeIn()
    val panelIn = panelSwitch.targetContentEnter
    // A mode that is simply there when the dock appears does not fade in; only a change does.
    val settled = rememberEwmSettled()
    Column(modifier.then(dock), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = EwmTheme.size.dockMax).fillMaxWidth()) {
            // Each mode is its own branch: the level that is left goes at once, the one that comes
            // fades in; the dock's animated size carries the travel of the top edge.
            when (state) {
                EwmDockState.Rest -> EwmEnterOnSwitch(panelIn, animate = settled) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            // The leaving panel takes no room (CSS) and the dock itself animates its
                            // height (animateContentSize above): no second size animation here.
                            (panelSwitch.targetContentEnter togetherWith panelSwitch.initialContentExit) using null
                        },
                        label = "EwmDockPanel",
                    ) { tool -> DockPanelFrame { if (tool != null) panel(tool) } }
                }
                EwmDockState.Expanded -> EwmEnterOnSwitch(libraryIn, animate = settled) {
                    DockLibrary(
                        title = libraryTitle,
                        height = ewmDockLibraryHeight(windowHeight),
                        manage = libraryManage,
                        actions = libraryActions,
                        close = libraryClose,
                        header = libraryHeader,
                        content = library,
                    )
                }
                is EwmDockState.Typing -> DockTyping(
                    templatesOpen = state.templatesOpen,
                    keyboardHeight = keyboardHeight,
                    safeBottom = safeBottom,
                    toggle = templatesToggle,
                    input = input,
                    templates = templates,
                )
            }
        }
        if (!typing) tabsBar()
    }
}

/** The specified buttons of [EwmDock]'s slots (Dock page). Names come from the caller (`stringResource`). */
object EwmDockDefaults {
    /** [EwmDock.libraryClose]: `EwmIconButton(close, Strong)` "收起…". */
    @Composable
    fun LibraryCloseButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
        EwmIconButton(EwmIcons.Close, label, onClick, modifier, variant = EwmIconButtonVariant.Strong)
    }

    /** [EwmDock.templatesToggle]: the template list toggle, `EwmIconButton(template-list)`, on while [open]. */
    @Composable
    fun TemplatesToggle(label: String, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
        EwmIconButton(EwmIcons.TemplateList, label, onClick, modifier, checked = open)
    }
}

/**
 * One control row of a dock panel: at least `row-touch` 48 high ([EwmDockRowSpan.Double]: 96),
 * items `space-8` apart, centred. Controls that bring their own label fill it with `weight(1f)`.
 */
@Composable
fun EwmDockRow(
    modifier: Modifier = Modifier,
    span: EwmDockRowSpan = EwmDockRowSpan.Single,
    content: @Composable RowScope.() -> Unit,
) {
    val row = EwmTheme.size.rowTouch
    val scale = EwmTheme.space.space8
    val base = when (span) {
        EwmDockRowSpan.Double -> Modifier.heightIn(min = row * 2)
        EwmDockRowSpan.Single -> Modifier.heightIn(min = row)
        // The angle ruler is a row plus its scale (Touch 48 + space-8); as the panel's first row what
        // it needs beyond the row (at most space-8) rises into the panel's top padding, so its scale
        // ends where the next row begins and the panel stays dock-panel high. A ruler that fits the
        // row (Pointer: 32 + space-12) stays an ordinary row.
        EwmDockRowSpan.FirstWithScale -> Modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val lift = (p.height - row.roundToPx()).coerceIn(0, scale.roundToPx())
                layout(p.width, p.height - lift) { p.place(0, -lift) }
            }
            .heightIn(min = row)
    }
    Row(
        modifier.fillMaxWidth().then(base),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** How tall an [EwmDockRow] is. */
enum class EwmDockRowSpan {
    /** One `row-touch` row. */
    Single,

    /** Two rows (the one-line sticker strip, the colour picker). */
    Double,

    /**
     * The panel's first row whose control carries a scale below it (the angle ruler, Touch 48 +
     * `space-8`): what the control needs beyond the row, at most `space-8`, rises into the panel's
     * top padding, so the panel stays `dock-panel` high and the rows under it keep their places.
     */
    FirstWithScale,
}

/** A row's own label, for a control that has none (most controls bring their label): `label`, `ink-2`. */
@Composable
fun EwmDockRowLabel(text: String, modifier: Modifier = Modifier) {
    EwmText(text, modifier, style = EwmTheme.type.label, color = EwmTheme.colors.ink2)
}

/**
 * The expanded library's height (Dock "展开的库"): max(`dock-panel`, min(`dock-expanded-ratio` ×
 * [windowHeight], `dock-expanded-max`)); an unspecified window height gives `dock-expanded-max`.
 */
fun ewmDockLibraryHeight(windowHeight: Dp): Dp {
    val size = EwmTheme.size
    if (!windowHeight.isSpecified) return size.dockExpandedMax
    return max(size.dockPanel, min(windowHeight * size.dockExpandedRatio, size.dockExpandedMax))
}

@Composable
private fun DockPanelFrame(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = EwmTheme.size.dockPanel)
            .ewmDockPanelPadding(),
        content = content,
    )
}

/**
 * A dock panel's rhythm around its rows: the side gutter and `space-8` above and below; the rows
 * themselves stand 0 apart. Shared by the phone dock and the tabbed inspector, so a panel looks the
 * same in portrait, split screen and landscape.
 */
@Composable
internal fun Modifier.ewmDockPanelPadding(): Modifier =
    padding(horizontal = LocalEwmDensity.current.gutter, vertical = EwmTheme.space.space8)

@Composable
private fun DockLibrary(
    title: String,
    height: Dp,
    manage: Boolean,
    actions: @Composable RowScope.() -> Unit,
    close: @Composable () -> Unit,
    header: (@Composable RowScope.() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val space = EwmTheme.space
    val gutter = LocalEwmDensity.current.gutter
    Column(Modifier.fillMaxWidth().height(height)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = EwmTheme.size.barTouch)
                .padding(start = gutter, end = space.space4),
            // 40 boxes space-8 apart: the 48 targets touch and never overlap.
            horizontalArrangement = Arrangement.spacedBy(space.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (header != null) {
                header()
            } else {
                EwmText(title, Modifier.weight(1f).semantics { heading() }, style = EwmTheme.type.title)
                actions()
                close()
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = gutter, end = gutter, bottom = if (manage) 0.dp else space.space16),
            content = content,
        )
    }
}

@Composable
private fun DockTyping(
    templatesOpen: Boolean,
    keyboardHeight: Dp,
    safeBottom: Dp,
    toggle: @Composable () -> Unit,
    input: @Composable () -> Unit,
    templates: @Composable ColumnScope.() -> Unit,
) {
    val space = EwmTheme.space
    val gutter = LocalEwmDensity.current.gutter
    val line = EwmTheme.colors.line
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = space.space4, end = gutter, top = space.space8, bottom = space.space8),
            horizontalArrangement = Arrangement.spacedBy(space.space8),
            verticalAlignment = Alignment.Bottom,
        ) {
            toggle()
            Box(Modifier.weight(1f).align(Alignment.CenterVertically)) { input() }
        }
        if (templatesOpen) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(keyboardHeight)
                    .ewmHairline(EwmEdge.Top, line)
                    .padding(top = EwmHairlineWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(start = gutter, end = gutter, bottom = space.space16 + safeBottom),
                content = templates,
            )
        }
    }
}

/**
 * Float mode: the dock is only the tabs; the open tool's panel rises above them over the stage,
 * placed outside the dock's own bounds (the dock reports the tabs' height only).
 */
@Composable
private fun <T> FloatDock(
    modifier: Modifier,
    dock: Modifier,
    selected: T?,
    panel: @Composable ColumnScope.(T) -> Unit,
    tabsBar: @Composable () -> Unit,
) {
    val radius = EwmTheme.radius.radiusXl
    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
    val shadow = EwmTheme.shadow.shadowSheet
    val surface = EwmTheme.colors.surface
    // Keep the last tool on screen while its panel fades out.
    var shown by remember { mutableStateOf(selected) }
    if (selected != null) shown = selected
    val enter = ewmPopEnter(TransformOrigin(0.5f, 1f))
    val exit = ewmPopExit()
    val swapIn = ewmFadeIn()
    val swapOut = ewmFadeOut()
    Layout(
        modifier = modifier,
        content = {
            Column(dock, horizontalAlignment = Alignment.CenterHorizontally) { tabsBar() }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                AnimatedVisibility(
                    visible = selected != null,
                    modifier = Modifier.widthIn(max = EwmTheme.size.dockMax).fillMaxWidth(),
                    enter = enter,
                    exit = exit,
                    label = "EwmDockFloat",
                ) {
                    Box(Modifier.ewmShadow(shadow, shape).background(surface, shape)) {
                        AnimatedContent(
                            targetState = shown,
                            transitionSpec = { (swapIn togetherWith swapOut) using null },
                            label = "EwmDockFloatPanel",
                        ) { tool -> DockPanelFrame { if (tool != null) panel(tool) } }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val bar = measurables[0].measure(constraints)
        val floating = measurables[1].measure(constraints.copy(minHeight = 0))
        layout(bar.width, bar.height) {
            floating.placeRelative(0, -floating.height)
            bar.placeRelative(0, 0)
        }
    }
}
