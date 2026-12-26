package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_color_hex
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.content.EwmColorPicker
import me.rosuh.easywatermark.ui.kit.content.EwmColorPickerLayout
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * The inspector's Color group (EditorDesktopColor, Inspector page "颜色行", guide 07 "检查器",
 * ADR-0026-A8): the seven presets, then the hex value whose colour chip opens the ColorPicker inside
 * the group under that row (and closes it again); the hex value can always be typed. The value
 * stands at the row's end where both fit and on its own line at the start where they do not
 * (`inspector-s` on Pointer) or where the presets are 4 × 2 (Touch, any width) ([ColorRowLayout]). No custom
 * well here (`EwmColorSwatches(includeCustom = false)`): the hex value's chip is the current colour.
 *
 * Reads and writes as the dock panel does ([rememberColorWrites]): presets write the old swatch
 * values, the picker (every frame) and the hex value write opaque custom colours, which the dock
 * panel's custom well then shows. Whether the picker is open is the editor session's
 * ([me.rosuh.easywatermark.ui.editor.tools.EditorSessionMemory.colorPickerOpen], EditorDesktopColor
 * "检查器替编辑会话记住"): folding the group, a photo switch or a window crossing a breakpoint keeps it.
 *
 * Tags: `editorPanel-color-swatches` (cells keep `colorSwatch-<AARRGGBB>`), `editorPanel-color-hex`
 * on the field and `colorSwatch-custom` on its chip (the old custom entry: here the chip that opens
 * the picker), `editorPanel-color-picker`.
 */
object ColorInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val colors = rememberColorWrites(context)
        val memory = context.memory
        val pickerOpen = memory.colorPickerOpen
        val hexLabel = stringResource(Res.string.editor_color_hex)
        ColorRowLayout(
            gap = EwmTheme.space.space8,
            lineGap = EwmTheme.space.space4,
            oneLine = LocalEwmDensity.current == EwmDensity.Pointer,
            modifier = Modifier.fillMaxWidth().heightIn(min = LocalEwmDensity.current.row),
        ) {
            EwmColorSwatches(
                selected = colors.presetIndex.takeIf { it >= 0 }?.let { EwmSwatch.Preset(it) },
                customColor = null,
                onSelect = { swatch -> if (swatch is EwmSwatch.Preset) colors.preset(swatch.index) },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "swatches")),
                itemTestTag = { swatch -> if (swatch is EwmSwatch.Preset) colors.presetTag(swatch.index) else ColorWrites.CustomTag },
                includeCustom = false,
            )
            EwmHexField(
                color = colors.shown,
                onCommit = colors::custom,
                contentDescription = hexLabel,
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "hex")),
                chip = EwmHexChip.Toggle(expanded = pickerOpen, onToggle = { memory.colorPickerOpen = !pickerOpen }),
                chipTestTag = ColorWrites.CustomTag,
            )
        }
        // Guide 05: the picker's content fades in (dur-quick) and goes at once.
        AnimatedVisibility(pickerOpen, enter = ewmFadeIn(), exit = ExitTransition.None) {
            EwmColorPicker(
                color = colors.shown,
                onColorChange = colors::custom,
                onColorChangeFinished = {},
                modifier = Modifier.fillMaxWidth().testTag(EditorTestTags.panelControl(EditorTool.Color, "picker")),
                layout = EwmColorPickerLayout.Inspector,
            )
        }
    }
}

/**
 * The colour row (bundle `.ewm-inspector__row:has(> .ewm-color-swatches)`: wrap, space-between):
 * the presets at the start and the hex value at the end, [gap] at least between them, centred on
 * one line; where they do not fit the value takes its own line at the start, [lineGap] below.
 * [oneLine] false always gives it that line: beside two rows of presets it would line up with neither.
 */
@Composable
private fun ColorRowLayout(gap: Dp, lineGap: Dp, oneLine: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val (swatches, hex) = measurables
        val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
        val a = swatches.measure(loose)
        val b = hex.measure(loose)
        val gapPx = gap.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else a.width + gapPx + b.width
        if (oneLine && a.width + gapPx + b.width <= width) {
            val height = maxOf(a.height, b.height, constraints.minHeight)
            layout(width, height) {
                a.placeRelative(0, (height - a.height) / 2)
                b.placeRelative(width - b.width, (height - b.height) / 2)
            }
        } else {
            val lineGapPx = lineGap.roundToPx()
            // The first line keeps the row's minimum height, as a row of its own would.
            val first = maxOf(a.height, constraints.minHeight)
            val height = first + lineGapPx + b.height
            layout(width, height) {
                a.placeRelative(0, (first - a.height) / 2)
                b.placeRelative(0, first + lineGapPx)
            }
        }
    }
}
