package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmBusyMark
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowLabel
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorDefaults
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
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarFile
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.kit.content.EwmExportList
import me.rosuh.easywatermark.ui.kit.content.EwmExportListDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmExportListItem
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowDefaults
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.kit.inputs.EwmValueField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Catalog sections of the kit's containers group, one per component, in component order. Owned by the
 * containers group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 *
 * Every slot shows the component the page puts there, built through the components' own defaults
 * where they have them ([EwmTopBarDefaults], the Switch row's default switch).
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

/** A row control that brings its own label: the Slider. */
@Composable
private fun RowScope.SliderRow(label: String, initial: Float, variant: EwmSliderVariant = EwmSliderVariant.Plain, range: ClosedFloatingPointRange<Float> = 0f..100f, unit: String? = null) {
    var value by remember { mutableStateOf(initial) }
    EwmSlider(label, value, { value = it }, Modifier.weight(1f), valueRange = range, unit = unit, variant = variant)
}

/** The compact way-of-working control at the end of an inspector title row. */
@Composable
private fun WaySegments(first: String, second: String, fill: Boolean = false) {
    var chosen by remember { mutableStateOf(0) }
    EwmSegmentedControl(listOf(EwmSegment(0, first), EwmSegment(1, second)), chosen, { chosen = it }, "$first / $second", fill = fill)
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
                navigation = { EwmTopBarDefaults.BackButton({}) },
                action = { EwmTopBarDefaults.AddPhotosIconButton("Add photos", {}) },
                primaryAction = { EwmTopBarDefaults.ExportButton("Export", {}, iconOnly = it) },
            )
        }
        Caption("Editor · compact short: ‹ 2 / 3 › counter; at 320 the count gives way, long languages drop the export label")
        listOf(EwmTheme.size.inspectorL to "Export", narrow to "Export", narrow to "Exportieren").forEach { (w, export) ->
            Stage(w) {
                EwmTopBar(
                    EwmTopBarVariant.Editor,
                    navigation = { EwmTopBarDefaults.BackButton({}) },
                    counter = { showCount ->
                        EwmFilmstripCounter(2, 3, {}, {}, "Previous", "Next", "Photo 2 of 3", showCount = showCount)
                    },
                    action = { EwmTopBarDefaults.AddPhotosIconButton("Add photos", {}) },
                    primaryAction = { EwmTopBarDefaults.ExportButton(export, {}, iconOnly = it) },
                )
            }
        }
        Caption("Typing · 取消 · centred title · 完成 (wraps at 320)")
        listOf(EwmTheme.size.inspectorL to "Edit watermark", narrow to "Wasserzeichentext bearbeiten").forEach { (w, title) ->
            Stage(w) {
                EwmTopBar(
                    EwmTopBarVariant.Typing,
                    title = title,
                    navigation = { EwmTopBarDefaults.CancelButton("Cancel", {}) },
                    primaryAction = { EwmTopBarDefaults.DoneButton("Done", {}) },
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
                    navigation = { EwmTopBarDefaults.BackButton({}) },
                    action = { EwmTopBarDefaults.AddPhotosButton("Add photos", {}, iconOnly = it, shortcut = "⌘O") },
                    primaryAction = { EwmTopBarDefaults.ExportButton("Export", {}, iconOnly = it, shortcut = "⌘S") },
                )
            }
        }
        Caption("Toolbar · macOS start inset (traffic lights), unknown file name, export page open (expanded)")
        Box(Modifier.width(EwmTheme.size.popoverMaxHeight)) {
            EwmTopBar(
                EwmTopBarVariant.Toolbar,
                file = EwmTopBarFile(null, null, 4032, 3024),
                startInset = EwmTheme.space.space48 + EwmTheme.space.space24,
                navigation = { EwmTopBarDefaults.BackButton({}) },
                action = { EwmTopBarDefaults.AddPhotosButton("Add photos", {}, iconOnly = it) },
                primaryAction = { EwmTopBarDefaults.ExportButton("Export", {}, iconOnly = it, expanded = true) },
            )
        }
        Caption("Page · back + title; title alone on the gutter")
        Box(Modifier.width(EwmTheme.size.inspectorL)) {
            EwmTopBar(EwmTopBarVariant.Page, title = "About", navigation = { EwmTopBarDefaults.BackButton({}) })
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
        // Each slot as in the bar: a fill ((width - 2 × gutter - 4 × space-4) / 5) and half a gap each side.
        val space = EwmTheme.space
        val fill = (EwmTheme.size.inspectorL - LocalEwmDensity.current.gutter * 2 - space.space4 * 4) / 5
        val slot = Modifier.width(fill + space.space4)
        Box(Modifier.width(EwmTheme.size.inspectorL), contentAlignment = Alignment.Center) {
            Row {
                EwmToolTabItem("Rest", EwmIcons.Font, selected = false, onClick = {}, modifier = slot)
                EwmToolTabItem("Hover", EwmIcons.Font, false, {}, slot, rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
                EwmToolTabItem("Pressed", EwmIcons.Font, false, {}, slot, rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
                EwmToolTabItem("Selected", EwmIcons.Font, true, {}, slot)
                EwmToolTabItem("Focus", EwmIcons.Font, false, {}, slot, rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
            }
        }
        Caption("Long labels at 320 · step down to 10, then end in …; none selected (float, closed)")
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmToolTabs(longTools, Tool.Adjust, {}) }
        Box(Modifier.width(EwmTheme.size.inspectorS)) { EwmToolTabs(textTools, null, {}) }
    }
}

@Composable
private fun AdjustPanel() {
    EwmDockRow(span = EwmDockRowSpan.FirstWithScale) { SliderRow("Angle", 315f, EwmSliderVariant.Ruler, 0f..360f, "°") }
    EwmDockRow { SliderRow("Size", 40f) }
    EwmDockRow { SliderRow("Opacity", 80f, unit = "%") }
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
                    EwmDockRow { EwmDockRowLabel("Mode"); Box(Modifier.weight(1f)) { WaySegments("Repeat", "Single", fill = true) } }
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
                libraryActions = { EwmStickerGridDefaults.ManageButton("Manage stickers", {}, size = EwmIconButtonSize.Regular) },
                libraryClose = { EwmDockDefaults.LibraryCloseButton("Close sticker library", {}) },
                library = { DockLibrary() },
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
                templatesToggle = { EwmDockDefaults.TemplatesToggle("Template list", open = true, onClick = {}) },
                input = { WatermarkTextField() },
                templates = { listOf("Only for this submission", "Sample", "For testing only").forEach { TemplateRow(it) } },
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
                EwmInspectorRow { Box(Modifier.weight(1f)) { WatermarkTextField() } }
                EwmInspectorSubhead("Templates", action = { EwmInspectorDefaults.SubheadButton(EwmIcons.Plus, "Add template", {}) })
                EwmInspectorList(revealScrollMark = true) {
                    repeat(7) { TemplateRow("Template ${it + 1}") }
                }
            }
            Tool.Font -> EwmInspectorRow { EwmFontRowTrigger("Geist", {}, "Choose watermark font: Geist", Modifier.weight(1f)) }
            Tool.Color -> EwmInspectorRow { EwmColorSwatches(EwmSwatch.Preset(EwmSwatchPresets.DefaultIndex), null, {}) }
            Tool.Adjust -> {
                EwmInspectorRow { SliderRow("Size", 40f) }
                EwmInspectorRow { EwmInspectorLabel("Target"); EwmValueField(500f, {}, "Target", valueRange = 0f..500f) }
            }
            Tool.Tile -> {
                EwmInspectorRow { SliderRow("Horizontal", 30f) }
                EwmInspectorRow { SliderRow("Vertical", 30f) }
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
                        if (tool == Tool.Content) WaySegments("Text", "Sticker")
                        if (tool == Tool.Tile) WaySegments("Repeat", "Single")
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
                        navigation = { EwmInspectorDefaults.PageBackButton({}) },
                        footer = {
                            EwmButton("Cancel export", {}, variant = EwmButtonVariant.Secondary, size = EwmButtonSize.Lg, fill = true)
                        },
                    ) {
                        EwmExportList(
                            "Exporting 2 / 3",
                            Modifier.padding(horizontal = LocalEwmDensity.current.gutter),
                            progress = { EwmExportListDefaults.Progress(2, 3, contentDescription = "Export progress: 2 of 3") },
                        ) {
                            EwmExportListItem("fuji-landscape", ".jpg", 1600, 1067, EwmExportItemState.Done, thumbnail = { FakePhoto(0) })
                            EwmExportListItem("tower-portrait", ".jpg", 1067, 1600, EwmExportItemState.Busy, thumbnail = { FakePhoto(1) })
                            EwmExportListItem("id-card", ".png", 640, 480, EwmExportItemState.Waiting, thumbnail = { FakePhoto(2) })
                        }
                    }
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
                    footer = { EwmInspectorDefaults.ExportButton("Export", {}) },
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
                EwmListSwitchRow("Follow wallpaper colour", checked = wallpaper, onCheckedChange = { wallpaper = it }, icon = EwmIcons.Color)
                EwmListSwitchRow("Show watermark bounds", checked = false, onCheckedChange = {})
                EwmListSwitchRow("Disabled", checked = true, onCheckedChange = {}, enabled = false)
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
            EwmEmptyState("No imported fonts yet", icon = EwmIcons.Font) { EwmButton("Import from folder", {}, size = EwmButtonSize.Sm, icon = EwmIcons.Folder) }
        }
        Box(Modifier.widthIn(max = EwmTheme.size.dockPanel + EwmTheme.space.space48)) {
            EwmEmptyState("Noch keine Vorlagen gespeichert", icon = EwmIcons.TemplateList) { EwmButton("Hinzufügen", {}, variant = EwmButtonVariant.Text, size = EwmButtonSize.Sm, icon = EwmIcons.Plus) }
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

@Composable
private fun WatermarkTextField() {
    var text by remember { mutableStateOf("Only for this submission") }
    EwmTextField(text, { text = it }, "Watermark text")
}

@Composable
private fun TemplateRow(text: String) {
    EwmTemplateRow(text, {}, actions = {
        EwmTemplateRowDefaults.EditButton("Edit template", {})
        EwmTemplateRowDefaults.DeleteButton("Delete template", {})
    })
}

@Composable
private fun ColumnScope.DockLibrary() {
    val art = stickerPainters()
    val builtIns = art.take(8).mapIndexed { i, p -> EwmStickerGridItem("b$i", "Built-in $i", p, familyStart = i % 4 == 0) }
    val labels = EwmStickerGridLabels(none = "None", import = "Import", all = "All", allDescription = "All stickers", mine = "Mine", builtIn = "Built-in")
    var applied by remember { mutableStateOf<Any?>("b1") }
    EwmStickerGrid(
        mine = emptyList(),
        builtIns = builtIns,
        applied = applied,
        labels = labels,
        onApply = { applied = it },
        onClear = { applied = null },
        onImport = {},
        modifier = Modifier.weight(1f),
        scrollState = rememberScrollState(),
    )
}
