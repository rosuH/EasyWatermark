package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmConfirmPopoverPanel
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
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
import me.rosuh.easywatermark.ui.kit.overlays.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmToastState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * Catalog sections of the kit's overlays group, one per component, in component order. Owned by the
 * overlays group: append `EwmCatalogSection("Ewm…", { … })` here; [EwmCatalogScreen] lists it.
 *
 * Buttons inside overlays are slots for the inputs group's `EwmButton` / `EwmIconButton`; here they
 * are plain foundation placeholders ([SlotButton], [SlotIconButton]) so this list builds on its own.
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
            EwmTooltip("添加图片", shortcut = "⌘O") { SlotIconButton("添加图片") {} }
            EwmTooltip("重置视图", shortcut = "⌘0") { SlotIconButton("重置视图") {} }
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
                header = { SlotField("搜索字体") },
                footer = { SlotButton("从文件夹导入", SlotKind.Secondary) },
            ) { FontRows() }
            EwmConfirmPopoverPanel(
                title = "删除这个模板？",
                confirmButton = { SlotButton("删除", SlotKind.Danger) },
                dismissButton = { SlotButton("取消", SlotKind.Secondary) },
            )
            EwmConfirmPopoverPanel(
                title = "退出编辑？",
                text = "已选的照片会被移出，水印设置会保留。",
                confirmButton = { SlotButton("退出", SlotKind.Danger) },
                dismissButton = { SlotButton("取消", SlotKind.Secondary) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            var fonts by remember { mutableStateOf(false) }
            Box {
                SlotButton("字体 · 打开浮层", SlotKind.Secondary) { fonts = !fonts }
                EwmPopover(
                    expanded = fonts,
                    onDismissRequest = { fonts = false },
                    label = "字体",
                    header = { SlotField("搜索字体") },
                    footer = { SlotButton("从文件夹导入", SlotKind.Secondary) },
                ) { FontRows() }
            }
            var confirm by remember { mutableStateOf(false) }
            Box {
                SlotButton("删除模板", SlotKind.Danger) { confirm = true }
                EwmConfirmPopover(
                    expanded = confirm,
                    onDismissRequest = { confirm = false },
                    title = "删除这个模板？",
                    confirmButton = { SlotButton("删除", SlotKind.Danger) { confirm = false } },
                    dismissButton = { SlotButton("取消", SlotKind.Secondary) { confirm = false } },
                )
            }
        }
    }
}

@Composable
private fun FontRows() {
    listOf("系统默认", "思源黑体", "Inter", "Geist", "Noto Serif", "JetBrains Mono").forEach { name ->
        val source = remember { MutableInteractionSource() }
        val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
        Box(
            Modifier
                .fillMaxWidth()
                .clickable(source, indication = null, role = Role.Button) {}
                .heightIn(min = LocalEwmDensity.current.row)
                .ewmFocusRing(source, shape, inset = true)
                .indication(source, rememberEwmIndication(shape))
                .padding(horizontal = EwmTheme.space.space8),
            contentAlignment = Alignment.CenterStart,
        ) { EwmText(name, style = EwmTheme.type.bodySm) }
    }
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
                SlotButton("格式：$format", SlotKind.Secondary) { dropdown = true }
                EwmMenu(expanded = dropdown, onDismissRequest = { dropdown = false }, label = "格式") {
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
                    label = "模板",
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
                confirmButton = { SlotButton("退出", SlotKind.Danger, large = true) },
                dismissButton = { SlotButton("取消", SlotKind.Secondary, large = true) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
            EwmDialogPanel(
                title = "删除这个模板？",
                confirmButton = { SlotButton("删除", SlotKind.Danger, large = true) },
                dismissButton = { SlotButton("取消", SlotKind.Secondary, large = true) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
            EwmDialogPanel(
                title = "更快预览",
                text = "允许读取全部照片后，选图时可以直接预览原图，不必等待导入。你可以随时在设置里更改。",
                icon = EwmIcons.Lock,
                confirmButton = { SlotButton("允许访问所有照片", SlotKind.Primary, large = true) },
                dismissButton = { SlotButton("仍要选择图片", SlotKind.Secondary, large = true) },
                modifier = Modifier.width(EwmTheme.size.inspectorS),
            )
        }
        var open by remember { mutableStateOf(false) }
        SlotButton("打开 Dialog", SlotKind.Secondary) { open = true }
        EwmDialog(
            visible = open,
            onDismissRequest = { open = false },
            title = "退出编辑？",
            text = "已选的照片会被移出，水印设置会保留。",
            confirmButton = { SlotButton("退出", SlotKind.Danger, large = true) { open = false } },
            dismissButton = { SlotButton("取消", SlotKind.Secondary, large = true) { open = false } },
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
                closeButton = { SlotIconButton("关闭") {} },
                modifier = Modifier.width(EwmTheme.size.inspectorL),
                actions = { SlotButton("导出", SlotKind.Primary, large = true, fill = true) },
            ) { SheetBody() }
            EwmSheetPanel(
                title = "导出",
                closeButton = { SlotIconButton("关闭", enabled = false) {} },
                modifier = Modifier.width(EwmTheme.size.inspectorL),
                locked = true,
                actions = { SlotButton("取消导出", SlotKind.Secondary, large = true, fill = true) },
            ) { SheetBody() }
        }
        var open by remember { mutableStateOf(false) }
        var locked by remember { mutableStateOf(false) }
        SlotButton("打开 Sheet", SlotKind.Secondary) { open = true }
        EwmSheet(
            visible = open,
            onDismissRequest = { open = false },
            title = "导出",
            closeButton = { SlotIconButton("关闭", enabled = !locked) { open = false } },
            locked = locked,
            actions = {
                if (locked) {
                    SlotButton("取消导出", SlotKind.Secondary, large = true, fill = true) { locked = false }
                } else {
                    SlotButton("导出", SlotKind.Primary, large = true, fill = true) { locked = true }
                }
            },
        ) { SheetBody() }
    }
}

@Composable
private fun SheetBody() {
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        SlotField("格式 · JPEG / PNG / WebP")
        SlotField("质量 · 92")
        EwmHint("目标：相册", icon = EwmIcons.Album)
    }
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
                SlotButton("普通", SlotKind.Secondary) { toasts.show("复制成功 ${++n}") }
                SlotButton("成功", SlotKind.Secondary) { toasts.show("已另存为：photo-${++n}.jpg", EwmToastKind.Success) }
                SlotButton("失败", SlotKind.Secondary) { toasts.show("无法分享。请重试。", EwmToastKind.Failure) }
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
        EwmHint("这个 Android 版本仅列出基本的系统字族。仍然可以导入。", icon = EwmIcons.Note, onDismiss = {})
        EwmHint("目标：相册", icon = EwmIcons.Album)
        Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space24)) {
            EwmHint("悬停", onDismiss = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Hovered))
            EwmHint("按下", onDismiss = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Pressed))
            EwmHint("焦点", onDismiss = {}, dismissInteractionSource = rememberEwmPreviewInteractionSource(EwmPreviewState.Focused))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(EwmTheme.colors.stage, RoundedCornerShape(EwmTheme.radius.radiusMd))
                .padding(EwmTheme.space.space12),
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EwmHint("该字体不支持之前的样式，已重置为正常样式。", variant = EwmHintVariant.Stage, icon = EwmIcons.Note, onDismiss = {})
            EwmHint("原图像素较低 · 640 × 480", variant = EwmHintVariant.Stage, icon = EwmIcons.Warning)
        }
    }
}

// endregion

// region Slot placeholders (stand-ins for the inputs group's controls)

private enum class SlotKind { Primary, Secondary, Danger }

/** Stand-in for `EwmButton`: lg (`control-touch` / `control-lg-pointer`) or md. */
@Composable
private fun SlotButton(
    label: String,
    kind: SlotKind,
    large: Boolean = false,
    fill: Boolean = false,
    onClick: () -> Unit = {},
) {
    val colors = EwmTheme.colors
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    val (ground, ink, layer) = when (kind) {
        SlotKind.Primary -> Triple(colors.accent, colors.onAccent, EwmStateLayer.Accent)
        SlotKind.Secondary -> Triple(colors.field, colors.ink, EwmStateLayer.Neutral)
        SlotKind.Danger -> Triple(colors.field, colors.danger, EwmStateLayer.Neutral)
    }
    val height = when {
        large && pointer -> EwmTheme.size.controlLgPointer
        large -> EwmTheme.size.controlTouch
        pointer -> EwmTheme.size.controlPointer
        else -> EwmTheme.size.controlMdTouch
    }
    Box(
        (if (fill) Modifier.fillMaxWidth() else Modifier)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .ewmMinimumTarget()
            .heightIn(min = height)
            .ewmFocusRing(source, shape)
            .background(ground, shape)
            .indication(source, rememberEwmIndication(shape, layer))
            .padding(horizontal = EwmTheme.space.space16),
        contentAlignment = Alignment.Center,
    ) {
        EwmText(label, style = if (large && !pointer) EwmTheme.type.action else EwmTheme.type.actionSm, color = ink)
    }
}

/** Stand-in for `EwmIconButton` (`--strong`, `close`). */
@Composable
private fun SlotIconButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = EwmTheme.colors
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    val size = if (LocalEwmDensity.current == EwmDensity.Pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlMdTouch
    Box(
        Modifier
            .semantics { contentDescription = label }
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmMinimumTarget()
            .widthIn(min = size)
            .heightIn(min = size)
            .ewmFocusRing(source, shape)
            .indication(source, rememberEwmIndication(shape)),
        contentAlignment = Alignment.Center,
    ) {
        EwmIcon(EwmIcons.Close, LocalEwmDensity.current.icon, null, tint = if (enabled) colors.ink else colors.ink3)
    }
}

/** Stand-in for a `SearchField` / `TextField` row. */
@Composable
private fun SlotField(placeholder: String) {
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    CompositionLocalProvider(LocalEwmContentColor provides EwmTheme.colors.ink3) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = LocalEwmDensity.current.row)
                .background(EwmTheme.colors.field, shape)
                .padding(horizontal = EwmTheme.space.space12),
            contentAlignment = Alignment.CenterStart,
        ) { EwmText(placeholder, style = EwmTheme.type.bodySm) }
    }
}

// endregion
