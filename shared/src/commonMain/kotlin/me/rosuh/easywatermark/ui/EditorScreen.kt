package me.rosuh.easywatermark.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.cd_add_more_images
import me.rosuh.easywatermark.shared.generated.resources.cd_navigate_up
import me.rosuh.easywatermark.shared.generated.resources.cd_save
import me.rosuh.easywatermark.shared.generated.resources.ios_import_preparing
import me.rosuh.easywatermark.shared.generated.resources.tips_low_resolution_source
import me.rosuh.easywatermark.shared.generated.resources.tips_no_image_selected
import me.rosuh.easywatermark.ui.compose.WatermarkTextEditSheet
import me.rosuh.easywatermark.ui.editor.EditorPhoneScreen
import me.rosuh.easywatermark.ui.editor.EditorShellSwitch
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.rememberEditorDockController
import me.rosuh.easywatermark.ui.editor.EditorDockController
import me.rosuh.easywatermark.ui.editor.tools.EditorHostOptionSlots
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerHandoff
import me.rosuh.easywatermark.ui.editor.EditorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.EditorInspectorScreen
import me.rosuh.easywatermark.ui.editor.EditorShellKind
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportSheet
import me.rosuh.easywatermark.ui.export.editorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.EditorShortcutLabels
import me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets
import me.rosuh.easywatermark.ui.editor.EditorTypingCommit
import me.rosuh.easywatermark.ui.editor.StageSelectionSink
import me.rosuh.easywatermark.ui.editor.editorShellFor
import me.rosuh.easywatermark.ui.editor.isRemovePhotoKey
import me.rosuh.easywatermark.ui.editor.rememberEditorInspectorMemory
import me.rosuh.easywatermark.ui.kit.foundation.EwmModalLayers
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmModalLayers
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionDurationMs
import org.jetbrains.compose.resources.stringResource

/**
 * Shared product editor screen. S-i18n-2: chrome labels from [Res]; hosts inject painters + slots.
 *
 * ADR-0026 layout (owner 2026-08-10: drop three-zone left rail):
 * - Compact / Medium: vertical stack (preview → filmstrip → bottom controls)
 * - Expanded / Wide (≥800, including ≥1440): supporting-pane A — main (preview + filmstrip) | form inspector
 * Session switching is filmstrip-only; no left session library rail.
 * Filmstrip always under the primary preview (F1), never in the inspector rail.
 */
internal class EditorBottomOverlayHostState {
    private var ownerToken: Any? = null
    private var onDismissHandler: (() -> Unit)? = null
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
        private set

    fun show(
        token: Any,
        onDismiss: (() -> Unit)? = null,
        overlay: @Composable () -> Unit,
    ) {
        ownerToken = token
        onDismissHandler = onDismiss
        content = overlay
    }

    fun dismiss(): Boolean {
        val handler = onDismissHandler ?: return false
        handler()
        return true
    }

    fun clear(token: Any) {
        if (ownerToken === token) {
            ownerToken = null
            onDismissHandler = null
            content = null
        }
    }
}

internal val LocalEditorBottomOverlayHost = staticCompositionLocalOf<EditorBottomOverlayHostState?> { null }

/** C1: compact bottom overlay never grows past this, however tall the window is (Dp). */
internal const val EDITOR_BOTTOM_OVERLAY_MAX_DP: Float = 440f

/** C1: preferred compact bottom overlay height as a fraction of the editor root height. */
internal const val EDITOR_BOTTOM_OVERLAY_ROOT_FRACTION: Float = 0.48f

/**
 * C1 — fixed height of the compact bottom overlay, in px.
 *
 * [bottomChromePx] is the filmstrip top → root bottom distance (filmstrip + bottom controls +
 * bottom inset): the overlay must at least cover the chrome it is docked over. Beyond that it
 * takes [EDITOR_BOTTOM_OVERLAY_ROOT_FRACTION] of the root, capped at [maxOverlayPx].
 */
internal fun editorBottomOverlayHeightPx(
    rootHeightPx: Int,
    bottomChromePx: Int,
    maxOverlayPx: Int,
): Int {
    if (rootHeightPx <= 0) return bottomChromePx.coerceAtLeast(0)
    val preferred = minOf(
        (rootHeightPx * EDITOR_BOTTOM_OVERLAY_ROOT_FRACTION).roundToInt(),
        maxOverlayPx,
    )
    return maxOf(bottomChromePx, preferred).coerceIn(0, rootHeightPx)
}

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
 * TextTypeFace, Color, Alpha, Degree], 2 Layout [Horizon, Vertical], as `EditorOptionCatalog`), or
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

data class EditorUiIcons(
    val back: Painter,
    val addMoreImages: Painter,
    val save: Painter,
    val about: Painter,
    val templateList: Painter?,
    val templateEdit: Painter? = null,
    val templateDelete: Painter? = null,
)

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
    icons: EditorUiIcons,
    preview: @Composable (Modifier) -> Unit,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String, modifier: Modifier) -> Unit,
    optionItem: @Composable (spec: EditorOptionSpec, selected: Boolean) -> Unit,
    colorOption: @Composable (
        modifier: Modifier,
        waterMark: WaterMark,
        onColor: (Int) -> Unit,
    ) -> Unit,
    iconOption: @Composable (
        modifier: Modifier,
        waterMark: WaterMark,
        onIcon: (MediaRef) -> Unit,
    ) -> Unit,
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
     * ADR-0026 layout class from host window size. Default [EditorLayoutClass.Compact] keeps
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
    /**
     * UI refresh debug switch (see [EditorShellSwitch]; removed in phase 7): true forces the old
     * editor on every window, the three-tab phone editor and the old dual-pane inspector.
     */
    legacyEditor: Boolean = EditorShellSwitch.forceLegacyEditor,
    /**
     * UI refresh phase 4: the host's sticker library for the new shells' sticker panels and groups
     * (the legacy editor still uses [iconOption]).
     */
    stickers: EditorStickerBinding = EditorStickerBinding.Empty,
    /**
     * UI refresh phase 5: a window title bar the content runs under (macOS full-window content):
     * the inspector's toolbar merges into it, everything else stays below it.
     */
    titleBar: EditorTitleBarInsets = EditorTitleBarInsets.None,
    /** UI refresh phase 5: shortcut text for the inspector toolbar's Pointer tooltips (Desktop). */
    shortcuts: EditorShortcutLabels = EditorShortcutLabels.None,
    /**
     * UI refresh phase 5 (ADR-0026-A6) routing hook: the export page that takes the inspector over.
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
     * UI refresh 5-R: true while a layer of the editor holds the keyboard (a popover, a menu, a
     * dialog or sheet, the typing state), false otherwise and when the editor leaves. The host's
     * window-level commands (Desktop ⌘O, ⌘S, ⌘0 and its File menu), which see a key before the focused
     * layer does, do nothing meanwhile. The export (its Sheet, or its inspector page while open)
     * counts as such a layer.
     */
    onModalLayerChange: (Boolean) -> Unit = {},
    /**
     * UI refresh phase 6: the host's export for the new shells (the phone shell's Sheet, the
     * inspector's export page, ADR-0026-A6), replacing its old sheet there; null keeps Export calling
     * [onShowSaveDialog] alone. The legacy editor ignores it (the host keeps its old sheet for it).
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
    val shell = editorShellFor(layoutClass, legacyEditor)
    if (shell != null) {
        // Store-capture hooks of the old editor, mapped onto the new dock and inspector: the old tab
        // and option become the tool that holds that control now (the inspector scrolls to its
        // group); the sheet requests open the lists.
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
        val events = EditorToolEvents(
            onConfigChange = onConfigChange,
            onUseTemplate = onUseTemplate,
            onAddTemplate = onAddTemplate,
            onUpdateTemplate = onUpdateTemplate,
            onDeleteTemplate = onDeleteTemplate,
            onFontPanelEvent = onFontPanelEvent,
            onClearWatermark = onClearWatermark,
        )
        val hostSlots = EditorHostOptionSlots(colorOption = colorOption, iconOption = iconOption)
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
                    hostSlots = hostSlots,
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
                    modifier = shellModifier.padding(top = titleBar.top),
                    stickers = stickers.withHandoff(stickerHandoff),
                    typingCommit = typingCommit,
                    stageSelection = stageSelection,
                    exportOpen = export?.open == true,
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
                    hostSlots = hostSlots,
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
                )
            }
        }
        }
        return
    }
    // The legacy editor (debug switch): today's code, unchanged but for the classes it now sees.
    // ADR-0042-D3: the editor and everything opened inside it stays Dark.
    EwmScreenTheme(EwmColorMode.Dark) {
    var showPreviewTextEditor by remember { mutableStateOf(false) }
    val progressiveSlots = LocalEditorProgressiveSlotPresentation.current
    val selected = selectedImage ?: imageList.firstOrNull()
    val hasProgressiveSlots = progressiveSlots?.state?.slots?.isNotEmpty() == true
    val hasPreviewContent = selected != null || hasProgressiveSlots
    val emptyPreview = if (hasProgressiveSlots) {
        stringResource(Res.string.ios_import_preparing)
    } else {
        stringResource(Res.string.tips_no_image_selected)
    }
    val lowResolutionHint = selected?.takeIf {
        PreviewResolutionPolicy.isLowResolutionSource(it.width, it.height)
    }?.let { info ->
        stringResource(Res.string.tips_low_resolution_source, info.width, info.height)
    }
    val backCd = stringResource(Res.string.cd_navigate_up)
    val addMoreCd = stringResource(Res.string.cd_add_more_images)
    val saveCd = stringResource(Res.string.cd_save)
    val aboutCd = stringResource(Res.string.about_title_about)

    val layoutTag = when (layoutClass) {
        EditorLayoutClass.Compact, EditorLayoutClass.CompactShort -> "editorLayoutCompact"
        EditorLayoutClass.Medium, EditorLayoutClass.MediumTall -> "editorLayoutMedium"
        EditorLayoutClass.Short, EditorLayoutClass.Expanded -> "editorLayoutExpanded"
        EditorLayoutClass.Wide -> "editorLayoutWide"
    }
    // The legacy editor knows no short windows: those that use the inspector get its dual pane.
    val dualOrWide = layoutClass.usesInspector
    EditorTemplateSheetHost(
        templates = templates,
        editIcon = icons.templateEdit,
        deleteIcon = icons.templateDelete,
        useLargeDialog = usesFormInspectorPath(layoutClass),
        newTemplateInitialText = waterMark.text,
        onUse = onUseTemplate,
        onAdd = onAddTemplate,
        onUpdate = onUpdateTemplate,
        onDelete = onDeleteTemplate,
        onSheetVisibilityChange = onTemplateSheetVisibilityChange,
        openRequest = openTemplateSheetRequest,
    ) { showTemplateSheet ->
    EditorFontSheetHost(
        state = fontPanelState,
        onEvent = onFontPanelEvent,
        useLargeDialog = usesLargeScreenDialog(layoutClass),
        sampleFamilies = fontPanelState.sampleFamilies,
        onVisibilityChange = { visible ->
            if (visible) onFontPanelEvent(FontPanelEvent.Open)
        },
        openRequest = openFontSheetRequest,
    ) { showFontSheet ->
        if (showPreviewTextEditor) {
            WatermarkTextEditSheet(
                initialText = waterMark.text,
                templateIcon = icons.templateList,
                enabled = true,
                onConfirm = { onConfigChange(WatermarkConfigChange.Text(it)); showPreviewTextEditor = false },
                onDismiss = { showPreviewTextEditor = false },
                onGoTemplateList = { showPreviewTextEditor = false; showTemplateSheet() },
            )
        }
        val bottomOverlayHost = remember { EditorBottomOverlayHostState() }
        if (!dualOrWide) {
            overlayBackHandler(bottomOverlayHost.content != null) {
                bottomOverlayHost.dismiss()
            }
        }
        // C1 — compact overlay height + preview refit. Measurement flows one way only:
        // root height + bottom chrome height → overlay height → preview *child* height.
        // The preview keeps its full weighted slot (only the tagged node inside it shrinks), so
        // the filmstrip / bottom controls never move and cannot feed a new chrome height back in.
        val density = LocalDensity.current
        var rootHeightPx by remember { mutableIntStateOf(0) }
        var bottomChromeContentPx by remember { mutableIntStateOf(0) }
        // Filmstrip top → root bottom. The chrome sits inside [safeDrawingPadding], the overlay does not.
        val bottomChromePx = bottomChromeContentPx + WindowInsets.safeDrawing.getBottom(density)
        val overlayMaxPx = with(density) { EDITOR_BOTTOM_OVERLAY_MAX_DP.dp.roundToPx() }
        val motionPolicy = currentMotionPolicy()
        val overlaySlideMs = motionDurationMs(motionPolicy, EwmTheme.motion.optionPanelSlideMs)
        val overlayFadeMs = motionDurationMs(motionPolicy, EwmTheme.motion.optionPanelFadeMs)
        val overlayBody = bottomOverlayHost.content
        // The owner clears the host as it leaves composition; keep the last body so the exit
        // transition still has something to draw.
        val retainedOverlayBody = remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
        if (overlayBody != null) {
            retainedOverlayBody.value = overlayBody
        }
        // How much the preview gives up to the overlay. `.value` is read inside `layout`, so the
        // refit animation invalidates layout only — it never recomposes the editor.
        val previewRefitPx = animateIntAsState(
            targetValue = if (overlayBody == null) {
                0
            } else {
                (editorBottomOverlayHeightPx(rootHeightPx, bottomChromePx, overlayMaxPx) - bottomChromePx)
                    .coerceAtLeast(0)
            },
            animationSpec = tween(overlaySlideMs, easing = FastOutSlowInEasing),
            label = "editorPreviewRefit",
        )
        CompositionLocalProvider(
            LocalPreviewInteraction provides PreviewInteraction(
                selected?.uri?.value.orEmpty(),
                waterMark,
                onConfigChange,
                { showPreviewTextEditor = true },
                onClear = {
                    if (waterMark.markMode == WatermarkMode.Image) onClearWatermark()
                    else onConfigChange(WatermarkConfigChange.Text(""))
                },
            ),
            LocalEditorBottomOverlayHost provides bottomOverlayHost,
        ) {
        Surface(
            modifier = modifier
                .padding(top = titleBar.top)
                .fillMaxSize()
                .testTag("sharedComposeEditorScreen"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { rootHeightPx = it.height },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .testTag(layoutTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EditorTopBar(
                        backIcon = icons.back,
                        addMoreImagesIcon = icons.addMoreImages,
                        saveIcon = icons.save,
                        aboutIcon = icons.about,
                        backContentDescription = backCd,
                        addMoreImagesContentDescription = addMoreCd,
                        saveContentDescription = saveCd,
                        aboutContentDescription = aboutCd,
                        modifier = Modifier.fillMaxWidth(),
                        onBack = onBack,
                        onAddMoreImages = onAddMoreImages,
                        onShowSaveDialog = onShowSaveDialog,
                        onGoAboutScreen = onGoAboutScreen,
                    )

                    if (dualOrWide) {
                        // Supporting-pane A for Expanded and Wide: preview+filmstrip | form inspector.
                        // Wide no longer mounts a left session library (owner 2026-08-10).
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = true)
                                .fillMaxWidth()
                                .testTag(
                                    if (layoutClass == EditorLayoutClass.Wide) {
                                        "editorWidePaneRow"
                                    } else {
                                        "editorExpandedPaneRow"
                                    },
                                ),
                        ) {
                            // Primary pane: preview + filmstrip under canvas (F1).
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = true)
                                    .fillMaxHeight()
                                    .testTag("editorPrimaryPreviewPane"),
                            ) {
                                EditorPreviewFrame(
                                    hasImage = hasPreviewContent,
                                    emptyText = emptyPreview,
                                    lowResolutionHint = lowResolutionHint,
                                    modifier = Modifier
                                        .weight(1f, fill = true)
                                        .fillMaxWidth()
                                        .testTag("sharedComposeWatermarkPreview"),
                                ) { previewModifier ->
                                    preview(previewModifier)
                                }
                                EditorMainFilmstrip(
                                    imageList = imageList,
                                    selected = selected,
                                    progressiveSlots = progressiveSlots,
                                    hasProgressiveSlots = hasProgressiveSlots,
                                    thumbnail = thumbnail,
                                    onImageSelected = onImageSelected,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            // Supporting form inspector — top tabs + scroll body (no phone Center chrome).
                            EditorInspectorPanel(
                                waterMark = waterMark,
                                templateIcon = icons.templateList,
                                onValueChange = onConfigChange,
                                onGoTemplateList = showTemplateSheet,
                                colorOption = colorOption,
                                iconOption = iconOption,
                                initialTabIndex = initialInspectorTab,
                                currentFontName = fontPanelState.currentDisplayName,
                                supportedStyles = fontPanelState.supportedStyles.styles,
                                onOpenFontPanel = showFontSheet,
                                modifier = Modifier
                                    .width(EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP.dp)
                                    .widthIn(max = EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP.dp)
                                    .fillMaxHeight()
                                    .padding(EDITOR_SUPPORTING_PANE_PADDING_DP.dp)
                                    .testTag("editorExpandedControlsPane"),
                            )
                        }
                    } else {
                        // Compact / Medium: phone vertical stack (M1).
                        // C1: this slot keeps its weighted height; the refit shrinks the tagged
                        // preview node inside it so `preview.bottom <= overlay.top`.
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = true)
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val refit = previewRefitPx.value
                                        .coerceIn(0, constraints.maxHeight)
                                    val placeable = measurable.measure(
                                        constraints.copy(
                                            minHeight = (constraints.minHeight - refit).coerceAtLeast(0),
                                            maxHeight = (constraints.maxHeight - refit).coerceAtLeast(0),
                                        ),
                                    )
                                    layout(placeable.width, constraints.maxHeight) {
                                        placeable.placeRelative(0, 0)
                                    }
                                },
                        ) {
                            EditorPreviewFrame(
                                hasImage = hasPreviewContent,
                                emptyText = emptyPreview,
                                lowResolutionHint = lowResolutionHint,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("sharedComposeWatermarkPreview"),
                            ) { previewModifier ->
                                preview(previewModifier)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { bottomChromeContentPx = it.height },
                        ) {
                            EditorMainFilmstrip(
                                imageList = imageList,
                                selected = selected,
                                progressiveSlots = progressiveSlots,
                                hasProgressiveSlots = hasProgressiveSlots,
                                thumbnail = thumbnail,
                                onImageSelected = onImageSelected,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            EditorBottomControls(
                                waterMark = waterMark,
                                templateIcon = icons.templateList,
                                onValueChange = onConfigChange,
                                onGoTemplateList = showTemplateSheet,
                                colorOption = colorOption,
                                iconOption = iconOption,
                                optionItem = optionItem,
                                modifier = Modifier.fillMaxWidth(),
                                initialTabIndex = forcedBottomTab,
                                initialOptionIndex = forcedOptionIndex,
                                currentFontName = fontPanelState.currentDisplayName,
                                supportedStyles = fontPanelState.supportedStyles.styles,
                                onOpenFontPanel = showFontSheet,
                            )
                        }
                    }
                }
                if (!dualOrWide) {
                    AnimatedVisibility(
                        visible = overlayBody != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .layout { measurable, constraints ->
                                // C1: fixed height. Root height comes from these constraints rather
                                // than state, so the first frame is already the right size.
                                val inner = if (constraints.hasBoundedHeight) {
                                    val h = editorBottomOverlayHeightPx(
                                        rootHeightPx = constraints.maxHeight,
                                        bottomChromePx = bottomChromePx,
                                        maxOverlayPx = overlayMaxPx,
                                    )
                                    constraints.copy(minHeight = h, maxHeight = h)
                                } else {
                                    constraints
                                }
                                val p = measurable.measure(inner)
                                layout(p.width, p.height) { p.placeRelative(0, 0) }
                            }
                            // The retained body stays composed for the exit transition. Once the
                            // host has cleared it, it is a ghost on its way out: eat pointer input
                            // in the Initial pass so nothing in it can still be tapped or dragged.
                            .then(
                                if (overlayBody == null) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerEventPass.Initial)
                                                    .changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        enter = slideInVertically(
                            animationSpec = tween(overlaySlideMs, easing = FastOutSlowInEasing),
                            initialOffsetY = { it },
                        ) + fadeIn(animationSpec = tween(overlayFadeMs, easing = FastOutSlowInEasing)),
                        exit = slideOutVertically(
                            animationSpec = tween(overlaySlideMs, easing = FastOutSlowInEasing),
                            targetOffsetY = { it },
                        ) + fadeOut(animationSpec = tween(overlayFadeMs, easing = FastOutSlowInEasing)),
                        label = "editorBottomOverlay",
                    ) {
                        retainedOverlayBody.value?.invoke()
                    }
                }
            }
        }
    }
    }
    }
    } // EwmScreenTheme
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

/** Filmstrip under primary preview — F1 single ownership. */
@Composable
private fun EditorMainFilmstrip(
    imageList: List<ImageInfoUi>,
    selected: ImageInfoUi?,
    progressiveSlots: EditorProgressiveSlotPresentation?,
    hasProgressiveSlots: Boolean,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String, modifier: Modifier) -> Unit,
    onImageSelected: (ImageInfoUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Parent tag stays on this wrapper. The strip scaffold owns editorPhotoStrip /
    // progressiveImportFilmstrip — chaining both testTags on one Box overwrites one of them.
    if (progressiveSlots != null && hasProgressiveSlots) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            EditorProgressivePhotoStrip(
                presentation = progressiveSlots,
                thumbnail = thumbnail,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else if (imageList.isNotEmpty()) {
        Box(modifier.testTag("editorMainFilmstrip")) {
            EditorPhotoStrip(
                images = imageList,
                selectedImage = selected,
                modifier = Modifier.fillMaxWidth(),
                onImageSelected = onImageSelected,
                thumbnail = thumbnail,
            )
        }
    }
}

