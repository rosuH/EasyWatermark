package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmCheckbox
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChipsLayout
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSearchField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSelectionMark
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextFieldDisplay
import me.rosuh.easywatermark.ui.kit.inputs.EwmValueField
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * Catalog sections of the kit's inputs group, one per component, in component order. Owned by the
 * inputs group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 * Sample copy is the spec cards' Chinese; product code passes `stringResource`.
 */
val kitInputsCatalog: List<EwmCatalogSection> = listOf(
    EwmCatalogSection("EwmButton") { ButtonSamples() },
    EwmCatalogSection("EwmIconButton") { IconButtonSamples() },
    EwmCatalogSection("EwmSegmentedControl") { SegmentedSamples() },
    EwmCatalogSection("EwmChoiceChips") { ChipsSamples() },
    EwmCatalogSection("EwmSlider") { SliderSamples() },
    EwmCatalogSection("EwmValueField · EwmHexField") { ValueFieldSamples() },
    EwmCatalogSection("EwmTextField") { TextFieldSamples() },
    EwmCatalogSection("EwmSearchField") { SearchFieldSamples() },
    EwmCatalogSection("EwmSwitch") { SwitchSamples() },
    EwmCatalogSection("EwmCheckbox · EwmSelectionMark") { CheckboxSamples() },
)

/** The static states every section shows, in the spec cards' column order. */
private enum class Demo(val title: String, val preview: EwmPreviewState?) {
    Rest("静止", null),
    Hover("悬停", EwmPreviewState.Hovered),
    Pressed("按下", EwmPreviewState.Pressed),
    Focus("焦点", EwmPreviewState.Focused),
}

@Composable
private fun demoSource(demo: Demo): MutableInteractionSource =
    if (demo.preview == null) remember { MutableInteractionSource() } else rememberEwmPreviewInteractionSource(demo.preview)

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    EwmText(text, modifier, style = EwmTheme.type.caption, color = EwmTheme.colors.ink2)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Grid(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12),
        verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun Labeled(caption: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4)) {
        Caption(caption)
        content()
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
        EwmText(title, style = EwmTheme.type.labelSm, color = EwmTheme.colors.ink2)
        content()
    }
}

@Composable
private fun SectionColumn(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24)) { content() }
}

// region Button

@Composable
private fun ButtonSamples() = SectionColumn {
    val variants = listOf(
        EwmButtonVariant.Primary to "导出",
        EwmButtonVariant.Secondary to "取消导出",
        EwmButtonVariant.Text to "取消",
        EwmButtonVariant.TextAccent to "完成",
        EwmButtonVariant.Danger to "删除",
    )
    variants.forEach { (variant, text) ->
        Group(variant.name) {
            Grid {
                Demo.entries.forEach { demo ->
                    Labeled(demo.title) {
                        EwmButton(
                            text,
                            onClick = {},
                            variant = variant,
                            icon = if (variant == EwmButtonVariant.Primary) EwmIcons.Export else null,
                            interactionSource = demoSource(demo),
                        )
                    }
                }
                Labeled("禁用") { EwmButton(text, {}, variant = variant, enabled = false) }
                Labeled("加载") { EwmButton(text, {}, variant = variant, loading = true, icon = if (variant == EwmButtonVariant.Primary) EwmIcons.Export else null) }
            }
        }
    }
    Group("Tiers (lg · md · sm) and expanded") {
        Grid {
            EwmButtonSize.entries.forEach { size ->
                Labeled(size.name) { EwmButton("导出", {}, variant = EwmButtonVariant.Primary, size = size, icon = EwmIcons.Export) }
                Labeled("${size.name} secondary") { EwmButton("重试失败", {}, size = size, icon = EwmIcons.Retry) }
            }
            Labeled("展开") { EwmButton("导出", {}, variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, expanded = true) }
            Labeled("两个字，最小宽") { EwmButton("完成", {}, variant = EwmButtonVariant.Primary, size = EwmButtonSize.Lg) }
        }
    }
    Group("Block and long label (wraps, never cut)") {
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmButton("选择图片", {}, variant = EwmButtonVariant.Primary, size = EwmButtonSize.Lg, fill = true, icon = EwmIcons.AddPhotos)
            Box(Modifier.width(EwmTheme.size.stickerCell + EwmTheme.space.space48 + EwmTheme.space.space8)) {
                EwmButton("Fehlgeschlagene wiederholen", {}, size = EwmButtonSize.Md)
            }
        }
    }
    Group("In a bar: one line, shortcut in the tooltip · icon only when the bar gives way · loading") {
        Grid {
            Labeled("singleLine + ⌘S") {
                EwmButton("导出", {}, variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, singleLine = true, shortcut = "⌘S")
            }
            Labeled("iconOnly") { EwmButton("导出", {}, variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, iconOnly = true) }
            Labeled("iconOnly text") { EwmButton("添加图片", {}, variant = EwmButtonVariant.Text, icon = EwmIcons.AddPhotos, iconOnly = true) }
            Labeled("加载") { EwmButton("导出", {}, variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, loading = true) }
        }
    }
}

// endregion

// region IconButton

@Composable
private fun IconButtonSamples() = SectionColumn {
    val variants = listOf(
        Triple(EwmIconButtonVariant.Plain, EwmIcons.AddPhotos, "添加图片"),
        Triple(EwmIconButtonVariant.Strong, EwmIcons.Back, "返回"),
        Triple(EwmIconButtonVariant.Filled, EwmIcons.ResetView, "重置视图"),
    )
    variants.forEach { (variant, icon, label) ->
        Group(variant.name) {
            Grid {
                Demo.entries.forEach { demo ->
                    Labeled(demo.title) { EwmIconButton(icon, label, {}, variant = variant, interactionSource = demoSource(demo)) }
                }
                Labeled("禁用") { EwmIconButton(icon, label, {}, variant = variant, enabled = false) }
            }
        }
    }
    Group("Toggle (模板列表) and Small (pointer only)") {
        var on by remember { mutableStateOf(true) }
        Grid {
            Labeled("开") { EwmIconButton(EwmIcons.TemplateList, "模板列表", { on = !on }, variant = EwmIconButtonVariant.Filled, checked = on) }
            Labeled("关") { EwmIconButton(EwmIcons.TemplateList, "模板列表", {}, variant = EwmIconButtonVariant.Filled, checked = false) }
            Labeled("开 · 禁用") { EwmIconButton(EwmIcons.TemplateList, "模板列表", {}, checked = true, enabled = false) }
            Labeled("Small") { EwmIconButton(EwmIcons.Edit, "编辑模板", {}, size = EwmIconButtonSize.Small) }
            Labeled("Small 悬停") {
                EwmIconButton(EwmIcons.Delete, "删除模板", {}, size = EwmIconButtonSize.Small, interactionSource = demoSource(Demo.Hover))
            }
        }
    }
}

// endregion

// region SegmentedControl

private enum class Mode { Text, Sticker }

@Composable
private fun SegmentedSamples() = SectionColumn {
    val narrow = Modifier.widthIn(max = EwmTheme.size.inspectorS)
    var tile by remember { mutableStateOf(0) }
    Group("Text (重复 / 单个) — live") {
        EwmSegmentedControl(
            listOf(EwmSegment(0, "重复"), EwmSegment(1, "单个")),
            selected = tile,
            onSelect = { tile = it },
            contentDescription = "平铺格式",
            modifier = narrow,
        )
    }
    Group("Icon + text, segment states (rest · hover · pressed · focus on the 2nd)") {
        Demo.entries.drop(1).forEach { demo ->
            val sources = listOf(remember { MutableInteractionSource() }, demoSource(demo))
            EwmSegmentedControl(
                listOf(
                    EwmSegment(Mode.Text, "文字", icon = EwmIcons.ContentText),
                    EwmSegment(Mode.Sticker, "贴纸", icon = EwmIcons.ContentSticker),
                ),
                selected = Mode.Text,
                onSelect = {},
                contentDescription = "模式",
                modifier = narrow,
                interactionSources = sources,
            )
        }
    }
    var paint by remember { mutableStateOf(0) }
    Group("Glyph + text (Aa 填充 / Aa 描边)") {
        EwmSegmentedControl(
            listOf(
                EwmSegment(0, "填充", glyph = EwmSegmentGlyph(bold = true)),
                EwmSegment(1, "描边", glyph = EwmSegmentGlyph(outline = true)),
            ),
            selected = paint,
            onSelect = { paint = it },
            contentDescription = "填充与描边",
            modifier = narrow,
        )
    }
    var weight by remember { mutableStateOf(0) }
    Group("Glyph only (four weights), one segment disabled") {
        EwmSegmentedControl(
            listOf(
                EwmSegment(0, "正常", glyph = EwmSegmentGlyph(), showLabel = false),
                EwmSegment(1, "粗体", glyph = EwmSegmentGlyph(bold = true), showLabel = false),
                EwmSegment(2, "斜体", glyph = EwmSegmentGlyph(italic = true), showLabel = false),
                EwmSegment(3, "斜体加粗", glyph = EwmSegmentGlyph(bold = true, italic = true), showLabel = false, enabled = false),
            ),
            selected = weight,
            onSelect = { weight = it },
            contentDescription = "字重",
            modifier = narrow,
        )
    }
    Group("Disabled (the chosen segment keeps its block)") {
        EwmSegmentedControl(
            listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG")),
            selected = 1,
            onSelect = {},
            contentDescription = "格式",
            modifier = narrow,
            enabled = false,
        )
    }
    Group("Long labels: step down, then stack") {
        EwmSegmentedControl(
            listOf(EwmSegment(0, "Wiederholen"), EwmSegment(1, "Einzeln platzieren")),
            selected = 0,
            onSelect = {},
            contentDescription = "Kachelmodus",
            modifier = Modifier.width(EwmTheme.size.dockPanel + EwmTheme.space.space48),
        )
    }
}

// endregion

// region ChoiceChips

private val sampleTemplates = listOf(
    EwmChoiceChip(1, "仅供xx 申办xxx之用 他用无效"),
    EwmChoiceChip(2, "仅限本次投递"),
    EwmChoiceChip(3, "图片仅供测试\n请勿作其他用途"),
    EwmChoiceChip(4, "身份证复印件仅用于办理银行开户业务，再次复印无效"),
    EwmChoiceChip(5, "样张"),
)

@Composable
private fun ChipsSamples() = SectionColumn {
    var chosen by remember { mutableStateOf<Int?>(2) }
    Group("Scroll (end fade) with 添加 — live") {
        EwmChoiceChips(
            sampleTemplates,
            selected = chosen,
            onSelect = { chosen = it },
            contentDescription = "模板",
            modifier = Modifier.widthIn(max = EwmTheme.size.inspectorM),
            onAdd = {},
        )
    }
    Group("Wrap") {
        EwmChoiceChips(
            sampleTemplates,
            selected = chosen,
            onSelect = { chosen = it },
            contentDescription = "模板",
            modifier = Modifier.widthIn(max = EwmTheme.size.inspectorM),
            layout = EwmChoiceChipsLayout.Wrap,
            onAdd = {},
        )
    }
    Group("Chip states (rest · hover · pressed · focus) and disabled") {
        Grid {
            Demo.entries.forEach { demo ->
                Labeled(demo.title) {
                    EwmChoiceChips(
                        listOf(EwmChoiceChip(1, "仅限本次投递")),
                        selected = null,
                        onSelect = {},
                        contentDescription = "模板",
                        layout = EwmChoiceChipsLayout.Wrap,
                        interactionSources = listOf(demoSource(demo)),
                    )
                }
            }
            Labeled("选中") { EwmChoiceChips(listOf(EwmChoiceChip(1, "仅限本次投递")), 1, {}, "模板", layout = EwmChoiceChipsLayout.Wrap) }
            Labeled("禁用") { EwmChoiceChips(listOf(EwmChoiceChip(1, "仅限本次投递")), 1, {}, "模板", layout = EwmChoiceChipsLayout.Wrap, enabled = false) }
        }
    }
}

// endregion

// region Slider

@Composable
private fun SliderSamples() = SectionColumn {
    val panel = Modifier.widthIn(max = EwmTheme.size.inspectorM)
    var size by remember { mutableFloatStateOf(14f) }
    var alpha by remember { mutableFloatStateOf(100f) }
    var angle by remember { mutableFloatStateOf(315f) }
    var quality by remember { mutableFloatStateOf(80f) }
    Group("Plain, ruler (angle) — live") {
        Column(panel) {
            EwmSlider("大小", size, { size = it }, valueRange = 1f..100f)
            EwmSlider("不透明度", alpha, { alpha = it }, valueRange = 0f..100f, unit = "%")
            EwmSlider("角度", angle, { angle = it }, valueRange = 0f..360f, unit = "°", variant = EwmSliderVariant.Ruler)
            EwmSlider("质量", quality, { quality = it }, valueRange = 20f..100f, step = 20f)
        }
    }
    var snapAngle by remember { mutableFloatStateOf(315f) }
    Group("Snap: drag near 0/90/180/270/360° or back to the start (ring)") {
        Column(panel) {
            EwmSlider(
                "角度", snapAngle, { snapAngle = it }, valueRange = 0f..360f,
                snapPoints = listOf(0f, 90f, 180f, 270f, 360f), unit = "°", variant = EwmSliderVariant.Ruler,
            )
        }
    }
    Group("Hover (pointer halo), focus, disabled") {
        Column(panel) {
            EwmSlider("水平", 120f, {}, valueRange = 0f..500f, interactionSource = demoSource(Demo.Hover))
            EwmSlider("垂直", 60f, {}, valueRange = 0f..500f, interactionSource = demoSource(Demo.Focus))
            EwmSlider("水平", 0f, {}, valueRange = 0f..500f, enabled = false)
            EwmSlider("角度", 90f, {}, valueRange = 0f..360f, unit = "°", variant = EwmSliderVariant.Ruler, enabled = false)
        }
    }
    Group("Narrow ruler: numbers every 90°") {
        Box(Modifier.width(EwmTheme.size.inspectorS - EwmTheme.space.space48 - EwmTheme.space.space24)) {
            EwmSlider("角度", 45f, {}, valueRange = 0f..360f, unit = "°", variant = EwmSliderVariant.Ruler)
        }
    }
}

// endregion

// region ValueField

@Composable
private fun ValueFieldSamples() = SectionColumn {
    var degree by remember { mutableFloatStateOf(315f) }
    var color by remember { mutableStateOf(Color(0xFFFFB800)) }
    var open by remember { mutableStateOf(false) }
    Group("Number — live (type 420 → 360; Esc restores; ↑ ↓ step)") {
        Grid {
            Labeled("角度") { EwmValueField(degree, { degree = it }, "角度", valueRange = 0f..360f, unit = "°") }
            Labeled("不透明度") { EwmValueField(100f, {}, "不透明度", unit = "%") }
            Labeled("水平") { EwmValueField(500f, {}, "水平", valueRange = 0f..500f) }
        }
    }
    Group("States") {
        Grid {
            Labeled("悬停") { EwmValueField(315f, {}, "角度", valueRange = 0f..360f, unit = "°", interactionSource = demoSource(Demo.Hover)) }
            Labeled("焦点") { EwmValueField(315f, {}, "角度", valueRange = 0f..360f, unit = "°", interactionSource = demoSource(Demo.Focus)) }
            Labeled("拖动滑块时") { EwmValueField(315f, {}, "角度", valueRange = 0f..360f, unit = "°", highlighted = true) }
            Labeled("禁用") { EwmValueField(80f, {}, "质量", valueRange = 20f..100f, step = 20f, enabled = false) }
        }
    }
    Group("Hex: none · display chip · toggle chip — live") {
        Grid {
            Labeled("无色块") { EwmHexField(color, { color = it }, "色值") }
            Labeled("色块") { EwmHexField(color, { color = it }, "色值", chip = EwmHexChip.Display) }
            Labeled(if (open) "取色器已展开" else "取色器") {
                EwmHexField(color, { color = it }, "色值", chip = EwmHexChip.Toggle(open) { open = !open })
            }
            Labeled("禁用") { EwmHexField(color, {}, "色值", chip = EwmHexChip.Display, enabled = false) }
        }
    }
}

// endregion

// region TextField

@Composable
private fun TextFieldSamples() = SectionColumn {
    val panel = Modifier.widthIn(max = EwmTheme.size.inspectorM)
    var text by remember { mutableStateOf("图片仅供测试，请勿作其他用途") }
    var empty by remember { mutableStateOf("") }
    Group("Multi-line — live (grows to three lines, then scrolls)") {
        Column(panel, verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmTextField(text, { text = it }, "水印文字", placeholder = "水印文字")
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                EwmTextField(empty, { empty = it }, "水印文字", placeholder = "水印文字", modifier = Modifier.weight(1f))
                // The beside-button: a filled IconButton, the same height.
                EwmIconButton(EwmIcons.TemplateList, "模板列表", {}, variant = EwmIconButtonVariant.Filled)
            }
        }
    }
    Group("States") {
        Column(panel, verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmTextField("悬停", {}, "水印文字", interactionSource = demoSource(Demo.Hover))
            EwmTextField("焦点", {}, "水印文字", interactionSource = demoSource(Demo.Focus))
            EwmTextField("", {}, "水印文字", placeholder = "禁用", enabled = false)
            EwmTextField("单行 single line that scrolls sideways when it does not fit", {}, "名称", singleLine = true)
        }
    }
    Group("Display in the dock panel (first line, …)") {
        Column(panel, verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            EwmTextFieldDisplay("图片仅供测试\n请勿作其他用途", {}, "水印文字")
            EwmTextFieldDisplay("", {}, "水印文字", placeholder = "水印文字")
        }
    }
}

// endregion

// region SearchField

@Composable
private fun SearchFieldSamples() = SectionColumn {
    val panel = Modifier.widthIn(max = EwmTheme.size.inspectorM)
    var query by remember { mutableStateOf("") }
    Column(panel, verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
        Labeled("Live (Esc clears)") { EwmSearchField(query, { query = it }, "搜索字体", "清除字体搜索") }
        Labeled("已填") { EwmSearchField("Noto", {}, "搜索字体", "清除字体搜索") }
        Labeled("悬停") { EwmSearchField("", {}, "搜索字体", "清除字体搜索", interactionSource = demoSource(Demo.Hover)) }
        Labeled("焦点") { EwmSearchField("Noto", {}, "搜索字体", "清除字体搜索", interactionSource = demoSource(Demo.Focus)) }
        Labeled("禁用（字体还在加载）") { EwmSearchField("", {}, "搜索字体", "清除字体搜索", enabled = false) }
    }
}

// endregion

// region Switch

@Composable
private fun SwitchSamples() = SectionColumn {
    var live by remember { mutableStateOf(true) }
    listOf(false, true).forEach { checked ->
        Group(if (checked) "开" else "关") {
            Grid {
                Demo.entries.forEach { demo ->
                    Labeled(demo.title) { EwmSwitch(checked, {}, interactionSource = demoSource(demo)) }
                }
                Labeled("禁用") { EwmSwitch(checked, {}, enabled = false) }
            }
        }
    }
    Group("Live") { EwmSwitch(live, { live = it }) }
}

// endregion

// region Checkbox

@Composable
private fun CheckboxSamples() = SectionColumn {
    var live by remember { mutableStateOf(ToggleableState.Indeterminate) }
    listOf(ToggleableState.Off, ToggleableState.On, ToggleableState.Indeterminate).forEach { state ->
        Group(state.name) {
            Grid {
                Demo.entries.forEach { demo ->
                    Labeled(demo.title) { EwmCheckbox(state, {}, interactionSource = demoSource(demo)) }
                }
                Labeled("禁用") { EwmCheckbox(state, {}, enabled = false) }
            }
        }
    }
    Group("Live 全选 (mixed → all → none)") {
        EwmCheckbox(live, {
            live = if (live == ToggleableState.On) ToggleableState.Off else ToggleableState.On
        })
    }
    Group("Selection mark on content (light and dark pictures)") {
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            listOf(EwmTheme.colors.presetWhite, EwmTheme.colors.presetBlack, EwmTheme.colors.presetAmber).forEach { picture ->
                listOf(false, true).forEach { checked ->
                    Box(
                        Modifier.size(EwmTheme.size.stickerCell).background(picture, RoundedCornerShape(EwmTheme.radius.radiusMd)),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        EwmSelectionMark(checked, Modifier.padding(EwmTheme.space.space4))
                    }
                }
            }
        }
    }
}

// endregion
