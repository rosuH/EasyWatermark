package me.rosuh.easywatermark.ui.kit.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.round
import kotlin.time.TimeSource
import me.rosuh.easywatermark.ui.ewmTestTagsAsResourceId
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/** Menu page, private geometry (not tokens): never narrower than this (or than the anchor) … */
private val MenuMinWidth = 160.dp

/** … and long labels wrap inside this. */
private val MenuMaxWidth = 320.dp

/** Menu page: letters typed within half a second count as one word for type-ahead. */
private const val TypeAheadWindowMs = 500L

/** Where an [EwmMenu] opens (Menu page "位置"). */
@Immutable
sealed interface EwmMenuAnchor {
    /** A dropdown: below the layout the menu is placed in (its trigger), start-aligned; above when there is no room. */
    data object Trigger : EwmMenuAnchor

    /** Below [rect], in window coordinates (e.g. from `onGloballyPositioned { it.boundsInWindow() }`). */
    data class Bounds(val rect: IntRect) : EwmMenuAnchor

    /**
     * A context menu at [position], in the coordinates of the layout the menu is placed in: what
     * [me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger] reports. Its start corner
     * sits at the point.
     */
    data class At(val position: Offset) : EwmMenuAnchor

    /**
     * A context menu at [position] in window coordinates: what the kit's rows and tiles report to
     * their `onContextMenu` (and `ewmContextMenuTrigger(inWindow = true)`), so the host may place
     * the menu anywhere.
     */
    data class AtWindow(val position: Offset) : EwmMenuAnchor
}

/**
 * A short list of commands opened at its trigger (Menu page): a right-click or dropdown on
 * Pointer, a long press on Touch. Fill it with [EwmMenuItem] and [EwmMenuSeparator]; the danger
 * item goes last, after a separator. One level only: the spec has no submenus.
 *
 * - Drive it with [expanded]; [onDismissRequest] runs on Esc, Tab, a press outside, a window
 *   resize, and after an item is chosen (the item's own handler runs first).
 * - Place it in the same layout as its trigger (a `Box` around both); [anchor] picks below the
 *   trigger, below a window rect, or at a point (`ewmContextMenuTrigger`, a row's `onContextMenu`). It stays `space-8`
 *   inside the window; width at least 160 and the anchor's, at most 320. Closed, it adds no node
 *   to the layout it is placed in (no gap in a `spacedBy` column).
 * - On open, focus goes to the checked item, else the first enabled one. Keys: ↑ ↓ move and wrap,
 *   Home / End, a typed letter jumps to the next item starting with it (letters within half a
 *   second form one word), Enter / Space choose. Disabled items are skipped. The pointer makes
 *   the item under it current.
 * - [contentDescription] names the menu for screen readers: the object it acts on ("照片 2").
 */
@Composable
fun EwmMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    anchor: EwmMenuAnchor = EwmMenuAnchor.Trigger,
    content: @Composable EwmMenuScope.() -> Unit,
) {
    // The layout it is placed in, as the popup reports it while open: no probe node of its own,
    // so a closed menu adds nothing to that layout's arrangement.
    var placedIn by remember { mutableStateOf<IntRect?>(null) }
    val anchorRect: IntRect? = when (anchor) {
        EwmMenuAnchor.Trigger, is EwmMenuAnchor.At -> null
        is EwmMenuAnchor.Bounds -> anchor.rect
        is EwmMenuAnchor.AtWindow -> IntRect(anchor.position.round(), IntSize.Zero)
    }
    val anchorWidthPx = when (anchor) {
        EwmMenuAnchor.Trigger -> placedIn?.width ?: 0
        is EwmMenuAnchor.Bounds -> anchor.rect.width
        is EwmMenuAnchor.At, is EwmMenuAnchor.AtWindow -> 0
    }

    // Menu page "关闭": a window resize closes it.
    val windowSize = LocalWindowInfo.current.containerSize
    val openedAt = remember(expanded) { windowSize }
    if (expanded && windowSize != openedAt) {
        LaunchedEffect(windowSize) { onDismissRequest() }
    }

    val scope = remember { EwmMenuScope() }
    scope.close = onDismissRequest
    EwmAnchoredPopup(
        visible = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
        color = EwmTheme.colors.surface,
        modifier = Modifier.ewmTestTagsAsResourceId(),
        anchorRect = anchorRect,
        anchorPoint = (anchor as? EwmMenuAnchor.At)?.position?.round(),
        onAnchorBounds = { if (it != placedIn) placedIn = it },
    ) {
        val anchorWidth = with(LocalDensity.current) { anchorWidthPx.toDp() }
        MenuColumn(
            scope,
            modifier.widthIn(min = min(maxOf(MenuMinWidth, anchorWidth), MenuMaxWidth), max = MenuMaxWidth),
            contentDescription,
            content,
        )
        LaunchedEffect(Unit) { scope.focusInitial() }
    }
}

/** What [EwmMenuItem] and [EwmMenuSeparator] need from their menu: closing and keyboard order. */
@Stable
class EwmMenuScope internal constructor() {
    internal var close: () -> Unit = {}
    internal val items = mutableListOf<MenuItemHandle>()
    private var typed = ""
    private var typedAt: TimeSource.Monotonic.ValueTimeMark? = null

    /** Enabled items in on-screen order. */
    private fun ordered(): List<MenuItemHandle> = items.filter { it.enabled }.sortedBy { it.top }

    internal fun focusInitial() {
        val list = ordered()
        (list.firstOrNull { it.checked } ?: list.firstOrNull())?.requester?.requestFocusSafely()
    }

    internal fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val list = ordered()
        val current = list.indexOfFirst { it.focused }
        fun focus(index: Int): Boolean {
            list.getOrNull(index)?.requester?.requestFocusSafely()
            return true
        }
        return when (event.key) {
            Key.DirectionDown -> list.isNotEmpty() && focus(if (current < 0) 0 else (current + 1) % list.size)
            Key.DirectionUp -> list.isNotEmpty() && focus(if (current <= 0) list.size - 1 else current - 1)
            Key.MoveHome -> list.isNotEmpty() && focus(0)
            Key.MoveEnd -> list.isNotEmpty() && focus(list.size - 1)
            Key.Tab -> {
                close()
                true
            }
            // Esc is left to the bubbling handler on the column, after any child that uses it.
            Key.Escape -> false
            else -> typeAhead(event, list, current)
        }
    }

    private fun typeAhead(event: KeyEvent, list: List<MenuItemHandle>, current: Int): Boolean {
        if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return false
        val code = event.utf16CodePoint
        if (code <= ' '.code) return false
        val now = TimeSource.Monotonic.markNow()
        val fresh = typedAt?.let { (now - it).inWholeMilliseconds > TypeAheadWindowMs } ?: true
        typed = if (fresh) code.toChar().toString() else typed + code.toChar()
        typedAt = now
        val target = ewmMenuTypeAheadTarget(list.map { it.label }, current, typed) ?: return true
        list[target].requester.requestFocusSafely()
        return true
    }
}

/**
 * Type-ahead (Menu page "键盘"): the index of the item [query] jumps to, case-insensitive, or
 * null. A one-letter query starts after [current], so repeating a letter cycles through the items
 * that begin with it; a longer query keeps [current] while it still matches.
 */
internal fun ewmMenuTypeAheadTarget(labels: List<String>, current: Int, query: String): Int? {
    if (labels.isEmpty() || query.isEmpty()) return null
    val start = if (query.length == 1) current + 1 else current.coerceAtLeast(0)
    for (step in labels.indices) {
        val i = ((start + step) % labels.size + labels.size) % labels.size
        if (labels[i].startsWith(query, ignoreCase = true)) return i
    }
    return null
}

internal class MenuItemHandle(val requester: FocusRequester) {
    var label: String = ""
    var enabled: Boolean = true
    var checked: Boolean = false
    var focused: Boolean = false
    var top: Float = 0f
}

@Composable
private fun MenuColumn(
    scope: EwmMenuScope,
    modifier: Modifier,
    label: String,
    content: @Composable EwmMenuScope.() -> Unit,
) {
    Column(
        modifier
            .width(IntrinsicSize.Max)
            .semantics {
                paneTitle = label
                isTraversalGroup = true
            }
            .onPreviewKeyEvent(scope::onKey)
            .ewmOnUnhandledEscape { scope.close() }
            .padding(EwmTheme.space.space4),
    ) { scope.content() }
}

/**
 * One command of an [EwmMenu]: optional leading [icon], [text], optional [shortcut] hint (shown on
 * Pointer only, `label-sm`, written left to right). [danger] colours text and icon `danger` (the
 * destructive item, last, after a separator). [checked] non-null makes it a dropdown option that
 * keeps a check column: the chosen one shows the check and `accent-text`. Disabled items are
 * `ink-3` and skipped by the keyboard. Choosing runs [onClick], then closes the menu.
 */
@Composable
fun EwmMenuScope.EwmMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: EwmGlyph? = null,
    shortcut: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    checked: Boolean? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = EwmTheme.colors
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(EwmTheme.radius.radiusMd)
    val handle = remember { MenuItemHandle(FocusRequester()) }
    SideEffect {
        handle.label = text
        handle.enabled = enabled
        handle.checked = checked == true
    }
    DisposableEffect(handle) {
        items += handle
        onDispose { items -= handle }
    }

    val focused by source.collectIsFocusedAsState()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // The keyboard's current item shares the hover ground (it also gets the inset ring).
    val current = focused && enabled && (keyboard || source is EwmPreviewInteractionSource)
    // From hover at zero alpha, not Transparent (black): the fade must not pass through a darker ground.
    val ground by animateEwmColorAsState(if (current) colors.hover else colors.hover.copy(alpha = 0f))
    val chosen = checked == true
    val ink = when {
        !enabled -> colors.ink3
        chosen -> colors.accentText
        danger -> colors.danger
        else -> colors.ink
    }
    val glyphTint = when {
        !enabled -> colors.ink3
        chosen -> colors.accentText
        danger -> colors.danger
        else -> colors.ink2
    }
    val choose = {
        onClick()
        close()
    }
    val gesture = if (checked != null) {
        Modifier.selectable(chosen, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = choose)
            .ewmInteractionGuard(source)
    } else {
        Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = choose)
            .ewmInteractionGuard(source)
    }
    Row(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { handle.top = it.positionInParent().y }
            .onFocusChanged { handle.focused = it.isFocused }
            .focusRequester(handle.requester)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        // The pointer makes the item under it the current one.
                        if (awaitPointerEvent().type == PointerEventType.Enter) handle.requester.requestFocusSafely()
                    }
                }
            }
            .then(gesture)
            .heightIn(min = if (pointer) EwmTheme.size.controlSmPointer else EwmTheme.size.rowTouch)
            .ewmFocusRing(source, shape, inset = true)
            .background(ground, shape)
            .indication(source, rememberEwmIndication(shape, if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None))
            .padding(
                horizontal = if (pointer) EwmTheme.space.space8 else EwmTheme.space.space12,
                vertical = EwmTheme.space.space4,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (pointer) EwmTheme.space.space12 else EwmTheme.space.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checked != null) {
            EwmIcon(EwmIcons.Check, density.icon, null, Modifier.alpha(if (chosen) 1f else 0f), tint = glyphTint)
        }
        if (icon != null) EwmIcon(icon, density.icon, null, tint = glyphTint)
        EwmText(text, Modifier.weight(1f), style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body, color = ink)
        if (shortcut != null && pointer) {
            EwmText(
                shortcut,
                Modifier.padding(start = EwmTheme.space.space16),
                style = EwmTheme.type.labelSm.copy(textDirection = TextDirection.Ltr),
                color = if (enabled) colors.ink2 else colors.ink3,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** A full-bleed 1 dp `line` between groups of items, `space-4` above and below. */
@Composable
fun EwmMenuScope.EwmMenuSeparator(modifier: Modifier = Modifier) {
    val bleed = EwmTheme.space.space4
    val line = EwmTheme.colors.line
    Box(
        modifier
            .padding(vertical = EwmTheme.space.space4)
            .fillMaxWidth()
            .height(EwmHairlineWidth)
            // Across the menu's own space-4 inset, edge to edge (the menu clips to its shape).
            .drawBehind {
                val b = bleed.toPx()
                drawRect(line, topLeft = Offset(-b, 0f), size = Size(size.width + 2 * b, size.height))
            },
    )
}

/** Static menu for the catalog: the open menu drawn in place, without a popup. */
@Composable
internal fun EwmMenuPanel(
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable EwmMenuScope.() -> Unit,
) {
    val scope = remember { EwmMenuScope() }
    StaticLayer(Modifier) {
        MenuColumn(scope, modifier.widthIn(min = MenuMinWidth, max = MenuMaxWidth), contentDescription, content)
    }
}
