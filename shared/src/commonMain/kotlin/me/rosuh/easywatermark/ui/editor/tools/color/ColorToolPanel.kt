package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_color_hex
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.content.EwmColorPicker
import me.rosuh.easywatermark.ui.kit.content.EwmColorPickerLayout
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * Color panel (EditorPhoneStyle "颜色", guide 07): the ColorPicker's dock layout filling the three
 * rows: the 4 × 2 swatches (seven presets, the custom well last) beside the saturation × value field,
 * the hue strip with the hex value (no chip: the colour already shows in the knob and the swatch).
 * Pointer has a single 28 swatch row that cannot stand beside the field, so there the swatches take
 * the first row and the picker (32 rows) the other two.
 *
 * Reads and writes through [rememberColorWrites] (shared with the inspector group): opaque ARGB
 * `WatermarkConfigChange.Color`, every drag frame, nothing sent twice; alpha per ADR-0046-D6.
 *
 * Tags: `editorPanel-color-picker`, `editorPanel-color-swatches`, `editorPanel-color-hex`; each cell
 * keeps the old `colorSwatch-<AARRGGBB>` / `colorSwatch-custom`.
 */
object ColorToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val colors = rememberColorWrites(context)
        val swatches: @Composable () -> Unit = {
            EwmColorSwatches(
                selected = if (colors.presetIndex >= 0) EwmSwatch.Preset(colors.presetIndex) else EwmSwatch.Custom,
                customColor = colors.customColor,
                onSelect = { swatch ->
                    when (swatch) {
                        is EwmSwatch.Preset -> colors.preset(swatch.index)
                        // An empty well has nothing to apply; the picker beside it is the way in.
                        EwmSwatch.Custom -> colors.customWell()
                    }
                },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "swatches")),
                itemTestTag = { swatch ->
                    when (swatch) {
                        is EwmSwatch.Preset -> colors.presetTag(swatch.index)
                        EwmSwatch.Custom -> ColorWrites.CustomTag
                    }
                },
            )
        }
        val hexLabel = stringResource(Res.string.editor_color_hex)
        val hex: @Composable () -> Unit = {
            EwmHexField(
                color = colors.shown,
                onCommit = colors::custom,
                contentDescription = hexLabel,
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "hex")),
            )
        }
        val pickerTag = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "picker"))
        if (context.density == EwmDensity.Pointer) {
            EwmDockRow { swatches() }
            EwmDockRow(span = EwmDockRowSpan.Double) {
                EwmColorPicker(
                    color = colors.shown,
                    onColorChange = colors::custom,
                    onColorChangeFinished = {},
                    modifier = pickerTag.weight(1f),
                    layout = EwmColorPickerLayout.Dock,
                    hex = hex,
                )
            }
        } else {
            // One row holding all three: the picker's dock layout is two rows of field and a hue row.
            EwmDockRow {
                EwmColorPicker(
                    color = colors.shown,
                    onColorChange = colors::custom,
                    onColorChangeFinished = {},
                    modifier = pickerTag.weight(1f),
                    layout = EwmColorPickerLayout.Dock,
                    swatches = swatches,
                    hex = hex,
                )
            }
        }
    }
}
