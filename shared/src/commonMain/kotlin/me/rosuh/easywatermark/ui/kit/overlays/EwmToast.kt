package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmPopExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.foundation.ewmToastEnter
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/** Toast variants: they change only the icon (Toast page). */
enum class EwmToastKind {
    /** No icon. */
    Neutral,

    /** `success` glyph in `success`. */
    Success,

    /** `failure` glyph in `danger`. */
    Failure,
}

/**
 * One sentence about something that has just happened (Toast page): `surface`, `radius-lg`,
 * `shadow-popover`, no button and no close. Wraps rather than truncating, at most `toast-max`
 * wide. Usually shown through [EwmToastHost]; this is the toast itself.
 */
@Composable
fun EwmToast(
    message: String,
    modifier: Modifier = Modifier,
    kind: EwmToastKind = EwmToastKind.Neutral,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val shape = RoundedCornerShape(EwmTheme.radius.radiusLg)
    Row(
        modifier
            .widthIn(max = EwmTheme.size.toastMax)
            .heightIn(min = if (pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlTouch)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .ewmShadow(EwmTheme.shadow.shadowPopover, shape)
            .background(colors.surface, shape)
            .padding(
                horizontal = if (pointer) space.space12 else space.space16,
                vertical = if (pointer) space.space4 else space.space8,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) space.space4 else space.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (kind) {
            EwmToastKind.Neutral -> Unit
            EwmToastKind.Success -> EwmIcon(EwmIcons.Success, density.iconInline, null, tint = colors.success)
            EwmToastKind.Failure -> EwmIcon(EwmIcons.Failure, density.iconInline, null, tint = colors.danger)
        }
        EwmText(
            message,
            Modifier.weight(1f, fill = false),
            style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body,
            color = colors.ink,
        )
    }
}

/** One shown toast; [id] tells two equal messages apart, so showing it again restarts its time. */
@Immutable
class EwmToastData internal constructor(val message: String, val kind: EwmToastKind, internal val id: Long)

/**
 * What [EwmToastHost] shows: at most one toast; a new one replaces it (the old fades out in place
 * while the new one comes in). Call [show] from an event handler or a main-thread coroutine; the host
 * takes it away after `dur-toast`, hover or not. Main thread only (it is snapshot state that
 * [show] replaces and the host expires without synchronisation).
 */
@Stable
class EwmToastState {
    private var next = 0L

    /** The toast on screen, or null. */
    var current: EwmToastData? by mutableStateOf(null)
        private set

    fun show(message: String, kind: EwmToastKind = EwmToastKind.Neutral) {
        current = EwmToastData(message, kind, next++)
    }

    /** Takes the current toast away early (normally the host does it after `dur-toast`). */
    fun dismiss() {
        current = null
    }

    internal fun expire(data: EwmToastData) {
        if (current?.id == data.id) current = null
    }
}

@Composable
fun rememberEwmToastState(): EwmToastState = remember { EwmToastState() }

/**
 * Where [EwmToastState]'s toast appears: place it in the stage column's `Box`, not the whole
 * window, so it never covers the inspector, the dock or "导出", e.g.
 * `EwmToastHost(toasts, Modifier.align(Alignment.BottomCenter).padding(bottom = …))`: the bottom
 * offset is the host's (Toast page "位置": the middle of the work band on large windows, above the
 * dock on a phone, `space-16` above the safe area on short windows). It spans the width it is
 * given less `space-16` each side and centres the toast; it takes no touches itself.
 */
@Composable
fun EwmToastHost(state: EwmToastState, modifier: Modifier = Modifier) {
    val data = state.current
    val stay = EwmTheme.motion.durToast.toLong()
    if (data != null) {
        LaunchedEffect(data) {
            delay(stay)
            state.expire(data)
        }
    }
    val enter = ewmToastEnter()
    val exit = ewmPopExit()
    Box(modifier.fillMaxWidth().padding(horizontal = EwmTheme.space.space16), contentAlignment = Alignment.BottomCenter) {
        AnimatedContent(
            targetState = data,
            transitionSpec = { (enter togetherWith exit).using(null) },
            contentAlignment = Alignment.BottomCenter,
            contentKey = { it?.id },
            label = "EwmToast",
        ) { shown ->
            if (shown != null) EwmToast(shown.message, kind = shown.kind)
        }
    }
}
