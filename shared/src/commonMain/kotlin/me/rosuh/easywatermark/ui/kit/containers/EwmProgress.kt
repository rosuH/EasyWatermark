package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsDecorativeLoop

/**
 * Linear progress (design system v21, Progress). [progress] non-null: determinate, the filled
 * fraction 0–1 (export: processed / total; a percentage only where the source really reports
 * one); each new value is reached at an even pace over `dur-quick` (`ease-linear`); Reduced and
 * Off jump. Null: indeterminate, a 40 % segment sweeping from the start edge to the end edge every
 * 2 × `dur-spin`, resting in the middle under Reduced and Off; show it only after
 * `delay-loading`, with a sentence ("正在…") beside it or at least in [contentDescription].
 *
 * Track `field`, bar `accent-text` (≥ 3:1 on light grounds, unlike `accent`), both fully round;
 * fills from the start edge (right to left in RTL). [valueText] is the optional number at the end
 * (`2 / 3`, `62%`; `value` / pointer `value-sm`, `ink`, always left to right), also the state
 * screen readers hear. Completion (1) stays full; the host swaps in the result.
 */
@Composable
fun EwmLinearProgress(
    progress: (() -> Float)?,
    modifier: Modifier = Modifier,
    valueText: String? = null,
    contentDescription: String? = null,
) {
    val colors = EwmTheme.colors
    val motion = EwmTheme.motion
    val policy = LocalMotionPolicy.current
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val track = colors.field
    val bar = colors.accentText
    val shape = RoundedCornerShape(EwmTheme.radius.radiusFull)
    val fraction = progress?.invoke()?.coerceIn(0f, 1f)
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription?.let { this.contentDescription = it }
            progressBarRangeInfo = if (fraction != null) ProgressBarRangeInfo(fraction, 0f..1f) else ProgressBarRangeInfo.Indeterminate
            valueText?.let { stateDescription = it }
        },
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val trackModifier = Modifier.weight(1f).height(ProgressTrackHeight).clip(shape)
        if (fraction != null) {
            val shown by animateFloatAsState(
                fraction,
                if (policy == MotionPolicy.Full) tween(motion.durQuick, easing = motion.easeLinear) else snap(),
                label = "EwmLinearProgress",
            )
            Box(
                trackModifier.drawBehind {
                    drawRect(track)
                    val w = size.width * shown
                    if (w > 0f) {
                        val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - w
                        drawRoundRect(bar, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2f))
                    }
                },
            )
        } else {
            // The segment's start, as a fraction of the track: -share → 1 while sweeping, centred at rest.
            // Read in draw only, so the sweep never recomposes.
            val start: State<Float> = if (motionAllowsDecorativeLoop(policy)) {
                rememberInfiniteTransition(label = "EwmLinearProgressSweep").animateFloat(
                    initialValue = -SweepShare,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(motion.durSpin * 2, easing = motion.easeStandard), RepeatMode.Restart),
                    label = "EwmLinearProgressSweepStart",
                )
            } else {
                remember { mutableFloatStateOf((1f - SweepShare) / 2f) }
            }
            Box(
                trackModifier.drawBehind {
                    drawRect(track)
                    val w = size.width * SweepShare
                    val offset = size.width * start.value
                    val x = if (layoutDirection == LayoutDirection.Ltr) offset else size.width - offset - w
                    drawRoundRect(bar, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2f))
                },
            )
        }
        if (valueText != null) {
            EwmText(
                valueText,
                style = (if (pointer) EwmTheme.type.valueSm else EwmTheme.type.value).copy(textDirection = TextDirection.Ltr),
                color = colors.ink,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * The busy mark (Progress `--circular`): the `busy` glyph turning once per `dur-spin` (stopped at
 * rest under Reduced and Off), at the density's inline icon size (20 / 16), with its sentence
 * [label] ("正在导入字体…", `body` / pointer `body-sm`, `ink-2`) `space-8` / `space-4` after it.
 * [showLabel] false puts the mark alone in a place that holds an icon (a font row loading, the
 * export row being written); [label] still names it for screen readers. Show it only after
 * `delay-loading`. A button that is busy uses the Button's own loading state instead.
 */
@Composable
fun EwmBusyMark(
    label: String,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    color: Color = EwmTheme.colors.ink2,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val motion = EwmTheme.motion
    val policy = LocalMotionPolicy.current
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
        horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space4 else EwmTheme.space.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val angle: State<Float>? = if (motionAllowsDecorativeLoop(policy)) {
            rememberInfiniteTransition(label = "EwmBusyMark").animateFloat(
                initialValue = 0f,
                targetValue = FullTurn,
                animationSpec = infiniteRepeatable(tween(motion.durSpin, easing = motion.easeLinear), RepeatMode.Restart),
                label = "EwmBusyMarkAngle",
            )
        } else {
            null
        }
        EwmIcon(
            EwmIcons.Busy,
            density.iconInline,
            contentDescription = null,
            modifier = if (angle != null) Modifier.graphicsLayer { rotationZ = angle.value } else Modifier,
            tint = color,
        )
        if (showLabel) {
            EwmText(label, style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body, color = color)
        }
    }
}

/** Progress page, private (`--ewm-progress-h`): the track is 4 thick. */
private val ProgressTrackHeight = 4.dp

/** Progress page, private (`--ewm-progress-sweep`): the indeterminate segment is 40 % of the track. */
private const val SweepShare = 0.4f

private const val FullTurn = 360f
