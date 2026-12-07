package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow

/**
 * The inspector's Adjust group (EditorDesktop "检查器的五组", EditorDesktopInspector, Inspector,
 * Slider, ValueField): the angle ruler, size and opacity, one `EwmInspectorRow` each in the dock
 * panel's order, the same controls as the dock panel ([AdjustSliderControl]: same changes, ranges,
 * snapping and tags). On
 * Pointer every slider ends in its ValueField and takes wheel, label drag and keys; on Touch (iPad,
 * Android tablets) it keeps the touch row and static value. Text and sticker mode alike; no title
 * row control.
 *
 * The label column is the inspector's (`inspector-label` 64, or wider for a long label), shared
 * with the Tile group so every track in the inspector starts at one line.
 *
 * Controls: `editorPanel-adjust-angle`, `-size`, `-opacity`; their rows keep the old editor's
 * `editorControl-Degree`, `editorControl-TextSize`, `editorControl-Alpha`.
 */
object AdjustInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val column = rememberInspectorSliderColumn()
        AdjustSlider.entries.forEach { slider ->
            EwmInspectorRow(Modifier.testTag(slider.rowTag)) {
                AdjustSliderControl(slider, context, column)
            }
        }
    }
}
