package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import me.rosuh.easywatermark.ui.ewmTestTagsAsResourceId
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmAnimateTo
import me.rosuh.easywatermark.ui.kit.foundation.ewmDialogEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmDialogExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmScrimEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmScrimExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * The centred modal for Touch (Dialog page), for two jobs only: confirming what cannot be undone
 * and the iOS 更快预览 explanation. On Pointer the confirmation is an [EwmConfirmPopover] instead.
 *
 * - Drive it with [visible] so the exit plays. [onDismissRequest] runs on system back / Esc only:
 *   a press on the scrim does nothing; the buttons' own handlers close it.
 * - [title] is a question that names the action and the thing; [text] one sentence, only when the
 *   result is not obvious; [icon] only for the 更快预览 explanation (`lock`).
 * - [dismissButton]: a secondary lg `EwmButton` ("取消"), at the start and focused on open.
 *   [confirmButton]: a danger lg `EwmButton` with the verb (a primary one for 更快预览), at the end.
 *   Side by side at equal width; when either label does not fit half the row they stack full
 *   width, the confirming one on top. Same order on every platform; mirrored in right-to-left.
 * - Width: the window less `space-24` each side, at most `dialog-max`; it hugs its content and
 *   scrolls inside when taller than the window (the buttons scroll with it).
 */
@Composable
fun EwmDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: EwmGlyph? = null,
) {
    // Driven by ewmAnimateTo below: timed by the motion policy, never cut by the platform's scale.
    val state = remember { SeekableTransitionState(false) }
    if (!visible && !state.currentState && !state.targetState) return

    EwmModalWindow(onBack = if (visible) onDismissRequest else null) {
        val transition = rememberTransition(state)
        LaunchedEffect(visible) { state.ewmAnimateTo(visible) }
        val focus = remember { FocusRequester() }
        val dur = EwmTheme.motion.durQuick
        Box(Modifier.fillMaxSize().ewmTestTagsAsResourceId(), contentAlignment = Alignment.Center) {
            transition.AnimatedVisibility({ it }, enter = ewmScrimEnter(dur), exit = ewmScrimExit(dur)) {
                Box(Modifier.fillMaxSize().background(EwmTheme.colors.scrim))
            }
            transition.AnimatedVisibility(
                { it },
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(EwmTheme.space.space24),
                enter = ewmDialogEnter(),
                exit = ewmDialogExit(),
            ) {
                DialogPanel(modifier.ewmInertWhile(!visible), title, text, icon, focus, confirmButton, dismissButton)
                LaunchedEffect(Unit) { focus.requestFocusSafely() }
            }
        }
    }
}

/**
 * [EwmDialog] with its specified buttons (Dialog page "操作", ADR-0046-D10): [dismissText] ("取消")
 * as a secondary lg block button at the start, focused on open; [confirmText] (the verb) at the
 * end as a [confirmVariant] lg block button: [EwmButtonVariant.Danger] for what cannot be undone,
 * [EwmButtonVariant.Primary] for the 更快预览 explanation. Same order on every platform. [onConfirm]
 * and [onDismiss] run the action; they do not close the dialog (set [visible] false in them).
 * [confirmTestTag] / [dismissTestTag] tag the two buttons (tests and the Maestro journeys in `e2e/flows/` match on tags,
 * never on the localised labels).
 * [onDismiss] defaults to [onDismissRequest].
 */
@Composable
fun EwmDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = onDismissRequest,
    confirmVariant: EwmButtonVariant = EwmButtonVariant.Danger,
    text: String? = null,
    icon: EwmGlyph? = null,
    confirmTestTag: String? = null,
    dismissTestTag: String? = null,
) {
    EwmDialog(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        confirmButton = { EwmDialogButton(confirmText, onConfirm, confirmVariant, confirmTestTag.asTestTag()) },
        dismissButton = { EwmDialogButton(dismissText, onDismiss, EwmButtonVariant.Secondary, dismissTestTag.asTestTag()) },
        modifier = modifier,
        text = text,
        icon = icon,
    )
}

/** A Dialog action: an lg block `EwmButton` (the Dialog sets its width: half the row, or the whole row stacked). */
@Composable
internal fun EwmDialogButton(text: String, onClick: () -> Unit, variant: EwmButtonVariant, modifier: Modifier = Modifier) {
    EwmButton(text, onClick, modifier, variant = variant, size = EwmButtonSize.Lg, fill = true)
}

internal fun String?.asTestTag(): Modifier = if (this != null) Modifier.testTag(this) else Modifier

@Composable
private fun DialogPanel(
    modifier: Modifier,
    title: String,
    text: String?,
    icon: EwmGlyph?,
    focus: FocusRequester,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val shape = RoundedCornerShape(EwmTheme.radius.radiusXl)
    CompositionLocalProvider(LocalEwmContentColor provides colors.ink) {
        Column(
            modifier
                .widthIn(max = EwmTheme.size.dialogMax)
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .ewmShadow(EwmTheme.shadow.shadowDialog, shape)
                .background(colors.surface, shape)
                .clip(shape)
                .verticalScroll(rememberScrollState())
                .padding(space.space24),
            verticalArrangement = Arrangement.spacedBy(space.space8),
        ) {
            if (icon != null) {
                EwmIcon(icon, EwmTheme.size.iconTouch, null, Modifier.padding(bottom = space.space4), tint = colors.ink2)
            }
            // Balanced lines: a short question or sentence does not leave one word on its last line.
            EwmText(
                title,
                Modifier.semantics { heading() },
                style = EwmTheme.type.title.copy(lineBreak = LineBreak.Heading),
                color = colors.ink,
            )
            if (text != null) EwmText(text, style = EwmTheme.type.body.copy(lineBreak = LineBreak.Heading), color = colors.ink2)
            DialogActions(Modifier.padding(top = space.space16), focus, confirmButton, dismissButton)
        }
    }
}

/**
 * Dialog page "操作": whether the two buttons sit side by side, each half the row less half the
 * gap: only when both labels' natural widths fit that half.
 */
internal fun ewmDialogActionsSideBySide(dismissWidth: Int, confirmWidth: Int, available: Int, gap: Int): Boolean =
    maxOf(dismissWidth, confirmWidth) <= (available - gap) / 2

@Composable
private fun DialogActions(
    modifier: Modifier,
    focus: FocusRequester,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val gapDp = EwmTheme.space.space8
    Layout(
        content = {
            Box(Modifier.focusRequester(focus), propagateMinConstraints = true) { dismissButton() }
            Box(propagateMinConstraints = true) { confirmButton() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = gapDp.roundToPx()
        val (dismiss, confirm) = measurables
        val dismissW = dismiss.maxIntrinsicWidth(Constraints.Infinity)
        val confirmW = confirm.maxIntrinsicWidth(Constraints.Infinity)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else dismissW + gap + confirmW
        if (ewmDialogActionsSideBySide(dismissW, confirmW, width, gap)) {
            val half = (width - gap) / 2
            val each = Constraints.fixedWidth(half)
            val d = dismiss.measure(each)
            val c = confirm.measure(each)
            val height = maxOf(d.height, c.height)
            layout(width, height) {
                // Cancel at the start, the action at the end; placeRelative mirrors in RTL.
                d.placeRelative(0, (height - d.height) / 2)
                c.placeRelative(width - half, (height - c.height) / 2)
            }
        } else {
            val full = Constraints.fixedWidth(width)
            val c = confirm.measure(full)
            val d = dismiss.measure(full)
            layout(width, c.height + gap + d.height) {
                c.placeRelative(0, 0)
                d.placeRelative(0, c.height + gap)
            }
        }
    }
}

/** Static panel for the catalog: the open dialog drawn in place, without a window or scrim. */
@Composable
internal fun EwmDialogPanel(
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: EwmGlyph? = null,
) {
    DialogPanel(modifier, title, text, icon, remember { FocusRequester() }, confirmButton, dismissButton)
}
