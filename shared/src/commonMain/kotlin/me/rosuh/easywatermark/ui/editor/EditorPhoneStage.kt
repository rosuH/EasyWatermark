package me.rosuh.easywatermark.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmStageMetrics
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * The phone shell's stage (design system Stage): the host's live preview slot inset by the stage
 * padding (`space-24` touch, `space-32` pointer, `space-16` in short windows), crop marks outside
 * the photo's corners (they follow zoom and pan and leave with the photo; the stage clips), and the
 * low-resolution Hint, or a panel's [notice] in its place, centred in the bottom padding band, never
 * on the photo. The preview keeps
 * everything it owns today: fit, gestures, selection chrome and the Reset view / Done row above the
 * photo (lead's ruling: ADR-0040-A1's phone part is not implemented).
 *
 * [onPress] observes any press on the stage without consuming it (the floating panel closes on a
 * stage tap); gestures still reach the preview.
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
    preview: @Composable (Modifier) -> Unit,
) {
    val pad = EwmStageMetrics.pad(LocalEwmDensity.current, short)
    val sink = remember { StagePhotoFrameSink() }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val cropMark = EwmTheme.colors.cropMark
    val press by rememberUpdatedState(onPress)
    Box(
        modifier
            .clipToBounds()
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
    ) {
        CompositionLocalProvider(LocalStagePhotoFrameSink provides sink) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                if (hasImage) {
                    preview(Modifier.fillMaxSize())
                } else {
                    EwmText(emptyText, color = EwmTheme.colors.ink2, textAlign = TextAlign.Center)
                }
            }
        }
        if (notice != null || lowResolutionHint != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(pad),
                contentAlignment = Alignment.Center,
            ) {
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
    }
}
