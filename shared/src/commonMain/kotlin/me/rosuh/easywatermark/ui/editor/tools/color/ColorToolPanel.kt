package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_tool_color
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPlaceholderRow
import org.jetbrains.compose.resources.stringResource

/**
 * Color panel: the colour picker's dock layout (4 × 2 swatches beside the field, hue and hex below).
 * Owner: worker 4B. PLACEHOLDER (phase 4-0): replace this file, keep the object name.
 */
object ColorToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        EditorToolPlaceholderRow(stringResource(Res.string.editor_tool_color))
    }
}
