package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_overlays_close
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeOut
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmTargetOverhang
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/** Where a hint sits (Hint page "变体"). */
enum class EwmHintVariant {
    /** Lists and pages: start-aligned, above the content it explains. */
    Plain,

    /**
     * `--stage`: centred in the stage's foot band under the photo, still centred when it wraps.
     * Read once, politely, when it appears (the low-resolution note on switching photos).
     */
    Stage,
}

/**
 * A quiet one-sentence note beside what it is about (Hint page): no ground, no border, `caption`
 * in `ink-2`, an optional 16 [icon] (`note`, `warning`, or the subject's own glyph) centred on
 * the first line. It wraps, never truncates, and is not a warning.
 *
 * [onDismissRequest] non-null adds the bare 16 `close` glyph (`ink-2` → `ink` on hover and press) with
 * the density's full target and the label "关闭"; remembering the dismissal is the caller's.
 * [visible] fades it in (`dur-quick`, also on first show) and out (`dur-fast`); hidden, it takes
 * no space, so a host that must keep its band height reserves it itself.
 */
@Composable
fun EwmHint(
    text: String,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    variant: EwmHintVariant = EwmHintVariant.Plain,
    icon: EwmGlyph? = null,
    onDismissRequest: (() -> Unit)? = null,
    dismissInteractionSource: MutableInteractionSource? = null,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    AnimatedVisibility(state, modifier, enter = ewmFadeIn(), exit = ewmFadeOut()) {
        HintRow(text, variant, icon, onDismissRequest, dismissInteractionSource)
    }
}

/** Above the baseline, in em: half a Latin cap height, and close to the middle of a CJK glyph. */
private const val GlyphMiddleEm = 0.36f

@Composable
private fun HintRow(
    text: String,
    variant: EwmHintVariant,
    icon: EwmGlyph?,
    onDismissRequest: (() -> Unit)?,
    dismissInteractionSource: MutableInteractionSource?,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val badge = EwmTheme.size.iconBadge
    val style = EwmTheme.type.caption
    // Measured from the first baseline: the glyphs' middle, whatever the font scale, the script or the wrapping.
    val glyphMiddle = with(LocalDensity.current) { (style.fontSize.toPx() * GlyphMiddleEm).roundToInt() }
    val stage = variant == EwmHintVariant.Stage
    Row(
        if (stage) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
        horizontalArrangement = if (stage) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(space.space4),
        ) {
            if (icon != null) EwmIcon(icon, badge, null, Modifier.alignBy { it.measuredHeight / 2 + glyphMiddle }, tint = colors.ink2)
            EwmText(
                text,
                Modifier.alignBy(FirstBaseline),
                style = style,
                color = colors.ink2,
                textAlign = if (stage) TextAlign.Center else TextAlign.Start,
            )
        }
        if (onDismissRequest != null) {
            val source = dismissInteractionSource ?: remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(EwmTheme.radius.radiusXs)
            val label = stringResource(Res.string.ewm_overlays_close)
            val tint = ewmInteractionColor(source, rest = colors.ink2, hovered = colors.ink)
            Box(
                Modifier
                    .padding(start = space.space4)
                    .semantics { contentDescription = label }
                    // The hit area reaches the target without growing the caption row (Hint page `__dismiss`).
                    .ewmTargetOverhang()
                    .clickable(source, indication = null, role = Role.Button, onClick = onDismissRequest)
                    .ewmInteractionGuard(source)
                    .ewmMinimumTarget(),
                contentAlignment = Alignment.Center,
            ) {
                EwmIcon(EwmIcons.Close, badge, null, Modifier.ewmFocusRing(source, shape), tint = tint)
            }
        }
    }
}
