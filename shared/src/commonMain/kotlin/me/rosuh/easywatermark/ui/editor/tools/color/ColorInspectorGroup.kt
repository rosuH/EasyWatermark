package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Color group (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([ColorToolPanel]) so the five-group inspector stays usable until the color worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: seven presets and the hex field (wrapping to the next row in `inspector-s`), the colour picker unfolding in the group under them (ADR-0026-A8, EditorDesktopColor).
 */
object ColorInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(ColorToolPanel) { Rows(context) }
    }
}
