package me.rosuh.easywatermark.ui.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_open_in_gallery
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_cancel_export
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_config_format
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_config_quality
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_io
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_oom
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_permission
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_source
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cancelled
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_done
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_counts
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_failed
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_partial
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_success
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_list_title
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_retry_failed
import me.rosuh.easywatermark.shared.generated.resources.desktop_export
import me.rosuh.easywatermark.shared.generated.resources.editor_photo_position
import me.rosuh.easywatermark.shared.generated.resources.export_choose_folder
import me.rosuh.easywatermark.shared.generated.resources.export_destination_album
import me.rosuh.easywatermark.shared.generated.resources.export_destination_label
import me.rosuh.easywatermark.shared.generated.resources.export_destination_photos
import me.rosuh.easywatermark.shared.generated.resources.export_destination_share
import me.rosuh.easywatermark.shared.generated.resources.export_save_to_gallery
import me.rosuh.easywatermark.shared.generated.resources.export_share_cancelled
import me.rosuh.easywatermark.shared.generated.resources.export_failure_render
import me.rosuh.easywatermark.shared.generated.resources.export_needs_sticker
import me.rosuh.easywatermark.shared.generated.resources.export_view_in_folder
import me.rosuh.easywatermark.shared.generated.resources.ios_import_retry
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.ui.editor.EditorInspectorExportPage
import me.rosuh.easywatermark.ui.editor.rememberLatest
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.image.ProductAsyncImage
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorLabel
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorRow
import me.rosuh.easywatermark.ui.kit.content.EwmExportList
import me.rosuh.easywatermark.ui.kit.content.EwmExportListDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmExportListItem
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.kit.foundation.ewmKeepNumbersTogether
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheetCloseButton
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltip
import me.rosuh.easywatermark.ui.save.ExportFailureUserKind
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * The new editors' export, from the host (UI refresh phase 6): [open] is the host's "export is
 * showing" (today's `showSaveSheet`), [running] its export-in-progress flag (cheap: it changes twice
 * per export, so the editor around it does not recompose on every photo), [onDismiss] closes it
 * (ignored by the host while running), [onCancel] stops a running export (the inspector page's Esc),
 * and [panel] builds the content. [panel] is called only inside the export's own composables, so the
 * per-photo ticks it reads recompose the export alone.
 */
class EditorExportBinding(
    val open: Boolean,
    val running: Boolean,
    val onDismiss: () -> Unit,
    val onCancel: () -> Unit,
    val panel: @Composable () -> EditorExportPanel,
)

/** Test tags of the export (kept from the old sheet where tests, the testmap and the Maestro journeys in `e2e/flows/` name them). */
object EditorExportTags {
    /** The export's content: the Sheet's body, the inspector page's body. */
    const val Content = "sharedComposeExportSheet"

    /** The commit slot's button: 导出 before; after, 分享 (Android, iOS) or 在文件夹中查看 (Desktop). */
    const val Primary = "sharedComposeExportPrimary"
    const val Cancel = "sharedComposeExportCancel"
    const val RetryFailed = "sharedComposeExportRetryFailed"

    /** Android's 在相册中查看 beside 分享. */
    const val OpenGallery = "sharedComposeExportOpenGallery"

    /** Android's 分享 beside 导出 before the export: share without saving (ADR-0050). */
    const val ShareWithoutSaving = "sharedComposeExportShareWithoutSaving"

    /** After a share-without-saving run, 保存到相册 beside 分享 (ADR-0050). */
    const val SaveCopy = "sharedComposeExportSaveCopy"
    const val Destination = "sharedComposeExportDestination"
    const val ChooseFolder = "sharedComposeExportChooseDestination"

    /** The export list, named with the three counts ("Processed 1 · Succeeded 1 · Failed 0") once it ran. */
    const val Counts = "sharedComposeExportCounts"

    /** Unpainted probes the tests and the Maestro journeys read: the full count sentence and the outcome. */
    const val Status = "sharedComposeExportStatus"
    const val OutcomeDetail = "sharedComposeExportOutcomeDetail"

    /** Why the export cannot start: no sticker is chosen. */
    const val NeedsSticker = "sharedComposeExportNeedsSticker"
    const val Format = "sharedComposeExportFormat"
    const val Quality = "sharedComposeExportQuality"
    const val Close = "sharedComposeExportClose"

    fun format(format: ImageFormat): String = "$Format-${format.name}"
}

/**
 * Export on dock-layout windows (ExportPhone, ExportPhoneResult, Sheet): the one Sheet, locked while
 * the export runs (no drag, scrim, close or back: only 取消导出). Its body scrolls: options (format,
 * quality, destination), then the export list; the commit slot at the bottom holds 导出, then
 * 取消导出, then the next steps. Rendered by `EditorScreen` over the phone shell.
 */
@Composable
internal fun EditorExportSheet(binding: EditorExportBinding) {
    // The content is built only while open; the exit plays on the last one built.
    val live = if (binding.open) binding.panel() else null
    val held = remember { arrayOfNulls<EditorExportPanel>(1) }
    if (live != null) held[0] = live
    val panel = live ?: held[0] ?: return
    val handoff = remember { ExportFocusHandoff() }
    val locked = panel.running || (binding.open && binding.running)
    val dismiss = rememberLatest(binding.onDismiss)
    EwmSheet(
        visible = binding.open,
        onDismissRequest = dismiss,
        title = stringResource(Res.string.desktop_export),
        locked = locked,
        closeButton = { EwmSheetCloseButton(dismiss, Modifier.testTag(EditorExportTags.Close), enabled = !locked) },
        actions = { ExportActions(panel, handoff) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag(EditorExportTags.Content),
            // More than the summary has to its own rows, so the settings and the list read as two groups.
            verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
        ) {
            ExportOptions(panel, page = false)
            EditorExportResults(panel, handoff)
        }
    }
}

/**
 * Export on inspector windows (ExportDesktop, ExportDesktopStates): the same content as
 * an inspector page that takes the inspector over, no sheet. The shell's toggle (toolbar 导出) asks
 * the host through [onOpen] (its open path) and [EditorExportBinding.onDismiss].
 */
@Composable
internal fun editorInspectorExportPage(binding: EditorExportBinding, onOpen: () -> Unit): EditorInspectorExportPage {
    val title = stringResource(Res.string.desktop_export)
    val latest by rememberUpdatedState(binding)
    val open by rememberUpdatedState(onOpen)
    val handoff = remember { ExportFocusHandoff() }
    // One page while its facts stay: a host's new binding alone recomposes the page's content, not the shell around it.
    return remember(title, binding.running, binding.open) {
        EditorInspectorExportPage(
            title = title,
            running = binding.running,
            onCancelExport = { latest.onCancel() },
            footer = { EditorExportPageFooter(latest, handoff) },
            open = binding.open,
            onOpenChange = { if (it) open() else latest.onDismiss() },
        ) {
            EditorExportPageBody(latest, handoff)
        }
    }
}

/**
 * Keyboard focus across the export's moments (Desktop): 导出, 取消导出 and 重试失败
 * leave the composition as soon as they have done their work, and focus that had been on one of
 * them is gone with it, so the page's Esc (cancel) and Tab stop reaching it. A button of those that
 * runs while it has focus arms the hand-off; the commit slot's first button of the next moment
 * (取消导出 after 导出) then takes focus.
 */
@Stable
private class ExportFocusHandoff {
    val next = FocusRequester()
    var armed = false
}

/** [onClick] of a button that ends its moment, armed when it runs with focus, and the modifier that tracks that focus. */
@Composable
private fun ExportFocusHandoff.ending(onClick: () -> Unit): Pair<Modifier, () -> Unit> {
    val focused = remember { BooleanArray(1) }
    val latest by rememberUpdatedState(onClick)
    return Modifier.onFocusChanged { focused[0] = it.isFocused } to {
        if (focused[0]) armed = true
        latest()
    }
}

@Composable
private fun EditorExportPageBody(binding: EditorExportBinding, handoff: ExportFocusHandoff) {
    val panel = binding.panel()
    val gutter = LocalEwmDensity.current.gutter
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = gutter)
            .testTag(EditorExportTags.Content),
    ) {
        ExportOptions(panel, page = true)
        // ExportDesktop: a `line` between the options and the list, `space-12` on either side.
        Spacer(Modifier.height(EwmTheme.space.space12))
        Box(Modifier.fillMaxWidth().height(1.dp).ewmHairline(EwmEdge.Top, EwmTheme.colors.line))
        Spacer(Modifier.height(EwmTheme.space.space12))
        EditorExportResults(panel, handoff)
    }
}

@Composable
private fun ColumnScope.EditorExportPageFooter(binding: EditorExportBinding, handoff: ExportFocusHandoff) {
    val panel = binding.panel()
    ExportActions(panel, handoff)
}

/** [EditorExportOptions] on [panel], which is a new one for every exported photo: only what the options show passes on. */
@Composable
private fun ExportOptions(panel: EditorExportPanel, page: Boolean) {
    val destination = when (val to = panel.destination) {
        is EditorExportDestination.Folder -> {
            val choose = rememberLatest(to.onChoose)
            remember(to.path) { EditorExportDestination.Folder(to.path, choose) }
        }
        else -> to
    }
    EditorExportOptions(
        running = panel.running,
        format = panel.format,
        quality = panel.quality,
        destination = destination,
        shareOnly = panel.showsShareOnly,
        onFormatChange = rememberLatest(panel.onFormatChange),
        onQualityChange = rememberLatest(panel.onQualityChange),
        page = page,
    )
}

/** Format, quality and destination (ExportPhone "面板", ExportDesktop "选项"); disabled while the export runs. */
@Composable
private fun EditorExportOptions(
    running: Boolean,
    format: ImageFormat,
    quality: Int,
    destination: EditorExportDestination,
    shareOnly: Boolean,
    onFormatChange: (ImageFormat) -> Unit,
    onQualityChange: (Int) -> Unit,
    page: Boolean,
) {
    val formatLabel = stringResource(Res.string.dialog_save_config_format)
    val qualityLabel = stringResource(Res.string.dialog_save_config_quality)
    // The last format this control asked for while the store has not answered yet, else null. A
    // choice is compared with it, not with the stored value: JPEG → PNG → JPEG before the store has
    // answered PNG must still write the final JPEG. Plain array: read and written in the callback.
    val requestedFormat = remember { arrayOfNulls<ImageFormat>(1) }
    if (requestedFormat[0] == format) requestedFormat[0] = null
    val formatControl: @Composable (Modifier) -> Unit = { modifier ->
        EwmSegmentedControl(
            items = listOf(EwmSegment(ImageFormat.JPEG, "JPEG"), EwmSegment(ImageFormat.PNG, "PNG")),
            selected = format,
            onSelect = { choice ->
                if (choice != (requestedFormat[0] ?: format)) {
                    requestedFormat[0] = choice
                    onFormatChange(choice)
                }
            },
            contentDescription = formatLabel,
            modifier = modifier,
            enabled = !running,
            itemTestTag = EditorExportTags::format,
        )
    }
    val qualityControl: @Composable (Modifier) -> Unit = { modifier ->
        QualitySlider(
            quality,
            onQualityChange,
            enabled = !running && format == ImageFormat.JPEG,
            label = qualityLabel,
            labelWidth = if (page) EwmTheme.size.inspectorLabel else null,
            modifier = modifier,
        )
    }
    if (page) {
        Column {
            EwmInspectorRow {
                EwmInspectorLabel(formatLabel)
                formatControl(Modifier.weight(1f))
            }
            EwmInspectorRow { qualityControl(Modifier.weight(1f)) }
            Destination(destination, shareOnly, running, page = true)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
            formatControl(Modifier.fillMaxWidth())
            qualityControl(Modifier.fillMaxWidth())
            Destination(destination, shareOnly, running, page = false)
        }
    }
}

/**
 * Quality 20–100 in steps of 20, disabled for PNG (the value stays). The slider reports every frame;
 * like the old slider, each step it lands on is written once. Steps are compared with the last one
 * this control asked for, not the stored value: a drag 80 → 60 → 80 that ends before the store has
 * answered must still write the final 80. Drags snap to the default quality
 * (`UserConfigRepository.DEFAULT_COMPRESS_LEVEL`, 80) and to where they started.
 */
@Composable
private fun QualitySlider(
    quality: Int,
    write: (Int) -> Unit,
    enabled: Boolean,
    label: String,
    labelWidth: androidx.compose.ui.unit.Dp?,
    modifier: Modifier,
) {
    var shown by remember { mutableFloatStateOf(quality.toFloat()) }
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    // The last step written; none yet. Read and written only in the callback (no state).
    val requested = remember { intArrayOf(Int.MIN_VALUE) }
    val value = if (dragging.isNaN()) quality.toFloat().coerceIn(QualityRange) else shown
    EwmSlider(
        label = label,
        value = value,
        onValueChange = { raw ->
            val stepped = (raw / QualityStep).roundToInt() * QualityStep.toInt()
            val next = stepped.coerceIn(QualityRange.start.toInt(), QualityRange.endInclusive.toInt())
            shown = next.toFloat()
            dragging = shown
            if (next != requested[0]) {
                requested[0] = next
                write(next)
            }
        },
        onValueChangeFinished = { dragging = Float.NaN },
        modifier = modifier.testTag(EditorExportTags.Quality),
        valueRange = QualityRange,
        step = QualityStep,
        snapPoints = QualitySnapPoints,
        enabled = enabled,
        labelWidth = labelWidth,
    )
}

private val QualityRange = 20f..100f
private const val QualityStep = 20f
private val QualitySnapPoints = listOf(UserConfigRepository.DEFAULT_COMPRESS_LEVEL.toFloat())

/**
 * The destination: a sentence with the album glyph on Android and iOS ("目标：相册" / "目标：照片");
 * on Desktop the row 目标 · the folder ([FolderPath]) · 选择文件夹 (ExportDesktop "选项").
 */
@Composable
private fun Destination(destination: EditorExportDestination, shareOnly: Boolean, running: Boolean, page: Boolean) {
    when (destination) {
        is EditorExportDestination.Folder -> {
            val label = stringResource(Res.string.export_destination_label)
            val pointer = LocalEwmDensity.current == EwmDensity.Pointer
            EwmInspectorRow(
                Modifier.testTag(EditorExportTags.Destination).semantics(mergeDescendants = false) {
                    contentDescription = "$label: ${destination.path}"
                },
            ) {
                // The label column (`inspector-label` 64) is too narrow for one English word here: it
                // keeps its line and takes the few pixels more rather than break "Destination" mid-word.
                EwmText(
                    label,
                    Modifier.widthIn(min = EwmTheme.size.inspectorLabel),
                    style = EwmTheme.type.labelSm,
                    color = EwmTheme.colors.ink2,
                    maxLines = 1,
                    softWrap = false,
                )
                FolderPath(
                    destination.path,
                    Modifier.weight(1f),
                    style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body,
                    tooltip = pointer,
                )
                EwmButton(
                    stringResource(Res.string.export_choose_folder),
                    destination.onChoose,
                    Modifier.testTag(EditorExportTags.ChooseFolder),
                    size = EwmButtonSize.Sm,
                    icon = EwmIcons.Folder,
                    enabled = !running,
                )
            }
        }
        else -> {
            val text = stringResource(
                when {
                    shareOnly -> Res.string.export_destination_share
                    destination == EditorExportDestination.Photos -> Res.string.export_destination_photos
                    else -> Res.string.export_destination_album
                },
            )
            val icon = if (shareOnly) EwmIcons.ShareAndroid else EwmIcons.Album
            val hint: @Composable () -> Unit = {
                EwmHint(text, Modifier.testTag(EditorExportTags.Destination), icon = icon)
            }
            if (page) EwmInspectorRow { hint() } else hint()
        }
    }
}

/**
 * The folder on one line, shortened in the middle ([editorShortenPath]) so its last segment, where the
 * files go, stays readable. When it is cut, screen readers still get all of it, and with [tooltip]
 * (Pointer) so does hovering it.
 */
@Composable
private fun FolderPath(path: String, modifier: Modifier, style: TextStyle, tooltip: Boolean) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown = remember(path, room, style, measurer) {
            editorShortenPath(path) { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room }
        }
        val cut = shown != path
        EwmTooltip(path, enabled = tooltip && cut, touchLongPress = false) {
            EwmText(
                shown,
                if (cut) Modifier.semantics { contentDescription = path } else Modifier,
                style = style,
                color = EwmTheme.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/**
 * The export list with its summary, retry and progress, plus the probes tests read (ExportList). Before
 * an export that has no sticker to draw, the reason stands above it.
 */
@Composable
private fun EditorExportResults(panel: EditorExportPanel, handoff: ExportFocusHandoff) {
    val stage = panel.stage
    val r = panel.recovery
    val total = r.totalCount.coerceAtLeast(panel.items.size).coerceAtLeast(1)
    val processed = r.processedCount.coerceAtLeast(r.successCount + r.failureCount)
    val heading = when (stage) {
        EditorExportStage.Ready -> stringResource(Res.string.dialog_save_export_list_title, panel.items.size.toString())
        EditorExportStage.Running -> stringResource(Res.string.dialog_save_export_progress, processed, total)
        EditorExportStage.Done -> stringResource(Res.string.dialog_save_export_done_success, r.successCount, total)
        EditorExportStage.Partial -> stringResource(Res.string.dialog_save_export_done_partial, r.successCount, total, r.failureCount)
        EditorExportStage.AllFailed -> stringResource(Res.string.dialog_save_export_done_failed, total)
        EditorExportStage.Cancelled -> stringResource(
            if (panel.showsShareOnly) Res.string.export_share_cancelled else Res.string.dialog_save_export_cancelled,
            r.successCount,
            total,
        )
    }
    val status = when (stage) {
        EditorExportStage.Ready -> heading
        EditorExportStage.Running -> stringResource(Res.string.dialog_save_export_cd_progress, processed, total, r.successCount, r.failureCount)
        else -> stringResource(Res.string.dialog_save_export_cd_done, processed, r.successCount, r.failureCount, total)
    }
    val counts = if (stage == EditorExportStage.Ready) null else stringResource(Res.string.dialog_save_export_counts, processed, r.successCount, r.failureCount)
    // After a cancel nothing need have failed.
    val retryText = stringResource(if (stage == EditorExportStage.Cancelled) Res.string.ios_import_retry else Res.string.dialog_save_retry_failed)
    val progressCd = stringResource(Res.string.dialog_save_export_cd_progress, processed, total, r.successCount, r.failureCount)
    val (retryFocus, retry) = handoff.ending(panel.onRetryFailed)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
        if (stage == EditorExportStage.Ready && !panel.hasMark) {
            EwmHint(stringResource(Res.string.export_needs_sticker), Modifier.testTag(EditorExportTags.NeedsSticker), icon = EwmIcons.Note)
        }
        Box {
            EwmExportList(
                heading = ewmKeepNumbersTogether(heading),
                modifier = Modifier.testTag(EditorExportTags.Counts).then(
                    if (counts != null) Modifier.semantics { contentDescription = counts } else Modifier,
                ),
                status = editorExportBatchStatus(stage),
                retry = if (editorExportShowsRetry(stage)) {
                    {
                        EwmExportListDefaults.RetryButton(
                            retryText,
                            retry,
                            Modifier.testTag(EditorExportTags.RetryFailed).then(retryFocus),
                            enabled = panel.canStart,
                        )
                    }
                } else {
                    null
                },
                progress = if (stage == EditorExportStage.Running) {
                    { EwmExportListDefaults.Progress(processed, total, contentDescription = progressCd) }
                } else {
                    null
                },
            ) {
                panel.items.forEachIndexed { index, item ->
                    ExportRow(item, index, panel.items.size, panel.thumbnail)
                }
            }
            Probe(EditorExportTags.Status, status)
            if (stage == EditorExportStage.Cancelled || stage == EditorExportStage.AllFailed) {
                Probe(EditorExportTags.OutcomeDetail, heading)
            }
        }
    }
}

/** One photo's row, by what it shows: an exported photo changes its own row and the next one's. */
@Composable
private fun ExportRow(item: EditorExportItem, index: Int, count: Int, thumbnail: (@Composable (EditorExportItem) -> Unit)?) {
    EwmExportListItem(
        stem = item.stem ?: stringResource(Res.string.editor_photo_position, index + 1, count),
        extension = item.extension,
        widthPx = item.widthPx,
        heightPx = item.heightPx,
        state = item.state,
        failureText = item.failure?.let { failureText(it) },
        thumbnail = { ExportThumbnail(item, thumbnail) },
    )
}

/** An unpainted node the tests and the Maestro journeys read (the old sheet's 0 dp status nodes). */
@Composable
private fun Probe(tag: String, text: String) {
    Spacer(Modifier.size(0.dp).testTag(tag).semantics { contentDescription = text })
}

@Composable
private fun ExportThumbnail(item: EditorExportItem, custom: (@Composable (EditorExportItem) -> Unit)?) {
    if (custom != null) {
        custom(item)
    } else {
        // The product thumb by source path, decoded off the main thread; the box has the
        // photo's own aspect, so the whole photo shows. Each change of the row's state is an
        // export that read the photo again: a thumb that could not load then (an unreadable source
        // that Retry failed now exports) loads again instead of staying blank.
        ProductAsyncImage(
            thumb = ProductThumb(ref = item.ref, maxEdgePx = ProductThumb.UI_THUMB_MAX_EDGE),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            reloadKey = item.state,
        )
    }
}

/** One of the five reasons guide 11 allows (never the exception text). */
@Composable
private fun failureText(kind: ExportFailureUserKind): String = stringResource(
    when (kind) {
        ExportFailureUserKind.SourceDecode -> Res.string.dialog_save_error_source
        ExportFailureUserKind.OutOfMemory -> Res.string.dialog_save_error_oom
        ExportFailureUserKind.Io, ExportFailureUserKind.Persistence -> Res.string.dialog_save_error_io
        ExportFailureUserKind.Permission -> Res.string.dialog_save_error_permission
        ExportFailureUserKind.Render, ExportFailureUserKind.Encode, ExportFailureUserKind.Generic,
        ExportFailureUserKind.Cancelled -> Res.string.export_failure_render
    },
)

/** [EditorExportActions] on [panel], which is a new one for every exported photo: while the export runs its button stays. */
@Composable
private fun ExportActions(panel: EditorExportPanel, handoff: ExportFocusHandoff) {
    val stage = panel.stage
    val startEnabled = panel.canStart && panel.items.isNotEmpty()
    val shareWithoutSaving = panel.shareWithoutSaving
    EditorExportActions(
        stage = stage,
        startEnabled = startEnabled,
        onExport = rememberLatest(panel.onExport),
        shareEnabled = startEnabled && shareWithoutSaving?.enabled == true,
        onShareWithoutSaving = if (shareWithoutSaving == null) null else rememberLatest(shareWithoutSaving.onClick),
        onCancel = rememberLatest(panel.onCancel),
        result = panel.takeIf { stage != EditorExportStage.Ready && stage != EditorExportStage.Running },
        handoff = handoff,
    )
}

/**
 * The commit slot (Sheet `__actions`, the inspector page's foot): one lg button per moment — 导出
 * (primary) before, 取消导出 (secondary) while running, then the next steps as secondary buttons
 * (Android 分享 · 在相册中查看 side by side or stacked; iOS 分享; Desktop 在文件夹中查看), those that can
 * run: none when nothing was saved. On Android and iOS 导出 has 分享 beside it before the export, and a
 * share-without-saving result offers 分享 · 保存到相册 (ADR-0050).
 */
@Composable
private fun EditorExportActions(
    stage: EditorExportStage,
    startEnabled: Boolean,
    onExport: () -> Unit,
    shareEnabled: Boolean,
    /** Null where the host has no share without saving (Desktop). */
    onShareWithoutSaving: (() -> Unit)?,
    onCancel: () -> Unit,
    /** The panel once the export is over (its next steps), else null. */
    result: EditorExportPanel?,
    handoff: ExportFocusHandoff,
) {
    LaunchedEffect(stage) {
        if (handoff.armed) {
            handoff.armed = false
            // False (or a throw on older runtimes) when this moment has no button to take it.
            runCatching { handoff.next.requestFocus() }
        }
    }
    val first = Modifier.focusRequester(handoff.next)
    when (stage) {
        EditorExportStage.Ready -> {
            val (focus, export) = handoff.ending(onExport)
            val exportText = stringResource(Res.string.desktop_export)
            val exportButton: @Composable (Modifier) -> Unit = { m ->
                EwmButton(
                    exportText,
                    export,
                    m.testTag(EditorExportTags.Primary).then(first).then(focus),
                    variant = EwmButtonVariant.Primary,
                    size = EwmButtonSize.Lg,
                    fill = true,
                    icon = EwmIcons.Export,
                    enabled = startEnabled,
                )
            }
            if (onShareWithoutSaving == null) {
                exportButton(Modifier)
            } else {
                // ADR-0050: Export stays the primary; Share (render for sharing only) is its secondary.
                val (shareFocus, share) = handoff.ending(onShareWithoutSaving)
                val shareText = stringResource(Res.string.share)
                ActionPair(exportButton) { m ->
                    EwmButton(
                        shareText,
                        share,
                        m.testTag(EditorExportTags.ShareWithoutSaving).then(shareFocus),
                        variant = EwmButtonVariant.Secondary,
                        size = EwmButtonSize.Lg,
                        fill = true,
                        icon = EwmIcons.ShareAndroid,
                        enabled = shareEnabled,
                    )
                }
            }
        }
        EditorExportStage.Running -> {
            val (focus, cancel) = handoff.ending(onCancel)
            EwmButton(
                stringResource(Res.string.dialog_save_cancel_export),
                cancel,
                Modifier.testTag(EditorExportTags.Cancel).then(first).then(focus),
                variant = EwmButtonVariant.Secondary,
                size = EwmButtonSize.Lg,
                fill = true,
            )
        }
        else -> if (result != null) ResultActions(result, first)
    }
}

@Composable
private fun ResultActions(panel: EditorExportPanel, first: Modifier) {
    val buttons = buildList<@Composable (Modifier) -> Unit> {
        val share = panel.share?.takeIf { it.enabled }
        if (share != null) {
            val glyph: EwmGlyph = if (panel.destination == EditorExportDestination.Photos) EwmIcons.ShareIos else EwmIcons.ShareAndroid
            val text = stringResource(Res.string.share)
            add { m -> ResultButton(text, glyph, share, m.testTag(EditorExportTags.Primary)) }
        }
        val saveCopy = panel.saveCopy?.takeIf { it.enabled }
        val view = panel.view?.takeIf { it.enabled }
        if (panel.showsShareOnly) {
            // ADR-0050: nothing is in the gallery to view; offer to put a copy there instead.
            if (saveCopy != null) {
                val text = stringResource(Res.string.export_save_to_gallery)
                add { m -> ResultButton(text, EwmIcons.Album, saveCopy, m.testTag(EditorExportTags.SaveCopy)) }
            }
        } else if (view != null) {
            val folder = panel.destination is EditorExportDestination.Folder
            val text = stringResource(if (folder) Res.string.export_view_in_folder else Res.string.dialog_open_in_gallery)
            val glyph = if (folder) EwmIcons.Folder else EwmIcons.Album
            // The commit slot's one button is the Primary tag; beside Share it is the gallery's.
            val tag = if (share != null) EditorExportTags.OpenGallery else EditorExportTags.Primary
            add { m -> ResultButton(text, glyph, view, m.testTag(tag)) }
        }
    }
    when (buttons.size) {
        0 -> Unit
        1 -> buttons[0](Modifier.fillMaxWidth().then(first))
        else -> ActionPair({ buttons[0](it.then(first)) }, buttons[1])
    }
}

@Composable
private fun ResultButton(text: String, icon: EwmGlyph, action: EditorExportAction, modifier: Modifier) {
    EwmButton(text, action.onClick, modifier, variant = EwmButtonVariant.Secondary, size = EwmButtonSize.Lg, fill = true, icon = icon)
}

/**
 * Two next steps (ExportPhoneResult "操作"): side by side at half the width each when both labels fit
 * there, else stacked `space-8` apart, the first on top.
 */
@Composable
private fun ActionPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    val gap = EwmTheme.space.space8
    Layout(
        contents = listOf({ first(Modifier) }, { second(Modifier) }),
        modifier = Modifier.fillMaxWidth(),
    ) { (a, b), constraints ->
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val half = (width - gapPx) / 2
        val fits = a.first().maxIntrinsicWidth(constraints.maxHeight) <= half &&
            b.first().maxIntrinsicWidth(constraints.maxHeight) <= half
        if (fits) {
            val pa = a.first().measure(constraints.copy(minWidth = half, maxWidth = half, minHeight = 0))
            val pb = b.first().measure(constraints.copy(minWidth = half, maxWidth = half, minHeight = 0))
            val height = maxOf(pa.height, pb.height)
            layout(width, height) {
                pa.placeRelative(0, 0)
                pb.placeRelative(width - half, 0)
            }
        } else {
            val full = constraints.copy(minWidth = width, maxWidth = width, minHeight = 0)
            val pa = a.first().measure(full)
            val pb = b.first().measure(full)
            layout(width, pa.height + gapPx + pb.height) {
                pa.placeRelative(0, 0)
                pb.placeRelative(0, pa.height + gapPx)
            }
        }
    }
}
