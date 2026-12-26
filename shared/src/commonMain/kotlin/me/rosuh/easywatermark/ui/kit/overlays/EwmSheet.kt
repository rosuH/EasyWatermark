package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_overlays_close
import me.rosuh.easywatermark.ui.ewmTestTagsAsResourceId
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.ewmAnimateTo
import me.rosuh.easywatermark.ui.kit.foundation.ewmScrimEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmScrimExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.foundation.ewmSheetEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmSheetExit
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.theme.LocalMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import org.jetbrains.compose.resources.stringResource

/** Sheet page, private geometry (not tokens): the grabber bar. */
private val GrabberWidth = 32.dp
private val GrabberHeight = 4.dp

/** Guide 05 / Sheet page: a drag released past 30 % of the panel's height closes it. */
private const val DismissFraction = 0.3f

/**
 * Sheet page: whether a drag of [dragged] px on a panel [panelHeight] px tall closes it on release.
 */
internal fun ewmSheetDragDismisses(dragged: Float, panelHeight: Int): Boolean =
    panelHeight > 0 && dragged > panelHeight * DismissFraction

/**
 * The modal bottom sheet (Sheet page), used for one thing: export in dock-layout windows. It rises
 * from the bottom edge over a scrim; the body scrolls, the actions are pinned above the bottom
 * safe area. Drive it with [visible] so the exit plays.
 *
 * - [onDismissRequest] runs on: dragging the grabber or title down past 30 % of the panel height,
 *   a press on the scrim, system back / Esc. None of them work while [locked] (an export is
 *   running): the grabber hides and back is swallowed. [closeButton] is the header's close; the
 *   default is the specified one, [EwmSheetCloseButton] (`--strong` `close` "关闭", disabled
 *   while [locked], calling [onDismissRequest]): replace it only to tag or test it.
 * - [content] is the body, the only part that scrolls, and the component does not scroll it: put
 *   a `LazyColumn` or a `Modifier.verticalScroll` column there. [actions] are full-width lg
 *   `EwmButton`s, one primary at a time ("导出", or a secondary "取消导出" while locked), stacked
 *   `space-8` apart; put two in a `Row` with weights to sit them side by side.
 * - Width: the window, at most `dock-max`, centred. Height: hugs the content, at most the window
 *   less `space-48` below the top safe area. Focus goes to its first control and stays inside;
 *   when the sheet has gone it goes back to the kit button that opened it (Pointer, or keyboard
 *   input on touch).
 *
 * Built on the platform `Dialog` window rather than Material 3's `ModalBottomSheet`: the Sheet has
 * no text field (no IME work), the drag is a few lines of `draggable`, and only this way do the
 * guide 05 timings hold on all three platforms (`dur-sheet` tween, no spring, Reduced = cross-fade
 * without travel, Off = instant) together with the `shadow-sheet` token.
 */
@Composable
fun EwmSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    closeButton: @Composable () -> Unit = { EwmSheetCloseButton(onDismissRequest, enabled = !locked) },
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Driven by ewmAnimateTo below: timed by the motion policy, never cut by the platform's scale.
    val state = remember { SeekableTransitionState(false) }
    val gone = !visible && !state.currentState && !state.targetState
    // Sheet page "关闭": focus goes back to the control that opened it ("导出") once the sheet has
    // gone, on Pointer or when the keyboard is driving; a touch user's focus is the platform's.
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val inputModes = LocalInputModeManager.current
    // Per opening: the control whose own activation opened it, or none (a shortcut, a menu, the host).
    // Taken in the frame the opening composes, never an earlier click.
    val opener = remember { arrayOfNulls<EwmFocusReturnTarget>(1) }
    val wasVisible = remember { booleanArrayOf(false) }
    SideEffect {
        if (visible && !wasVisible[0]) opener[0] = EwmFocusReturn.take()
        wasVisible[0] = visible
    }
    LaunchedEffect(gone) {
        if (!gone) return@LaunchedEffect
        val back = opener[0]?.requester
        opener[0] = null
        if (back == null) return@LaunchedEffect
        if (pointer || inputModes.inputMode == InputMode.Keyboard) back.requestFocusSafely()
    }
    if (gone) return

    val dismiss by rememberUpdatedState(onDismissRequest)
    // Only a shown, unlocked sheet can be closed; a leaving one (its exit is playing) takes no input.
    val canDismiss by rememberUpdatedState(visible && !locked)
    EwmModalWindow(onBack = if (visible && !locked) onDismissRequest else null) {
        val transition = rememberTransition(state)
        LaunchedEffect(visible) { state.ewmAnimateTo(visible) }
        val focus = remember { FocusRequester() }
        val dur = EwmTheme.motion.durSheet
        var dragY by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(visible) { if (visible) dragY = 0f }

        Box(Modifier.fillMaxSize().ewmTestTagsAsResourceId()) {
            transition.AnimatedVisibility({ it }, enter = ewmScrimEnter(dur), exit = ewmScrimExit(dur)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(EwmTheme.colors.scrim)
                        .pointerInput(Unit) { detectTapGestures { if (canDismiss) dismiss() } },
                )
            }
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val maxPanelHeight = maxHeight - EwmTheme.space.space48
                transition.AnimatedVisibility({ it }, enter = ewmSheetEnter(), exit = ewmSheetExit()) {
                    SheetPanel(
                        modifier.graphicsLayer { translationY = dragY }.ewmInertWhile(!visible),
                        maxPanelHeight,
                        title,
                        locked,
                        visible,
                        focus,
                        dragY = { dragY },
                        onDrag = { dragY = it },
                        onDragDismiss = { if (canDismiss) dismiss() },
                        closeButton,
                        actions,
                        content,
                    )
                    // Here, not outside: BoxWithConstraints composes the panel during layout.
                    LaunchedEffect(Unit) { focus.requestFocusSafely() }
                }
            }
        }
    }
}

@Composable
private fun SheetPanel(
    modifier: Modifier,
    maxHeight: Dp,
    title: String,
    locked: Boolean,
    visible: Boolean,
    focus: FocusRequester,
    dragY: () -> Float,
    onDrag: (Float) -> Unit,
    onDragDismiss: () -> Unit,
    closeButton: @Composable () -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val radius = EwmTheme.radius.radiusXl
    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
    val policy = LocalMotionPolicy.current
    val motion = EwmTheme.motion
    val scope = rememberCoroutineScope()
    var panelHeight by remember { mutableIntStateOf(0) }
    val dismissible by rememberUpdatedState(visible && !locked)
    // The running settle-back, cancelled when a new drag starts so the two never both write the offset.
    var settle by remember { mutableStateOf<Job?>(null) }
    val drag = rememberDraggableState { delta ->
        settle?.cancel()
        onDrag((dragY() + delta).coerceAtLeast(0f))
    }
    fun settleBack() {
        settle?.cancel()
        // Going back to place is travel: Reduced and Off put the panel back at once (ADR-0044-D2).
        if (!motionAllowsTravel(policy)) {
            onDrag(0f)
            return
        }
        settle = scope.launch {
            animate(dragY(), 0f, animationSpec = ewmTween(policy, motion.durSheet, motion.easeStandard)) { v, _ -> onDrag(v) }
        }
    }
    // Locked mid-drag: the gesture is cancelled; the panel goes back, it never closes.
    LaunchedEffect(locked) { if (locked && dragY() != 0f) settleBack() }

    CompositionLocalProvider(LocalEwmContentColor provides colors.ink) {
        Column(
            modifier
                .widthIn(max = EwmTheme.size.dockMax)
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .onSizeChanged { panelHeight = it.height }
                .semantics { paneTitle = title }
                .ewmShadow(EwmTheme.shadow.shadowSheet, shape)
                .background(colors.surface, shape)
                .clip(shape)
                // Shields the scrim: a tap on text or padding in the panel must not fall through to
                // the scrim behind and close the sheet. Observes only; children still get every event.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .focusRequester(focus),
        ) {
            // Grabber and header together are the drag handle; the panel follows the finger with no easing.
            Column(
                Modifier
                    .fillMaxWidth()
                    .draggable(
                        drag,
                        Orientation.Vertical,
                        enabled = visible && !locked,
                        onDragStarted = { settle?.cancel() },
                        onDragStopped = {
                            // Also called when the gesture is cancelled (the sheet locked or left
                            // meanwhile): only a release on a shown, unlocked sheet closes it.
                            if (dismissible && ewmSheetDragDismisses(dragY(), panelHeight)) {
                                // Leaves from where it is: the exit slide starts at the dragged offset.
                                onDragDismiss()
                            } else {
                                settleBack()
                            }
                        },
                    ),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = space.space8)
                        .size(GrabberWidth, GrabberHeight)
                        .alpha(if (locked) 0f else 1f)
                        .background(colors.lineStrong, RoundedCornerShape(EwmTheme.radius.radiusFull)),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = EwmTheme.size.barTouch)
                        // The close glyph's ink ends near the content's edge, as in the dock's library header.
                        .padding(start = space.space16, end = space.space4),
                    horizontalArrangement = Arrangement.spacedBy(space.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EwmText(title, Modifier.weight(1f).semantics { heading() }, style = EwmTheme.type.title)
                    closeButton()
                }
            }
            Column(
                Modifier.weight(1f, fill = false).padding(start = space.space16, end = space.space16, bottom = space.space8),
                content = content,
            )
            if (actions != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = space.space16, top = space.space8, end = space.space16, bottom = space.space16)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(space.space8),
                    content = actions,
                )
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

/**
 * The Sheet header's close (Sheet page): `EwmIconButton(close, Strong)` named "关闭"; [enabled]
 * false while the sheet is locked (an export runs).
 */
@Composable
fun EwmSheetCloseButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    EwmIconButton(
        EwmIcons.Close,
        stringResource(Res.string.ewm_overlays_close),
        onClick,
        modifier,
        variant = EwmIconButtonVariant.Strong,
        enabled = enabled,
    )
}

/** Static panel for the catalog: the open sheet drawn in place, without a window or scrim. */
@Composable
internal fun EwmSheetPanel(
    title: String,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    closeButton: @Composable () -> Unit = { EwmSheetCloseButton({}, enabled = !locked) },
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SheetPanel(
        modifier,
        EwmTheme.size.dockMax,
        title,
        locked,
        true,
        remember { FocusRequester() },
        dragY = { 0f },
        onDrag = {},
        onDragDismiss = {},
        closeButton,
        actions,
        content,
    )
}
