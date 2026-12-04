package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.style_alpha
import me.rosuh.easywatermark.shared.generated.resources.title_text_rotate
import me.rosuh.easywatermark.shared.generated.resources.title_text_size
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderVariant
import org.jetbrains.compose.resources.stringResource

/**
 * The Adjust tool's sliders, in order, shared by the dock panel ([AdjustToolPanel]) and the
 * inspector group ([AdjustInspectorGroup]) so both write the same changes with the same ranges and
 * tags. [controlName] names the control (`editorPanel-adjust-<name>`); [rowTag] is the old
 * editor's tag that the row around it keeps.
 *
 * The angle ruler comes first (owner, 2026-12-04): its scale then lies between it and Size instead
 * of against the dock's tool tabs, and the last row is an ordinary one, as in every other panel.
 */
internal enum class AdjustSlider(val controlName: String, val rowTag: String) {
    Angle("angle", "editorControl-Degree"),
    Size("size", "editorControl-TextSize"),
    Opacity("opacity", "editorControl-Alpha"),
}

/** The slider's name (Slider page "真实用途"). */
@Composable
internal fun AdjustSlider.label(): String = stringResource(
    when (this) {
        AdjustSlider.Angle -> Res.string.title_text_rotate
        AdjustSlider.Size -> Res.string.title_text_size
        AdjustSlider.Opacity -> Res.string.style_alpha
    },
)

/**
 * One Adjust slider filling its row (`weight(1f)`), tagged `editorPanel-adjust-<name>`. Writes what
 * the old Style sliders wrote, every frame while dragging (the host
 * conflates persistence; nothing here re-decodes the source):
 * - angle `Degree`, 0–360 snapped to whole degrees as the old slider did, on the ruler;
 * - size `TextSize`, 1–100 by 1 (`WatermarkConfigRules.MIN/MAX_TEXT_SIZE`), no unit;
 * - opacity `AlphaPercent`, shown and sent 0–100 by 1: the stored byte is converted for display with
 *   `alphaByteToPercent`, the host converts the percent back with `alphaPercentToByte`.
 */
@Composable
internal fun RowScope.AdjustSliderControl(slider: AdjustSlider, context: EditorToolPanelContext, labelWidth: Dp?) {
    val waterMark = context.waterMark
    val onChange = context.events.onConfigChange
    val modifier = Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Adjust, slider.controlName))
    when (slider) {
        AdjustSlider.Angle -> EwmSlider(
            label = slider.label(),
            value = waterMark.degree,
            onValueChange = { onChange(WatermarkConfigChange.Degree(it)) },
            modifier = modifier,
            valueRange = 0f..WatermarkConfigRules.MAX_DEGREE,
            step = 1f,
            unit = "°",
            variant = EwmSliderVariant.Ruler,
            labelWidth = labelWidth,
        )
        AdjustSlider.Size -> EwmSlider(
            label = slider.label(),
            value = waterMark.textSize,
            onValueChange = { onChange(WatermarkConfigChange.TextSize(it)) },
            modifier = modifier,
            valueRange = WatermarkConfigRules.MIN_TEXT_SIZE..WatermarkConfigRules.MAX_TEXT_SIZE,
            step = 1f,
            labelWidth = labelWidth,
        )
        AdjustSlider.Opacity -> EwmSlider(
            label = slider.label(),
            value = WatermarkConfigRules.alphaByteToPercent(waterMark.alpha),
            onValueChange = { onChange(WatermarkConfigChange.AlphaPercent(it)) },
            modifier = modifier,
            valueRange = 0f..100f,
            step = 1f,
            unit = "%",
            labelWidth = labelWidth,
        )
    }
}
