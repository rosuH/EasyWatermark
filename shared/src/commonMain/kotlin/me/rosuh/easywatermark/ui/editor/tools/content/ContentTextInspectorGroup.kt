package me.rosuh.easywatermark.ui.editor.tools.content

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext

/**
 * The inspector's Content group, text mode (UI refresh phase 5). PLACEHOLDER from slice 5-0: it shows the dock
 * panel's rows ([ContentTextToolPanel]) so the five-group inspector stays usable until the content worker
 * replaces this file (keep the object name; `EditorInspectorToolSet.Default` refers to it). The
 * real group: the text field (multi-line, ADR-0040-A5 focus target `context.inspector.textFieldFocus`), 模板列表 with its + and the inline template list (`EwmInspectorList`, ADR-0026-A7: `listPresentation(Templates) = Inline`).
 */
object ContentTextInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        with(ContentTextToolPanel) { Rows(context) }
    }
}
