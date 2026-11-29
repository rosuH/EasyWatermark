package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmBusyMark
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowLabel
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorLabel
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorList
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorPage
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSection
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSubhead
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorTabbed
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.kit.containers.EwmLinearProgress
import me.rosuh.easywatermark.ui.kit.containers.EwmListRow
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowGroup
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowTrailing
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowValue
import me.rosuh.easywatermark.ui.kit.containers.EwmListSwitchRow
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabItem
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabs
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarFile
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Catalog sections of the kit's containers group, one per component, in component order. Owned by the
 * containers group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 *
 * Slots that take another group's component (buttons, icon buttons, switches, sliders, segmented
 * controls) show plain placeholders drawn here, named `Placeholder…`: the groups are built at the
 * same time and do not import each other yet.
 */
val kitContainersCatalog: List<EwmCatalogSection> = listOf(
    EwmCatalogSection("EwmTopBar") { TopBarSamples() },
    EwmCatalogSection("EwmToolTabs") { ToolTabsSamples() },
    EwmCatalogSection("EwmDock") { DockSamples() },
    EwmCatalogSection("EwmInspector") { InspectorSamples() },
    EwmCatalogSection("EwmListRow") { ListRowSamples() },
    EwmCatalogSection("EwmEmptyState") { EmptyStateSamples() },
    EwmCatalogSection("EwmLinearProgress · EwmBusyMark") { ProgressSamples() },
)

// region Shared sample data and placeholders

private enum class Tool { Content, Font, Color, Adjust, Tile }

private val textTools = listOf(
    EwmToolTab(Tool.Content, "Content", EwmIcons.ContentText),
    EwmToolTab(Tool.Font, "Font", EwmIcons.Font),
    EwmToolTab(Tool.Color, "Color", EwmIcons.Color),
    EwmToolTab(Tool.Adjust, "Adjust", EwmIcons.Adjust),
    EwmToolTab(Tool.Tile, "Tile", EwmIcons.Tile),
)

private val stickerTools = listOf(
    EwmToolTab(Tool.Content, "Content", EwmIcons.ContentSticker),
    EwmToolTab(Tool.Adjust, "Adjust", EwmIcons.Adjust),
    EwmToolTab(Tool.Tile, "Tile", EwmIcons.Tile),
)

private val longTools = listOf(
    EwmToolTab(Tool.Content, "Содержимое", EwmIcons.ContentText),
    EwmToolTab(Tool.Font, "Шрифт", EwmIcons.Font),
    EwmToolTab(Tool.Color, "Цвет", EwmIcons.Color),
    EwmToolTab(Tool.Adjust, "Настройка", EwmIcons.Adjust),
    EwmToolTab(Tool.Tile, "Плитка", EwmIcons.Tile),
)

private val sections = textTools.map { EwmInspectorSection(it.value, it.label, it.icon) }

@Composable
private fun pointer() = LocalEwmDensity.current == EwmDensity.Pointer

/** Stands in for `EwmIconButton` (40 / 32 box, the density's icon). */
@Composable
private fun PlaceholderIconButton(glyph: EwmGlyph, label: String) {
    val box = if (pointer()) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch
    Box(
        Modifier.clickable(role = Role.Button, onClickLabel = label) {}.size(box),
        contentAlignment = Alignment.Center,
    ) { EwmIcon(glyph, LocalEwmDensity.current.icon, contentDescription = label) }
}

/** Stands in for `EwmButton(size = Md)`: primary (accent), text, or icon only. */
@Composable
private fun PlaceholderButton(text: String, icon: EwmGlyph? = null, primary: Boolean = false, iconOnly: Boolean = false, accentText: Boolean = false) {
    val colors = EwmTheme.colors
    val height = if (pointer()) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch
    val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
    val ink = when {
        primary -> colors.onAccent
        accentText -> colors.accentText
        else -> colors.ink
    }
    CompositionLocalProvider(LocalEwmContentColor provides ink) {
        Row(
            Modifier
                .clickable(role = Role.Button, onClickLabel = text) {}
                .height(height)
                .then(if (iconOnly) Modifier.width(height) else Modifier)
                .background(if (primary) colors.accent else Color.Transparent, shape)
                .then(if (iconOnly) Modifier else Modifier.padding(horizontal = EwmTheme.space.space12)),
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space4, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) EwmIcon(icon, LocalEwmDensity.current.iconInline, contentDescription = if (iconOnly) text else null)
            if (!iconOnly) {
                EwmText(text, style = if (pointer()) EwmTheme.type.actionSm else EwmTheme.type.action, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Stands in for a control that fills a row (Slider, SegmentedControl): a `field` bar with its name. */
@Composable
private fun RowScope.PlaceholderControl(text: String) {
    Box(
        Modifier
            .weight(1f)
            .height(if (pointer()) EwmTheme.size.controlSmPointer else EwmTheme.size.controlSmTouch)
            .background(EwmTheme.colors.field, RoundedCornerShape(LocalEwmDensity.current.radius))
            .padding(horizontal = EwmTheme.space.space8),
        contentAlignment = Alignment.CenterStart,
    ) { EwmText(text, style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2) }
}

/** Stands in for the compact SegmentedControl at the end of an inspector title row. */
@Composable
private fun PlaceholderSegments(text: String) {
    Box(
        Modifier
            .height(if (pointer()) EwmTheme.size.controlSmPointer else EwmTheme.size.controlMdTouch)
            .background(EwmTheme.colors.field, RoundedCornerShape(LocalEwmDensity.current.radius))
            .padding(horizontal = EwmTheme.space.space8),
        contentAlignment = Alignment.Center,
    ) { EwmText(text, style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2) }
}

/** Stands in for `EwmSwitch` (drawn only; the row toggles). */
@Composable
private fun PlaceholderSwitch(checked: Boolean) {
    val colors = EwmTheme.colors
    val p = pointer()
    Box(
        Modifier
            .size(if (p) EwmTheme.space.space32 else EwmTheme.space.space48, if (p) EwmTheme.space.space20 else EwmTheme.space.space32)
            .background(if (checked) colors.accent else colors.lineStrong, RoundedCornerShape(EwmTheme.radius.radiusFull)),
    )
}

@Composable
private fun Caption(text: String) = EwmText(text, style = EwmTheme.type.caption, color = EwmTheme.colors.ink2)

@Composable
private fun Stage(width: Dp? = null, content: @Composable () -> Unit) {
    Box(
        Modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .background(EwmTheme.colors.stage),
    ) { content() }
}

// endregion

@Composable
private fun TopBarSamples() {
    val narrow = EwmTheme.size.inspectorS // 320
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        Caption("Editor · back · add photos · export (primary md)")
        Stage(EwmTheme.size.inspectorL) {
            EwmTopBar(
                EwmTopBarVariant.Editor,
                navigation = { PlaceholderIconButton(EwmIcons.Back, "Back") },
                action = { PlaceholderIconButton(EwmIcons.AddPhotos, "Add photos") },
                primaryAction = { PlaceholderButton("Export", EwmIcons.Export, primary = true, iconOnly = it) },
            )
        }
        Caption("Editor · compact short: ‹ 2 / 3 › counter; at 320 the count gives way, long languages drop the export label")
        listOf(EwmTheme.size.inspectorL to "Export", narrow to "Export", narrow to "Exportieren").forEach { (w, export) ->
            Stage(w) {
                EwmTopBar(
                    EwmTopBarVariant.Editor,
                    navigation = { PlaceholderIconButton(EwmIcons.Back, "Back") },
                    counter = { showCount ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlaceholderIconButton(EwmIcons.CaretLeft, "Previous")
                            if (showCount) EwmText("2 / 3", style = EwmTheme.type.value)
                            PlaceholderIconButton(EwmIcons.CaretRight, "Next")
                        }
                    },
                    action = { PlaceholderIconButton(EwmIcons.AddPhotos, "Add photos") },
                    primaryAction = { PlaceholderButton(export, EwmIcons.Export, primary = true, iconOnly = it) },
                )
            }
        }
        Caption("Typing · 取消 · centred title · 完成 (wraps at 320)")
        listOf(EwmTheme.size.inspectorL to "Edit watermark", narrow to "Wasserzeichentext bearbeiten").forEach { (w, title) ->
            Stage(w) {
                EwmTopBar(
                    EwmTopBarVariant.Typing,
                    title = title,
                    navigation = { PlaceholderButton("Cancel") },
                    primaryAction = { PlaceholderButton("Done", accentText = true) },
                )
            }
        }
        Caption("Toolbar · surface, hairline below; gives way: stem → add-photos icon → size → stem")
        val file = EwmTopBarFile("tower-portrait-with-a-very-long-name", ".jpg", 1067, 1600)
        listOf(EwmTheme.breakpoint.bpExpanded, EwmTheme.size.popoverMaxHeight, EwmTheme.size.inspectorS).forEach { w ->
            Box(Modifier.width(w)) {
                EwmTopBar(
                    EwmTopBarVariant.Toolbar,
                    file = file,
                    navigation = { PlaceholderIconButton(EwmIcons.Back, "Back") },
                    action = { PlaceholderButton("Add photos", EwmIcons.AddPhotos, iconOnly = it) },
                    primaryAction = { PlaceholderButton("Export", EwmIcons.Export, primary = true) },
                )
            }
        }
        Caption("Toolbar · macOS start inset (traffic lights), unknown file name")
        Box(Modifier.width(EwmTheme.size.popoverMaxHeight)) {
            EwmTopBar(
                EwmTopBarVariant.Toolbar,
                file = EwmTopBarFile(null, null, 4032, 3024),
                startInset = EwmTheme.space.space48 + EwmTheme.space.space24,
                navigation = { PlaceholderIconButton(EwmIcons.Back, "Back") },
                action = { PlaceholderButton("Add photos", EwmIcons.AddPhotos, iconOnly = it) },
                primaryAction = { PlaceholderButton("Export", EwmIcons.Export, primary = true) },
            )
        }
        Caption("Page · back + title; title alone on the gutter")
        Box(Modifier.width(EwmTheme.size.inspectorL)) {
            EwmTopBar(EwmTopBarVariant.Page, title = "About", navigation = { PlaceholderIconButton(EwmIcons.Back, "Back") })
        }
        Box(Modifier.width(EwmTheme.size.inspectorL)) { EwmTopBar(EwmTopBarVariant.Page, title = "Recovery") }
    }
}

@Composable
private fun ToolTabsSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        Caption("Text mode · five tools, each a fifth")
        Box(Modifier.width(EwmTheme.size.inspectorL)) { EwmToolTabs(textTools, Tool.Adjust, {}) }
        Caption("Sticker mode · three tools, same width, centred")
        Box(Modifier.width(EwmTheme.size.inspectorL)) { EwmToolTabs(stickerTools, Tool.Content, {}) }
        Caption("States · rest · hover · pressed · selected · focus")
        val fifth = EwmTheme.size.inspectorL / 5
        Row {
            EwmToolTabItem("Rest", EwmIcons.Font, selected = false, onClick = {}, modifier = Modifier.width(fifth))
            EwmToolTabItem("Hover", EwmIcons.Font, false, {}, Modifier.width(fifth), rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmToolTabItem("Pressed", EwmIcons.Font, false, {}, Modifier.width(fifth), rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmToolTabItem("Selected", EwmIcons.Font, true, {}, Modifier.width(fifth))
            EwmToolTabItem("Focus", EwmIcons.Font, false, {}, Modifier.width(fifth), rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
        }
        Caption("Long labels at 320 · step down to 10, overhang evenly; none selected (float, closed)")
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmToolTabs(longTools, Tool.Adjust, {}) }
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmToolTabs(textTools, null, {}) }
    }
}

@Composable
private fun AdjustPanel() {
    EwmDockRow { PlaceholderControl("Slider · Size") }
    EwmDockRow { PlaceholderControl("Slider · Opacity") }
    EwmDockRow(span = EwmDockRowSpan.LastWithScale) { PlaceholderControl("Slider ruler · Angle") }
}

@Composable
private fun DockSamples() {
    val phone = EwmTheme.size.inspectorL
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        Caption("Rest · 160 panel (three rows) over the tabs")
        Box(Modifier.width(phone)) {
            EwmDock(textTools, Tool.Adjust, {}, panel = { tool ->
                if (tool == Tool.Adjust) {
                    AdjustPanel()
                } else {
                    EwmDockRow { EwmDockRowLabel("Label"); PlaceholderControl("Control") }
                }
            })
        }
        Caption("Expanded · the library grows upward (height for a 560 high window)")
        Box(Modifier.width(phone)) {
            EwmDock(
                stickerTools,
                Tool.Content,
                {},
                panel = {},
                state = EwmDockState.Expanded,
                windowHeight = EwmTheme.breakpoint.bpShort,
                libraryTitle = "Stickers",
                libraryActions = { PlaceholderIconButton(EwmIcons.Edit, "Manage stickers") },
                libraryClose = { PlaceholderIconButton(EwmIcons.Close, "Close sticker library") },
                library = { EwmText("StickerGrid (scrolls itself)", style = EwmTheme.type.bodySm, color = EwmTheme.colors.ink2) },
            )
        }
        Caption("Typing · input bar; template list where the keyboard was")
        Box(Modifier.width(phone)) {
            EwmDock(
                textTools,
                Tool.Content,
                {},
                panel = {},
                state = EwmDockState.Typing(templatesOpen = true),
                keyboardHeight = EwmTheme.size.dockPanel,
                templatesToggle = { PlaceholderIconButton(EwmIcons.TemplateList, "Template list") },
                input = { Row { PlaceholderControl("TextField") } },
                templates = { repeat(3) { EwmText("TemplateRow ${it + 1}", Modifier.padding(vertical = EwmTheme.space.space12)) } },
            )
        }
        Caption("Float (split screen) · only the tabs; the open tool's panel rises over the stage")
        Stage(phone) {
            Box(Modifier.padding(top = EwmTheme.size.dockPanel + EwmTheme.space.space24)) {
                EwmDock(textTools, Tool.Adjust, {}, panel = { AdjustPanel() }, float = true)
            }
        }
    }
}

@Composable
private fun InspectorSamples() {
    val height = EwmTheme.size.popoverMaxHeight
    @Composable
    fun Controls(tool: Tool) {
        when (tool) {
            Tool.Content -> {
                EwmInspectorRow { PlaceholderControl("TextField") }
                EwmInspectorSubhead("Templates", action = { PlaceholderIconButton(EwmIcons.Plus, "Add template") })
                EwmInspectorList(revealScrollMark = true) {
                    repeat(7) { EwmText("Template ${it + 1}", Modifier.padding(vertical = EwmTheme.space.space8), style = EwmTheme.type.bodySm) }
                }
            }
            Tool.Font -> EwmInspectorRow { PlaceholderControl("FontRow") }
            Tool.Color -> EwmInspectorRow { PlaceholderControl("Swatches · #FFB800") }
            Tool.Adjust -> {
                EwmInspectorRow { PlaceholderControl("Slider · Size") }
                EwmInspectorRow { EwmInspectorLabel("Target"); PlaceholderControl("Value") }
            }
            Tool.Tile -> {
                EwmInspectorRow { PlaceholderControl("Slider · Horizontal") }
                EwmInspectorRow { PlaceholderControl("Slider · Vertical") }
            }
        }
    }
    FlowRowSamples {
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            Caption("S · collapsible · Font folded · scroll mark shown")
            Box(Modifier.height(height)) {
                EwmInspector(
                    sections,
                    isExpanded = { it != Tool.Font },
                    revealScrollMark = true,
                    headerTrailing = { tool ->
                        if (tool == Tool.Content) PlaceholderSegments("Text / Sticker")
                        if (tool == Tool.Tile) PlaceholderSegments("Repeat / Single")
                    },
                ) { Controls(it) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            Caption("M · wide window: not collapsible")
            Box(Modifier.height(height)) {
                EwmInspector(sections.take(3), width = EwmInspectorWidth.M, collapsible = false) { Controls(it) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            Caption("Take-over · export page with ‹ and a pinned footer")
            Box(Modifier.height(height)) {
                EwmInspector(sections, pageKey = "export", page = {
                    EwmInspectorPage(
                        "Export",
                        navigation = { PlaceholderIconButton(EwmIcons.CaretLeft, "Back") },
                        footer = {
                            EwmLinearProgress({ 2 / 3f }, valueText = "2 / 3", contentDescription = "Export progress")
                            Row { PlaceholderControl("Button · Cancel export") }
                        },
                    ) { EwmText("ExportList", Modifier.padding(horizontal = LocalEwmDensity.current.gutter), color = EwmTheme.colors.ink2) }
                }) { Controls(it) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            Caption("Tabbed · short window: tabs, one panel, 导出 below")
            Box(Modifier.height(height)) {
                EwmInspectorTabbed(
                    textTools,
                    Tool.Adjust,
                    {},
                    footer = { Row { PlaceholderControl("Button lg · Export") } },
                ) { Controls(it) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowSamples(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
        verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
    ) { content() }
}

@Composable
private fun ListRowSamples() {
    var wallpaper by remember { mutableStateOf(true) }
    FlowRowSamples {
        Column(Modifier.width(EwmTheme.size.inspectorL), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
            EwmListRowGroup(title = "Info") {
                EwmListRow("Version", icon = EwmIcons.Version, value = EwmListRowValue.Number("3.1.0"), onClick = {})
                EwmListRow("Rate the app", icon = EwmIcons.Rate, onClick = {})
                EwmListRow("Open-source licences", icon = EwmIcons.Licenses, trailing = EwmListRowTrailing.Chevron, onClick = {})
                EwmListRow("Changelog", icon = EwmIcons.Changelog, trailing = EwmListRowTrailing.External, onClick = {})
            }
            EwmListRowGroup(title = "Settings") {
                EwmListSwitchRow("Follow wallpaper colour", checked = wallpaper, onCheckedChange = { wallpaper = it }, switch = { PlaceholderSwitch(wallpaper) })
                EwmListSwitchRow("Show watermark bounds", checked = false, onCheckedChange = {}, switch = { PlaceholderSwitch(false) })
            }
        }
        Column(Modifier.width(EwmTheme.size.inspectorS), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            Caption("States · hover · pressed · focus · disabled · display only")
            EwmListRow("Hover", icon = EwmIcons.Feedback, onClick = {}, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmListRow("Pressed", icon = EwmIcons.Feedback, onClick = {}, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmListRow("Focus", icon = EwmIcons.Feedback, onClick = {}, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
            EwmListRow("Disabled", icon = EwmIcons.Feedback, trailing = EwmListRowTrailing.External, value = EwmListRowValue.Number("1.0"), enabled = false, onClick = {})
            EwmListRow("Display only", value = EwmListRowValue.Text("Apache-2.0"))
            Caption("320 · long title wraps; the value drops under it")
            EwmListRow("Histórico de modificações", icon = EwmIcons.Changelog, value = EwmListRowValue.Number("3.1.0"), trailing = EwmListRowTrailing.External, onClick = {})
            EwmListRow("kotlinx-coroutines-core-and-friends", value = EwmListRowValue.Text("Apache License 2.0"), trailing = EwmListRowTrailing.External, onClick = {})
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                EwmListRow("RTL · licences", icon = EwmIcons.Licenses, value = EwmListRowValue.Number("3.1.0"), trailing = EwmListRowTrailing.Chevron, onClick = {})
            }
        }
    }
}

@Composable
private fun EmptyStateSamples() {
    FlowRowSamples {
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmEmptyState("No matching fonts", icon = EwmIcons.Search, announce = true) }
        Box(Modifier.width(EwmTheme.size.inspectorS)) {
            EwmEmptyState("No imported fonts yet", icon = EwmIcons.Font) { PlaceholderButton("Import from folder", EwmIcons.Folder) }
        }
        Box(Modifier.widthIn(max = EwmTheme.size.dockPanel + EwmTheme.space.space48)) {
            EwmEmptyState("Noch keine Vorlagen gespeichert", icon = EwmIcons.TemplateList) { PlaceholderButton("Hinzufügen", EwmIcons.Plus) }
        }
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmEmptyState("No templates yet") }
    }
}

@Composable
private fun ProgressSamples() {
    Column(Modifier.width(EwmTheme.size.inspectorL), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        EwmLinearProgress({ 0f }, valueText = "0 / 3", contentDescription = "Export progress")
        EwmLinearProgress({ 2 / 3f }, valueText = "2 / 3", contentDescription = "Export progress")
        EwmLinearProgress({ 1f }, valueText = "12 / 12", contentDescription = "Export progress")
        EwmLinearProgress({ 4 / 9f }, contentDescription = "Export progress")
        EwmLinearProgress({ 0.62f }, valueText = "62%", contentDescription = "Progress")
        Caption("Indeterminate, with its sentence")
        EwmText("Loading system fonts…", style = EwmTheme.type.bodySm)
        EwmLinearProgress(null, contentDescription = "Loading system fonts…")
        Caption("Busy mark · with sentence · alone in an icon place")
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24), verticalAlignment = Alignment.CenterVertically) {
            EwmBusyMark("Importing fonts…")
            EwmBusyMark("Loading font…", showLabel = false)
        }
        Caption("RTL · fills from the right; the count stays left to right")
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
                EwmLinearProgress({ 2 / 3f }, valueText = "2 / 3", contentDescription = "Export progress")
                EwmLinearProgress(null, contentDescription = "Loading system fonts…")
            }
        }
    }
}
