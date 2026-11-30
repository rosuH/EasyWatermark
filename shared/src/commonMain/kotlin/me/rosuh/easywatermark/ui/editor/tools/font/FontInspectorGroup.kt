package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Font group (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([FontToolPanel]) so the five-group inspector stays usable until the font worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: the font row trigger, fill / stroke and the four weights in one row (wrapping), the font list as a Popover on Pointer and a drill-in page on Touch (`listPresentation(Fonts)`, ADR-0035-A1/A2).
 */
object FontInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(FontToolPanel) { Rows(context) }
    }
}
