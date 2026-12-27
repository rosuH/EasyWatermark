package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.ui.EditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft
import me.rosuh.easywatermark.ui.LocalEditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.PreviewInteraction
import me.rosuh.easywatermark.ui.editor.tools.EditorToolEvents
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.withPreviewTextDraft

// Hosts call the editor again for every slider tick, typed letter and imported photo, usually with a
// new photo list and new callbacks. What is here keeps such a call from rebuilding the shell: the
// values become states that only the parts showing them read, the callbacks stay the same functions.

/**
 * The values a host gives an editor shell, one object for as long as the shell is composed. What a
 * shell itself reads has a state of its own and not a `derivedStateOf`: a derived state read in the
 * pass that changes its source recomposes its reader even when its value stays the same.
 */
@Stable
internal class EditorShellInputs(
    imageList: State<List<ImageInfoUi>>,
    selected: State<ImageInfoUi?>,
    progressiveSlots: State<EditorProgressiveSlotPresentation?>,
    waterMark: State<WaterMark>,
    templates: State<List<Template>>,
    fontPanel: State<FontPanelUiState>,
    stickers: State<EditorStickerBinding>,
    photoReady: State<Boolean>,
    hasProgressiveSlots: State<Boolean>,
    severalPhotos: State<Boolean>,
    lowResolutionSize: State<Pair<Int, Int>?>,
    markMode: State<WatermarkMode>,
    text: State<String>,
) {
    val imageList: List<ImageInfoUi> by imageList
    val selected: ImageInfoUi? by selected
    val progressiveSlots: EditorProgressiveSlotPresentation? by progressiveSlots

    /** Changes with every slider tick: only what shows all of it (the preview) reads it in composition. */
    val waterMark: WaterMark by waterMark
    val templates: List<Template> by templates
    val fontPanel: FontPanelUiState by fontPanel
    val stickers: EditorStickerBinding by stickers

    /** A photo is there. Pending / Failed import slots alone are not one: no list may grow over their import strip. */
    val photoReady: Boolean by photoReady
    val hasProgressiveSlots: Boolean by hasProgressiveSlots
    val severalPhotos: Boolean by severalPhotos

    /** The current photo's pixel size when it is too small for a sharp preview, else null. */
    val lowResolutionSize: Pair<Int, Int>? by lowResolutionSize
    val markMode: WatermarkMode by markMode
    val text: String by text
}

@Composable
internal fun rememberEditorShellInputs(
    imageList: List<ImageInfoUi>,
    selectedImage: ImageInfoUi?,
    waterMark: WaterMark,
    templates: List<Template>,
    fontPanel: FontPanelUiState,
    stickers: EditorStickerBinding,
): EditorShellInputs {
    val selected = selectedImage ?: imageList.firstOrNull()
    val progressiveSlots = rememberLatest(LocalEditorProgressiveSlotPresentation.current)
    val lowResolution = selected
        ?.takeIf { PreviewResolutionPolicy.isLowResolutionSource(it.width, it.height) }
        ?.let { it.width to it.height }
    val imageListState = rememberUpdatedState(imageList)
    val selectedState = rememberUpdatedState(selected)
    val progressiveSlotsState = rememberUpdatedState(progressiveSlots)
    val waterMarkState = rememberUpdatedState(waterMark)
    val templatesState = rememberUpdatedState(templates)
    val fontPanelState = rememberUpdatedState(fontPanel)
    val stickersState = rememberUpdatedState(rememberLatest(stickers))
    val photoReadyState = rememberUpdatedState(selected != null)
    val hasProgressiveSlotsState = rememberUpdatedState(progressiveSlots?.state?.slots?.isNotEmpty() == true)
    val severalPhotosState = rememberUpdatedState(imageList.size > 1)
    val lowResolutionState = rememberUpdatedState(lowResolution)
    val markModeState = rememberUpdatedState(waterMark.markMode)
    val textState = rememberUpdatedState(waterMark.text)
    return remember {
        EditorShellInputs(
            imageList = imageListState,
            selected = selectedState,
            progressiveSlots = progressiveSlotsState,
            waterMark = waterMarkState,
            templates = templatesState,
            fontPanel = fontPanelState,
            stickers = stickersState,
            photoReady = photoReadyState,
            hasProgressiveSlots = hasProgressiveSlotsState,
            severalPhotos = severalPhotosState,
            lowResolutionSize = lowResolutionState,
            markMode = markModeState,
            text = textState,
        )
    }
}

/** One function, whatever the host passes on later calls, that calls the latest [callback]. */
@Composable
internal fun rememberLatest(callback: () -> Unit): () -> Unit {
    val latest = rememberUpdatedState(callback)
    return remember { { latest.value() } }
}

/** [rememberLatest] for a callback with an argument. */
@Composable
internal fun <T> rememberLatest(callback: (T) -> Unit): (T) -> Unit {
    val latest = rememberUpdatedState(callback)
    return remember { { latest.value(it) } }
}

/** [rememberLatest] for the panels' writes. */
@Composable
internal fun rememberLatest(events: EditorToolEvents): EditorToolEvents {
    val latest = rememberUpdatedState(events)
    return remember {
        EditorToolEvents(
            onConfigChange = { latest.value.onConfigChange(it) },
            onUseTemplate = { latest.value.onUseTemplate(it) },
            onAddTemplate = { latest.value.onAddTemplate(it) },
            onUpdateTemplate = { latest.value.onUpdateTemplate(it) },
            onDeleteTemplate = { latest.value.onDeleteTemplate(it) },
            onFontPanelEvent = { latest.value.onFontPanelEvent(it) },
            onClearWatermark = { latest.value.onClearWatermark() },
        )
    }
}

/** [rememberLatest] for the sticker library: a new binding only when the stickers change. */
@Composable
private fun rememberLatest(binding: EditorStickerBinding): EditorStickerBinding {
    val latest = rememberUpdatedState(binding)
    return remember(binding.stickers, binding.handoff) {
        val steady = EditorStickerBinding(
            stickers = binding.stickers,
            onApplyBuiltIn = { sticker, bitmap -> latest.value.onApplyBuiltIn(sticker, bitmap) },
            onApplyUser = { latest.value.onApplyUser(it) },
            onImport = { latest.value.onImport() },
            onDelete = { latest.value.onDelete(it) },
            onReload = { latest.value.onReload() },
        )
        binding.handoff?.let(steady::withHandoff) ?: steady
    }
}

/** [rememberLatest] for the import slots: a new presentation only when a slot or the focus changes. */
@Composable
private fun rememberLatest(presentation: EditorProgressiveSlotPresentation?): EditorProgressiveSlotPresentation? {
    if (presentation == null) return null
    val latest = rememberUpdatedState(presentation)
    return remember(presentation.state, presentation.importInProgress, presentation.measuredCellPx) {
        presentation.copy(
            onSelectReady = { latest.value.onSelectReady(it) },
            onRetry = { latest.value.onRetry(it) },
            onRemove = { latest.value.onRemove(it) },
            onPrioritize = { latest.value.onPrioritize(it) },
            onCellPxMeasured = { latest.value.onCellPxMeasured(it) },
            nowMs = { latest.value.nowMs() },
        )
    }
}

/** [rememberLatest] for the filmstrip's Remove. */
@Composable
internal fun rememberLatest(remove: EditorFilmstripRemove?): EditorFilmstripRemove? {
    if (remove == null) return null
    val onRemove = rememberLatest(remove.onRemove)
    return remember(remove.shortcut) { EditorFilmstripRemove(onRemove, remove.shortcut) }
}

/**
 * The dock as the shell draws it ([EditorDockController.viewState]), committed with
 * [EditorDockController.syncFacts] after composition. A letter typed changes nothing here but
 * [EditorTypingSession.draft], so it does not recompose the caller and the draft in this state may be
 * an older one: read [EditorDockController.typing] for the text itself.
 */
@Composable
internal fun rememberDockView(dock: EditorDockController, inputs: EditorShellInputs, float: Boolean): EditorDockState {
    val view by remember(dock, inputs, float) {
        derivedStateOf(SameButDraft) { dock.viewState(float, inputs.markMode, inputs.photoReady) }
    }
    val drawn = view
    SideEffect { dock.syncFacts(float, drawn.markMode, drawn.photoReady) }
    return drawn
}

/** The typing session as [rememberDockView] gives it: the caller does not follow the letters typed. */
@Composable
internal fun EditorDockController.rememberTypingSession(): EditorTypingSession? {
    val session by remember(this) { derivedStateOf(SameSessionButDraft) { typing } }
    return session
}

private object SameButDraft : SnapshotMutationPolicy<EditorDockState> {
    override fun equivalent(a: EditorDockState, b: EditorDockState): Boolean = a.withoutDraft() == b.withoutDraft()

    private fun EditorDockState.withoutDraft(): EditorDockState {
        val typing = mode as? EditorDockMode.Typing ?: return this
        return copy(mode = typing.copy(session = typing.session.withoutDraft()))
    }
}

private object SameSessionButDraft : SnapshotMutationPolicy<EditorTypingSession?> {
    override fun equivalent(a: EditorTypingSession?, b: EditorTypingSession?): Boolean = a?.withoutDraft() == b?.withoutDraft()
}

/** Whether Done can commit still counts ([EditorTypingSession.canCommit]). */
private fun EditorTypingSession.withoutDraft(): EditorTypingSession = copy(draft = if (canCommit) "x" else "")

/**
 * The stage's preview slot and what its gestures need of the watermark. Beside the control that is
 * being changed, this is the one part of a shell that follows every slider tick and typed letter.
 * [textDraft] and [watermarkGestures] are read here, not by the shell.
 */
@Composable
internal fun EditorPreviewSlot(
    inputs: EditorShellInputs,
    events: EditorToolEvents,
    textDraft: () -> String?,
    watermarkGestures: () -> Boolean,
    onEditText: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier,
    preview: @Composable (Modifier) -> Unit,
) {
    val draft = textDraft()
    val interaction = PreviewInteraction(
        identity = inputs.selected?.uri?.value.orEmpty(),
        // Gestures while typing start from what the photo shows (the draft); they never write text.
        config = inputs.waterMark.withPreviewTextDraft(draft),
        onConfig = events.onConfigChange,
        watermarkGestures = watermarkGestures(),
        onEditText = onEditText,
        onClear = onClear,
    )
    CompositionLocalProvider(
        LocalPreviewInteraction provides interaction,
        LocalEditorPreviewTextDraft provides draft,
    ) {
        preview(modifier)
    }
}

/** [EditorDockController.canGoBack] without the rest of the dock's state: a typed letter does not recompose the caller. */
@Composable
internal fun EditorDockController.rememberCanGoBack(): Boolean {
    val canGoBack by remember(this) { derivedStateOf { canGoBack } }
    return canGoBack
}
