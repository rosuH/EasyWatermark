package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_theft
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_tape_do_not_copy
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_no_ai
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_no_repost
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_no_repost
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_poster_original
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_label_private
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_seal_rights
import me.rosuh.easywatermark.shared.generated.resources.ic_sticker_receipt_sample
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.ContentGeometry
import me.rosuh.easywatermark.ui.kit.content.EwmColorPicker
import me.rosuh.easywatermark.ui.kit.content.EwmColorPickerLayout
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmExportBatchStatus
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.kit.content.EwmExportList
import me.rosuh.easywatermark.ui.kit.content.EwmExportListDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmExportListItem
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstrip
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripAddCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripExportMark
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripStatus
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.content.EwmStageFoot
import me.rosuh.easywatermark.ui.kit.content.EwmStageFootLayout
import me.rosuh.easywatermark.ui.kit.content.EwmStageRemoveTarget
import me.rosuh.easywatermark.ui.kit.content.EwmStageTools
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManage
import me.rosuh.easywatermark.ui.kit.content.EwmStickerManageBar
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTileShape
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchFill
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowEditor
import me.rosuh.easywatermark.ui.kit.content.StickerRowLayout
import me.rosuh.easywatermark.ui.kit.content.StickerRowWells
import me.rosuh.easywatermark.ui.kit.content.ewmCropMarks
import me.rosuh.easywatermark.ui.kit.content.ewmHexOf
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmPixelSize
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.painterResource

/**
 * Catalog sections of the kit's content group, one per component, in component order. Owned by the
 * content group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 * Every slot shows the component the page puts there, through the components' defaults where
 * they have them ([EwmStickerGridDefaults], [EwmTemplateRowDefaults], [EwmExportListDefaults]).
 */
val kitContentCatalog: List<EwmCatalogSection> = listOf(
    EwmCatalogSection("EwmColorSwatches") { SwatchesSample() },
    EwmCatalogSection("EwmColorPicker") { PickerSample() },
    EwmCatalogSection("EwmStickerTile") { StickerTileSample() },
    EwmCatalogSection("EwmStickerGrid") { StickerGridSample() },
    EwmCatalogSection("EwmTemplateRow") { TemplateRowSample() },
    EwmCatalogSection("EwmFontRow") { FontRowSample() },
    EwmCatalogSection("EwmFilmstrip") { FilmstripSample() },
    EwmCatalogSection("EwmExportList") { ExportListSample() },
    EwmCatalogSection("Stage parts (crop marks, work band, remove target)") { StageSample() },
)

// region Helpers

@Composable
private fun Caption(text: String) {
    EwmText(text, style = EwmTheme.type.caption, color = EwmTheme.colors.ink2)
}

/** A stand-in photo: content colours, so it reads as a picture and not as interface. */
@Composable
internal fun FakePhoto(seed: Int, modifier: Modifier = Modifier) {
    val c = EwmTheme.colors
    val pairs = listOf(
        c.presetCyan to c.presetBlack, c.presetAmber to c.presetRed, c.presetGreen to c.presetCyan,
        c.presetPink to c.presetAmber, c.presetWhite to c.presetCyan,
    )
    val (a, b) = pairs[seed % pairs.size]
    Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b))))
}

@Composable
internal fun stickerPainters() = listOf(
    painterResource(Res.drawable.ic_sticker_tape_do_not_copy),
    painterResource(Res.drawable.ic_sticker_receipt_sample),
    painterResource(Res.drawable.ic_sticker_label_private),
    painterResource(Res.drawable.ic_sticker_poster_original),
    painterResource(Res.drawable.ic_sticker_poster_no_repost),
    painterResource(Res.drawable.ic_sticker_seal_no_repost),
    painterResource(Res.drawable.ic_sticker_seal_theft),
    painterResource(Res.drawable.ic_sticker_seal_rights),
    painterResource(Res.drawable.ic_sticker_poster_no_ai),
)

// endregion

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchesSample() {
    var selected by remember { mutableStateOf<EwmSwatch?>(EwmSwatch.Preset(EwmSwatchPresets.DefaultIndex)) }
    val custom = Color(0xFF3A7BD5)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        Caption("Live (custom colour set) · no custom colour yet · disabled")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
            EwmColorSwatches(selected, custom, { selected = it })
            EwmColorSwatches(EwmSwatch.Custom, null, {})
            EwmColorSwatches(EwmSwatch.Preset(1), custom, {}, enabled = false)
        }
        Caption("Cell states: rest · hover · pressed · selected · selected + hover · focus · custom selected")
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8), verticalAlignment = Alignment.CenterVertically) {
            val white = EwmSwatchFill.Solid(EwmTheme.colors.presetWhite)
            val black = EwmSwatchFill.Solid(EwmTheme.colors.presetBlack)
            EwmColorSwatch(white, false, {}, "white")
            EwmColorSwatch(black, false, {}, "black", interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmColorSwatch(white, false, {}, "white", interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmColorSwatch(EwmSwatchFill.Solid(EwmTheme.colors.presetAmber), true, {}, "amber")
            EwmColorSwatch(black, true, {}, "black", interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmColorSwatch(white, false, {}, "white", interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
            EwmColorSwatch(EwmSwatchFill.Custom(custom), true, {}, "custom")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickerSample() {
    var color by remember { mutableStateOf(Color(0xFF3A7BD5)) }
    var swatch by remember { mutableStateOf<EwmSwatch?>(EwmSwatch.Custom) }
    val presetColors = EwmTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        Caption("Dock (phone colour panel) · #${ewmHexOf(color)}")
        EwmColorPicker(
            color = color,
            onColorChange = { color = it; swatch = EwmSwatch.Custom },
            onColorChangeFinished = {},
            layout = EwmColorPickerLayout.Dock,
            modifier = Modifier.widthIn(max = EwmTheme.size.inspectorL),
            swatches = {
                EwmColorSwatches(swatch, color, {
                    swatch = it
                    if (it is EwmSwatch.Preset) color = EwmSwatchPresets.color(presetColors, it.index)
                })
            },
            hex = { EwmHexField(color, { color = it; swatch = EwmSwatch.Custom }, "Hex colour") },
        )
        Caption("Inspector · knobs: focus on field, pressed (grown) on hue")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24)) {
            EwmColorPicker(
                color = color,
                onColorChange = { color = it; swatch = EwmSwatch.Custom },
                onColorChangeFinished = {},
                modifier = Modifier.width(EwmTheme.size.inspectorS - EwmTheme.space.space32),
            )
            EwmColorPicker(
                color = Color(0xFF808080),
                onColorChange = {},
                onColorChangeFinished = {},
                modifier = Modifier.width(EwmTheme.size.inspectorS - EwmTheme.space.space32),
                fieldInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickerTileSample() {
    val art = stickerPainters()
    val cell = Modifier.width(EwmTheme.size.stickerCell)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        Caption("rest · hover (+ delete badge on pointer) · pressed · applied · focus · busy")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            EwmStickerTile(art[0], "Do not copy", false, {}, cell)
            EwmStickerTile(art[1], "Sample", false, {}, cell, onRemove = {}, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmStickerTile(art[2], "Private", false, {}, cell, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmStickerTile(art[3], "Original", true, {}, cell)
            EwmStickerTile(art[4], "No repost", false, {}, cell, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
            EwmStickerTile(null, "Importing", false, {}, cell, busy = true)
        }
        Caption("manage: unchecked · checked · inert (applied, idle look) · mark = Checkbox --mark (default)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            EwmStickerTile(art[5], "Mine 1", false, {}, cell, manage = EwmStickerManage.Unchecked)
            EwmStickerTile(art[6], "Mine 2", true, {}, cell, manage = EwmStickerManage.Checked)
            EwmStickerTile(art[7], "Built-in", true, {}, cell, manage = EwmStickerManage.Inert)
            EwmStickerActionTile(EwmStickerActionKind.Import, "Import", {}, cell, inert = true)
        }
        Caption("special: none (selected) · none · import (hover) · all")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            EwmStickerActionTile(EwmStickerActionKind.None, "None", {}, cell, selected = true)
            EwmStickerActionTile(EwmStickerActionKind.None, "None", {}, cell)
            EwmStickerActionTile(EwmStickerActionKind.Import, "Import", {}, cell, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmStickerActionTile(EwmStickerActionKind.All, "All", {}, cell, contentDescription = "All stickers")
        }
        Caption("row shape: rail 无 (selected) over 导入 · applied well (bar under it) · well (pressed) · \"+N\" · \"+N\" with nothing hidden")
        val g = ContentGeometry
        StickerRowLayout(
            StickerRowWells(stickers = 2, edge = g.StickerWellMax),
            Modifier.width(g.StickerRailWidth + g.StickerRailGap + g.StickerWellMax * 4 + g.StickerWellGap * 3),
            rail = { upper, lower ->
                EwmStickerActionTile(EwmStickerActionKind.None, "None", {}, upper.modifier, selected = true, shape = EwmStickerTileShape.Row, targetPadding = upper.targetPadding)
                EwmStickerActionTile(EwmStickerActionKind.Import, "Import", {}, lower.modifier, shape = EwmStickerTileShape.Row, targetPadding = lower.targetPadding)
            },
        ) { well ->
            EwmStickerTile(art[8], "No AI", true, {}, well, shape = EwmStickerTileShape.Row)
            EwmStickerTile(art[0], "Do not copy", false, {}, well, shape = EwmStickerTileShape.Row, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmStickerActionTile(EwmStickerActionKind.All, "All", {}, well, shape = EwmStickerTileShape.Row, contentDescription = "All stickers", count = 15)
            EwmStickerActionTile(EwmStickerActionKind.All, "All", {}, well, shape = EwmStickerTileShape.Row, contentDescription = "All stickers")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickerGridSample() {
    val art = stickerPainters()
    val builtIns = art.take(8).mapIndexed { i, p -> EwmStickerGridItem("b$i", "Built-in $i", p, familyStart = i % 4 == 0) }
    val mine = listOf(EwmStickerGridItem("m0", "Mine 0", art[8]), EwmStickerGridItem("m1", "Importing", null, busy = true))
    val labels = EwmStickerGridLabels(none = "None", import = "Import", all = "All", allDescription = "All stickers", mine = "Mine", builtIn = "Built-in")
    var applied by remember { mutableStateOf<Any?>("b1") }
    var manage by remember { mutableStateOf<Set<Any>?>(null) }
    val width = Modifier.width(EwmTheme.size.inspectorM - EwmTheme.space.space32)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space32), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
            Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                Caption("Library, live (long-press / pencil slot enters manage)")
                EwmStickerGrid(
                    mine = mine, builtIns = builtIns, applied = applied, labels = labels,
                    onApply = { applied = it }, onClear = { applied = null }, onImport = {},
                    modifier = width,
                    manage = manage,
                    onToggle = { key -> manage = manage?.let { if (key in it) it - key else it + key } },
                    onEnterManage = { manage = setOf(it) },
                    onRemove = {},
                    mineAction = { EwmStickerGridDefaults.ManageButton("Manage stickers", { manage = emptySet() }) },
                    manageBar = {
                        val ticked = manage?.size ?: 0
                        val own = mine.count { !it.busy }
                        EwmStickerManageBar(
                            count = "$ticked selected",
                            selectAll = when (ticked) {
                                0 -> ToggleableState.Off
                                own -> ToggleableState.On
                                else -> ToggleableState.Indeterminate
                            },
                            onSelectAll = { manage = if (ticked == own) emptySet() else mine.filter { !it.busy }.map { it.key }.toSet() },
                            selectAllLabel = "Select all",
                            onDone = { manage = null },
                            doneLabel = "Done managing",
                        )
                    },
                    deleteFoot = {
                        EwmStickerGridDefaults.DeleteButton("Delete (${manage?.size ?: 0})", { manage = emptySet() }, enabled = !manage.isNullOrEmpty())
                    },
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                Caption("Library without 我的: no labels, built-ins from row 2")
                EwmStickerGrid(emptyList(), builtIns, null, labels, {}, {}, {}, width)
            }
            Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                Caption("Manage mode (static): bar in place of 我的, one ticked, others inert, delete foot")
                val mine2 = listOf(EwmStickerGridItem("m0", "Mine 0", art[8]), EwmStickerGridItem("m1", "Mine 1", art[0]))
                EwmStickerGrid(
                    mine = mine2, builtIns = builtIns.take(4), applied = "b1", labels = labels,
                    onApply = {}, onClear = {}, onImport = {},
                    modifier = width,
                    manage = setOf("m0"),
                    manageBar = {
                        EwmStickerManageBar("1 selected", ToggleableState.Indeterminate, {}, "Select all", {}, "Done managing")
                    },
                    deleteFoot = { EwmStickerGridDefaults.DeleteButton("Delete (1)", {}) },
                )
            }
        }
        Caption("Row (phone content panel), 390 and 320 wide: rail 无 / 导入, wells, \"+N\" (全部)")
        EwmStickerGrid(mine, builtIns, applied, labels, { applied = it }, { applied = null }, {}, Modifier.width(EwmTheme.size.inspectorL - EwmTheme.space.space48 + EwmTheme.space.space4 + EwmTheme.space.space2), layout = EwmStickerGridLayout.Row)
        EwmStickerGrid(mine, builtIns, applied, labels, { applied = it }, { applied = null }, {}, Modifier.width(EwmTheme.size.inspectorS - EwmTheme.space.space32), layout = EwmStickerGridLayout.Row)
    }
}

@Composable
private fun TemplateRowSample() {
    val actions: @Composable RowScope.() -> Unit = {
        EwmTemplateRowDefaults.EditButton("Edit template", {})
        EwmTemplateRowDefaults.DeleteButton("Delete template", {})
    }
    val width = Modifier.width(EwmTheme.size.inspectorM)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4)) {
        Caption("rest · hover · pressed · focus · disabled · two lines then ellipsis · editor")
        EwmTemplateRow("仅限本次投递", {}, width, actions = actions)
        EwmTemplateRow("Hovered row", {}, width, actions = actions, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
        EwmTemplateRow("Pressed text", {}, width, actions = actions, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
        EwmTemplateRow("Focused (ring inside)", {}, width, actions = actions, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
        EwmTemplateRow("Disabled while exporting", {}, width, enabled = false, actions = {
            EwmTemplateRowDefaults.EditButton("Edit template", {}, enabled = false)
            EwmTemplateRowDefaults.DeleteButton("Delete template", {}, enabled = false)
        })
        EwmTemplateRow("图片仅供测试，请勿作其他用途\n第二行文字也会显示\n第三行被省略号截断", {}, width, actions = actions)
        var draft by remember { mutableStateOf("仅限本次投递\n第二行") }
        EwmTemplateRowEditor(
            field = { EwmTextField(draft, { draft = it }, "Template text") },
            actions = {
                EwmTemplateRowDefaults.CancelButton("Cancel", {})
                EwmTemplateRowDefaults.DoneButton("Done", {}, enabled = draft.isNotBlank())
            },
            modifier = width,
        )
    }
}

@Composable
private fun FontRowSample() {
    val width = Modifier.width(EwmTheme.size.inspectorM)
    val sample = "图片仅供测试，请勿作其他用途"
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4)) {
        Caption("rest · hover · pressed · selected · loading · unavailable · focus")
        EwmFontRow("System default", sample, {}, width)
        EwmFontRow("Serif", sample, {}, width, sampleFamily = FontFamily.Serif, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
        EwmFontRow("Monospace", sample, {}, width, sampleFamily = FontFamily.Monospace, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
        EwmFontRow("宋体-简", sample, {}, width, sampleFamily = FontFamily.Serif, selected = true)
        EwmFontRow("Cursive", sample, {}, width, sampleFamily = FontFamily.Cursive, loading = true)
        EwmFontRow("Imported (file gone)", sample, {}, width, available = false)
        EwmFontRow("A very long font family name that has to end in an ellipsis", "line one\nline two", {}, width, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
        Caption("trigger: closed · expanded")
        EwmFontRowTrigger("宋体-简", {}, "Choose watermark font: 宋体-简", width, family = FontFamily.Serif)
        EwmFontRowTrigger("宋体-简", {}, "Choose watermark font: 宋体-简", width, family = FontFamily.Serif, expanded = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilmstripSample() {
    var current by remember { mutableStateOf(1) }
    val statuses = listOf(EwmFilmstripStatus.Ready, EwmFilmstripStatus.Ready, EwmFilmstripStatus.Pending, EwmFilmstripStatus.Failed, EwmFilmstripStatus.Ready)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        Caption("cells: rest · hover (+ remove on pointer) · pressed · selected · focus · pending · failed · blank")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmFilmstripCell(false, {}, "Photo 1 of 8", thumbnail = { FakePhoto(0) })
            EwmFilmstripCell(false, {}, "Photo 2 of 8", onRemove = {}, thumbnail = { FakePhoto(1) }, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmFilmstripCell(false, {}, "Photo 3 of 8", thumbnail = { FakePhoto(2) }, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmFilmstripCell(true, {}, "Photo 4 of 8", thumbnail = { FakePhoto(3) })
            EwmFilmstripCell(false, {}, "Photo 5 of 8", thumbnail = { FakePhoto(4) }, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
            EwmFilmstripCell(false, {}, "Photo 6 of 8", status = EwmFilmstripStatus.Pending, thumbnail = { FakePhoto(0) })
            EwmFilmstripCell(false, {}, "Photo 7 of 8", status = EwmFilmstripStatus.Failed)
            EwmFilmstripCell(false, {}, "Photo 8 of 8")
        }
        Caption("export marks: busy · done · failed (on a selected cell) · add tile · vertical cell")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmFilmstripCell(false, {}, "Photo 1", exportMark = EwmFilmstripExportMark.Busy, thumbnail = { FakePhoto(1) })
            EwmFilmstripCell(false, {}, "Photo 2", exportMark = EwmFilmstripExportMark.Done, thumbnail = { FakePhoto(2) })
            EwmFilmstripCell(true, {}, "Photo 3", exportMark = EwmFilmstripExportMark.Failed, thumbnail = { FakePhoto(3) })
            EwmFilmstripAddCell({})
            EwmFilmstripCell(true, {}, "Photo 4", orientation = Orientation.Vertical, thumbnail = { FakePhoto(4) })
        }
        Caption("strip, live: arrows skip the pending cell")
        EwmFilmstrip(
            count = statuses.size,
            selected = current,
            onSelect = { current = it },
            modifier = Modifier.width(EwmTheme.size.inspectorL),
            isSelectable = { statuses[it] == EwmFilmstripStatus.Ready },
        ) { index, cellModifier ->
            EwmFilmstripCell(
                selected = index == current,
                onClick = { if (statuses[index] == EwmFilmstripStatus.Ready) current = index },
                contentDescription = "Photo ${index + 1} of ${statuses.size}",
                modifier = cellModifier,
                status = statuses[index],
                onRemove = {},
                thumbnail = { FakePhoto(index) },
            )
        }
        Caption("counter: previous / next disabled at the ends")
        EwmFilmstripCounter(
            index = current + 1,
            count = statuses.size,
            onPrevious = { current = (current - 1).coerceAtLeast(0) },
            onNext = { current = (current + 1).coerceAtMost(statuses.size - 1) },
            previousLabel = "Previous",
            nextLabel = "Next",
            contentDescription = "Photo ${current + 1} of ${statuses.size}",
        )
    }
}

@Composable
private fun ExportListSample() {
    val width = Modifier.width(EwmTheme.size.inspectorM)
    Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space32)) {
        EwmExportList(
            heading = "Exporting 2 / 4",
            modifier = width,
            progress = { EwmExportListDefaults.Progress(2, 4, contentDescription = "Export progress: 2 of 4") },
        ) {
            EwmExportListItem("fuji-landscape", ".jpg", 1600, 1067, EwmExportItemState.Done, thumbnail = { FakePhoto(0) })
            EwmExportListItem("tower-portrait-with-a-very-long-file-name", ".jpg", 1067, 1600, EwmExportItemState.Busy, thumbnail = { FakePhoto(1) })
            EwmExportListItem("id-card", ".png", 640, 480, EwmExportItemState.Waiting, thumbnail = { FakePhoto(2) })
            EwmExportListItem("square", ".webp", 1080, 1080, EwmExportItemState.Idle)
        }
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24)) {
            EwmExportList(
                heading = "Exported 2 / 3 (1 failed)",
                modifier = width,
                status = EwmExportBatchStatus.Failed,
                retry = { EwmExportListDefaults.RetryButton("Retry failed", {}) },
            ) {
                EwmExportListItem(
                    "fuji-landscape", ".jpg", 1600, 1067, EwmExportItemState.Failed,
                    failureText = "A storage problem occurred while saving. Free up space and try again.",
                    thumbnail = { FakePhoto(3) },
                )
            }
            EwmExportList("Exported 3 / 3", width, status = EwmExportBatchStatus.Done) {}
            EwmExportList("Export cancelled (2 / 3 saved)", width, status = EwmExportBatchStatus.Cancelled) {}
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageSample() {
    val density = LocalEwmDensity.current
    val stage = EwmTheme.colors.stage
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        Caption("Photo with crop marks, the work band below it: tools (reset off, done on) + hint slot")
        Column(Modifier.width(EwmTheme.size.inspectorL).background(stage)) {
            Box(Modifier.padding(EwmTheme.space.space32).height(EwmTheme.size.dockPanel).width(EwmTheme.size.inspectorS - EwmTheme.space.space48).ewmCropMarks()) {
                FakePhoto(2)
            }
            EwmStageFoot(
                tools = { EwmStageTools(showReset = false, showDone = true, onReset = {}, onDone = {}, resetLabel = "Reset view", doneLabel = "Done", resetShortcut = "⌘0") },
                hint = { EwmHint("Low resolution · " + ewmPixelSize(640, 480), variant = EwmHintVariant.Stage, icon = EwmIcons.Warning) },
            )
        }
        Caption("Dragging a single mark: remove target (rest, over) · stacked for the rail")
        FlowRow(Modifier.background(stage).padding(EwmTheme.space.space16), horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space16), verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
            EwmStageRemoveTarget("Drag here to remove", over = false)
            EwmStageRemoveTarget("Drag here to remove", over = true)
            EwmStageRemoveTarget("Drag here to remove", over = false, stacked = true, modifier = Modifier.width(EwmTheme.size.targetTouch + EwmTheme.space.space16))
            Box(Modifier.height(EwmTheme.size.dockPanel)) {
                EwmStageFoot(layout = EwmStageFootLayout.Rail, tools = {
                    EwmStageTools(true, true, {}, {}, "Reset view", "Done", vertical = true)
                })
            }
        }
        if (density == EwmDensity.Pointer) Caption("Pointer: foot 48, pad 32") else Caption("Touch: foot 56, pad 24")
    }
}
