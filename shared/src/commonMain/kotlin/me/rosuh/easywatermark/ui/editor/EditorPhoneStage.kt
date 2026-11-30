package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_move_down
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_move_left
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_move_right
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_move_up
import me.rosuh.easywatermark.shared.generated.resources.editor_watermark_selected
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmStageMetrics
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * The phone shell's stage (design system Stage): the host's live preview slot inset by the stage
 * padding (`space-24` touch, `space-32` pointer, `space-16` in short windows), crop marks outside
 * the photo's corners (they follow zoom and pan and leave with the photo; the stage clips), and the
 * low-resolution Hint, or a panel's [notice] in its place, centred in the bottom padding band, never
 * on the photo: a notice that wraps (two lines) makes the band taller and the photo gives way, as
 * the page's flex column does. The preview keeps everything it owns today: fit, gestures, selection
 * chrome and the Reset view / Done row above the photo (lead's ruling: ADR-0040-A1's phone part is
 * not implemented).
 *
 * [hold]: while true the preview keeps the size it had just before (it is not measured again), and
 * the stage shows it scaled down, top-centred, whenever less room is left. The typing state and a
 * soft keyboard hold it: the keyboard's inset animation and every keystroke that grows the input bar
 * then change neither the preview's layout (no new preview-size bucket, no source decode, no paint
 * per animation frame) nor the photo's position. With [holdShrinksOnly] the scale never grows back
 * while held (typing: the stage only shrinks on the way into it). Released, the preview is measured
 * at the stage's size again and the host may pick another bucket then.
 *
 * [onPress] observes any press on the stage without consuming it (the floating panel closes on a
 * stage tap); gestures still reach the preview.
 *
 * [selection] (phase 5, ADR-0040-A3 / A4): the stage hands it to the preview, which reports a
 * selected Single watermark there. While one is selected the stage exposes it to screen readers as
 * one node ("Watermark, selected") over its bounds with Move up / down / left / right, each one
 * offset step ([StageNudgeStep]). On Pointer the stage is focusable (Tab reaches it; a press on it
 * takes focus, so the arrow keys have somewhere to land): the arrow keys themselves are handled by
 * the shell ([Modifier.stageNudgeKeys]) so they also work while focus sits on a plain button.
 */
@Composable
internal fun EditorPhoneStage(
    hasImage: Boolean,
    emptyText: String,
    lowResolutionHint: String?,
    notice: String?,
    onDismissNotice: () -> Unit,
    short: Boolean,
    onPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
    hold: Boolean = false,
    holdShrinksOnly: Boolean = false,
    selection: StageSelectionSink? = null,
    preview: @Composable (Modifier) -> Unit,
) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val pad = EwmStageMetrics.pad(LocalEwmDensity.current, short)
    val sink = remember { StagePhotoFrameSink() }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val held = remember { StageHold() }
    val cropMark = EwmTheme.colors.cropMark
    val press by rememberUpdatedState(onPress)
    val holding by rememberUpdatedState(hold)
    val shrinksOnly by rememberUpdatedState(holdShrinksOnly)
    val focus = remember { FocusRequester() }
    val focusSource = remember { MutableInteractionSource() }
    val stageFocus = if (selection != null && pointer) {
        Modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    runCatching { focus.requestFocus() }
                }
            }
            .focusRequester(focus)
            .ewmFocusRing(focusSource, StageFocusShape, inset = true)
            .focusable(interactionSource = focusSource)
    } else {
        Modifier
    }
    Layout(
        modifier = modifier
            .clipToBounds()
            .then(stageFocus)
            .onGloballyPositioned { coordinates[0] = it }
            // Over the preview: the marks sit outside the photo, so they cover none of it; drawn on top
            // so the top arms also show over the preview's Reset view / Done row.
            .drawWithContent {
                drawContent()
                coordinates[0]?.let { sink.rectIn(it) }?.let { drawStageCropMarks(it, cropMark) }
            }
            .then(
                if (onPress != null) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            press?.invoke()
                        }
                    }
                } else {
                    Modifier
                },
            )
            .testTag("sharedComposeWatermarkPreview"),
        content = {
            CompositionLocalProvider(LocalStagePhotoFrameSink provides sink, LocalStageSelectionSink provides selection) {
                Box(Modifier.layoutId(StagePart.Preview).padding(start = pad, top = pad, end = pad), contentAlignment = Alignment.Center) {
                    if (hasImage) {
                        preview(Modifier.fillMaxSize())
                    } else {
                        EwmText(emptyText, color = EwmTheme.colors.ink2, textAlign = TextAlign.Center)
                    }
                }
            }
            if (notice != null || lowResolutionHint != null) {
                Box(Modifier.layoutId(StagePart.Band).heightIn(min = pad).padding(horizontal = pad), contentAlignment = Alignment.Center) {
                    // One notice at a time: a panel's notice stands where the low-resolution one sits.
                    if (notice != null) {
                        EwmHint(
                            notice,
                            Modifier.testTag(EditorTestTags.StageNotice),
                            variant = EwmHintVariant.Stage,
                            onDismissRequest = onDismissNotice,
                        )
                    } else if (lowResolutionHint != null) {
                        EwmHint(
                            lowResolutionHint,
                            Modifier.testTag("editorLowResolutionHint"),
                            variant = EwmHintVariant.Stage,
                            icon = EwmIcons.Warning,
                        )
                    }
                }
            }
            if (selection != null && selection.single) SelectedWatermarkNode(selection, Modifier.layoutId(StagePart.Selection))
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val padPx = pad.roundToPx()
        val previewPart = measurables.first { it.layoutId == StagePart.Preview }
        // The band first: its height decides how much is left for the photo.
        val band = measurables.firstOrNull { it.layoutId == StagePart.Band }?.measure(Constraints(maxWidth = width, maxHeight = height))
        val bandHeight = maxOf(padPx, band?.height ?: 0)
        val slot = IntSize(width, (height - bandHeight).coerceAtLeast(0))
        val base = held.size
        val (previewSize, scale) = if (holding && base != null) {
            val fit = minOf(1f, slot.width / base.width.toFloat(), slot.height / base.height.toFloat()).coerceAtLeast(0f)
            val s = if (shrinksOnly) minOf(fit, held.scale) else fit
            held.scale = s
            base to s
        } else {
            held.size = slot.takeIf { it.width > 0 && it.height > 0 }
            held.scale = 1f
            slot to 1f
        }
        val preview = previewPart.measure(Constraints.fixed(previewSize.width, previewSize.height))
        // The selected watermark's bounds in stage pixels, from the last placed frame.
        val selectedRect = measurables.firstOrNull { it.layoutId == StagePart.Selection }?.let { part ->
            val stage = coordinates[0]
            val rect = stage?.let { st -> sink.surface?.takeIf { it.isAttached && st.isAttached }?.let { surface ->
                selection?.frame?.invoke()?.let { Rect(st.localPositionOf(surface, it.topLeft), st.localPositionOf(surface, it.bottomRight)) }
            } }
            rect?.let { r ->
                val w = r.width.roundToInt().coerceIn(1, width.coerceAtLeast(1))
                val h = r.height.roundToInt().coerceIn(1, height.coerceAtLeast(1))
                part.measure(Constraints.fixed(w, h)) to IntOffset(r.left.roundToInt(), r.top.roundToInt())
            }
        }
        layout(width, height) {
            if (scale == 1f && previewSize == slot) {
                preview.place(0, 0)
            } else {
                // Top-centred: the photo keeps its place while the room grows, shrinks toward the top bar.
                preview.placeWithLayer((width - previewSize.width) / 2, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
            }
            band?.place((width - band.width) / 2, height - bandHeight + (bandHeight - band.height) / 2)
            selectedRect?.let { (p, at) -> p.place(at.x, at.y) }
        }
    }
}

private enum class StagePart { Preview, Band, Selection }

/**
 * The selected Single watermark for screen readers (ADR-0040-A4, guide 11 "Watermark, selected"):
 * one node over its bounds with the four moves, each one offset step through [StageSelectionSink.nudge].
 * Draws nothing and takes no pointer input.
 */
@Composable
private fun SelectedWatermarkNode(selection: StageSelectionSink, modifier: Modifier) {
    val name = stringResource(Res.string.editor_watermark_selected)
    val moves = listOf(
        stringResource(Res.string.editor_watermark_move_up) to Offset(0f, -StageNudgeStep),
        stringResource(Res.string.editor_watermark_move_down) to Offset(0f, StageNudgeStep),
        stringResource(Res.string.editor_watermark_move_left) to Offset(-StageNudgeStep, 0f),
        stringResource(Res.string.editor_watermark_move_right) to Offset(StageNudgeStep, 0f),
    )
    Box(
        modifier
            .testTag(EditorTestTags.SelectedWatermark)
            .semantics {
                contentDescription = name
                customActions = moves.map { (label, step) ->
                    CustomAccessibilityAction(label) { selection.nudge?.invoke(step.x, step.y) ?: false }
                }
            },
    )
}

/**
 * The stage's arrow keys (ADR-0040-A3, Desktop: [pointer] only): while a Single watermark is
 * selected, an arrow press that no focused control used (text fields, sliders, value fields and
 * segmented controls use theirs) moves it 1%, ⇧ 10%, one commit per press. Put it on the shell's
 * root so it hears arrows bubbling from the stage and from plain buttons alike.
 */
internal fun Modifier.stageNudgeKeys(selection: StageSelectionSink, pointer: Boolean): Modifier =
    if (!pointer) {
        this
    } else {
        onKeyEvent { event ->
            val step = stageNudgeFor(event) ?: return@onKeyEvent false
            if (!selection.single) return@onKeyEvent false
            selection.nudge?.invoke(step.x, step.y) ?: false
        }
    }

/** The preview size kept while the stage holds it ([EditorPhoneStage]'s `hold`), and the scale shown. */
private class StageHold {
    var size: IntSize? = null
    var scale: Float = 1f
}

/** The stage's keyboard focus ring follows its square edge (Stage `__viewport` `.ewm-focus-inset`). */
private val StageFocusShape = RoundedCornerShape(0.dp)
