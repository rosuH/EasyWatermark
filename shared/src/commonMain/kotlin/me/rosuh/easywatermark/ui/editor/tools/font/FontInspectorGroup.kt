package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_font_trigger
import me.rosuh.easywatermark.shared.generated.resources.font_panel_title
import me.rosuh.easywatermark.shared.generated.resources.font_sample_fallback
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorGroup
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.derived
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The inspector's Font group (Inspector, EditorDesktop, EditorDesktopFonts, EditorTablet; guide 07
 * "检查器"): the current font as a FontRow trigger, then "Aa Fill / Aa Stroke" and the four weights
 * sharing one row where both fit at their natural width and stacked where they do not
 * ([FontStyleRow]). The same controls, writes and tags as the dock panel ([FontToolPanel]).
 *
 * The font list: on Pointer a Popover anchored to the trigger, drawn here while
 * the dock is expanded into [EditorDockList.Fonts] (search focused on open, Esc clears the search
 * and then closes, a press outside or on the trigger closes, a pick keeps it open); on Touch the
 * shell's drill-in page built from [FontLibraryPanel].
 */
object FontInspectorGroup : EditorInspectorGroup {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val pointer = context.density == EwmDensity.Pointer
        val open = context.dock.expandedList == EditorDockList.Fonts
        EwmInspectorRow {
            Box(Modifier.weight(1f).testTag(EditorTestTags.panelControl(EditorTool.Font, "fontRow"))) {
                FontTrigger(context, open, pointer)
            }
        }
        FontStyleRow(
            paint = { FontPaintControl(context, it) },
            weight = { FontWeightControl(context, it) },
        )
    }

    override fun listPresentation(list: EditorDockList, density: EwmDensity): EditorInspectorListPresentation = when {
        list == EditorDockList.Fonts && density == EwmDensity.Pointer -> EditorInspectorListPresentation.Popover
        else -> EditorInspectorListPresentation.Page
    }
}

/**
 * The trigger and, on Pointer, its Popover in one box (the Popover anchors to the box it is placed
 * in). A press that lands on the trigger while the list is open closes it: whether or not the
 * platform's outside-press dismissal already did, the click that follows must not open it again.
 */
@Composable
private fun FontTrigger(context: EditorToolPanelContext, open: Boolean, pointer: Boolean) {
    val name = fontTriggerName(context)
    val latestOpen by rememberUpdatedState(open)
    var pressedWhileOpen by remember { mutableStateOf(false) }
    var width by remember { mutableStateOf(0.dp) }
    val localDensity = LocalDensity.current
    Box(Modifier.fillMaxWidth().onSizeChanged { width = with(localDensity) { it.width.toDp() } }) {
        EwmFontRowTrigger(
            name = name,
            onClick = {
                val close = latestOpen || pressedWhileOpen
                pressedWhileOpen = false
                if (close) context.dock.collapse() else context.dock.expand(EditorDockList.Fonts)
            },
            contentDescription = stringResource(Res.string.editor_font_trigger, name),
            modifier = Modifier
                .testTag(FontTags.EntryRow)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pressedWhileOpen = latestOpen
                    }
                },
            family = fontTriggerFamily(context),
            expanded = open,
        )
        if (pointer) FontPopover(context, open, width)
    }
}

/**
 * The pointer font list (EditorDesktopFonts, Popover page): search and System / Imported in the
 * header, the rows in the body (the only part that scrolls), "Import from folder" and the import
 * progress in the footer. As wide as the trigger (at most `popover-max`, the kit's limit). The
 * list's state is fresh for each opening and kept while the Popover fades out.
 */
@Composable
private fun FontPopover(context: EditorToolPanelContext, open: Boolean, anchorWidth: Dp) {
    val fresh = remember(open) { FontLibraryState() }
    val held = remember { mutableStateOf(fresh) }
    SideEffect { if (open) held.value = fresh }
    val state = if (open) fresh else held.value
    // Open once each time the list opens, Dismiss when it closes (as the dock's list does).
    if (open) key(fresh) { FontListOpenEvents(context) }

    val send = context.events.onFontPanelEvent
    val pick = rememberFontPick(context, state)
    val space = EwmTheme.space
    EwmPopover(
        expanded = open,
        onDismissRequest = { context.dock.collapse() },
        contentDescription = stringResource(Res.string.font_panel_title),
        modifier = Modifier
            .then(if (anchorWidth > 0.dp) Modifier.width(anchorWidth) else Modifier)
            .testTag(EditorTestTags.library(EditorDockList.Fonts)),
        header = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.space4)) {
                val fonts = context.fontPanel
                FontListControls(fonts, state, send, fontListLoading(fonts), focusSearchWhenReady = true)
            }
        },
        footer = { FontImportFoot(context.fontPanel, state, send) },
    ) {
        Box(Modifier.testTag(FontTags.Panel)) {
            val fonts = context.fontPanel
            FontList(
                fonts = fonts,
                query = state.query,
                loading = fontListLoading(fonts),
                current = context.derived { waterMark.fontRef },
                sample = context.derived { waterMark.text }.ifBlank { stringResource(Res.string.font_sample_fallback) },
                onPick = pick,
                onVisible = { send(FontPanelEvent.VisibleEntries(it)) },
                onRetry = { send(FontPanelEvent.Open) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
