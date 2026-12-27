package me.rosuh.easywatermark.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.ui.editor.EditorPhoneScreen
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.EditorDockController
import me.rosuh.easywatermark.ui.editor.EditorFilmstripRemove
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerHandoff
import me.rosuh.easywatermark.ui.editor.EditorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.EditorInspectorScreen
import me.rosuh.easywatermark.ui.editor.EditorLayoutSpec
import me.rosuh.easywatermark.ui.editor.EditorShellKind
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportSheet
import me.rosuh.easywatermark.ui.export.editorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.EditorShortcutLabels
import me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets
import me.rosuh.easywatermark.ui.editor.EditorTypingCommit
import me.rosuh.easywatermark.ui.editor.StageSelectionSink
import me.rosuh.easywatermark.ui.editor.isRemovePhotoKey
import me.rosuh.easywatermark.ui.editor.rememberEditorInspectorMemory
import me.rosuh.easywatermark.ui.kit.foundation.EwmModalLayers
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmModalLayers
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme

/**
 * ADR-0043-D7: the watermark text while the phone editor's typing state edits it, else null. The
 * phone shell provides it around [EditorScreen]'s `preview` slot; each host's preview draws
 * `waterMark.withPreviewTextDraft(LocalEditorPreviewTextDraft.current)` for the photo only, the way a
 * slider tick repaints (the cell is recomposed, the resident source is not decoded again). Nothing
 * is persisted: Done writes `WatermarkConfigChange.Text`, Cancel drops the draft. Template typing
 * never sets it (the photo does not follow a template being edited).
 */
val LocalEditorPreviewTextDraft = androidx.compose.runtime.compositionLocalOf<String?> { null }

/**
 * The phone dock tool that holds the old phone editor's store-capture control ([EditorScreen]'s
 * `forcedBottomTab` / `forcedOptionIndex`: 0 Content [Text, Icon], 1 Style [TileMode, TextSize,
 * TextTypeFace, Color, Alpha, Degree], 2 Layout [Horizon, Vertical], as its three tabs were), or
 * null for the default (0, 0) and anything unknown, which leave the dock as it is.
 */
internal fun storeCaptureTool(tab: Int, option: Int): EditorTool? = when (tab) {
    0 -> if (option == 0) null else EditorTool.Content
    1 -> when (option) {
        0 -> EditorTool.Tile
        1, 4, 5 -> EditorTool.Adjust
        2 -> EditorTool.Font
        3 -> EditorTool.Color
        else -> null
    }
    2 -> EditorTool.Tile
    else -> null
}

/**
 * The inspector tool for the old inspector's tab hook ([EditorScreen]'s `initialInspectorTab`, Desktop
 * E2E `-Dewm.desktop.inspectorTab`: 0 Content, 1 Style, 2 Layout): the inspector scrolls to it (the
 * short window's tabs select it). Null for 0 and anything unknown.
 */
internal fun inspectorCaptureTool(tab: Int): EditorTool? = when (tab) {
    1 -> EditorTool.Adjust
    2 -> EditorTool.Tile
    else -> null
}

/** [WaterMark] with the typing [draft] as its text, for the preview only (see [LocalEditorPreviewTextDraft]). */
fun WaterMark.withPreviewTextDraft(draft: String?): WaterMark =
    if (draft == null || draft == text) this else copy(text = draft)

/**
 * Shared product editor screen: the phone dock shell ([EditorPhoneScreen]) or the inspector shell
 * ([EditorInspectorScreen]), as [EditorLayoutSpec] decides for [layoutClass]. Labels come
 * from [Res]; hosts inject the preview, thumbnails and system edges.
 */
@Composable
fun EditorScreen(
    /**
     * Display list for filmstrip (immutable projection — no export jobState/result vars).
     * Prefer host-side UI projection at the boundary.
     */
    imageList: List<ImageInfoUi>,
    waterMark: WaterMark,
    selectedImage: ImageInfoUi?,
    /**
     * Templates for the sheet only. Pass [emptyList] until the sheet opens when the host
     * can defer collection (Android P2); sheet content still receives a live list when open.
     */
    templates: List<Template>,
    preview: @Composable (Modifier) -> Unit,
    /** The filmstrip passes no description: the cell around the picture is named by its position. */
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String?, modifier: Modifier) -> Unit,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onShowSaveDialog: () -> Unit,
    /** Null leaves About out of the top bar (Desktop: it is in the application menu, ADR-0046-D5). */
    onGoAboutScreen: (() -> Unit)?,
    onImageSelected: (ImageInfoUi) -> Unit,
    onConfigChange: (WatermarkConfigChange) -> Unit,
    onUseTemplate: (Template) -> Unit,
    onAddTemplate: (String) -> Unit,
    onUpdateTemplate: (Template) -> Unit,
    onDeleteTemplate: (Template) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Layout class from host window size. Default [EditorLayoutClass.Compact] keeps
     * phone binary-compatible call sites.
     */
    layoutClass: EditorLayoutClass = EditorLayoutClass.Compact,
    /** Optional: host learns when template sheet opens/closes (defer template Flow collect). */
    onTemplateSheetVisibilityChange: (Boolean) -> Unit = {},
    /**
     * Expanded/Wide form inspector initial tab (0 Content / 1 Style / 2 Layout).
     * Desktop E2E uses `-Dewm.desktop.inspectorTab`. Ignored on Compact/Medium.
     */
    initialInspectorTab: Int = 0,
    /** Phone bottom chrome tab (0 Content / 1 Style / 2 Layout). Store-capture hook. */
    forcedBottomTab: Int = 0,
    /** Option index inside [forcedBottomTab]. Store-capture hook. */
    forcedOptionIndex: Int = 0,
    /** Bump to open the template sheet. Store-capture hook. */
    openTemplateSheetRequest: Int = 0,
    fontPanelState: FontPanelUiState = FontPanelUiState(),
    onFontPanelEvent: (FontPanelEvent) -> Unit = {},
    openFontSheetRequest: Int = 0,
    onClearWatermark: () -> Unit = {},
    overlayBackHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
    /** The host's sticker library for the sticker panels and groups. */
    stickers: EditorStickerBinding = EditorStickerBinding.Empty,
    /**
     * UI refresh phase 5: a window title bar the content runs under (macOS full-window content):
     * the phone shell's top bar and the inspector's toolbar merge into it, the rail layout stays below it.
     */
    titleBar: EditorTitleBarInsets = EditorTitleBarInsets.None,
    /** UI refresh phase 5: shortcut text for the inspector toolbar's Pointer tooltips (Desktop). */
    shortcuts: EditorShortcutLabels = EditorShortcutLabels.None,
    /**
     * UI refresh phase 5 routing hook: the export page that takes the inspector over.
     * Null (every host today, until phase 6): Export calls [onShowSaveDialog] on every window.
     */
    inspectorExportPage: EditorInspectorExportPage? = null,
    /**
     * UI refresh 5-Z, host request (Desktop ⌘0 / Ctrl+0, guide 07 "桌面"): bump to restore the
     * stage's full view, as its "Reset view" button does (keeps the selection). 0 does nothing.
     */
    resetViewRequest: Int = 0,
    /**
     * UI refresh 5-Z, host callback (Desktop Delete / Backspace, guide 07 "桌面"): remove the current
     * photo from the batch. The host resolves which photo that is when it is called, from its live
     * selection: a filmstrip pick may have landed before this composition shows it. Called on a bare
     * Delete or Backspace that nothing focused in the editor used (text fields use both), never while
     * typing or while a popover, menu or dialog is open. Null (the default) binds no key.
     */
    onRemoveCurrentPhoto: (() -> Unit)? = null,
    /**
     * UI refresh 7B, host callback (Desktop, EditorDesktopMenus): remove this photo from the batch,
     * from the filmstrip's right-click Menu (Pointer only). The Menu is offered only while the batch
     * has more than one photo and no export runs. Null (the default) offers no Menu.
     */
    onRemovePhoto: ((ImageInfoUi) -> Unit)? = null,
    /**
     * UI refresh 5-R: true while a layer of the editor holds the keyboard (a popover, a menu, a
     * dialog or sheet, the typing state), false otherwise and when the editor leaves. The host's
     * window-level commands (Desktop ⌘O, ⌘S, ⌘0 and its File menu), which see a key before the focused
     * layer does, do nothing meanwhile. The export (its Sheet, or its inspector page while open)
     * counts as such a layer.
     */
    onModalLayerChange: (Boolean) -> Unit = {},
    /**
     * UI refresh phase 6: the host's export for the new shells (the phone shell's Sheet, the
     * inspector's export page), replacing its old sheet there; null keeps Export calling
     * [onShowSaveDialog] alone.
     * Export opens through [onShowSaveDialog] (the host's open path) and shows while [EditorExportBinding.open].
     */
    export: EditorExportBinding? = null,
) {
    // Above the branch, so a window that crosses a breakpoint (fold / unfold, a Desktop resize, iPad
    // multitasking) keeps them: the dock's tool, expanded list and typing session; the inspector's
    // folded groups; a typing commit still landing; and the live preview itself (moved, not
    // recreated: its zoom, pan and watermark selection survive the change of shell).
    val phoneDock = rememberEditorDockController()
    val inspectorMemory = rememberEditorInspectorMemory()
    val typingCommit = remember { EditorTypingCommit() }
    val stageSelection = remember { StageSelectionSink() }
    val stickerHandoff = remember { EditorStickerHandoff() }
    val latestPreview by rememberUpdatedState(preview)
    val movablePreview = remember { movableContentOf { previewModifier: Modifier -> latestPreview(previewModifier) } }
    val shell = EditorLayoutSpec.of(layoutClass, widthDp = 0f).shell
    // Store-capture hooks (the old editor's tab / option / sheet numbers) mapped onto the dock and
    // the inspector: the old tab and option become the tool that holds that control now (the
    // inspector scrolls to its group); the sheet requests open the lists.
    val photoReady = (selectedImage ?: imageList.firstOrNull()) != null
    LaunchedEffect(forcedBottomTab, forcedOptionIndex) {
        storeCaptureTool(forcedBottomTab, forcedOptionIndex)?.let(phoneDock::selectTool)
    }
    LaunchedEffect(initialInspectorTab) {
        inspectorCaptureTool(initialInspectorTab)?.let(phoneDock::selectTool)
    }
    LaunchedEffect(openTemplateSheetRequest, photoReady) {
        if (openTemplateSheetRequest > 0 && photoReady) phoneDock.expand(EditorDockList.Templates)
    }
    LaunchedEffect(openFontSheetRequest, photoReady) {
        if (openFontSheetRequest > 0 && photoReady) phoneDock.expand(EditorDockList.Fonts)
    }
    LaunchedEffect(resetViewRequest) {
        if (resetViewRequest > 0) stageSelection.resetView?.invoke()
    }
    SideEffect { stageSelection.resetViewShortcut = shortcuts.resetView }
    // The kit's popovers, menus and dialogs inside the editor count here (they take the keyboard).
    val modalLayers = remember { EwmModalLayers() }
    ReportModalLayer(modalLayers, phoneDock, onModalLayerChange, exportOpen = export?.open == true)
    val removeCurrent by rememberUpdatedState(onRemoveCurrentPhoto)
    // Bubbling: a focused text field (or a sticker tile, which deletes its sticker) has had the key.
    val shellModifier = if (onRemoveCurrentPhoto == null) {
        modifier
    } else {
        modifier.onKeyEvent { event ->
            val remove = removeCurrent
            if (remove == null || phoneDock.typing != null || modalLayers.any || export?.open == true || !isRemovePhotoKey(event)) return@onKeyEvent false
            remove()
            true
        }
    }
    val events = remember(onConfigChange, onUseTemplate, onAddTemplate, onUpdateTemplate, onDeleteTemplate, onFontPanelEvent, onClearWatermark) { EditorToolEvents(
        onConfigChange = onConfigChange,
        onUseTemplate = onUseTemplate,
        onAddTemplate = onAddTemplate,
        onUpdateTemplate = onUpdateTemplate,
        onDeleteTemplate = onDeleteTemplate,
        onFontPanelEvent = onFontPanelEvent,
        onClearWatermark = onClearWatermark,
    ) }
    // ADR-0042-D3: the editor and everything opened inside it stays Dark.
    CompositionLocalProvider(LocalEwmModalLayers provides modalLayers) {
    EwmScreenTheme(EwmColorMode.Dark) {
        if (shell == EditorShellKind.Dock) {
            EditorPhoneScreen(
                imageList = imageList,
                waterMark = waterMark,
                selectedImage = selectedImage,
                templates = templates,
                fontPanelState = fontPanelState,
                dock = phoneDock,
                events = events,
                preview = { movablePreview(it) },
                thumbnail = thumbnail,
                onBack = onBack,
                onAddMoreImages = onAddMoreImages,
                onShowSaveDialog = onShowSaveDialog,
                onGoAboutScreen = onGoAboutScreen,
                onImageSelected = onImageSelected,
                onTemplatesWanted = onTemplateSheetVisibilityChange,
                overlayBackHandler = overlayBackHandler,
                layoutClass = layoutClass,
                modifier = shellModifier,
                titleBar = titleBar,
                stickers = stickers.withHandoff(stickerHandoff),
                typingCommit = typingCommit,
                stageSelection = stageSelection,
                exportOpen = export?.open == true,
                filmstripRemove = remember(onRemovePhoto, shortcuts.removePhoto) { onRemovePhoto?.let { EditorFilmstripRemove(it, shortcuts.removePhoto) } },
            )
            if (export != null) EditorExportSheet(export)
        } else {
            EditorInspectorScreen(
                imageList = imageList,
                waterMark = waterMark,
                selectedImage = selectedImage,
                templates = templates,
                fontPanelState = fontPanelState,
                dock = phoneDock,
                memory = inspectorMemory,
                events = events,
                preview = { movablePreview(it) },
                thumbnail = thumbnail,
                onBack = onBack,
                onAddMoreImages = onAddMoreImages,
                onShowSaveDialog = onShowSaveDialog,
                onGoAboutScreen = onGoAboutScreen,
                onImageSelected = onImageSelected,
                onTemplatesWanted = onTemplateSheetVisibilityChange,
                overlayBackHandler = overlayBackHandler,
                layoutClass = layoutClass,
                modifier = shellModifier,
                stickers = stickers.withHandoff(stickerHandoff),
                typingCommit = typingCommit,
                stageSelection = stageSelection,
                exportPage = export?.let { editorInspectorExportPage(it, onOpen = onShowSaveDialog) } ?: inspectorExportPage,
                titleBar = titleBar,
                shortcuts = shortcuts,
                onRemovePhoto = onRemovePhoto,
            )
        }
    }
    }
}

/**
 * Tells the host ([EditorScreen]'s `onModalLayerChange`) whether a layer holds the keyboard: an open
 * kit layer in [layers] or the dock's typing state. Its own scope, so a layer opening or closing
 * recomposes only this.
 */
@Composable
private fun ReportModalLayer(layers: EwmModalLayers, dock: EditorDockController, report: (Boolean) -> Unit, exportOpen: Boolean) {
    val latest by rememberUpdatedState(report)
    val held = layers.any || dock.typing != null || exportOpen
    SideEffect { latest(held) }
    DisposableEffect(Unit) { onDispose { latest(false) } }
}
