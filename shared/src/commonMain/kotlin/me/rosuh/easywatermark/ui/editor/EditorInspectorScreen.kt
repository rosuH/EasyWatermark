package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.desktop_export
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_add
import me.rosuh.easywatermark.shared.generated.resources.ios_import_preparing
import me.rosuh.easywatermark.shared.generated.resources.preview_selection_done
import me.rosuh.easywatermark.shared.generated.resources.tips_cancel_dialog
import me.rosuh.easywatermark.shared.generated.resources.tips_low_resolution_source
import me.rosuh.easywatermark.shared.generated.resources.tips_no_image_selected
import me.rosuh.easywatermark.ui.BrowseImageFilesButton
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorActions
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorPage
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSection
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorTabbed
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarFile
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripAddCell
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.kit.foundation.ewmKeepNumbersTogether
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource

/**
 * The editor shell for windows that use the inspector (design system EditorDesktop,
 * EditorDesktopInspector, EditorTablet, EditorFold, EditorWide, EditorLandscape, Inspector, TopBar
 * `--toolbar`, Stage, Filmstrip; as the lead ruled), beside the phone dock shell
 * ([EditorPhoneScreen]) and reading the same [EditorLayoutSpec]:
 *
 * - [EditorShellKind.Inspector] (Expanded, Wide): the toolbar (back, add images, About on touch
 *   hosts, the photo's file name and pixel size, Export), then the stage and the horizontal
 *   filmstrip on the start side and the five-group inspector on the end side (S / M / L by the
 *   window's width; groups fold below 1440 and keep that for the session in [memory]).
 * - [EditorShellKind.Rail] (Short: from 600 wide and under 560 high): the start-edge
 *   rail (back, the vertical filmstrip with its add cell, About on touch hosts), the full-height
 *   stage, and the tabbed inspector (the dock panels one at a time, Export in its foot).
 *
 * Everything that is a tool's own content comes from [groups] (five-group) and [tools] (tabbed, and
 * the lists and typing on both) through `ui/editor/tools/EditorToolPanels.kt`. The dock controller
 * [dock] is the same object the phone shell uses (held above the branch by `EditorScreen`): its
 * tool is the group in view or the selected tab, its expanded list a page (or the group's inline
 * list or Popover, as the group says), its typing state the typing page. So a window crossing a
 * breakpoint keeps the photo, the tool, an open list and an unfinished draft.
 *
 * Back (Android system Back through [overlayBackHandler]) and Esc close the top layer: a panel's
 * back layer, a page or an expanded list; with nothing to close Back falls through to the host
 * (the exit confirm) and Esc does nothing. Reset view / Done stay above the photo in the preview
 * (moving them is not implemented). The toolbar's and the rail's ‹ take the same export-first path:
 * an idle export page closes, a running one stays.
 *
 * While an export runs the batch belongs to it (the old sheet was modal): the stage takes no
 * watermark edits (selection, drag, nudge, remove target, offset commits), Add images and the ‹
 * that leaves are disabled, and the export page covers the tools. Photo pan / zoom and switching
 * the photo in view stay (a filmstrip switch only moves the Session's current photo).
 */
@Composable
internal fun EditorInspectorScreen(
    imageList: List<ImageInfoUi>,
    waterMark: WaterMark,
    selectedImage: ImageInfoUi?,
    templates: List<Template>,
    fontPanelState: FontPanelUiState,
    dock: EditorDockController,
    memory: EditorInspectorMemory,
    events: EditorToolEvents,
    preview: @Composable (Modifier) -> Unit,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onShowSaveDialog: () -> Unit,
    onGoAboutScreen: (() -> Unit)?,
    onImageSelected: (ImageInfoUi) -> Unit,
    onTemplatesWanted: (Boolean) -> Unit,
    overlayBackHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    layoutClass: EditorLayoutClass,
    modifier: Modifier = Modifier,
    tools: EditorPhoneToolSet = EditorPhoneToolSet.Default,
    groups: EditorInspectorToolSet = EditorInspectorToolSet.Default,
    stickers: EditorStickerBinding = EditorStickerBinding.Empty,
    typingCommit: EditorTypingCommit = remember { EditorTypingCommit() },
    stageSelection: StageSelectionSink = remember { StageSelectionSink() },
    exportPage: EditorInspectorExportPage? = null,
    titleBar: EditorTitleBarInsets = EditorTitleBarInsets.None,
    shortcuts: EditorShortcutLabels = EditorShortcutLabels.None,
    onRemovePhoto: ((ImageInfoUi) -> Unit)? = null,
) {
    val inputs = rememberEditorShellInputs(imageList, selectedImage, waterMark, templates, fontPanelState, stickers)
    Box(modifier, propagateMinConstraints = true) {
        InspectorShell(
            inputs = inputs,
            dock = dock,
            memory = memory,
            events = rememberLatest(events),
            preview = preview,
            thumbnail = thumbnail,
            onBack = rememberLatest(onBack),
            onAddMoreImages = rememberLatest(onAddMoreImages),
            onShowSaveDialog = rememberLatest(onShowSaveDialog),
            onGoAboutScreen = onGoAboutScreen?.let { rememberLatest(it) },
            onImageSelected = rememberLatest(onImageSelected),
            onTemplatesWanted = rememberLatest(onTemplatesWanted),
            overlayBackHandler = overlayBackHandler,
            layoutClass = layoutClass,
            tools = tools,
            groups = groups,
            typingCommit = typingCommit,
            stageSelection = stageSelection,
            exportPage = exportPage,
            titleBar = titleBar,
            shortcuts = shortcuts,
            onRemovePhoto = onRemovePhoto?.let { rememberLatest(it) },
        )
    }
}

/**
 * [EditorInspectorScreen] on what stays the same from one host pass to the next ([EditorShellInputs]),
 * so that a slider tick, a typed letter or an imported photo recomposes the parts that show it, not this.
 */
@Composable
private fun InspectorShell(
    inputs: EditorShellInputs,
    dock: EditorDockController,
    memory: EditorInspectorMemory,
    events: EditorToolEvents,
    preview: @Composable (Modifier) -> Unit,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onShowSaveDialog: () -> Unit,
    onGoAboutScreen: (() -> Unit)?,
    onImageSelected: (ImageInfoUi) -> Unit,
    onTemplatesWanted: (Boolean) -> Unit,
    overlayBackHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    layoutClass: EditorLayoutClass,
    tools: EditorPhoneToolSet,
    groups: EditorInspectorToolSet,
    typingCommit: EditorTypingCommit,
    stageSelection: StageSelectionSink,
    exportPage: EditorInspectorExportPage?,
    titleBar: EditorTitleBarInsets,
    shortcuts: EditorShortcutLabels,
    onRemovePhoto: ((ImageInfoUi) -> Unit)?,
) {
    val hasPreviewContent = inputs.photoReady || inputs.hasProgressiveSlots
    val emptyText = stringResource(if (inputs.hasProgressiveSlots) Res.string.ios_import_preparing else Res.string.tips_no_image_selected)
    val lowResolutionHint = inputs.lowResolutionSize?.let { (width, height) -> ewmKeepNumbersTogether(stringResource(Res.string.tips_low_resolution_source, width, height)) }
    val ewmDensity = LocalEwmDensity.current
    val pointer = ewmDensity == EwmDensity.Pointer
    val rail = layoutClass == EditorLayoutClass.Short

    // The Content group's template chips and list need the list: ask the host to load it while shown.
    DisposableEffect(Unit) {
        onTemplatesWanted(true)
        onDispose { onTemplatesWanted(false) }
    }
    LaunchedEffect(hasPreviewContent) {
        if (!hasPreviewContent) dock.dispatch(EditorDockEvent.PhotoLost)
    }
    // No floating panel on inspector windows; the mark mode and photo facts as on the phone.
    val view = rememberDockView(dock, inputs, float = false)
    val markMode = view.markMode

    val stageNotices = remember { StageNoticeState() }
    val keyboard = LocalSoftwareKeyboardController.current
    typingCommit.Track { inputs.text }
    fun commitTyping() {
        if (typingCommit.commit(dock, inputs.text, events)) keyboard?.hide()
    }
    fun cancelTyping() {
        typingCommit.cancel(dock)
        keyboard?.hide()
    }

    val scope = rememberCoroutineScope()
    val groupsScroll = rememberScrollState()
    val groupSpans = remember { mutableStateMapOf<EditorTool, InspectorGroupSpan>() }
    // Each group's own box, for revealing a span inside it (read on demand, never drawn from).
    val groupCoords = remember { HashMap<EditorTool, LayoutCoordinates>() }
    val textFieldFocus = remember { FocusRequester() }
    val feet = remember { mutableStateListOf<PinnedFootEntry>() }
    val actions = remember { InspectorActionsImpl(textFieldFocus, feet, memory) }
    val motionPolicy = currentMotionPolicy()
    fun reveal(tool: EditorTool, animate: Boolean) {
        memory.setExpanded(tool, true)
        scope.launch {
            // The unfolded group and the spans settle first.
            withFrameNanos { }
            val top = groupSpans[tool]?.top ?: return@launch
            // Scrolling to a group is travel: a dur-view tween under Full (not the default spring),
            // a jump under Reduced and Off (ADR-0044-D2).
            if (animate && motionAllowsTravel(motionPolicy)) {
                groupsScroll.animateScrollTo(top, ewmTween(motionPolicy, EwmMotion.Default.durView))
            } else {
                groupsScroll.scrollTo(top)
            }
        }
    }
    actions.revealTool = { reveal(it, animate = true) }
    actions.revealSpan = reveal@{ tool, node, top, bottom ->
        val group = groupCoords[tool]?.takeIf { it.isAttached } ?: return@reveal
        val span = groupSpans[tool] ?: return@reveal
        if (!node.isAttached) return@reveal
        val viewport = groupsScroll.viewportSize.toFloat()
        if (viewport <= 0f) return@reveal
        val y = span.top + group.localPositionOf(node, Offset(0f, top)).y
        val h = bottom - top
        val viewTop = groupsScroll.value.toFloat()
        if (y >= viewTop - 0.5f && y + h <= viewTop + viewport + 0.5f) return@reveal
        // Half the span above it where the room allows (StickerGrid reveal), as a jump.
        val above = max(0f, min(h / 2f, viewport - h))
        val target = (y - above).roundToInt().coerceIn(0, groupsScroll.maxValue)
        scope.launch { groupsScroll.scrollTo(target) }
    }

    // The second tap on a selected text watermark: the five-group inspector focuses
    // the Content group's field; without one (and in the rail layout) it opens the typing page.
    fun editText() {
        if (rail) {
            dock.enterTyping(EditorTypingKind.EditWatermark, inputs.text)
            return
        }
        memory.setExpanded(EditorTool.Content, true)
        scope.launch {
            withFrameNanos { }
            // False (or a throw, on older runtimes) when no field is attached: then type on the page.
            val focused = runCatching { textFieldFocus.requestFocus() }.getOrDefault(false)
            if (!focused) dock.enterTyping(EditorTypingKind.EditWatermark, inputs.text)
        }
    }

    // The export worker writes its results to the batch's photos: no edit may replace them meanwhile.
    val batchRunning = exportPage?.running == true
    // EditorDesktopMenus: the filmstrip's right-click Remove, Pointer only, never for the only
    // photo, never while an export runs.
    val filmstripRemove = onRemovePhoto?.takeIf { pointer && !batchRunning && inputs.severalPhotos }
    val filmstripRemoveMenu = remember(filmstripRemove, shortcuts.removePhoto) { filmstripRemove?.let { EditorFilmstripRemove(it, shortcuts.removePhoto) } }

    // Pages: typing, export, then an expanded list where the window shows lists as pages.
    // Whether the export page is open: the host's when it holds it (EditorInspectorExportPage.open), else the shell's.
    val exportOpen = exportPage?.open ?: memory.exportOpen
    fun setExportOpen(open: Boolean) {
        val request = exportPage?.onOpenChange
        if (exportPage?.open != null && request != null) request(open) else memory.exportOpen = open
    }
    val exportShown = exportPage != null && exportOpen
    val page = editorInspectorPage(view, tabbed = rail, exportOpen = exportShown) { list ->
        groups.group(list.owner, markMode).listPresentation(list, ewmDensity)
    }
    // A list the five-group inspector shows inline never stays expanded: collapse it and bring the
    // group into view (a phone window grew into this one with the template list open).
    val inlineList = view.expandedList?.takeIf {
        !rail && groups.group(it.owner, markMode).listPresentation(it, ewmDensity) == EditorInspectorListPresentation.Inline
    }
    LaunchedEffect(inlineList) {
        if (inlineList != null) {
            dock.collapse()
            reveal(inlineList.owner, animate = false)
        }
    }

    fun toggleExport() {
        if (exportPage == null) {
            onShowSaveDialog()
        } else if (exportOpen) {
            if (!exportPage.running) setExportOpen(false)
        } else {
            // The export page replaces whatever list was open.
            if (view.expandedList != null) dock.collapse()
            setExportOpen(true)
        }
    }
    val exportRunning = exportPage != null && exportShown && exportPage.running
    // A list opened over the host's export page (a window that grew with the phone's list open) gives way to it.
    LaunchedEffect(exportShown) {
        if (exportShown && view.expandedList != null) dock.collapse()
    }
    // Back closes the top layer; during a running export it does nothing (‹ is disabled too).
    fun goBack(): Boolean = when {
        exportShown -> {
            if (!exportRunning) setExportOpen(false)
            true
        }
        else -> dock.goBack()
    }
    overlayBackHandler(exportShown || dock.rememberCanGoBack()) { goBack() }
    // The ‹ that leaves the editor: an open export page first, as system Back and Esc.
    fun leave() {
        if (exportShown) goBack() else onBack()
    }

    val sections = view.visibleTools.map { tool ->
        EwmInspectorSection(tool, stringResource(EditorToolCatalog.label(tool)), EditorToolCatalog.icon(tool, markMode))
    }
    val exportText = stringResource(Res.string.desktop_export)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(EwmTheme.colors.stage)
            .onKeyEvent { event ->
                // Bubbling, after the focused child: a popover, a search field or a value field has had its Esc.
                if (event.type != KeyEventType.KeyDown || event.key != Key.Escape) return@onKeyEvent false
                if (exportRunning) {
                    exportPage.onCancelExport()
                    true
                } else {
                    (exportShown || dock.canGoBack) && goBack()
                }
            }
            .stageNudgeKeys(stageSelection, pointer)
            .testTag("sharedComposeEditorScreen"),
    ) {
        val spec = EditorLayoutSpec.of(layoutClass, maxWidth.value)
        val windowHeight = maxHeight
        actions.width = spec.inspectorWidth ?: EwmInspectorWidth.S
        // Whether [tool]'s group shows its rows: every group from `bp-wide` on, whatever its saved fold.
        fun groupShown(tool: EditorTool) = !spec.inspectorCollapsible || memory.isExpanded(tool)
        // ADR-0041-A7: a library that opens with the five-group inspector reveals its applied row once.
        if (!rail) memory.noteFirstShowing(inputs.markMode == WatermarkMode.Image, groupShown(EditorTool.Content))
        // A list a group presents inside itself (its Popover, its inline rows) goes when the group
        // does not show its rows: folded, or a narrower window brought a saved fold back.
        val listOfHiddenGroup = view.expandedList?.takeIf { list ->
            !rail && !groupShown(list.owner) &&
                groups.group(list.owner, markMode).listPresentation(list, ewmDensity) != EditorInspectorListPresentation.Page
        }
        LaunchedEffect(listOfHiddenGroup) {
            if (listOfHiddenGroup != null && dock.expandedList == listOfHiddenGroup) dock.collapse()
        }
        // The dock panels' context, and the groups' with the inspector's extras.
        val (toolContext, groupContext) = remember(inputs, dock, events, ewmDensity, windowHeight) {
            listOf(null, actions).map { inspector ->
                EditorToolPanelContext(
                    inputs = inputs,
                    density = ewmDensity,
                    windowHeight = windowHeight,
                    gapSlidersEnabled = true,
                    dock = dock,
                    events = events,
                    stageNotices = stageNotices,
                    memory = dock.memory,
                    inspector = inspector,
                )
            }
        }
        val stage: @Composable (Modifier) -> Unit = { stageModifier ->
            EditorPhoneStage(
                hasImage = hasPreviewContent,
                emptyText = emptyText,
                lowResolutionHint = lowResolutionHint,
                notice = stageNotices.text,
                onDismissNotice = stageNotices::clear,
                short = rail,
                onPress = null,
                modifier = stageModifier,
                selection = stageSelection,
                preview = { previewModifier ->
                    EditorPreviewSlot(
                        inputs = inputs,
                        events = events,
                        textDraft = { typingCommit.previewDraft(dock, inputs.text) },
                        watermarkGestures = { dock.typing == null && !batchRunning },
                        onEditText = ::editText,
                        onClear = {
                            when {
                                inputs.markMode == WatermarkMode.Image -> events.onClearWatermark()
                                dock.typing?.kind == EditorTypingKind.EditWatermark -> dock.editDraft("")
                                else -> {
                                    actions.replaceWatermarkText("")
                                    events.onConfigChange(WatermarkConfigChange.Text(""))
                                }
                            }
                        },
                        modifier = previewModifier,
                        preview = preview,
                    )
                },
            )
        }
        val filmstripKeys = { !(pointer && stageSelection.single) }
        val pageContent: @Composable () -> Unit = {
            InspectorPage(
                page = page,
                context = toolContext,
                tools = tools,
                dock = dock,
                exportPage = exportPage,
                onCloseExport = { if (exportPage?.running != true) setExportOpen(false) },
                onCancelTyping = ::cancelTyping,
                onCommitTyping = ::commitTyping,
            )
        }
        // One tag per node: a second testTag on the same node would hide the first.
        if (rail) Box(Modifier.fillMaxSize().padding(top = titleBar.top).testTag(EditorTestTags.InspectorShell)) {
            Row(Modifier.fillMaxSize().testTag(EditorTestTags.RailLayout)) {
                EditorRail(
                    inputs = inputs,
                    thumbnail = thumbnail,
                    onImageSelected = onImageSelected,
                    onBack = ::leave,
                    onAddMoreImages = onAddMoreImages,
                    onGoAboutScreen = onGoAboutScreen,
                    keysEnabled = filmstripKeys,
                    batchRunning = batchRunning,
                    remove = filmstripRemoveMenu,
                )
                stage(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
                )
                Box(
                    Modifier
                        .fillMaxHeight()
                        .background(EwmTheme.colors.surface)
                        // Outside the insets: the line runs to the window's edges as the surface does.
                        .ewmHairline(EwmEdge.Start, EwmTheme.colors.line)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)),
                ) {
                    EwmInspectorTabbed(
                        tabs = view.visibleTools.map { EwmToolTab(it, stringResource(EditorToolCatalog.label(it)), EditorToolCatalog.icon(it, markMode)) },
                        selected = view.tool,
                        onSelect = dock::selectTool,
                        modifier = Modifier.testTag(EditorTestTags.Inspector),
                        width = EwmInspectorWidth.S,
                        pageKey = page,
                        footer = {
                            EwmInspectorDefaults.ExportButton(
                                exportText,
                                ::toggleExport,
                                Modifier.testTag("sharedComposeSaveButton"),
                                shortcut = shortcuts.export,
                            )
                        },
                        tabTestTag = { EditorTestTags.tool(it) },
                        page = pageContent,
                    ) { tool ->
                        Column(Modifier.fillMaxWidth().testTag(EditorTestTags.panel(tool))) {
                            ToolRows(tool, markMode, toolContext, tools)
                        }
                    }
                }
            }
        } else Box(Modifier.fillMaxSize().testTag(EditorTestTags.InspectorShell)) {
            val wide = layoutClass == EditorLayoutClass.Wide
            Column(Modifier.fillMaxSize().testTag(if (wide) "editorLayoutWide" else "editorLayoutExpanded")) {
                // The toolbar's ground runs under the status bar; its content stays in the safe area.
                Box(Modifier.fillMaxWidth().background(EwmTheme.colors.surface)) {
                    InspectorToolbar(
                        inputs = inputs,
                        exportOpen = exportShown,
                        batchRunning = batchRunning,
                        onBack = ::leave,
                        onAddMoreImages = onAddMoreImages,
                        onExport = ::toggleExport,
                        onGoAboutScreen = onGoAboutScreen,
                        startInset = titleBar.toolbarStart,
                        shortcuts = shortcuts,
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(top = titleBar.toolbarTop)
                            .testTag(EditorTestTags.Toolbar),
                    )
                }
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag(if (wide) "editorWidePaneRow" else "editorExpandedPaneRow"),
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                            .testTag("editorPrimaryPreviewPane"),
                    ) {
                        stage(Modifier.weight(1f).fillMaxWidth())
                        Box(Modifier.fillMaxWidth().height(editorFilmstripHeight())) {
                            EditorPhoneFilmstrip(
                                inputs,
                                thumbnail,
                                onImageSelected,
                                centerLocked = !pointer,
                                keysEnabled = filmstripKeys,
                                remove = filmstripRemoveMenu,
                            )
                        }
                    }
                    val foot = feet.lastOrNull { it.enabled }
                    Column(
                        Modifier
                            .fillMaxHeight()
                            .background(EwmTheme.colors.surface)
                            // Outside the insets: the line runs on beside the home indicator band.
                            .ewmHairline(EwmEdge.Start, EwmTheme.colors.line)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                            .testTag("editorExpandedControlsPane"),
                    ) {
                        Box(Modifier.weight(1f).testTag("editorInspectorPanel")) {
                            EwmInspector(
                                sections = sections,
                                modifier = Modifier.testTag(EditorTestTags.Inspector),
                                width = spec.inspectorWidth ?: EwmInspectorWidth.S,
                                collapsible = spec.inspectorCollapsible,
                                isExpanded = memory::isExpanded,
                                onExpandedChange = { tool, expanded ->
                                    memory.setExpanded(tool, expanded)
                                    if (!expanded) {
                                        // A list the group presents inside itself (its Popover, its inline
                                        // rows) goes with it; a page is the shell's and stays.
                                        val list = dock.expandedList
                                        if (list != null && list.owner == tool &&
                                            groups.group(tool, markMode).listPresentation(list, ewmDensity) != EditorInspectorListPresentation.Page
                                        ) {
                                            dock.collapse()
                                        }
                                        if (tool == EditorTool.Content) memory.dropStickerReveal()
                                    }
                                },
                                pageKey = page,
                                scrollState = groupsScroll,
                                headerTrailing = { tool ->
                                    if (tool == EditorTool.Content) {
                                        ContentModeControl(markMode, groupContext, Modifier, fill = false, onSwitch = { next ->
                                            // ADR-0041-A7: only the user's switch to Sticker reveals the applied row.
                                            if (next == WatermarkMode.Image) memory.requestStickerReveal(groupShown(EditorTool.Content)) else memory.dropStickerReveal()
                                        })
                                    } else {
                                        with(groups.group(tool, markMode)) { HeaderTrailing(groupContext) }
                                    }
                                },
                                groupModifier = { tool ->
                                    Modifier
                                        .testTag(EditorTestTags.inspectorGroup(tool))
                                        .onPlaced { c ->
                                            val top = c.positionInParent().y.toInt()
                                            groupSpans[tool] = InspectorGroupSpan(top, top + c.size.height)
                                            groupCoords[tool] = c
                                        }
                                },
                                footer = if (foot != null) {
                                    { foot.content(this) }
                                } else {
                                    null
                                },
                                page = pageContent,
                            ) { tool ->
                                Column(
                                    Modifier.fillMaxWidth().testTag(EditorTestTags.panel(tool)),
                                    verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4),
                                ) {
                                    with(groups.group(tool, markMode)) { Rows(groupContext) }
                                }
                            }
                        }
                        // The home indicator band under the inspector (iPad): `surface`, no content.
                        Spacer(Modifier.width(1.dp).windowInsetsBottomHeight(WindowInsets.safeDrawing))
                    }
                }
            }
            InspectorToolSync(dock, view, groupsScroll, groupSpans, sections.map { it.value }, onReveal = { reveal(it, animate = false) })
        }
    }
}

/**
 * Keeps the dock's tool and the five-group inspector in step (EditorFold "折叠与展开"): on entering,
 * the tool's group is scrolled to the top; after the user scrolls, a tool whose group left the
 * view hands over to the topmost group in view, so a window that turns back into the phone dock
 * opens on the group the user was looking at.
 */
@Composable
private fun InspectorToolSync(
    dock: EditorDockController,
    view: EditorDockState,
    scroll: androidx.compose.foundation.ScrollState,
    spans: Map<EditorTool, InspectorGroupSpan>,
    order: List<EditorTool>,
    onReveal: (EditorTool) -> Unit,
) {
    val entering = remember { view.tool }
    LaunchedEffect(Unit) {
        if (entering != order.firstOrNull()) onReveal(entering)
    }
    val currentOrder by rememberUpdatedState(order)
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.isScrollInProgress }
            .distinctUntilChanged()
            // Only a scroll that ends counts, not the state the inspector starts in.
            .drop(1)
            .collect { scrolling ->
                if (scrolling || dock.state.mode != EditorDockMode.Rest) return@collect
                val next = inspectorToolInView(spans, currentOrder, scroll.value, scroll.viewportSize, dock.state.tool)
                if (next != dock.state.tool) dock.selectTool(next)
            }
    }
}

/** The toolbar of the five-group layout (TopBar `--toolbar`, EditorDesktop / EditorTablet). */
@Composable
private fun InspectorToolbar(
    inputs: EditorShellInputs,
    exportOpen: Boolean,
    batchRunning: Boolean,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onExport: () -> Unit,
    onGoAboutScreen: (() -> Unit)?,
    startInset: androidx.compose.ui.unit.Dp,
    shortcuts: EditorShortcutLabels,
    modifier: Modifier,
) {
    val addText = stringResource(Res.string.ewm_content_film_add)
    val aboutLabel = stringResource(Res.string.about_title_about)
    val exportText = stringResource(Res.string.desktop_export)
    val gap = if (LocalEwmDensity.current == EwmDensity.Pointer) EwmTheme.space.space4 else EwmTheme.space.space8
    EwmTopBar(
        variant = EwmTopBarVariant.Toolbar,
        modifier = modifier,
        file = inputs.selected?.let { editorTopBarFile(it) },
        startInset = startInset,
        navigation = { EwmTopBarDefaults.BackButton(onBack, Modifier.testTag(EditorTestTags.Back), enabled = !batchRunning) },
        action = { iconOnly ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                EwmTopBarDefaults.AddPhotosButton(
                    addText,
                    onAddMoreImages,
                    iconOnly,
                    // The toolbar composes both forms and places one: tag them apart.
                    Modifier.testTag(if (iconOnly) "sharedComposeAddMoreButtonIconOnly" else "sharedComposeAddMoreButton"),
                    shortcut = shortcuts.addImages,
                    enabled = !batchRunning,
                )
                BrowseImageFilesButton(append = true, enabled = !batchRunning)
                // Lead's ruling: the touch editor keeps About (ADR-0046-D4 not implemented). Desktop
                // passes null: About is in its application menu.
                if (onGoAboutScreen != null) {
                    EwmTopBarDefaults.AboutIconButton(
                        aboutLabel,
                        onGoAboutScreen,
                        Modifier.testTag(if (iconOnly) EditorTestTags.AboutButton + "IconOnly" else EditorTestTags.AboutButton),
                    )
                }
            }
        },
        primaryAction = { iconOnly ->
            EwmTopBarDefaults.ExportButton(
                exportText,
                onExport,
                iconOnly,
                Modifier.testTag("sharedComposeSaveButton"),
                expanded = exportOpen,
                shortcut = shortcuts.export,
            )
        },
    )
}

/**
 * The toolbar's photo: its file name when the reference is a file path the user knows (Desktop; a
 * `content:` URI or an iOS working copy has none, then only the size shows) and its pixel size; null
 * while the size is unknown.
 */
internal fun editorTopBarFile(image: ImageInfoUi): EwmTopBarFile? {
    if (!editorPixelSizeKnown(image.width, image.height)) return null
    val (stem, extension) = editorFileNameParts(image.uri)
    return EwmTopBarFile(stem, extension, image.width, image.height)
}

/**
 * Whether a photo's pixel size is known. `ImageInfo` starts at 1 × 1 and an import that could not
 * read the header keeps it there (iOS byte delivery, a failed Desktop/Android probe): that is "not
 * known yet", never a size to show.
 */
internal fun editorPixelSizeKnown(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && (width > 1 || height > 1)

/**
 * Name prefixes of the working copies the app writes for a picked photo (iOS `IosSourceStager`:
 * `ewm_src_<UUID>`, and the picker hand-off's provisional copy). The user never saw these names,
 * and the iOS import keeps no original name, so such a photo has no file name to show.
 */
internal val EditorWorkingCopyNamePrefixes = listOf("ewm_src_", "ewm_import_provisional_")

/**
 * [ref]'s file name split into stem and extension (with its dot), or nulls when it has no file name
 * the user knows (an Android `content:` URI, an app working copy).
 */
internal fun editorFileNameParts(ref: MediaRef): Pair<String?, String?> {
    val raw = ref.value
    if (raw.isBlank() || raw.startsWith("content:")) return null to null
    val path = raw.removePrefix("file://").substringBefore('?')
    val name = path.substringAfterLast('/').substringAfterLast('\\')
    if (name.isBlank() || EditorWorkingCopyNamePrefixes.any { name.startsWith(it) }) return null to null
    val dot = name.lastIndexOf('.')
    return if (dot <= 0 || dot == name.lastIndex) name to null else name.substring(0, dot) to name.substring(dot)
}

/** The short window's start-edge rail (EditorLandscape): back, the vertical filmstrip with its add cell, About on touch hosts. */
@Composable
private fun EditorRail(
    inputs: EditorShellInputs,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    onImageSelected: (ImageInfoUi) -> Unit,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onGoAboutScreen: (() -> Unit)?,
    keysEnabled: () -> Boolean,
    batchRunning: Boolean,
    remove: EditorFilmstripRemove?,
) {
    val space = EwmTheme.space
    Column(
        Modifier
            .fillMaxHeight()
            // The inset first, then the width: the rail grows by the start inset (a cutout, a
            // 3-button bar in landscape) and its strip keeps the designed width.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .width(editorFilmstripHeight())
            .testTag(EditorTestTags.Rail),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.heightIn(min = LocalEwmDensity.current.target).padding(top = space.space8), contentAlignment = Alignment.Center) {
            EwmTopBarDefaults.BackButton(onBack, Modifier.testTag(EditorTestTags.Back), enabled = !batchRunning)
        }
        EditorPhoneFilmstrip(
            inputs,
            thumbnail,
            onImageSelected,
            modifier = Modifier.weight(1f),
            orientation = Orientation.Vertical,
            // A short list from the top, picked by a tap (EditorLandscape), on both densities.
            centerLocked = false,
            keysEnabled = keysEnabled,
            remove = remove,
            trailing = {
                EwmFilmstripAddCell(
                    onAddMoreImages,
                    Modifier.testTag("sharedComposeAddMoreButton"),
                    orientation = Orientation.Vertical,
                    enabled = !batchRunning,
                )
            },
        )
        BrowseImageFilesButton(append = true, enabled = !batchRunning)
        if (onGoAboutScreen != null) {
            // Guide 04 and the Filmstrip page list About in the rail; ADR-0046-D4 (About out of the
            // touch editor) is not implemented, so touch hosts keep it here.
            Box(Modifier.padding(bottom = space.space8), contentAlignment = Alignment.Center) {
                EwmIconButton(EwmIcons.About, stringResource(Res.string.about_title_about), onGoAboutScreen, Modifier.testTag(EditorTestTags.AboutButton))
            }
        }
    }
}

/** The page over the groups or tabs: a list (drill-in), the typing page, or the export page. */
@Composable
private fun InspectorPage(
    page: EditorInspectorPageKey?,
    context: EditorToolPanelContext,
    tools: EditorPhoneToolSet,
    dock: EditorDockController,
    exportPage: EditorInspectorExportPage?,
    onCloseExport: () -> Unit,
    onCancelTyping: () -> Unit,
    onCommitTyping: () -> Unit,
) {
    val gutter = LocalEwmDensity.current.gutter
    when (page) {
        null -> Unit
        is EditorInspectorPageKey.Library -> key(page.list) {
            val binding = bindLibrary(page.list, tools.library(page.list), context)
            EwmInspectorPage(
                title = binding.title,
                modifier = Modifier.testTag(EditorTestTags.inspectorPage(page.key)),
                navigation = { EwmInspectorDefaults.PageBackButton(dock::collapse, Modifier.testTag(EditorTestTags.InspectorPageBack)) },
                actions = binding.actions,
                titleContent = binding.header,
                contentScrolls = false,
                // The list's foot sits in the page's footer (EditorTablet "底部": `line` above).
                footer = binding.foot,
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(start = gutter, end = gutter, top = EwmTheme.space.space8, bottom = if (binding.pinsFoot) 0.dp else gutter)
                        .testTag(EditorTestTags.library(page.list)),
                ) { binding.body(this) }
            }
        }
        EditorInspectorPageKey.Typing -> {
            val session = dock.rememberTypingSession() ?: return
            EwmInspectorPage(
                title = typingTitle(session),
                modifier = Modifier.testTag(EditorTestTags.inspectorPage(page.key)),
                navigation = {
                    // ‹ is Cancel here: nothing is written before Done.
                    EwmInspectorDefaults.PageBackButton(
                        onCancelTyping,
                        Modifier.testTag(EditorTestTags.TypingCancel),
                        label = stringResource(Res.string.tips_cancel_dialog),
                    )
                },
                footer = {
                    // Secondary: the toolbar's Export stays the view's one primary (Button "一屏一个主按钮").
                    EwmButton(
                        stringResource(Res.string.preview_selection_done),
                        onCommitTyping,
                        Modifier.testTag(EditorTestTags.TypingDone),
                        variant = EwmButtonVariant.Secondary,
                        size = EwmButtonSize.Lg,
                        fill = true,
                        enabled = session.canCommit,
                    )
                },
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = gutter).testTag(EditorTestTags.TypingInput)) {
                    TypingInput(tools, context, session)
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = gutter, end = gutter, top = EwmTheme.space.space8)
                        .testTag(EditorTestTags.TypingTemplates),
                ) {
                    with(tools.typing) { KeyboardTemplates(context, session) }
                }
            }
        }
        EditorInspectorPageKey.Export -> {
            val export = exportPage ?: return
            EwmInspectorPage(
                title = export.title,
                modifier = Modifier.testTag(EditorTestTags.inspectorPage(page.key)),
                navigation = {
                    EwmInspectorDefaults.PageBackButton(onCloseExport, Modifier.testTag(EditorTestTags.InspectorPageBack), enabled = !export.running)
                },
                footer = export.footer,
                content = export.content,
            )
        }
    }
}

/** The typing page's field, in its own scope: it follows the letters typed, the page around it does not. */
@Composable
private fun TypingInput(tools: EditorPhoneToolSet, context: EditorToolPanelContext, session: EditorTypingSession) {
    tools.typing.Input(context, context.dock.typing ?: session)
}

/** [EditorInspectorActions] for the five-group inspector; [revealTool], [revealSpan] and [width] are set by the shell each composition. */
@Stable
private class InspectorActionsImpl(
    override val textFieldFocus: FocusRequester,
    private val feet: MutableList<PinnedFootEntry>,
    private val memory: EditorInspectorMemory,
) : EditorInspectorActions {
    override var width: EwmInspectorWidth by mutableStateOf(EwmInspectorWidth.S)
    var revealTool: (EditorTool) -> Unit = {}
    var revealSpan: (EditorTool, LayoutCoordinates, Float, Float) -> Unit = { _, _, _, _ -> }

    override fun reveal(tool: EditorTool) = revealTool(tool)

    override fun takeStickerReveal(): Boolean = memory.takeStickerReveal()

    private var textReplacements: ((String) -> Unit)? = null

    override fun replaceWatermarkText(text: String) {
        textReplacements?.invoke(text)
    }

    @Composable
    override fun WatermarkTextReplacements(onReplace: (String) -> Unit) {
        val latest by rememberUpdatedState(onReplace)
        DisposableEffect(this) {
            val listener: (String) -> Unit = { latest(it) }
            textReplacements = listener
            onDispose { if (textReplacements === listener) textReplacements = null }
        }
    }

    override fun revealInGroup(tool: EditorTool, node: LayoutCoordinates, top: Float, bottom: Float) =
        revealSpan(tool, node, top, bottom)

    @Composable
    override fun PinnedFoot(enabled: Boolean, content: @Composable ColumnScope.() -> Unit) {
        val latest by rememberUpdatedState(content)
        val entry = remember { PinnedFootEntry { latest(this) } }
        SideEffect { entry.enabled = enabled }
        DisposableEffect(entry) {
            feet.add(entry)
            onDispose { feet.remove(entry) }
        }
    }
}

/** One registered pinned foot ([EditorInspectorActions.PinnedFoot]). */
private class PinnedFootEntry(val content: @Composable ColumnScope.() -> Unit) {
    var enabled: Boolean by mutableStateOf(false)
}
