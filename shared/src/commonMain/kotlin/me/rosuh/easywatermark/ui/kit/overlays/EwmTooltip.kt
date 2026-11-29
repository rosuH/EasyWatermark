package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.kit.foundation.EwmPopupAlign
import me.rosuh.easywatermark.ui.kit.foundation.EwmPopupSide
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.awaitTouchLongPress
import me.rosuh.easywatermark.ui.kit.foundation.consumeUntilUp
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/** Tooltip page, private geometry (not a token): longer text, only ever user content, wraps. */
private val TooltipMaxWidth = 280.dp

/** Pointer: one tooltip at a time; the control that last asked owns it. */
private object EwmTooltipOwner {
    var owner: Any? by mutableStateOf(null)
}

/**
 * The name (and shortcut) of an icon-only control, or the full text of a shortened one, in a small
 * `field` bubble (Tooltip page). Wrap the control: `EwmTooltip(label) { … }`. `EwmIconButton`
 * shows its own tooltip (and `EwmButton` when it has a shortcut or shows its icon only), so do not
 * wrap those.
 *
 * - Pointer density: after `delay-tooltip` of hover, or at once on keyboard focus; below the
 *   control, `space-4` away, centred, flipped above when there is no room. Pressing the control,
 *   Esc (focus stays) or a scroll hides it until the pointer leaves or focus moves on.
 * - Touch density: a long press (`delay-long-press`, the platform long-press haptic) shows the same
 *   bubble above the control while the finger stays down; lifting hides it, and that press does
 *   not run the control's click. No hover bubble on touch, and not the platform's own tooltip.
 *
 * [label] must be the control's accessibility name word for word (the control still sets its own
 * `contentDescription`). [shortcut] is display text (`⌘S`, `Ctrl+S`), shown after the name in
 * `ink-2`, always written left to right. [enabled] false never shows the bubble.
 *
 * [touchLongPress] false: the wrapped control owns its own long press (a sticker tile's
 * `onLongClick`); the tooltip then leaves touch presses alone and answers only hover and keyboard
 * focus, so the control's long press runs as before and no bubble appears on touch.
 */
@Composable
fun EwmTooltip(
    label: String,
    modifier: Modifier = Modifier,
    shortcut: String? = null,
    enabled: Boolean = true,
    touchLongPress: Boolean = true,
    content: @Composable () -> Unit,
) {
    val tooltip = rememberEwmTooltipState(enabled)
    Box(modifier.ewmTooltipTrigger(tooltip, enabled, touchLongPress), propagateMinConstraints = true) {
        content()
        EwmTooltipPopup(tooltip, label, shortcut)
    }
}

/**
 * The shared state of one tooltip trigger; the pieces [EwmTooltip] is made of, for kit controls
 * that show their own tooltip without a wrapper (so a caller's `Modifier.align` or `weight` still
 * reaches the control): [ewmTooltipTrigger] on the control's chain before its gesture modifier,
 * [EwmTooltipPopup] composed inside the control's own layout (not in a `Row` with spacing).
 */
@Stable
internal class EwmTooltipState internal constructor() {
    internal val key = Any()
    internal var hovered by mutableStateOf(false)
    internal var hoverReady by mutableStateOf(false)
    internal var keyboardFocus by mutableStateOf(false)
    internal var held by mutableStateOf(false)

    /** Set by a press, Esc or a scroll; cleared when the pointer leaves or focus moves on. */
    internal var suppressed by mutableStateOf(false)
    internal var enabled by mutableStateOf(true)

    internal val wants: Boolean get() = enabled && (held || (!suppressed && (keyboardFocus || hoverReady)))

    /** Shown: this trigger wants the bubble and owns it (one tooltip at a time). */
    internal val visible: Boolean get() = wants && EwmTooltipOwner.owner === key
}

@Composable
internal fun rememberEwmTooltipState(enabled: Boolean): EwmTooltipState {
    val state = remember { EwmTooltipState() }
    SideEffect { state.enabled = enabled }
    val delayMs = EwmTheme.motion.delayTooltip.toLong()
    LaunchedEffect(state.hovered) {
        state.hoverReady = false
        if (state.hovered) {
            delay(delayMs)
            state.hoverReady = true
        }
    }
    val wants = enabled && state.wants
    // Ownership changes only on this trigger's own edges: it claims the bubble when it starts
    // wanting it and gives it up when it stops. Re-claiming on every composition would let two
    // triggers that both want it (Tab on one, hover on another) take it from each other forever.
    LaunchedEffect(wants) {
        if (wants) {
            EwmTooltipOwner.owner = state.key
        } else if (EwmTooltipOwner.owner === state.key) {
            EwmTooltipOwner.owner = null
        }
    }
    // A trigger still wanting it may take the bubble once it is free again (keyed on that edge,
    // and only if no other trigger took it first).
    val free = EwmTooltipOwner.owner == null
    LaunchedEffect(wants && free) {
        if (wants && EwmTooltipOwner.owner == null) EwmTooltipOwner.owner = state.key
    }
    DisposableEffect(state) {
        onDispose { if (EwmTooltipOwner.owner === state.key) EwmTooltipOwner.owner = null }
    }
    return state
}

/** Hover, keyboard focus, Esc / press / scroll suppression and the touch long press of [state]. */
@Composable
internal fun Modifier.ewmTooltipTrigger(state: EwmTooltipState, enabled: Boolean, touchLongPress: Boolean): Modifier {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val inputModes = LocalInputModeManager.current
    val haptic = LocalHapticFeedback.current
    return this
        .pointerInput(pointer, enabled, touchLongPress) {
            if (!enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Enter ->
                            if (pointer && event.changes.firstOrNull()?.type == PointerType.Mouse) state.hovered = true
                        PointerEventType.Exit -> {
                            state.hovered = false
                            state.suppressed = false
                        }
                        PointerEventType.Scroll -> state.suppressed = true
                        PointerEventType.Press -> {
                            state.suppressed = true
                            if (!pointer && touchLongPress) {
                                awaitTouchLongPress(event.changes.first())?.let {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    state.held = true
                                    try {
                                        consumeUntilUp()
                                    } finally {
                                        state.held = false
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
        .onFocusChanged {
            state.keyboardFocus = it.hasFocus && inputModes.inputMode == InputMode.Keyboard
            if (!it.hasFocus) state.suppressed = false
        }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                // Esc hides the bubble and stays with the control; consumed only when it was showing.
                Key.Escape -> {
                    val wasVisible = state.visible
                    state.suppressed = true
                    wasVisible
                }
                Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                    state.suppressed = true
                    false
                }
                else -> false
            }
        }
}

/** The bubble of [state], anchored to the layout it is composed in. */
@Composable
internal fun EwmTooltipPopup(state: EwmTooltipState, label: String, shortcut: String?) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    EwmAnchoredPopup(
        visible = state.visible,
        onDismissRequest = null,
        shape = RoundedCornerShape(EwmTheme.radius.radiusSm),
        color = EwmTheme.colors.field,
        modifier = Modifier.widthIn(max = TooltipMaxWidth),
        side = if (pointer) EwmPopupSide.Below else EwmPopupSide.Above,
        align = EwmPopupAlign.Center,
    ) { TooltipText(label, shortcut) }
}

/** The bubble drawn in place, without a control: the catalog's static specimens. */
@Composable
internal fun EwmTooltipBubble(label: String, modifier: Modifier = Modifier, shortcut: String? = null) {
    val shape = RoundedCornerShape(EwmTheme.radius.radiusSm)
    Box(
        modifier
            .widthIn(max = TooltipMaxWidth)
            .ewmShadow(EwmTheme.shadow.shadowPopover, shape)
            .background(EwmTheme.colors.field, shape),
    ) { TooltipText(label, shortcut) }
}

@Composable
private fun TooltipText(label: String, shortcut: String?) {
    val colors = EwmTheme.colors
    val style = EwmTheme.type.labelSm
    Row(
        Modifier.padding(horizontal = EwmTheme.space.space8, vertical = EwmTheme.space.space4),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EwmText(label, Modifier.weight(1f, fill = false), style = style, color = colors.ink)
        if (shortcut != null) {
            // System face (Geist Mono's O reads as 0), and always left to right.
            EwmText(
                shortcut,
                style = style.copy(textDirection = TextDirection.Ltr),
                color = colors.ink2,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
