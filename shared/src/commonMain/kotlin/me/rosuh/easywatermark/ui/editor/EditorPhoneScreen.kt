package me.rosuh.easywatermark.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.cd_add_more_images
import me.rosuh.easywatermark.shared.generated.resources.desktop_export
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_edit_watermark
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_edit
import me.rosuh.easywatermark.shared.generated.resources.dialog_title_template_title
import me.rosuh.easywatermark.shared.generated.resources.editor_mode_group
import me.rosuh.easywatermark.shared.generated.resources.ios_import_preparing
import me.rosuh.easywatermark.shared.generated.resources.preview_selection_done
import me.rosuh.easywatermark.shared.generated.resources.tips_cancel_dialog
import me.rosuh.easywatermark.shared.generated.resources.tips_low_resolution_source
import me.rosuh.easywatermark.shared.generated.resources.tips_no_image_selected
import me.rosuh.easywatermark.shared.generated.resources.water_mark_mode_image
import me.rosuh.easywatermark.shared.generated.resources.water_mark_mode_text
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LocalEditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.withPreviewTextDraft
import me.rosuh.easywatermark.ui.PreviewInteraction
import me.rosuh.easywatermark.ui.editor.tools.EditorDockLibraryPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorStageNotices
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.containers.ewmDockLibraryHeight
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeOut
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.overlays.ewmInertWhile
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import me.rosuh.easywatermark.ui.theme.motionDurationMs
import org.jetbrains.compose.resources.stringResource

/**
 * The phone editor shell (design system EditorPhone, Dock, ToolTabs, TopBar, Stage, Filmstrip;
 * ADR-0043): for windows in the phone stack (today's Compact and Medium layout classes). Top to
 * bottom: the top bar (Editor, or Typing), the stage, the filmstrip slot, the dock (fixed panel or
 * expanded list or input bar, over the tool tabs). Everything inside a tool's panel comes from
 * [tools] through the contract in `ui/editor/tools/EditorToolPanels.kt`.
 *
 * Window facts (compact and short = the floating panel and the filmstrip counter) come from
 * [layoutClass], the host's class of the window without the soft keyboard (a phone must not turn
 * into the floating dock because the keyboard opened); layout never asks the platform. Back and
 * Esc close the top dock layer through [overlayBackHandler] (Android system Back) and a key handler
 * (Esc); with nothing to close they fall through to the host (the exit confirm).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorPhoneScreen(
    imageList: List<ImageInfoUi>,
    waterMark: WaterMark,
    selectedImage: ImageInfoUi?,
    templates: List<Template>,
    fontPanelState: FontPanelUiState,
    dock: EditorDockController,
    events: EditorToolEvents,
    preview: @Composable (Modifier) -> Unit,
    thumbnail: @Composable (image: ImageInfoUi, contentDescription: String, modifier: Modifier) -> Unit,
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
    stickers: EditorStickerBinding = EditorStickerBinding.Empty,
    typingCommit: EditorTypingCommit = remember { EditorTypingCommit() },
    stageSelection: StageSelectionSink? = null,
    /** The host's export Sheet is open (UI refresh phase 6): the top bar's Export shows expanded (ADR-0046-D14). */
    exportOpen: Boolean = false,
    /** The filmstrip's right-click Remove (EditorDesktopMenus): offered on Pointer, for more than one photo, while no export is open. */
    filmstripRemove: EditorFilmstripRemove? = null,
    /**
     * A window title bar the shell runs under (macOS full-window content, Desktop narrow windows):
     * the top bar takes the band as the inspector's toolbar does, starting after
     * [EditorTitleBarInsets.toolbarStart]; everything else is below the top bar. [EditorTitleBarInsets.None]
     * changes nothing.
     */
    titleBar: EditorTitleBarInsets = EditorTitleBarInsets.None,
) {
    val progressiveSlots = LocalEditorProgressiveSlotPresentation.current
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val selected = selectedImage ?: imageList.firstOrNull()
    val hasProgressiveSlots = progressiveSlots?.state?.slots?.isNotEmpty() == true
    val hasPreviewContent = selected != null || hasProgressiveSlots
    // Pending / Failed import slots alone are not a photo: no list may grow over their import strip.
    val photoReady = selected != null
    val emptyText = stringResource(if (hasProgressiveSlots) Res.string.ios_import_preparing else Res.string.tips_no_image_selected)
    val lowResolutionHint = selected
        ?.takeIf { PreviewResolutionPolicy.isLowResolutionSource(it.width, it.height) }
        ?.let { stringResource(Res.string.tips_low_resolution_source, it.width, it.height) }

    // The Content panel's template chips need the list at rest: ask the host to load it while shown.
    val templatesWanted by rememberUpdatedState(onTemplatesWanted)
    DisposableEffect(Unit) {
        templatesWanted(true)
        onDispose { templatesWanted(false) }
    }
    LaunchedEffect(hasPreviewContent) {
        if (!hasPreviewContent) dock.dispatch(EditorDockEvent.PhotoLost)
    }
    overlayBackHandler(dock.canGoBack) { dock.goBack() }

    val stageNotices = remember { StageNoticeState() }
    val keyboard = LocalSoftwareKeyboardController.current
    // ADR-0043-D7: the photo follows the draft while the watermark text is typed (EditorTypingCommit).
    typingCommit.Track(waterMark)
    val typingWatermark = dock.state.typing?.takeIf { it.kind == EditorTypingKind.EditWatermark }
    val previewTextDraft = typingCommit.previewDraft(dock, waterMark)
    fun commitTyping() {
        if (typingCommit.commit(dock, waterMark, events)) keyboard?.hide()
    }
    fun cancelTyping() {
        typingCommit.cancel(dock)
        keyboard?.hide()
    }

    val interaction = PreviewInteraction(
        identity = selected?.uri?.value.orEmpty(),
        // Gestures while typing start from what the photo shows (the draft); they never write text.
        config = waterMark.withPreviewTextDraft(previewTextDraft),
        onConfig = events.onConfigChange,
        // No watermark edits in any typing state (a drag from the draft's bounds would outlive
        // Cancel; the remove target would clear the real watermark while a template is typed).
        // Photo pan and zoom stay.
        watermarkGestures = dock.state.typing == null,
        // ADR-0040-A5 with 0043-D7 (lead's ruling): the second tap on a selected text watermark types.
        onEditText = { dock.enterTyping(EditorTypingKind.EditWatermark, waterMark.text) },
        onClear = {
            when {
                waterMark.markMode == WatermarkMode.Image -> events.onClearWatermark()
                // Nothing is written before Done: removing while typing empties the draft.
                typingWatermark != null -> dock.editDraft("")
                else -> events.onConfigChange(WatermarkConfigChange.Text(""))
            }
        },
    )

    CompositionLocalProvider(
        LocalPreviewInteraction provides interaction,
        LocalEditorPreviewTextDraft provides previewTextDraft,
    ) {
        // What an ancestor already padded for (Android's product root pads for the keyboard).
        var consumedInsets by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
        Box(modifier.fillMaxSize().onConsumedWindowInsetsChanged { consumedInsets = it }.testTag("sharedComposeEditorScreen")) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .background(EwmTheme.colors.stage)
                    .onKeyEvent { event ->
                        // Bubbling, after the focused child: a field's own Esc (search clear) goes first.
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && dock.canGoBack) {
                            dock.goBack()
                            true
                        } else {
                            false
                        }
                    }
                    .then(if (stageSelection != null) Modifier.stageNudgeKeys(stageSelection, pointer) else Modifier)
                    .testTag(EditorTestTags.Shell),
            ) {
                // Guide 04 "紧凑、矮" (under 600 wide and under 560 high, phone split screen): the panel
                // floats and the filmstrip folds into the top bar, as the window's layout spec says.
                val layoutSpec = EditorLayoutSpec.of(layoutClass, maxWidth.value)
                val compactShort = layoutSpec.dock == EditorDockPlacement.Floating
                val windowHeight = maxHeight
                val view = dock.viewState(compactShort, waterMark.markMode, photoReady)
                SideEffect { dock.syncFacts(compactShort, waterMark.markMode, photoReady) }

                val density = LocalDensity.current
                val navBottom = with(density) { WindowInsets.navigationBars.exclude(consumedInsets).getBottom(this).toDp() }
                val imeBottom = with(density) { WindowInsets.ime.getBottom(this).toDp() }
                // The keyboard-area template list stands where the keyboard was (Dock): the keyboard's
                // height when the list was opened, less what of the keyboard is still on screen, so
                // list and keyboard together never take more than the keyboard alone while it slides
                // away. Without a soft keyboard (Desktop) it takes the expanded list's height (guide 07
                // is silent).
                var keyboardAtToggle by remember { mutableStateOf<Dp?>(null) }
                val keyboardHeight = ((keyboardAtToggle ?: ewmDockLibraryHeight(windowHeight)) - imeBottom).coerceAtLeast(0.dp)
                // The preview keeps its size (and the host its preview bucket) while typing or while a
                // soft keyboard is up: see EditorPhoneStage's hold.
                val holdStage = view.typing != null || imeBottom > 0.dp

                val context = EditorToolPanelContext(
                    waterMark = waterMark,
                    templates = templates,
                    fontPanel = fontPanelState,
                    density = LocalEwmDensity.current,
                    windowHeight = windowHeight,
                    gapSlidersEnabled = true,
                    dock = dock,
                    events = events,
                    stageNotices = stageNotices,
                    stickers = stickers,
                    memory = dock.memory,
                )

                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(top = titleBar.toolbarTop),
                    ) {
                        // Guide 05 输入文字: the bar's content fades in over dur-quick, the one it replaces
                        // gives way at once; a recomposition does not replay it.
                        val barIn = ewmFadeIn()
                        AnimatedContent(
                            targetState = view.typing,
                            contentKey = { it != null },
                            transitionSpec = { (barIn togetherWith fadeOut(snap())) using null },
                            label = "EditorPhoneTopBar",
                        ) { typing ->
                            if (typing != null) {
                                TypingTopBar(typing, onCancel = ::cancelTyping, onDone = ::commitTyping, startInset = titleBar.toolbarStart)
                            } else {
                                EditorTopBar(
                                    counter = if (layoutSpec.filmstrip == EditorFilmstripPlacement.TopBarCounter) {
                                        { showCount ->
                                            EditorPhoneFilmstripCounter(imageList, selected, progressiveSlots, onImageSelected, showCount)
                                        }
                                    } else {
                                        null
                                    },
                                    onBack = onBack,
                                    onAddMoreImages = onAddMoreImages,
                                    onShowSaveDialog = onShowSaveDialog,
                                    exportOpen = exportOpen,
                                    onGoAboutScreen = onGoAboutScreen,
                                    startInset = titleBar.toolbarStart,
                                )
                            }
                        }
                    }
                    EditorPhoneStage(
                        hasImage = hasPreviewContent,
                        emptyText = emptyText,
                        lowResolutionHint = lowResolutionHint,
                        notice = stageNotices.text,
                        onDismissNotice = stageNotices::clear,
                        short = compactShort,
                        onPress = if (view.drawsFloating && view.floatOpen) ({ dock.dispatch(EditorDockEvent.StageTapped) }) else null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        hold = holdStage,
                        holdShrinksOnly = view.typing != null,
                        selection = stageSelection,
                        preview = preview,
                    )
                    if (layoutSpec.filmstrip == EditorFilmstripPlacement.UnderStage) {
                        // Expanded and typing give the filmstrip's height to the photo (guide 05: out
                        // over dur-fast, back over dur-quick once the dock has settled: "工具坞收起 …
                        // 之后胶片条淡入"). Reduced and Off: the dock's height jumps, so nothing waits.
                        val motionPolicy = currentMotionPolicy()
                        val motion = EwmTheme.motion
                        val dockTravels = motionAllowsTravel(motionPolicy) && !view.drawsFloating
                        val filmstripInSpec = tween<Float>(
                            durationMillis = motionDurationMs(motionPolicy, motion.durQuick),
                            delayMillis = if (dockTravels) motion.durSheet else 0,
                            easing = motion.easeStandard,
                        )
                        AnimatedVisibility(view.filmstripVisible, enter = fadeIn(filmstripInSpec), exit = ewmFadeOut()) {
                            // The fade's own alpha, on the same transition and spec: 0 through the wait
                            // for the dock and while the strip leaves. Not drawn means not there for
                            // input either: it keeps its room but takes no pointer, key or focus.
                            val shown by transition.animateFloat(
                                transitionSpec = { if (targetState == EnterExitState.Visible) filmstripInSpec else snap() },
                                label = "EditorPhoneFilmstripShown",
                            ) { if (it == EnterExitState.Visible) 1f else 0f }
                            val inert by remember { derivedStateOf { shown == 0f } }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(editorFilmstripHeight())
                                    .ewmInertWhile(inert)
                                    .then(if (inert) Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier),
                            ) {
                                EditorPhoneFilmstrip(
                                    imageList,
                                    selected,
                                    progressiveSlots,
                                    thumbnail,
                                    onImageSelected,
                                    // A selected Single watermark takes the arrows on Pointer (ADR-0040-A3).
                                    keysEnabled = { !(pointer && stageSelection?.single == true) },
                                    remove = filmstripRemove?.takeIf { pointer && !exportOpen && imageList.size > 1 },
                                )
                            }
                        }
                    }
                    PhoneDock(
                        view = view,
                        dock = dock,
                        context = context,
                        tools = tools,
                        windowHeight = windowHeight,
                        // Typing: the bar rides the keyboard; with the list open the list stands in the
                        // keyboard's place. Inset padding, not raw values: a host that already pads for the
                        // keyboard (Android's product root `imePadding`) has consumed it.
                        bottomInsets = when (val mode = view.mode) {
                            is EditorDockMode.Typing -> if (mode.templatesOpen) {
                                Modifier.windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))
                            } else {
                                Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                            }
                            else -> Modifier
                        },
                        safeBottom = navBottom,
                        keyboardHeight = keyboardHeight,
                        onToggleTemplates = { open ->
                            if (open) {
                                // The keyboard's height now, not the tallest seen since the editor opened.
                                if (imeBottom > 0.dp) keyboardAtToggle = imeBottom
                                keyboard?.hide()
                            }
                            dock.dispatch(EditorDockEvent.ToggleTypingTemplates)
                        },
                    )
                }
            }
        }
    }
}

/** The stage band's one notice (`EditorStageNotices`), held by each shell. */
internal class StageNoticeState : EditorStageNotices {
    var text: String? by mutableStateOf(null)
        private set

    override fun show(text: String) {
        this.text = text
    }

    override fun clear() {
        text = null
    }
}

@Composable
private fun EditorTopBar(
    counter: (@Composable (showCount: Boolean) -> Unit)?,
    onBack: () -> Unit,
    onAddMoreImages: () -> Unit,
    onShowSaveDialog: () -> Unit,
    onGoAboutScreen: (() -> Unit)?,
    exportOpen: Boolean,
    startInset: Dp,
) {
    val addLabel = stringResource(Res.string.cd_add_more_images)
    val aboutLabel = stringResource(Res.string.about_title_about)
    val exportText = stringResource(Res.string.desktop_export)
    EwmTopBar(
        variant = EwmTopBarVariant.Editor,
        startInset = startInset,
        navigation = { EwmTopBarDefaults.BackButton(onBack) },
        counter = counter,
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                EwmTopBarDefaults.AddPhotosIconButton(addLabel, onAddMoreImages, Modifier.testTag("sharedComposeAddMoreButton"))
                // Lead's ruling: the phone editor keeps About on Android and iOS (ADR-0046-D4 not
                // implemented). Desktop passes null (About is in its application menu).
                if (onGoAboutScreen != null) {
                    EwmIconButton(EwmIcons.About, aboutLabel, onGoAboutScreen, Modifier.testTag(EditorTestTags.AboutButton))
                }
            }
        },
        primaryAction = { iconOnly ->
            // The icon-only form exists only beside the counter and stays unplaced otherwise: tag the forms apart.
            EwmTopBarDefaults.ExportButton(
                exportText,
                onShowSaveDialog,
                iconOnly,
                Modifier.testTag(if (iconOnly) "sharedComposeSaveButtonIconOnly" else "sharedComposeSaveButton"),
                expanded = exportOpen,
            )
        },
    )
}

/** The typing state's title: "Edit watermark", or "Edit template" for a template being edited or added. */
@Composable
internal fun typingTitle(session: EditorTypingSession): String = stringResource(
    if (session.kind == EditorTypingKind.EditWatermark) Res.string.dialog_title_edit_watermark else Res.string.dialog_title_template_edit,
)

@Composable
private fun TypingTopBar(session: EditorTypingSession, onCancel: () -> Unit, onDone: () -> Unit, startInset: Dp) {
    val title = typingTitle(session)
    EwmTopBar(
        variant = EwmTopBarVariant.Typing,
        title = title,
        startInset = startInset,
        navigation = {
            EwmTopBarDefaults.CancelButton(stringResource(Res.string.tips_cancel_dialog), onCancel, Modifier.testTag(EditorTestTags.TypingCancel))
        },
        primaryAction = {
            EwmTopBarDefaults.DoneButton(
                stringResource(Res.string.preview_selection_done),
                onDone,
                Modifier.testTag(EditorTestTags.TypingDone),
                enabled = session.canCommit,
            )
        },
    )
}

/** An expanded list's header and body, bound to one opening's state (the dock's expanded state, or an inspector page). */
internal class LibraryBinding(
    val list: EditorDockList,
    val title: String,
    val closeLabel: String,
    val pinsFoot: Boolean,
    val actions: @Composable RowScope.() -> Unit,
    val header: (@Composable RowScope.() -> Unit)?,
    val body: @Composable ColumnScope.() -> Unit,
    /** The panel's foot ([EditorDockLibraryPanel.foot]), or null. */
    val foot: (@Composable ColumnScope.() -> Unit)? = null,
)

@Suppress("UNCHECKED_CAST")
@Composable
internal fun bindLibrary(list: EditorDockList, panel: EditorDockLibraryPanel<*>, context: EditorToolPanelContext): LibraryBinding =
    bindTypedLibrary(list, panel as EditorDockLibraryPanel<Any?>, context)

@Composable
private fun <S> bindTypedLibrary(list: EditorDockList, panel: EditorDockLibraryPanel<S>, context: EditorToolPanelContext): LibraryBinding {
    val state = panel.rememberState(context)
    return LibraryBinding(
        list = list,
        title = panel.title(context, state),
        closeLabel = panel.closeLabel(context, state),
        pinsFoot = panel.pinsFoot(context, state),
        actions = { with(panel) { HeaderActions(context, state) } },
        header = panel.header(context, state),
        body = { with(panel) { Body(context, state) } },
        foot = panel.foot(context, state),
    )
}

@Composable
private fun PhoneDock(
    view: EditorDockState,
    dock: EditorDockController,
    context: EditorToolPanelContext,
    tools: EditorPhoneToolSet,
    windowHeight: Dp,
    bottomInsets: Modifier,
    safeBottom: Dp,
    keyboardHeight: Dp,
    onToggleTemplates: (open: Boolean) -> Unit,
) {
    val markMode = view.markMode
    val tabs = view.visibleTools.map { tool ->
        EwmToolTab(tool, stringResource(EditorToolCatalog.label(tool)), EditorToolCatalog.icon(tool, markMode))
    }
    // A fresh list state per opening: rememberState runs inside this key.
    val library = view.expandedList?.let { list -> key(list) { bindLibrary(list, tools.library(list), context) } }
    val typingMode = view.mode as? EditorDockMode.Typing
    // The trigger that opened a list (template button, font row, "All") leaves with the panel: with a
    // keyboard in use, focus goes to the list itself so Esc still reaches the shell and Tab walks into
    // the list (Desktop narrow windows). Not to the close button: its tooltip would take the first Esc.
    // Touch input moves no focus.
    val libraryFocus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(view.expandedList) {
        if (view.expandedList != null && inputMode.inputMode == InputMode.Keyboard) {
            withFrameNanos { }
            runCatching { libraryFocus.requestFocus() }
        }
    }
    EwmDock(
        tabs = tabs,
        selected = view.selectedTab,
        onSelect = dock::selectTool,
        panel = { tool ->
            Column(Modifier.fillMaxWidth().testTag(EditorTestTags.panel(tool))) {
                ToolRows(tool, markMode, context, tools)
            }
        },
        // The dock's surface reaches the screen edge under the typing bar too (keyboard hidden).
        modifier = Modifier.testTag(EditorTestTags.Dock).background(EwmTheme.colors.surface).then(bottomInsets),
        state = when (val mode = view.mode) {
            EditorDockMode.Rest -> EwmDockState.Rest
            is EditorDockMode.Expanded -> EwmDockState.Expanded
            is EditorDockMode.Typing -> EwmDockState.Typing(mode.templatesOpen)
        },
        float = view.drawsFloating,
        windowHeight = windowHeight,
        safeBottom = safeBottom,
        keyboardHeight = keyboardHeight,
        libraryTitle = library?.title.orEmpty(),
        libraryManage = library?.pinsFoot == true,
        libraryActions = { library?.actions?.invoke(this) },
        libraryClose = {
            if (library != null) {
                EwmDockDefaults.LibraryCloseButton(library.closeLabel, dock::collapse, Modifier.testTag(EditorTestTags.LibraryClose))
            }
        },
        library = {
            if (library != null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .focusRequester(libraryFocus)
                        .focusable()
                        .testTag(EditorTestTags.library(library.list)),
                ) {
                    val foot = library.foot
                    if (foot == null) {
                        library.body(this)
                    } else {
                        // The body scrolls in what is left; the foot never scrolls (EditorPhoneLists "底部").
                        Column(Modifier.weight(1f).fillMaxWidth()) { library.body(this) }
                        Column(Modifier.fillMaxWidth().padding(top = EwmTheme.space.space16)) { foot() }
                    }
                }
            }
        },
        templatesToggle = {
            val open = typingMode?.templatesOpen == true
            EwmDockDefaults.TemplatesToggle(
                stringResource(Res.string.dialog_title_template_title),
                open,
                { onToggleTemplates(!open) },
                Modifier.testTag(EditorTestTags.TypingTemplatesToggle),
            )
        },
        input = {
            typingMode?.let { Box(Modifier.testTag(EditorTestTags.TypingInput)) { tools.typing.Input(context, it.session) } }
        },
        templates = {
            typingMode?.let {
                Column(Modifier.fillMaxWidth().testTag(EditorTestTags.TypingTemplates)) {
                    with(tools.typing) { KeyboardTemplates(context, it.session) }
                }
            }
        },
        tabTestTag = { EditorTestTags.tool(it) },
        libraryHeader = library?.header,
    )
}

/**
 * A tool's dock-panel rows: Content is the shell's mode row plus the mode's body; the others are the
 * tool's own panel. The phone dock and the short window's tabbed inspector draw it.
 */
@Composable
internal fun ColumnScope.ToolRows(tool: EditorTool, markMode: WatermarkMode, context: EditorToolPanelContext, tools: EditorPhoneToolSet) {
    val panel: EditorToolPanel = when (tool) {
        EditorTool.Content -> {
            ContentModeRow(markMode, context)
            if (markMode == WatermarkMode.Image) tools.contentSticker else tools.contentText
        }
        EditorTool.Font -> tools.font
        EditorTool.Color -> tools.color
        EditorTool.Adjust -> tools.adjust
        EditorTool.Tile -> tools.tile
    }
    with(panel) { Rows(context) }
}

/**
 * Content's first row (ADR-0043-D5): Text / Sticker, labels only, writing the existing
 * `WatermarkConfigChange.MarkMode` as the inspector does. Owned by the shell because both Content
 * bodies (text: 4A, sticker: 4D) sit under it and the tab visibility follows it.
 */
@Composable
private fun ContentModeRow(markMode: WatermarkMode, context: EditorToolPanelContext) {
    EwmDockRow {
        ContentModeControl(markMode, context, Modifier.weight(1f), fill = true)
    }
}

/**
 * Content's way of working, Text / Sticker, writing the existing `WatermarkConfigChange.MarkMode`:
 * the dock panel's first row ([fill]) and the inspector group's title row end (`fill = false`).
 */
@Composable
internal fun ContentModeControl(
    markMode: WatermarkMode,
    context: EditorToolPanelContext,
    modifier: Modifier,
    fill: Boolean,
    onSwitch: (WatermarkMode) -> Unit = {},
) {
    val segments = listOf(
        EwmSegment(WatermarkMode.Text, stringResource(Res.string.water_mark_mode_text)),
        EwmSegment(WatermarkMode.Image, stringResource(Res.string.water_mark_mode_image)),
    )
    EwmSegmentedControl(
        items = segments,
        selected = markMode,
        onSelect = {
            if (it != markMode) {
                onSwitch(it)
                context.events.onConfigChange(WatermarkConfigChange.MarkMode(it))
            }
        },
        contentDescription = stringResource(Res.string.editor_mode_group),
        modifier = modifier.testTag(EditorTestTags.ContentModeRow),
        fill = fill,
        itemTestTag = { "${EditorTestTags.ContentModeRow}-${if (it == WatermarkMode.Image) "sticker" else "text"}" },
    )
}
