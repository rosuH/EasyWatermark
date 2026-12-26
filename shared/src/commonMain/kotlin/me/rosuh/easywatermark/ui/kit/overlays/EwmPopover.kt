package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import me.rosuh.easywatermark.ui.ewmTestTagsAsResourceId
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmTheme

/** Popover page, private geometry (not a token): a confirmation is narrower than `popover-max`. */
private val ConfirmMaxWidth = 320.dp

/**
 * The pointer-only anchored panel (Popover page): the desktop font list and other anchored content.
 * No scrim; Esc and a press outside call [onDismissRequest] (a press outside does not take focus
 * back). Drive it with [expanded] so the exit fade plays.
 *
 * Place it in the same layout as its trigger (a `Box` around both): it opens `space-4` below the
 * trigger, start-aligned, flips above when there is no room and more room above, and stays
 * `space-8` inside the window. Or pass [anchorBounds] in window coordinates. Closed, it adds no
 * node to the layout it is placed in (no gap in a `spacedBy` column). Width at least the
 * anchor's, at most `popover-max`; height at most `popover-max-height` and the room on the side it
 * opens. On open, focus moves into the first focusable control of [header], else [body], else
 * [footer]; on close it returns to the trigger through the platform's focus owner.
 *
 * Parts: [header] and [footer] never scroll (search field / segmented source; one action, end
 * aligned). [body] is the only part that may scroll and the component does not scroll it: put a
 * `LazyColumn` or a `Modifier.verticalScroll` column there. [contentDescription] names the panel for screen
 * readers ("字体").
 */
@Composable
fun EwmPopover(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    anchorBounds: IntRect? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    // The layout it is placed in, as the popup reports it while open (no probe node of its own).
    var placedIn by remember { mutableStateOf<IntRect?>(null) }
    val room = rememberPopoverRoom(anchorBounds ?: placedIn)
    val focus = remember { FocusRequester() }
    PopoverLayer(expanded, onDismissRequest, anchorBounds, focus, onAnchorBounds = { if (it != placedIn) placedIn = it }) {
        PopoverParts(
            modifier
                .widthIn(min = min(room.anchorWidth, room.maxWidth), max = room.maxWidth)
                .heightIn(max = room.maxHeight)
                .focusRequester(focus)
                .semantics { paneTitle = contentDescription },
            header,
            footer,
            body,
        )
    }
}

/**
 * The desktop confirmation beside the button that asked (Popover page `--confirm`): [title] is a
 * question that names the action and the thing, [text] one sentence only when the result is not
 * obvious, then the actions at the end: [dismissButton] (a secondary md `EwmButton`, "取消") first,
 * [confirmButton] (a danger md `EwmButton` with the verb) last; they wrap, still end-aligned,
 * when there is no room. Focus goes to [dismissButton] on open. Each button's handler closes it.
 */
@Composable
fun EwmConfirmPopover(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    anchorBounds: IntRect? = null,
) {
    var placedIn by remember { mutableStateOf<IntRect?>(null) }
    val room = rememberPopoverRoom(anchorBounds ?: placedIn)
    val focus = remember { FocusRequester() }
    PopoverLayer(expanded, onDismissRequest, anchorBounds, focus, onAnchorBounds = { if (it != placedIn) placedIn = it }) {
        ConfirmParts(
            modifier
                .widthIn(max = min(ConfirmMaxWidth, room.maxWidth))
                .heightIn(max = room.maxHeight)
                .semantics { paneTitle = title },
            title,
            text,
            focus,
            confirmButton,
            dismissButton,
        )
    }
}

/**
 * [EwmConfirmPopover] with its specified buttons (Popover page `--confirm`, ADR-0046-D10):
 * [dismissText] ("取消", a secondary md button) first and focused on open, [confirmText] (the
 * verb) last as a [confirmVariant] md button ([EwmButtonVariant.Danger] for what cannot be undone,
 * [EwmButtonVariant.Primary] for a choice that only replaces something, as `EwmDialog` has it),
 * both end-aligned. [onConfirm] and [onDismiss] run the action and should close the popover;
 * [onDismiss] defaults to [onDismissRequest]. [confirmTestTag] / [dismissTestTag] tag the two
 * buttons (tests and the Maestro journeys in `e2e/flows/` match on tags, never on the localised labels).
 */
@Composable
fun EwmConfirmPopover(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = onDismissRequest,
    text: String? = null,
    anchorBounds: IntRect? = null,
    confirmVariant: EwmButtonVariant = EwmButtonVariant.Danger,
    confirmTestTag: String? = null,
    dismissTestTag: String? = null,
) {
    EwmConfirmPopover(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        title = title,
        confirmButton = {
            EwmButton(confirmText, onConfirm, confirmTestTag.asTestTag(), variant = confirmVariant, size = EwmButtonSize.Md)
        },
        dismissButton = {
            EwmButton(dismissText, onDismiss, dismissTestTag.asTestTag(), variant = EwmButtonVariant.Secondary, size = EwmButtonSize.Md)
        },
        modifier = modifier,
        text = text,
        anchorBounds = anchorBounds,
    )
}

/** How big a popover may be next to [anchor] in this window (guide 08 "位置", Popover page "高"). */
private class PopoverRoom(val anchorWidth: Dp, val maxWidth: Dp, val maxHeight: Dp)

@Composable
private fun rememberPopoverRoom(anchor: IntRect?): PopoverRoom {
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val gap = EwmTheme.space.space4
    val margin = EwmTheme.space.space8
    val size = EwmTheme.size
    return remember(anchor, window, density) {
        with(density) {
            val windowW = window.width.toDp()
            val windowH = window.height.toDp()
            val maxW = if (window.width > 0) min(size.popoverMax, windowW - margin * 2) else size.popoverMax
            val maxH = if (anchor != null && window.height > 0) {
                val below = windowH - margin - (anchor.bottom.toDp() + gap)
                val above = anchor.top.toDp() - gap - margin
                // The placement takes the side that fits, else the roomier one: capping at the
                // roomier side keeps the box inside whichever side it lands on.
                min(size.popoverMaxHeight, maxOf(below, above, 0.dp))
            } else {
                size.popoverMaxHeight
            }
            PopoverRoom(anchor?.width?.toDp() ?: 0.dp, maxOf(maxW, 0.dp), maxH)
        }
    }
}

@Composable
private fun PopoverLayer(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    explicitAnchor: IntRect?,
    focus: FocusRequester,
    onAnchorBounds: (IntRect) -> Unit,
    content: @Composable () -> Unit,
) {
    EwmAnchoredPopup(
        visible = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
        color = EwmTheme.colors.surface,
        modifier = Modifier.ewmTestTagsAsResourceId(),
        anchorRect = explicitAnchor,
        onAnchorBounds = onAnchorBounds,
    ) {
        val dismiss = rememberUpdatedState(onDismissRequest)
        // Bubbling, so a search field inside clears its query with Esc before Esc closes this.
        Box(Modifier.ewmOnUnhandledEscape { dismiss.value() }) { content() }
        LaunchedEffect(Unit) { focus.requestFocusSafely() }
    }
}

@Composable
private fun PopoverParts(
    modifier: Modifier,
    header: (@Composable () -> Unit)?,
    footer: (@Composable () -> Unit)?,
    body: @Composable ColumnScope.() -> Unit,
) {
    val space = EwmTheme.space
    Column(modifier) {
        if (header != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = space.space8, top = space.space8, end = space.space8, bottom = space.space4),
                horizontalArrangement = Arrangement.spacedBy(space.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) { header() }
        }
        Column(Modifier.weight(1f, fill = false).padding(space.space4), content = body)
        if (footer != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = space.space8, top = space.space4, end = space.space8, bottom = space.space8),
                horizontalArrangement = Arrangement.spacedBy(space.space8, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) { footer() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmParts(
    modifier: Modifier,
    title: String,
    text: String?,
    focus: FocusRequester,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val space = EwmTheme.space
    Column(modifier.padding(space.space16), verticalArrangement = Arrangement.spacedBy(space.space4)) {
        EwmText(title, style = EwmTheme.type.title)
        if (text != null) EwmText(text, style = EwmTheme.type.bodySm, color = EwmTheme.colors.ink2)
        FlowRow(
            Modifier.fillMaxWidth().padding(top = space.space12),
            horizontalArrangement = Arrangement.spacedBy(space.space8, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(space.space8),
        ) {
            Box(Modifier.focusRequester(focus)) { dismissButton() }
            confirmButton()
        }
    }
}

/** Static panel for the catalog: the open popover drawn in place, without a popup. */
@Composable
internal fun EwmPopoverPanel(
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    StaticLayer(modifier.widthIn(max = EwmTheme.size.popoverMax).heightIn(max = EwmTheme.size.popoverMaxHeight)) {
        PopoverParts(Modifier, header, footer, body)
    }
}

/** Static confirmation for the catalog. */
@Composable
internal fun EwmConfirmPopoverPanel(
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
) {
    StaticLayer(modifier.widthIn(max = ConfirmMaxWidth)) {
        ConfirmParts(Modifier, title, text, remember { FocusRequester() }, confirmButton, dismissButton)
    }
}

/** An anchored layer's box drawn in place: `surface`, `radius-lg`, `shadow-popover`. */
@Composable
internal fun StaticLayer(modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(EwmTheme.radius.radiusLg)
    Box(
        modifier
            .ewmShadow(EwmTheme.shadow.shadowPopover, shape)
            .background(EwmTheme.colors.surface, shape)
            .clip(shape),
    ) { content() }
}

/** Requests focus, ignoring a requester whose node is not attached (yet or any more). */
internal fun FocusRequester.requestFocusSafely() {
    runCatching { requestFocus() }
}
