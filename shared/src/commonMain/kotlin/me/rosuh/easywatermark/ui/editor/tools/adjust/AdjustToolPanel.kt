package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.style_alpha
import me.rosuh.easywatermark.shared.generated.resources.title_text_rotate
import me.rosuh.easywatermark.shared.generated.resources.title_text_size
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import org.jetbrains.compose.resources.stringResource

/**
 * Adjust (ADR-0043-D3, EditorPhoneStyle, Slider page): size, opacity, and the angle ruler as the
 * last row (`LastWithScale`: its scale takes the panel's bottom padding, the panel stays 160). Text
 * and sticker mode alike.
 *
 * Writes what the old Style sliders wrote (`EditorBottomControls`), every frame while dragging (the
 * host conflates persistence; nothing here re-decodes the source):
 * - size `TextSize`, 1–100 by 1 (`WatermarkConfigRules.MIN/MAX_TEXT_SIZE`), no unit;
 * - opacity `AlphaPercent`, shown and sent 0–100 by 1: the stored byte is converted for display with
 *   `alphaByteToPercent`, the host converts the percent back with `alphaPercentToByte`;
 * - angle `Degree`, 0–360 snapped to whole degrees as the old slider did (its null step = integers).
 *
 * Controls: `editorPanel-adjust-size`, `-opacity`, `-angle`; their rows keep the old editor's
 * `editorControl-TextSize`, `editorControl-Alpha`, `editorControl-Degree`.
 */
object AdjustToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val waterMark = context.waterMark
        val onChange = context.events.onConfigChange
        val sizeLabel = stringResource(Res.string.title_text_size)
        val opacityLabel = stringResource(Res.string.style_alpha)
        val angleLabel = stringResource(Res.string.title_text_rotate)
        val column = rememberPanelSliderColumn(listOf(sizeLabel, opacityLabel, angleLabel))

        EwmDockRow(Modifier.testTag("editorControl-TextSize")) {
            EwmSlider(
                label = sizeLabel,
                value = waterMark.textSize,
                onValueChange = { onChange(WatermarkConfigChange.TextSize(it)) },
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Adjust, "size")),
                valueRange = WatermarkConfigRules.MIN_TEXT_SIZE..WatermarkConfigRules.MAX_TEXT_SIZE,
                step = 1f,
                labelWidth = column,
            )
        }
        EwmDockRow(Modifier.testTag("editorControl-Alpha")) {
            EwmSlider(
                label = opacityLabel,
                value = WatermarkConfigRules.alphaByteToPercent(waterMark.alpha),
                onValueChange = { onChange(WatermarkConfigChange.AlphaPercent(it)) },
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Adjust, "opacity")),
                valueRange = 0f..100f,
                step = 1f,
                unit = "%",
                labelWidth = column,
            )
        }
        EwmDockRow(Modifier.testTag("editorControl-Degree"), span = EwmDockRowSpan.LastWithScale) {
            EwmSlider(
                label = angleLabel,
                value = waterMark.degree,
                onValueChange = { onChange(WatermarkConfigChange.Degree(it)) },
                modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Adjust, "angle")),
                valueRange = 0f..WatermarkConfigRules.MAX_DEGREE,
                step = 1f,
                unit = "°",
                variant = EwmSliderVariant.Ruler,
                labelWidth = column,
            )
        }
    }
}
