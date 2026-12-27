package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_busy
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_done
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_failed
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_export_waiting
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmLinearProgress
import me.rosuh.easywatermark.ui.kit.foundation.EwmBusyGlyph
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmPixelSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltipPopup
import me.rosuh.easywatermark.ui.kit.overlays.ewmTooltipTrigger
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmTooltipState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** Where the whole export stands, which picks the summary's icon (ExportList page, "整批"). */
enum class EwmExportBatchStatus {
    /** Before the export, or while it runs: no icon. */
    None,

    /** All done: `success` in `success`. */
    Done,

    /** Some or all failed: `failure` in `danger`. */
    Failed,

    /** Cancelled: `warning` in `ink-2`. */
    Cancelled,
}

/** One photo's state in the export (ExportList page, "这张的状态"). */
enum class EwmExportItemState {
    /** Before the export starts: no mark, nothing read. */
    Idle,

    /** Waiting its turn: no mark; read "Waiting to export". */
    Waiting,

    /** Exporting now: the turning `busy` glyph (`ink-2`); still under Reduced motion. */
    Busy,

    /** Saved: `success` in `success`, fading in over `dur-quick` when it arrives. */
    Done,

    /** Failed: `failure` in `danger`; the reason replaces the pixel size. */
    Failed,
}

/**
 * ExportList (design system v21): the photos of one export, a row each, under a summary sentence.
 * [heading] is the sentence the host builds from the counts ("已导出 2 / 3（1 失败）", `label`, pointer
 * `label-sm`), read as a polite live region; [status] picks its icon. [retry] is the secondary sm
 * Button "重试失败" at the summary's end (wraps under it when there is no room); [progress] is the
 * Progress bar under the summary while the export runs (processed / total, no number), centred in the
 * `space-8` between the summary and the first row, which is there with or without a bar: an export
 * that starts or ends does not move the rows, nor the sheet around them;
 * [EwmExportListDefaults] builds both as the page specifies. [content] holds the
 * [EwmExportListItem] rows; the list scrolls with its panel, so it is a plain column. No outer
 * frame, no lines between rows.
 */
@Composable
fun EwmExportList(
    heading: String,
    modifier: Modifier = Modifier,
    status: EwmExportBatchStatus = EwmExportBatchStatus.None,
    retry: (@Composable () -> Unit)? = null,
    progress: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    Column(modifier) {
        SummaryLayout(
            minHeight = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.controlSmTouch,
            gap = EwmTheme.space.space8,
            rowGap = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8,
            heading = {
                Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8), verticalAlignment = Alignment.CenterVertically) {
                    when (status) {
                        EwmExportBatchStatus.None -> Unit
                        EwmExportBatchStatus.Done -> EwmIcon(EwmIcons.Success, density.iconInline, contentDescription = null, tint = colors.success)
                        EwmExportBatchStatus.Failed -> EwmIcon(EwmIcons.Failure, density.iconInline, contentDescription = null, tint = colors.danger)
                        EwmExportBatchStatus.Cancelled -> EwmIcon(EwmIcons.Warning, density.iconInline, contentDescription = null, tint = colors.ink2)
                    }
                    EwmText(
                        heading,
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = if (pointer) EwmTheme.type.labelSm else EwmTheme.type.label,
                        color = colors.ink,
                    )
                }
            },
            trailing = retry,
        )
        Box(Modifier.fillMaxWidth().height(EwmTheme.space.space8), contentAlignment = Alignment.Center) { progress?.invoke() }
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** The specified parts of [EwmExportList]'s slots (ExportList page "整批"). */
object EwmExportListDefaults {
    /**
     * [EwmExportList.retry]: 重试失败, a secondary sm `EwmButton` with the `retry` glyph
     * (ExportDesktopStates); shown when some failed or the export was cancelled.
     */
    @Composable
    fun RetryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.Secondary, size = EwmButtonSize.Sm, icon = EwmIcons.Retry, enabled = enabled)
    }

    /**
     * [EwmExportList.progress]: the linear Progress of [processed] / [total] photos, without a
     * number (the count is in the heading); [contentDescription] the full progress sentence for
     * screen readers (`dialog_save_export_cd_progress`).
     */
    @Composable
    fun Progress(processed: Int, total: Int, modifier: Modifier = Modifier, contentDescription: String? = null) {
        EwmLinearProgress(
            progress = { if (total > 0) processed.toFloat() / total else 0f },
            modifier = modifier,
            contentDescription = contentDescription,
        )
    }
}

/**
 * One row of [EwmExportList]: the photo fitted whole into a `thumb-touch` 44 square ([thumbnail] fills
 * a box of the photo's own aspect, [widthPx] × [heightPx], clipped to `radius-xs` with a `swatch-edge`
 * edge: portrait stays portrait), the file name ([stem] gives way with an ellipsis, [extension] stays;
 * always left to right), the pixel size (`value-sm`, `ink-2`) or, when failed, [failureText] (`caption`,
 * `danger`, wrapped whole), and the state mark at the end (its box always kept). The row is not
 * clickable; screen readers hear "name, size, state" (or the reason). A size not known yet (0) is
 * left out, never shown as a placeholder: the thumb box is then square. On Pointer a name whose stem
 * is cut shows the whole name in a Tooltip while the row is hovered, as a cut template row does.
 */
@Composable
fun EwmExportListItem(
    stem: String,
    extension: String,
    widthPx: Int,
    heightPx: Int,
    state: EwmExportItemState,
    modifier: Modifier = Modifier,
    failureText: String? = null,
    thumbnail: (@Composable () -> Unit)? = null,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    // No placeholder size: until the caller knows it (0 × 0), the row has no size line.
    val size = if (widthPx > 0 && heightPx > 0) ewmPixelSize(widthPx, heightPx) else null
    val stateText = when (state) {
        EwmExportItemState.Idle -> null
        EwmExportItemState.Waiting -> stringResource(Res.string.ewm_content_export_waiting)
        EwmExportItemState.Busy -> stringResource(Res.string.ewm_content_export_busy)
        EwmExportItemState.Done -> stringResource(Res.string.ewm_content_export_done)
        EwmExportItemState.Failed -> stringResource(Res.string.ewm_content_export_failed)
    }
    val failed = state == EwmExportItemState.Failed
    val spoken = listOfNotNull(stem + extension, if (failed && failureText != null) failureText else size, stateText).joinToString(", ")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Only a cut stem earns the Tooltip (hovering the row), and only on Pointer (touch has no hover).
    var cut by remember(stem) { mutableStateOf(false) }
    val tooltip = rememberEwmTooltipState(pointer && cut)
    Row(
        modifier
            .fillMaxWidth()
            .ewmTooltipTrigger(tooltip, pointer && cut, touchLongPress = false)
            .clearAndSetSemantics { contentDescription = spoken }
            .heightIn(min = density.row)
            .padding(vertical = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space12 else EwmTheme.space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExportThumb(widthPx, heightPx, thumbnail)
        Column(Modifier.weight(1f)) {
            // A file name and a pixel size are left-to-right runs, aligned to the reading start.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (rtl) Arrangement.End else Arrangement.Start,
                ) {
                    val nameStyle = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body
                    EwmText(
                        stem,
                        Modifier.weight(1f, fill = false),
                        style = nameStyle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        onTextLayout = { layout -> cut = layout.hasVisualOverflow || (layout.lineCount > 0 && layout.isLineEllipsized(0)) },
                    )
                    EwmText(extension, style = nameStyle, color = colors.ink, maxLines = 1, softWrap = false)
                    EwmTooltipPopup(tooltip, stem + extension, null)
                }
                if (size != null && (!failed || failureText == null)) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (rtl) Alignment.CenterEnd else Alignment.CenterStart) {
                        EwmText(size, style = EwmTheme.type.valueSm, color = colors.ink2, maxLines = 1, softWrap = false)
                    }
                }
            }
            if (failed && failureText != null) {
                EwmText(failureText, style = EwmTheme.type.caption, color = colors.danger)
            }
        }
        Box(Modifier.size(density.iconInline), contentAlignment = Alignment.Center) {
            when (state) {
                EwmExportItemState.Busy -> EwmBusyGlyph(density.iconInline, tint = colors.ink2)
                EwmExportItemState.Failed -> EwmIcon(EwmIcons.Failure, density.iconInline, contentDescription = null, tint = colors.danger)
                else -> Unit
            }
            DoneMark(state == EwmExportItemState.Done, density.iconInline)
        }
    }
}

/** The check fades in where it lands, once, when the row turns done (guide 05 "单张完成"); never on first show. */
@Composable
private fun DoneMark(visible: Boolean, size: Dp) {
    AnimatedVisibility(visible, enter = ewmFadeIn(), exit = ExitTransition.None) {
        EwmIcon(EwmIcons.Success, size, contentDescription = null, tint = EwmTheme.colors.success)
    }
}

/**
 * The summary line (`flex-wrap`): the heading takes the room it needs and [trailing] sits at the end;
 * when both do not fit, [trailing] wraps to the start of a second line [rowGap] below. The heading
 * never truncates (it wraps within the full width then).
 */
@Composable
private fun SummaryLayout(
    minHeight: Dp,
    gap: Dp,
    rowGap: Dp,
    heading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)?,
) {
    Layout(
        contents = listOf(heading, trailing ?: {}),
        modifier = Modifier.fillMaxWidth(),
    ) { (headingMeasurables, trailingMeasurables), constraints ->
        val width = constraints.maxWidth
        val minH = minHeight.roundToPx()
        val gapPx = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val trailingPlaceable = trailingMeasurables.firstOrNull()?.measure(loose)
        val head = headingMeasurables.first()
        val headNatural = head.maxIntrinsicWidth(constraints.maxHeight)
        val sameLine = trailingPlaceable == null || headNatural + gapPx + trailingPlaceable.width <= width
        if (sameLine) {
            val room = width - (trailingPlaceable?.let { it.width + gapPx } ?: 0)
            val headPlaceable = head.measure(loose.copy(maxWidth = room.coerceAtLeast(0)))
            val height = maxOf(minH, headPlaceable.height, trailingPlaceable?.height ?: 0)
            layout(width, height) {
                headPlaceable.placeRelative(0, (height - headPlaceable.height) / 2)
                trailingPlaceable?.placeRelative(width - trailingPlaceable.width, (height - trailingPlaceable.height) / 2)
            }
        } else {
            val headPlaceable = head.measure(loose.copy(maxWidth = width))
            val first = maxOf(minH, headPlaceable.height)
            val second = trailingPlaceable.height
            val rowGapPx = rowGap.roundToPx()
            layout(width, first + rowGapPx + second) {
                headPlaceable.placeRelative(0, (first - headPlaceable.height) / 2)
                trailingPlaceable.placeRelative(0, first + rowGapPx)
            }
        }
    }
}


@Composable
private fun ExportThumb(widthPx: Int, heightPx: Int, thumbnail: (@Composable () -> Unit)?) {
    val slot = EwmTheme.size.thumbTouch
    val radius = EwmTheme.radius.radiusXs
    val ratio = if (widthPx > 0 && heightPx > 0) widthPx.toFloat() / heightPx else 1f
    Box(Modifier.size(slot), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f)
                .clip(RoundedCornerShape(radius))
                .contentEdge(EwmTheme.colors.swatchEdge, radius),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnail != null) thumbnail() else Box(Modifier.fillMaxSize().background(EwmTheme.colors.field))
        }
    }
}
