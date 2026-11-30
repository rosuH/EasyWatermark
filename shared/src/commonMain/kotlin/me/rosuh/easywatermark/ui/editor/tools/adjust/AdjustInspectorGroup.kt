package me.rosuh.easywatermark.ui.editor.tools.adjust

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Adjust group (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([AdjustToolPanel]) so the five-group inspector stays usable until the adjust worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: size, opacity and the angle ruler, each with its value field on Pointer.
 */
object AdjustInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(AdjustToolPanel) { Rows(context) }
    }
}
