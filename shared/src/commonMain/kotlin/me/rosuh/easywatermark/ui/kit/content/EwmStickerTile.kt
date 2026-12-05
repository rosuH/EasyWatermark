package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_importing
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_sticker_remove
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmBusyGlyph
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.containers.LabelFontStep
import me.rosuh.easywatermark.ui.kit.containers.LabelMinFontSize
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmSelectableIndication
import me.rosuh.easywatermark.ui.kit.inputs.EwmSelectionMark
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** A sticker tile's part in the library's manage mode (StickerGrid). */
enum class EwmStickerManage {
    /** Normal: the tile applies its sticker. */
    Off,

    /** Manage mode, one of the user's own stickers, not ticked: a checkbox with the empty round mark. */
    Unchecked,

    /** Manage mode, ticked: `selected` fill and the filled mark (no bar). */
    Checked,

    /** Manage mode, any other tile: `opacity-inert`, idle look, takes no input. */
    Inert,
}

/** How a tile is shaped: a square library cell, or a cell of the phone's single row (64 high, width shared). */
enum class EwmStickerTileShape { Square, Row }

/**
 * StickerTile (design system v21): one sticker in its cell. The art keeps its own shape, centred
 * with a 14 % margin ("contain"); never cropped, tinted or grounded. [applied] = `selected` fill and
 * the bar under it, the one sticker in use (a radio in the library's group); the name is for screen
 * readers and the Tooltip only, never drawn.
 *
 * Touch: tap applies (the library stays open); [onLongClick] (the user's own stickers) enters manage
 * mode, and the tile plays the long-press haptic itself (callers do not). Pointer: hovering one of
 * the user's stickers ([onRemove] or [onRemoveAt] non-null) shows the
 * `delete` badge on its top-end corner, which asks before deleting (the host anchors a Popover to
 * it); a secondary click calls [onContextMenu] with the pointer in window coordinates (Menu "删除"
 * at `EwmMenuAnchor.AtWindow`).
 *
 * A removable tile also offers "删除" without the badge (StickerTile "键盘与读屏用「删除」操作"): a
 * screen-reader custom action on both densities and, on Pointer, the Delete (or Backspace) key while
 * the tile has focus, outside manage mode. Each way calls [onRemoveAt] with what the confirmation
 * should stand against, in window coordinates: the badge's bounds for the badge, the tile's for the
 * key and the action (else [onRemove]).
 *
 * In manage mode ([manage] ≠ Off) the user's own stickers become checkboxes carrying [mark] (by
 * default the Checkbox `--mark`, [EwmSelectionMark], given whether the tile is ticked); every
 * other tile is Inert.
 * [busy] (an import in progress): `field` ground, the turning `busy` glyph, no input.
 */
@Composable
fun EwmStickerTile(
    art: Painter?,
    name: String,
    applied: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    manage: EwmStickerManage = EwmStickerManage.Off,
    busy: Boolean = false,
    shape: EwmStickerTileShape = EwmStickerTileShape.Square,
    onLongClick: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onContextMenu: ((Offset) -> Unit)? = null,
    mark: @Composable (checked: Boolean) -> Unit = { EwmSelectionMark(it) },
    interactionSource: MutableInteractionSource? = null,
    onRemoveAt: ((IntRect) -> Unit)? = null,
) {
    val remove: ((IntRect?) -> Unit)? = when {
        onRemoveAt != null -> { bounds -> if (bounds != null) onRemoveAt(bounds) else onRemove?.invoke() }
        onRemove != null -> { _ -> onRemove() }
        else -> null
    }
    StickerCell(
        special = false,
        applied = applied,
        onClick = onClick,
        contentDescription = name,
        modifier = modifier,
        manage = manage,
        busy = busy,
        shape = shape,
        onLongClick = onLongClick,
        onRemove = remove,
        onContextMenu = onContextMenu,
        mark = mark,
        interactionSource = interactionSource,
    ) { contentColor ->
        if (art != null) {
            Image(art, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

/** The three special tiles. [None] is a choice in the sticker group; [Import] and [All] are plain buttons. */
enum class EwmStickerActionKind(internal val glyph: EwmGlyph) {
    None(EwmIcons.None),
    Import(EwmIcons.Import),
    All(EwmIcons.AllStickers),
}

/**
 * The special tiles 无 · 导入 · 全部: `field` ground, the glyph (24 / 20) over a `label-sm` [label] that
 * may wrap to two lines; the glyph keeps its height either way (`ActionTileStack`). [selected] applies to [EwmStickerActionKind.None] only (no sticker: the glyph
 * and label turn `accent-text`, plus the bar). [contentDescription] overrides the label for screen
 * readers ("全部贴纸"). [inert] in manage mode.
 */
@Composable
fun EwmStickerActionTile(
    kind: EwmStickerActionKind,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    inert: Boolean = false,
    shape: EwmStickerTileShape = EwmStickerTileShape.Square,
    contentDescription: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    StickerCell(
        special = true,
        radio = kind == EwmStickerActionKind.None,
        applied = selected && kind == EwmStickerActionKind.None,
        onClick = onClick,
        contentDescription = contentDescription,
        modifier = modifier,
        manage = if (inert) EwmStickerManage.Inert else EwmStickerManage.Off,
        busy = false,
        shape = shape,
        interactionSource = interactionSource,
    ) { contentColor ->
        // The row tile is 64 high: its stack keeps the pointer's tight gap so two names fit (see ActionTileLabel).
        val tight = pointer || shape == EwmStickerTileShape.Row
        ActionTileStack(
            gap = if (tight) EwmTheme.space.space2 else EwmTheme.space.space4,
            glyph = {
                EwmIcon(
                    kind.glyph, LocalEwmDensity.current.icon, contentDescription = null,
                    modifier = Modifier.testTag(EwmStickerActionGlyphTag), tint = contentColor,
                )
            },
            label = { ActionTileLabel(label, contentColor) },
        )
    }
}

/** Test tag on a special tile's glyph (its height in the cell must not follow the name's lines). */
internal const val EwmStickerActionGlyphTag = "ewm-sticker-action-glyph"

/**
 * A special tile's glyph over its name. The glyph sits at the same height in every special tile of a
 * cell size, however many lines the name takes: where a one-line `label-sm` name would centre the
 * pair, raised only as far as two lines at the [LabelMinFontSize] floor need to fit under it (the
 * 64-high row tile; a roomy library cell keeps the centred place). The name gets the height left
 * under the glyph and the cell's inner width, centred across it.
 */
@Composable
private fun ActionTileStack(gap: Dp, glyph: @Composable () -> Unit, label: @Composable () -> Unit) {
    val base = EwmTheme.type.labelSm
    val lineRatio = base.lineHeight.value / base.fontSize.value
    Layout(content = { glyph(); label() }, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val icon = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val gapPx = gap.roundToPx()
        // Font-scale aware: both heights come from sp.
        val oneLine = base.lineHeight.toPx()
        val twoAtFloor = ceil(2 * (LabelMinFontSize.value * lineRatio).sp.toPx()).toInt()
        val bounded = constraints.hasBoundedHeight
        val iconTop = if (bounded) {
            val centred = ((constraints.maxHeight - icon.height - gapPx - oneLine) / 2f).toInt()
            minOf(centred, constraints.maxHeight - icon.height - gapPx - twoAtFloor).coerceAtLeast(0)
        } else {
            0
        }
        val labelTop = iconTop + icon.height + gapPx
        val labelMaxHeight = if (bounded) (constraints.maxHeight - labelTop).coerceAtLeast(0) else Constraints.Infinity
        val text = measurables[1].measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = labelMaxHeight))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(icon.width, text.width)
        val height = if (bounded) constraints.maxHeight else labelTop + text.height
        layout(width, height) {
            icon.place((width - icon.width) / 2, iconTop)
            text.place((width - text.width) / 2, labelTop)
        }
    }
}

/**
 * A special tile's name (StickerTile: `label-sm`, at most two lines, centred, never wider than the
 * cell's inner width). One line comes first: the name steps down to the ToolTabs floor while that
 * makes it fit on one line, and only then takes a second line, from `label-sm` down to the floor
 * again, within the height left under the glyph ([ActionTileStack]). Still too long at the floor
 * (another locale's long name in a narrow cell), it ends in "…". Line height scales with the step,
 * so shrunk lines need less height too. The full name stays the tile's accessible text.
 */
@Composable
private fun ActionTileLabel(label: String, color: Color) {
    val base = EwmTheme.type.labelSm
    // An em line height follows the stepped font size, so two shrunk lines need less height too.
    val style = base.copy(lineHeight = (base.lineHeight.value / base.fontSize.value).em)
    EwmText(
        label,
        style = style,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        autoSize = OneLineFirstAutoSize(minFontSize = LabelMinFontSize, maxFontSize = base.fontSize, stepSize = LabelFontStep),
    )
}

/**
 * [ActionTileLabel]'s step-down: the largest step from [maxFontSize] down to [minFontSize] at which the
 * name fits on one line, else the largest at which it fits on the text's lines (two), else the floor,
 * where the overflow's "…" marks the cut. "Fits" means nothing cut: no visual overflow and no
 * ellipsized line.
 */
private class OneLineFirstAutoSize(
    private val minFontSize: TextUnit,
    private val maxFontSize: TextUnit,
    private val stepSize: TextUnit,
) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        val steps = buildList {
            var size = maxFontSize.value
            while (size >= minFontSize.value - StepEpsilon) {
                add(size.sp)
                size -= stepSize.value
            }
        }
        return steps.firstOrNull { performLayout(constraints, text, it).fitsWithin(lines = 1) }
            ?: steps.firstOrNull { performLayout(constraints, text, it).fitsWithin(lines = Int.MAX_VALUE) }
            ?: minFontSize
    }

    override fun equals(other: Any?): Boolean =
        other is OneLineFirstAutoSize && other.minFontSize == minFontSize && other.maxFontSize == maxFontSize && other.stepSize == stepSize

    override fun hashCode(): Int = (minFontSize.hashCode() * 31 + maxFontSize.hashCode()) * 31 + stepSize.hashCode()
}

private const val StepEpsilon = 0.01f

private fun TextLayoutResult.fitsWithin(lines: Int): Boolean =
    lineCount <= lines && !hasVisualOverflow && (0 until lineCount).none { isLineEllipsized(it) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerCell(
    special: Boolean,
    applied: Boolean,
    onClick: () -> Unit,
    contentDescription: String?,
    modifier: Modifier,
    manage: EwmStickerManage,
    busy: Boolean,
    shape: EwmStickerTileShape,
    radio: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onRemove: ((IntRect?) -> Unit)? = null,
    onContextMenu: ((Offset) -> Unit)? = null,
    mark: (@Composable (Boolean) -> Unit)? = null,
    interactionSource: MutableInteractionSource?,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val wrapperSource = remember { MutableInteractionSource() }
    val colors = EwmTheme.colors
    val density = LocalEwmDensity.current
    val cellShape = RoundedCornerShape(EwmTheme.radius.radiusMd)
    val inert = manage == EwmStickerManage.Inert
    val checkable = manage == EwmStickerManage.Unchecked || manage == EwmStickerManage.Checked
    val checked = manage == EwmStickerManage.Checked
    val enabled = !inert && !busy
    // The applied highlight belongs to normal mode only: inert tiles keep their idle look.
    val showApplied = applied && manage == EwmStickerManage.Off
    val filled = showApplied || checked
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val rest = when {
        busy || special -> colors.field
        else -> Color.Transparent
    }
    val ground by animateEwmColorAsState(rest, EwmTheme.motion.durQuick)
    val contentTarget = when {
        showApplied && radio -> colors.accentText
        enabled && (hovered || pressed) && !filled -> colors.ink
        else -> colors.ink2
    }
    val contentColor by animateEwmColorAsState(contentTarget, EwmTheme.motion.durQuick)
    val alpha by animateFloatAsState(if (inert) EwmTheme.opacity.opacityInert else 1f, ewmTween(EwmTheme.motion.durQuick), label = "ewm-sticker-inert")
    // The tile's ground (pressed, then applied or checked) is one continuous colour through a tap. A
    // plain button tile (not radio, not checkable) never selects itself, so its press lets go at once.
    val indication = rememberEwmSelectableIndication(
        cellShape,
        filled,
        if (enabled) EwmStateLayer.Neutral else EwmStateLayer.None,
        holdOnRelease = radio || checkable,
    )
    val importing = stringResource(Res.string.ewm_content_sticker_importing)
    val removeLabel = stringResource(Res.string.ewm_content_sticker_remove)
    // Delete without the badge: the screen-reader action (both densities) and the Delete key on a
    // focused tile (Pointer), outside manage mode; the confirmation stands against the tile.
    val removable = onRemove != null && manage == EwmStickerManage.Off && !busy
    var cellBounds by remember { mutableStateOf<IntRect?>(null) }
    var badgeBounds by remember { mutableStateOf<IntRect?>(null) }
    // A press on the badge keeps it until the release: a platform that reports the pointer leaving
    // the tile as the press starts (iOS) must not take the badge away before its click lands.
    var badgePressed by remember { mutableStateOf(false) }
    val haptics = currentEwmHaptics()

    val gesture = when {
        checkable -> Modifier.toggleable(checked, source, indication = null, role = Role.Checkbox) { onClick() }
            .ewmInteractionGuard(source)
        onLongClick != null && enabled && radio -> Modifier
            .semantics { selected = showApplied }
            // The long-press haptic comes from the window's haptics (guide 05 "长按"), not Compose's own.
            .combinedClickable(
                source,
                indication = null,
                role = Role.RadioButton,
                onLongClick = {
                    haptics.perform(EwmHapticEvent.LongPress)
                    onLongClick()
                },
                hapticFeedbackEnabled = false,
                onClick = onClick,
            )
            .ewmInteractionGuard(source)
        radio -> Modifier.selectable(showApplied, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .ewmInteractionGuard(source)
        else -> Modifier.combinedClickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmInteractionGuard(source)
    }
    val cellSize = when (shape) {
        EwmStickerTileShape.Square -> Modifier.fillMaxWidth().aspectRatio(1f).heightIn(min = density.target)
        EwmStickerTileShape.Row -> Modifier.fillMaxWidth().widthIn(min = density.target).height(ContentGeometry.StickerRowHeight)
    }

    Box(modifier.hoverable(wrapperSource)) {
        val wrapperHovered by wrapperSource.collectIsHoveredAsState()
        BoxWithConstraints(
            Modifier
                .then(
                    if (onContextMenu != null) {
                        // Touch long press is the tile's own (manage mode); only the right click opens the menu.
                        Modifier.ewmContextMenuTrigger(enabled, touchLongPress = false, inWindow = true, onOpen = onContextMenu)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (removable && density == EwmDensity.Pointer) {
                        Modifier.onKeyEvent { event ->
                            val delete = event.key == Key.Delete || event.key == Key.Backspace
                            if (delete && event.type == KeyEventType.KeyDown) onRemove?.invoke(cellBounds)
                            delete
                        }
                    } else {
                        Modifier
                    },
                )
                .then(gesture)
                .onGloballyPositioned { cellBounds = it.boundsInWindow().roundToIntRect() }
                .semantics {
                    if (contentDescription != null) this.contentDescription = contentDescription
                    if (busy) stateDescription = importing
                    if (inert) disabled()
                    if (removable) customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove?.invoke(cellBounds); true })
                }
                .then(cellSize)
                .alpha(alpha)
                .ewmFocusRing(source, cellShape, inset = true)
                .background(ground, cellShape)
                .indication(source, indication),
            contentAlignment = Alignment.Center,
        ) {
            val pad: Dp = when {
                special && shape == EwmStickerTileShape.Row -> EwmTheme.space.space2
                special -> EwmTheme.space.space4
                shape == EwmStickerTileShape.Row -> EwmTheme.space.space4
                else -> maxWidth * ContentGeometry.StickerArtInset
            }
            val padV: Dp = when {
                special -> EwmTheme.space.space4
                shape == EwmStickerTileShape.Row -> EwmTheme.space.space8
                else -> maxWidth * ContentGeometry.StickerArtInset
            }
            // A special tile of the 64-high row keeps its name clear of the selection bar (space-4 above
            // the edge): the content ends space-8 above the edge and starts space-2 below the top.
            val rowSpecial = special && shape == EwmStickerTileShape.Row
            val padTop = if (rowSpecial) EwmTheme.space.space2 else padV
            val padBottom = if (rowSpecial) EwmTheme.space.space8 else padV
            Box(Modifier.fillMaxSize().padding(start = pad, end = pad, top = padTop, bottom = padBottom), contentAlignment = Alignment.Center) {
                if (busy) {
                    EwmBusyGlyph(density.icon, tint = colors.ink2)
                } else {
                    content(contentColor)
                }
            }
            ContentSelectionBar(
                visible = showApplied,
                length = EwmTheme.space.space16,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = EwmTheme.space.space4),
            )
            if (checkable && mark != null) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = EwmTheme.space.space4, end = EwmTheme.space.space4)) { mark(checked) }
            }
        }
        if (onRemove != null && density == EwmDensity.Pointer && manage == EwmStickerManage.Off && !busy && (hovered || wrapperHovered || badgePressed)) {
            // The disc overhangs the corner by space-4; its 28 hit box is centred on the disc.
            val reach = EwmTheme.space.space4 + (EwmTheme.size.targetPointer - EwmTheme.size.iconPointer) / 2
            ContentRemoveBadge(
                EwmIcons.Delete,
                removeLabel,
                { onRemove(badgeBounds ?: cellBounds) },
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = reach, y = -reach)
                    .hoverable(wrapperSource)
                    .onGloballyPositioned { badgeBounds = it.boundsInWindow().roundToIntRect() }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            badgePressed = true
                            try {
                                waitForUpOrCancellation(PointerEventPass.Initial)
                            } finally {
                                badgePressed = false
                            }
                        }
                    },
            )
        }
    }
}
