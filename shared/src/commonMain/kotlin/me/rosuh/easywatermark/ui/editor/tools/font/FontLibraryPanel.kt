package me.rosuh.easywatermark.ui.editor.tools.font

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontImportFailureText
import me.rosuh.easywatermark.font.FontImportProgress
import me.rosuh.easywatermark.font.FontSourceTab
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_font_close
import me.rosuh.easywatermark.shared.generated.resources.cd_font_search_clear
import me.rosuh.easywatermark.shared.generated.resources.editor_font_imported_empty
import me.rosuh.easywatermark.shared.generated.resources.editor_font_list_system
import me.rosuh.easywatermark.shared.generated.resources.editor_font_source
import me.rosuh.easywatermark.shared.generated.resources.font_android_legacy_system
import me.rosuh.easywatermark.shared.generated.resources.font_import_cancel
import me.rosuh.easywatermark.shared.generated.resources.font_import_from_folder
import me.rosuh.easywatermark.shared.generated.resources.font_import_generic_source
import me.rosuh.easywatermark.shared.generated.resources.font_import_hide_failures
import me.rosuh.easywatermark.shared.generated.resources.font_import_show_failures
import me.rosuh.easywatermark.shared.generated.resources.font_import_summary
import me.rosuh.easywatermark.shared.generated.resources.font_import_truncated
import me.rosuh.easywatermark.shared.generated.resources.font_imported_loading
import me.rosuh.easywatermark.shared.generated.resources.font_importing
import me.rosuh.easywatermark.shared.generated.resources.font_no_system_fonts
import me.rosuh.easywatermark.shared.generated.resources.font_panel_title
import me.rosuh.easywatermark.shared.generated.resources.font_sample_fallback
import me.rosuh.easywatermark.shared.generated.resources.font_search_no_matches
import me.rosuh.easywatermark.shared.generated.resources.font_search_placeholder
import me.rosuh.easywatermark.shared.generated.resources.font_style_reset_to
import me.rosuh.easywatermark.shared.generated.resources.font_system_default
import me.rosuh.easywatermark.shared.generated.resources.font_system_loading
import me.rosuh.easywatermark.shared.generated.resources.font_tab_imported
import me.rosuh.easywatermark.shared.generated.resources.font_tab_system
import me.rosuh.easywatermark.shared.generated.resources.font_unavailable
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_bold_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_italic
import me.rosuh.easywatermark.shared.generated.resources.text_typeface_normal
import me.rosuh.easywatermark.ui.FontNameQuery
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmBusyMark
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmColumnPositions
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmDelayedBusy
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSearchField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/** One opening of the font list: the search text, the pick that may reset the weight, dismissed notes. */
@Stable
class FontLibraryState internal constructor() {
    /** The search field's text. Kept here so the field never waits for the host's round trip. */
    var query by mutableStateOf("")

    /** A font picked here whose application has not reached the watermark yet, and the weight before it. */
    internal var awaitingRef: WatermarkFontRef? = null
    internal var weightBefore: TextTypeface = TextTypeface.Normal

    /** The import result the user closed (by identity), so the next import shows again. */
    internal var dismissedResult: FontImportProgress.Done? by mutableStateOf(null)
}

/**
 * The font list as the expanded dock (EditorPhoneLists "字体列表", ADR-0035-A3): search, System /
 * Imported, font rows (System default first, each sampling the watermark text in its own face),
 * "Import from folder" pinned at the bottom. Picking applies at once and the list stays open; a font
 * that must load first shows its row busy and turns selected when it lands. Sends
 * `FontPanelEvent.Open` once per opening and `Dismiss` when it closes, as the old sheet host did.
 *
 * When a pick resets the weight (the font lacks it, the repository falls back), the notice
 * `font_style_normalized` goes to the stage band (guide 07), never into the list.
 */
object FontLibraryPanel : EditorDockLibraryPanel<FontLibraryState> {
    @Composable
    override fun rememberState(context: EditorToolPanelContext): FontLibraryState {
        val state = remember { FontLibraryState() }
        val events by rememberUpdatedState(context.events)
        DisposableEffect(Unit) {
            events.onFontPanelEvent(FontPanelEvent.Open)
            onDispose { events.onFontPanelEvent(FontPanelEvent.Dismiss) }
        }
        return state
    }

    @Composable
    override fun title(context: EditorToolPanelContext, state: FontLibraryState): String = stringResource(Res.string.font_panel_title)

    @Composable
    override fun closeLabel(context: EditorToolPanelContext, state: FontLibraryState): String = stringResource(Res.string.cd_font_close)

    @Composable
    override fun pinsFoot(context: EditorToolPanelContext, state: FontLibraryState): Boolean = false

    @Composable
    override fun RowScope.HeaderActions(context: EditorToolPanelContext, state: FontLibraryState) = Unit

    @Composable
    override fun ColumnScope.Body(context: EditorToolPanelContext, state: FontLibraryState) {
        val fonts = context.fontPanel
        val send = context.events.onFontPanelEvent
        val waterMark = context.waterMark
        // The notice names the style that was applied: the repository falls back to the nearest style
        // the font has, which is not always Normal.
        val resetNotices = Typefaces.associateWith { stringResource(Res.string.font_style_reset_to, stringResource(typefaceLabel(it))) }

        // The repository writes the font and its fallback weight in one edit: when the pick lands with
        // a different weight than before, the weight was reset.
        LaunchedEffect(waterMark.fontRef, waterMark.textTypeface) {
            val awaiting = state.awaitingRef ?: return@LaunchedEffect
            if (waterMark.fontRef != awaiting) return@LaunchedEffect
            state.awaitingRef = null
            if (waterMark.textTypeface != state.weightBefore) resetNotices[waterMark.textTypeface]?.let(context.stageNotices::show)
        }
        val pick: (WatermarkFontRef) -> Unit = { ref ->
            context.stageNotices.clear()
            if (ref != waterMark.fontRef) {
                state.awaitingRef = ref
                state.weightBefore = waterMark.textTypeface
            }
            send(FontPanelEvent.Select(ref))
        }

        val tab = fonts.sourceTab
        val loading = when (tab) {
            FontSourceTab.System -> fonts.systemLoading && fonts.systemFonts.isEmpty()
            FontSourceTab.Imported -> fonts.importedLoading && fonts.importedFonts.isEmpty()
        }
        val controls: @Composable () -> Unit = {
            EwmSearchField(
                query = state.query,
                onQueryChange = { next ->
                    state.query = next
                    send(if (next.isEmpty()) FontPanelEvent.ClearSearch else FontPanelEvent.SearchQuery(next))
                },
                placeholder = stringResource(Res.string.font_search_placeholder),
                clearContentDescription = stringResource(Res.string.cd_font_search_clear),
                modifier = Modifier.fillMaxWidth().testTag(FontTags.Search),
                enabled = !loading,
                clearTestTag = FontTags.SearchClear,
            )
            EwmSegmentedControl(
                items = listOf(
                    EwmSegment(FontSourceTab.System, stringResource(Res.string.font_tab_system)),
                    EwmSegment(FontSourceTab.Imported, stringResource(Res.string.font_tab_imported)),
                ),
                selected = tab,
                onSelect = { if (it != tab) send(FontPanelEvent.SourceTab(it)) },
                contentDescription = stringResource(Res.string.editor_font_source),
                modifier = Modifier.fillMaxWidth().testTag(FontTags.SourceTabs),
                itemTestTag = { FontTags.source(it == FontSourceTab.Imported) },
            )
            if (fonts.unavailableMessage != null) {
                // The reason itself is an exception text (guide 11: never shown); the sentence says what to do.
                EwmHint(stringResource(Res.string.font_unavailable), Modifier.testTag(FontTags.Unavailable), icon = EwmIcons.Warning)
            }
            if (tab == FontSourceTab.System && fonts.systemListRestricted) {
                EwmHint(stringResource(Res.string.font_android_legacy_system), Modifier.testTag(FontTags.LegacyNote), icon = EwmIcons.Note)
            }
        }
        val space = EwmTheme.space
        BoxWithConstraints(Modifier.fillMaxSize().testTag(FontTags.Panel)) {
            // EditorPhoneLists: only the list scrolls, search and source stay. A short window (split
            // screen, 360 high) leaves the list no room under them and the pinned import foot: then
            // search and source scroll with the rows, so at least the rows are reachable. "No room"
            // = less than two rows once the two controls and the foot have their targets.
            val target = context.density.target
            val fixed = target * 2 + space.space8 * 2 + target + space.space8
            val scrollControls = maxHeight < fixed + target * 2
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(space.space8)) {
                if (!scrollControls) controls()
                FontList(
                    fonts = fonts,
                    query = state.query,
                    loading = loading,
                    current = waterMark.fontRef,
                    sample = waterMark.text.ifBlank { stringResource(Res.string.font_sample_fallback) },
                    onPick = pick,
                    onVisible = { send(FontPanelEvent.VisibleEntries(it)) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    header = if (scrollControls) {
                        {
                            Column(
                                Modifier.fillMaxWidth().padding(bottom = space.space8).testTag(FontTags.ScrollingControls),
                                verticalArrangement = Arrangement.spacedBy(space.space8),
                            ) { controls() }
                        }
                    } else {
                        null
                    },
                )
                ImportFoot(fonts, state, send)
            }
        }
    }
}

/** A row of the list: a font, or "System default" (sampled in the interface face). */
private class FontListItem(val ref: WatermarkFontRef, val name: String, val family: FontFamily?, val available: Boolean, val entry: FontEntry?)

/** What the list says besides its rows (alone and centred when there are none, else after them). */
private class FontListStatus(val text: String, val tag: String, val busy: Boolean = false, val announce: Boolean = false, val icon: Boolean = false)

@Composable
private fun FontList(
    fonts: FontPanelUiState,
    query: String,
    loading: Boolean,
    current: WatermarkFontRef,
    sample: String,
    onPick: (WatermarkFontRef) -> Unit,
    onVisible: (List<FontEntry>) -> Unit,
    modifier: Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val system = fonts.sourceTab == FontSourceTab.System
    val source = if (system) fonts.systemFonts else fonts.importedFonts
    val filtered = FontNameQuery.filter(source, query)
    val defaultName = stringResource(Res.string.font_system_default)
    val rows = buildList {
        // System default heads the system list (FontRow page) and is filtered like any name.
        if (system && FontNameQuery.matches(defaultName, query)) add(FontListItem(WatermarkFontRef.Default, defaultName, null, true, null))
        filtered.forEach { add(FontListItem(it.ref, it.displayName, fonts.sampleFamilies[it.ref.fingerprint()], it.available, it)) }
    }
    val error = if (system) fonts.systemError else fonts.importedError
    val status = when {
        loading -> FontListStatus(
            stringResource(if (system) Res.string.font_system_loading else Res.string.font_imported_loading),
            if (system) FontTags.SystemLoading else FontTags.ImportedLoading,
            busy = true,
        )
        error != null && source.isEmpty() -> FontListStatus(error, if (system) FontTags.SystemError else FontTags.ImportedError)
        source.isEmpty() -> if (system) {
            FontListStatus(stringResource(Res.string.font_no_system_fonts), FontTags.SystemEmpty, icon = true)
        } else {
            FontListStatus(stringResource(Res.string.editor_font_imported_empty), FontTags.ImportedEmpty, icon = true)
        }
        filtered.isEmpty() -> FontListStatus(stringResource(Res.string.font_search_no_matches), FontTags.SearchNoMatches, announce = true, icon = true)
        else -> null
    }

    if (rows.isEmpty()) {
        if (header != null) {
            LazyColumn(modifier) {
                item(key = "controls") { header() }
                if (status != null) item(key = "status") { StatusLine(status, Modifier.fillMaxWidth().padding(vertical = EwmTheme.space.space16)) }
            }
        } else {
            Box(modifier, contentAlignment = Alignment.Center) { if (status != null) StatusLine(status) }
        }
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The scrolling controls take the first item: row indices are one further in the list.
    val headerItems = if (header != null) 1 else 0
    val latestItems by rememberUpdatedState(rows)
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { latestItems.getOrNull(it.index - headerItems)?.entry } }
            .distinctUntilChanged()
            .collect { if (it.isNotEmpty()) onVisible(it) }
    }
    val pending = fonts.pendingRef
    val selectedIndex = if (pending == null) rows.indexOfFirst { it.ref == current } else -1
    val skip: (Int) -> Boolean = { !rows[it].available }
    // The list is one Tab stop; ↑ ↓ move and pick, Home / End go to the ends, unavailable rows are
    // passed over (FontRow "键盘").
    val roving = rememberEwmRovingFocus(rows.size, ewmRovingAnchor(selectedIndex, rows.size, skip))
    val positions = remember(rows.size) { ewmColumnPositions(rows.size) }
    val listName = stringResource(if (system) Res.string.editor_font_list_system else Res.string.font_tab_imported)
    LazyColumn(
        modifier
            .testTag(if (system) FontTags.SystemList else FontTags.ImportedList)
            .semantics { contentDescription = listName }
            .selectableGroup(),
        state = listState,
    ) {
        if (header != null) item(key = "controls") { header() }
        items(rows.size, key = { rows[it].ref.fingerprint() }) { index ->
            val item = rows[index]
            Box(Modifier.testTag(FontTags.row(index))) {
                EwmFontRow(
                    name = item.name,
                    sample = sample,
                    onClick = { onPick(item.ref) },
                    modifier = Modifier
                        .testTag(FontTags.entry(item.ref))
                        .ewmRovingItem(roving, index, positions, skip = skip, onMove = { target ->
                            onPick(latestItems[target].ref)
                            scope.launch { listState.scrollToItem(target + headerItems) }
                        }),
                    sampleFamily = item.family,
                    selected = index == selectedIndex,
                    loading = item.ref == pending,
                    available = item.available,
                )
            }
        }
        if (status != null) item(key = "status") { StatusLine(status, Modifier.fillMaxWidth().padding(vertical = EwmTheme.space.space16)) }
    }
}

@Composable
private fun StatusLine(status: FontListStatus, modifier: Modifier = Modifier) {
    if (status.busy) {
        Box(modifier.testTag(status.tag), contentAlignment = Alignment.Center) {
            // A wait, not a state: nothing until delay-loading (guide 11).
            if (rememberEwmDelayedBusy(true)) EwmBusyMark(status.text)
        }
    } else {
        EwmEmptyState(
            status.text,
            modifier.testTag(status.tag),
            icon = when {
                !status.icon -> null
                status.announce -> EwmIcons.Search
                else -> EwmIcons.Font
            },
            announce = status.announce,
        )
    }
}

/** The import progress and result above the pinned "Import from folder" (or "Cancel import" while it runs). */
@Composable
private fun ImportFoot(fonts: FontPanelUiState, state: FontLibraryState, send: (FontPanelEvent) -> Unit) {
    val progress = fonts.importProgress
    val importing = progress is FontImportProgress.Running
    val done = progress as? FontImportProgress.Done
    Column(
        Modifier.fillMaxWidth().padding(top = EwmTheme.space.space8),
        verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8),
    ) {
        if (importing && rememberEwmDelayedBusy(true)) {
            EwmBusyMark(stringResource(Res.string.font_importing), Modifier.testTag(FontTags.Importing))
        }
        if (done != null && state.dismissedResult !== done) {
            val result = done.result
            val summary = stringResource(Res.string.font_import_summary, result.added, result.duplicates, result.failed.size)
            val truncated = result.truncateReason?.let { stringResource(Res.string.font_import_truncated, it) }
            EwmHint(
                listOfNotNull(summary, truncated).joinToString(" "),
                Modifier.testTag(FontTags.ImportSummary),
                icon = if (result.failed.isEmpty() && truncated == null) EwmIcons.Success else EwmIcons.Warning,
                onDismissRequest = { state.dismissedResult = done },
            )
            if (result.failed.isNotEmpty()) {
                EwmButton(
                    stringResource(if (fonts.showImportFailures) Res.string.font_import_hide_failures else Res.string.font_import_show_failures),
                    { send(FontPanelEvent.ToggleImportFailures) },
                    Modifier.testTag(FontTags.ImportFailuresToggle),
                    variant = EwmButtonVariant.Text,
                    size = EwmButtonSize.Sm,
                )
                if (fonts.showImportFailures) {
                    val generic = stringResource(Res.string.font_import_generic_source)
                    result.failed.take(MaxFailureLines).forEach { failure ->
                        EwmText(
                            FontImportFailureText.visibleLine(failure.fileName, failure.reason, generic),
                            style = EwmTheme.type.caption,
                            color = EwmTheme.colors.danger,
                        )
                    }
                }
            }
        }
        // Not the commit slot, so md (EditorPhoneLists "底部").
        EwmButton(
            text = stringResource(if (importing) Res.string.font_import_cancel else Res.string.font_import_from_folder),
            onClick = { send(if (importing) FontPanelEvent.CancelImport else FontPanelEvent.ImportFolder) },
            modifier = Modifier.testTag(if (importing) FontTags.ImportCancel else FontTags.Import),
            variant = EwmButtonVariant.Secondary,
            size = EwmButtonSize.Md,
            fill = true,
            icon = if (importing) null else EwmIcons.Folder,
        )
    }
}

private val Typefaces = listOf(TextTypeface.Normal, TextTypeface.Bold, TextTypeface.Italic, TextTypeface.BoldItalic)

/** The weight's name (FontToolPanel's segment labels). */
private fun typefaceLabel(typeface: TextTypeface) = when (typeface) {
    TextTypeface.Normal -> Res.string.text_typeface_normal
    TextTypeface.Bold -> Res.string.text_typeface_bold
    TextTypeface.Italic -> Res.string.text_typeface_italic
    TextTypeface.BoldItalic -> Res.string.text_typeface_bold_italic
}

/** As the old panel: at most eight failed files listed. */
private const val MaxFailureLines = 8
