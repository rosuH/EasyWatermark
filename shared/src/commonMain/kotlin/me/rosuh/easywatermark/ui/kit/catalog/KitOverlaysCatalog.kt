package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.foundation.ewmPixelSize
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSearchField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopoverPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialogButton
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialogPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenu
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuAnchor
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuItem
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmMenuSeparator
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopoverPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheetPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmToast
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltip
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltipBubble
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmToastState
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * Catalog sections of the kit's overlays group, one per component, in component order. Owned by the
 * overlays group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 *
 * Every slot shows the component the page puts there: `EwmButton`, `EwmIconButton`,
 * `EwmSearchField`, `EwmFontRow`, `EwmSegmentedControl`, `EwmSlider`.
 */
val kitOverlaysCatalog: List<EwmCatalogSection> = listOf(
    EwmCatalogSection("EwmTooltip") { TooltipSection() },
    EwmCatalogSection("EwmPopover · EwmConfirmPopover") { PopoverSection() },
    EwmCatalogSection("EwmMenu") { MenuSection() },
    EwmCatalogSection("EwmDialog") { DialogSection() },
    EwmCatalogSection("EwmSheet") { SheetSection() },
    EwmCatalogSection("EwmToast · EwmToastHost") { ToastSection() },
    EwmCatalogSection("EwmHint") { HintSection() },
)

// region Tooltip

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TooltipSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            EwmTooltipBubble("返回")
            EwmTooltipBubble("添加图片", shortcut = "⌘O")
            EwmTooltipBubble("导出", shortcut = "Ctrl+S")
            EwmTooltipBubble("© 2026 rosuH · EasyWatermark · 仅供本次投稿使用，禁止转载与二次传播")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8), verticalAlignment = Alignment.CenterVertically) {
            EwmIconButton(EwmIcons.AddPhotos, "添加图片", {}, shortcut = "⌘O")
            EwmIconButton(EwmIcons.ResetView, "重置视图", {}, variant = EwmIconButtonVariant.Filled, shortcut = "⌘0")
            EwmButton("导出", {}, variant = EwmButtonVariant.Primary, icon = EwmIcons.Export, shortcut = "⌘S")
            EwmTooltip("仅供xx 申办xxx之用 他用无效，复印无效") {
                EwmText("仅供xx 申办xxx之用…", maxLines = 1, style = EwmTheme.type.caption, color = EwmTheme.colors.ink2)
            }
            EwmText(
                "Live: hover 500 ms or Tab (Pointer); long-press 500 ms (Touch).",
                style = EwmTheme.type.caption,
                color = EwmTheme.colors.ink2,
            )
        }
    }
}

// endregion

// region Popover

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopoverSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
        ) {
            EwmPopoverPanel(
                Modifier.width(EwmTheme.size.inspectorS),
                header = { FontSearch() },
                footer = { ImportButton() },
            ) { FontRows() }
            EwmConfirmPopoverPanel(
                title = "删除这个模板？",
                confirmButton = { ConfirmButton("删除", EwmButtonVariant.Danger) },
                dismissButton = { ConfirmButton("取消", EwmButtonVariant.Secondary) },
            )
            EwmConfirmPopoverPanel(
                title = "退出编辑？",
                text = "已选的照片会被移出，水印设置会保留。",
                confirmButton = { ConfirmButton("退出", EwmButtonVariant.Danger) },
                dismissButton = { ConfirmButton("取消", EwmButtonVariant.Secondary) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            var fonts by remember { mutableStateOf(false) }
            Box {
                EwmFontRowTrigger("思源黑体", { fonts = !fonts }, "选择水印字体：思源黑体", Modifier.width(EwmTheme.size.inspectorS), expanded = fonts)
                EwmPopover(
                    expanded = fonts,
                    onDismissRequest = { fonts = false },
                    contentDescription = "字体",
                    header = { FontSearch() },
                    footer = { ImportButton() },
                ) { FontRows() }
            }
            var confirm by remember { mutableStateOf(false) }
            Box {
                EwmButton("删除模板", { confirm = true }, variant = EwmButtonVariant.Danger)
                EwmConfirmPopover(
                    expanded = confirm,
                    onDismissRequest = { confirm = false },
                    title = "删除这个模板？",
                    confirmText = "删除",
                    onConfirm = { confirm = false },
                    dismissText = "取消",
                )
            }
        }
    }
}

@Composable
private fun FontRows() {
    var chosen by remember { mutableStateOf("思源黑体") }
    Column(Modifier.selectableGroup()) {
        listOf("系统默认", "思源黑体", "Inter", "Geist", "Noto Serif", "JetBrains Mono").forEach { name ->
            EwmFontRow(name, "仅供本次投稿使用", { chosen = name }, selected = name == chosen)
        }
    }
}

@Composable
private fun FontSearch() {
    var query by remember { mutableStateOf("") }
    EwmSearchField(query, { query = it }, placeholder = "搜索字体", clearContentDescription = "清除")
}

@Composable
private fun ImportButton() {
    EwmButton("从文件夹导入", {}, variant = EwmButtonVariant.Secondary, icon = EwmIcons.Folder)
}

/** The confirmation Popover's md buttons. */
@Composable
private fun ConfirmButton(text: String, variant: EwmButtonVariant) {
    EwmButton(text, {}, variant = variant, size = EwmButtonSize.Md)
}

// endregion

// region Menu

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MenuSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
        ) {
            EwmMenuPanel("照片 3") {
                EwmMenuItem("重试", {}, icon = EwmIcons.Retry)
                EwmMenuItem("移除", {}, icon = EwmIcons.Close, shortcut = "Delete")
            }
            EwmMenuPanel("条目状态") {
                EwmMenuItem("普通", {}, icon = EwmIcons.Edit, shortcut = "⌘E")
                EwmMenuItem("悬停", {}, icon = EwmIcons.Edit, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
                EwmMenuItem("按下", {}, icon = EwmIcons.Edit, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
                EwmMenuItem("键盘当前项", {}, icon = EwmIcons.Edit, interactionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
                EwmMenuItem("禁用", {}, icon = EwmIcons.Copy, shortcut = "⌘D", enabled = false)
                EwmMenuSeparator()
                EwmMenuItem("删除", {}, icon = EwmIcons.Delete, danger = true)
            }
            EwmMenuPanel("格式") {
                EwmMenuItem("JPEG", {}, checked = true)
                EwmMenuItem("PNG", {}, checked = false)
                EwmMenuItem("WebP", {}, checked = false)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12), verticalAlignment = Alignment.CenterVertically) {
            var format by remember { mutableStateOf("JPEG") }
            var dropdown by remember { mutableStateOf(false) }
            Box {
                EwmButton("格式：$format", { dropdown = true }, icon = EwmIcons.CaretDown, expanded = dropdown)
                EwmMenu(expanded = dropdown, onDismissRequest = { dropdown = false }, contentDescription = "格式") {
                    listOf("JPEG", "PNG", "WebP").forEach { f ->
                        EwmMenuItem(f, { format = f }, checked = f == format)
                    }
                }
            }
            var at by remember { mutableStateOf<EwmMenuAnchor?>(null) }
            Box(
                Modifier
                    .width(EwmTheme.size.inspectorS)
                    .height(EwmTheme.size.controlTouch)
                    .background(EwmTheme.colors.field, RoundedCornerShape(EwmTheme.radius.radiusMd))
                    .ewmContextMenuTrigger { at = EwmMenuAnchor.At(it) },
                contentAlignment = Alignment.Center,
            ) {
                EwmText("右键 / 长按这里", style = EwmTheme.type.caption, color = EwmTheme.colors.ink2)
                EwmMenu(
                    expanded = at != null,
                    onDismissRequest = { at = null },
                    contentDescription = "模板",
                    anchor = at ?: EwmMenuAnchor.Trigger,
                ) {
                    EwmMenuItem("编辑", {}, icon = EwmIcons.Edit)
                    EwmMenuSeparator()
                    EwmMenuItem("删除", {}, icon = EwmIcons.Delete, danger = true)
                }
            }
        }
    }
}

// endregion

// region Dialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
        ) {
            EwmDialogPanel(
                title = "退出编辑？",
                text = "已选的照片会被移出，水印设置会保留。",
                confirmButton = { EwmDialogButton("退出", {}, EwmButtonVariant.Danger) },
                dismissButton = { EwmDialogButton("取消", {}, EwmButtonVariant.Secondary) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
            EwmDialogPanel(
                title = "删除这个模板？",
                confirmButton = { EwmDialogButton("删除", {}, EwmButtonVariant.Danger) },
                dismissButton = { EwmDialogButton("取消", {}, EwmButtonVariant.Secondary) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
            EwmDialogPanel(
                title = "更快预览",
                text = "允许读取全部照片后，选图时可以直接预览原图，不必等待导入。你可以随时在设置里更改。",
                icon = EwmIcons.Lock,
                confirmButton = { EwmDialogButton("允许访问所有照片", {}, EwmButtonVariant.Primary) },
                dismissButton = { EwmDialogButton("仍要选择图片", {}, EwmButtonVariant.Secondary) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
        }
        var open by remember { mutableStateOf(false) }
        EwmButton("打开 Dialog", { open = true })
        EwmDialog(
            visible = open,
            onDismissRequest = { open = false },
            title = "退出编辑？",
            confirmText = "退出",
            onConfirm = { open = false },
            dismissText = "取消",
            text = "已选的照片会被移出，水印设置会保留。",
        )
    }
}

// endregion

// region Sheet

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
        ) {
            EwmSheetPanel(
                title = "导出",
                modifier = Modifier.width(EwmTheme.size.inspectorL),
                actions = { SheetAction("导出", EwmButtonVariant.Primary) {} },
            ) { SheetBody() }
            EwmSheetPanel(
                title = "导出",
                modifier = Modifier.width(EwmTheme.size.inspectorL),
                locked = true,
                actions = { SheetAction("取消导出", EwmButtonVariant.Secondary) {} },
            ) { SheetBody() }
        }
        var open by remember { mutableStateOf(false) }
        var locked by remember { mutableStateOf(false) }
        EwmButton("打开 Sheet", { open = true })
        EwmSheet(
            visible = open,
            onDismissRequest = { open = false },
            title = "导出",
            locked = locked,
            actions = {
                if (locked) {
                    SheetAction("取消导出", EwmButtonVariant.Secondary) { locked = false }
                } else {
                    SheetAction("导出", EwmButtonVariant.Primary) { locked = true }
                }
            },
        ) { SheetBody() }
    }
}

@Composable
private fun SheetBody() {
    var format by remember { mutableStateOf(0) }
    var quality by remember { mutableStateOf(92f) }
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        EwmSegmentedControl(
            listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG"), EwmSegment(2, "WebP")),
            selected = format,
            onSelect = { format = it },
            contentDescription = "格式",
        )
        EwmSlider("质量", quality, { quality = it }, valueRange = 20f..100f)
        EwmHint("目标：相册", icon = EwmIcons.Album)
    }
}

/** The Sheet's commit slot: an lg block `EwmButton`. */
@Composable
private fun SheetAction(text: String, variant: EwmButtonVariant, onClick: () -> Unit) {
    EwmButton(text, onClick, variant = variant, size = EwmButtonSize.Lg, fill = true)
}

// endregion

// region Toast

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToastSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
        ) {
            EwmToast("复制成功")
            EwmToast("已另存为：tower-portrait-ewm.jpg", kind = EwmToastKind.Success)
            EwmToast("无法打开这张图片。请换一张。", kind = EwmToastKind.Failure)
        }
        val toasts = rememberEwmToastState()
        var n by remember { mutableStateOf(0) }
        Box(
            Modifier
                .fillMaxWidth()
                .height(EwmTheme.size.dockPanel)
                .background(EwmTheme.colors.stage, RoundedCornerShape(EwmTheme.radius.radiusMd)),
        ) {
            Row(Modifier.padding(EwmTheme.space.space12), horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                EwmButton("普通", { toasts.show("复制成功 ${++n}") }, size = EwmButtonSize.Sm)
                EwmButton("成功", { toasts.show("已另存为：photo-${++n}.jpg", EwmToastKind.Success) }, size = EwmButtonSize.Sm)
                EwmButton("失败", { toasts.show("无法分享。请重试。", EwmToastKind.Failure) }, size = EwmButtonSize.Sm)
            }
            EwmToastHost(toasts, Modifier.align(Alignment.BottomCenter).padding(bottom = EwmTheme.space.space16))
        }
    }
}

// endregion

// region Hint

@Composable
private fun HintSection() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space16)) {
        EwmHint("这个 Android 版本仅列出基本的系统字族。仍然可以导入。", icon = EwmIcons.Note, onDismissRequest = {})
        EwmHint("目标：相册", icon = EwmIcons.Album)
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24)) {
            EwmHint("悬停", onDismissRequest = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmHint("按下", onDismissRequest = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmHint("焦点", onDismissRequest = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(EwmTheme.colors.stage, RoundedCornerShape(EwmTheme.radius.radiusMd))
                .padding(EwmTheme.space.space12),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EwmHint("该字体不支持之前的样式，已重置为正常样式。", variant = EwmHintVariant.Stage, icon = EwmIcons.Note, onDismissRequest = {})
            EwmHint("原图像素较低 · " + ewmPixelSize(640, 480), variant = EwmHintVariant.Stage, icon = EwmIcons.Warning)
        }
    }
}

// endregion
