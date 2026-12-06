package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan

/**
 * Adjust (ADR-0043-D3, EditorPhoneStyle, Slider page): the angle ruler as the first row
 * (`FirstWithScale`: the row rises into the panel's top padding so its scale fits above Size, the
 * panel stays 160), then size and opacity as ordinary rows. Text and sticker mode alike. The
 * sliders and what they write are [AdjustSliderControl]'s, shared with the inspector's
 * [AdjustInspectorGroup].
 *
 * Controls: `editorPanel-adjust-angle`, `-size`, `-opacity`; their rows keep the old editor's
 * `editorControl-Degree`, `editorControl-TextSize`, `editorControl-Alpha`.
 */
object AdjustToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val column = rememberPanelSliderColumn(AdjustSlider.entries.map { it.label() })
        AdjustSlider.entries.forEach { slider ->
            val span = if (slider == AdjustSlider.Angle) EwmDockRowSpan.FirstWithScale else EwmDockRowSpan.Single
            EwmDockRow(Modifier.testTag(slider.rowTag), span = span) {
                AdjustSliderControl(slider, context, column)
            }
        }
    }
}
