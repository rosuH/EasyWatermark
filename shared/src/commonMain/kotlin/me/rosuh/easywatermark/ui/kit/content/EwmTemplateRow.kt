package me.rosuh.easywatermark.ui.kit.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmInteractionGuard
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.overlays.EwmTooltipPopup
import me.rosuh.easywatermark.ui.kit.overlays.ewmTooltipTrigger
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmTooltipState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * TemplateRow (design system v21): one saved watermark text. Pressing the text applies it at once (no
 * confirm); [actions] sit at the end: the edit and delete `EwmIconButton`s (`edit`,
 * `delete`, `--small` on Pointer, labelled "编辑模板" / "删除模板"). Touch shows them always; Pointer shows
 * them while the row is hovered or holds keyboard focus (they stay in composition and reachable by Tab).
 *
 * The text keeps its line breaks and stops at [maxLines] (2) with an ellipsis; the row then shows
 * the full text in its own Tooltip on Pointer (only when the text is actually cut: a short text has
 * none), and screen readers always read the full text. Hover fills the whole row `hover`, pressing the
 * text fills it `pressed`; disabled (an export running) turns the text `ink-3` with no fill (disable the
 * action buttons the same way). A secondary click or a touch long-press calls [onContextMenu] with the
 * press in window coordinates (Menu 编辑 · 删除 at `EwmMenuAnchor.AtWindow`). No lines between rows:
 * the list spaces them. [EwmTemplateRowDefaults] builds the two actions; on Touch they stand `space-8`
 * apart, so the 48 targets touch and never overlap. [endPadding] is the room after them.
 */
@Composable
fun EwmTemplateRow(
    text: String,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = ContentGeometry.TemplateLines,
    onContextMenu: ((Offset) -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    interactionSource: MutableInteractionSource? = null,
    endPadding: Dp = if (LocalEwmDensity.current == EwmDensity.Pointer) EwmTheme.space.space2 else EwmTheme.space.space4,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val rowHover = remember { MutableInteractionSource() }
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val shape = RoundedCornerShape(density.radius)
    val rowHovered by rowHover.collectIsHoveredAsState()
    val applyHovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val applyFocused by source.collectIsFocusedAsState()
    var focusWithin by remember { mutableStateOf(false) }
    val hovered = rowHovered || applyHovered
    val ground by animateEwmColorAsState(
        when {
            !enabled -> Color.Transparent
            pressed -> colors.pressed
            hovered -> colors.hover
            else -> Color.Transparent
        },
    )
    val actionsShown = !pointer || hovered || focusWithin || applyFocused
    val display = templateDisplayText(text, maxLines)
    // Whether the drawn text is cut (lines dropped, or wrapping past maxLines): only then the full
    // text gets a Tooltip, and only on Pointer (the touch long press is the row's menu).
    var cut by remember(display) { mutableStateOf(display != text) }
    val tooltip = rememberEwmTooltipState(enabled && pointer && cut)
    val actionsAlpha by animateFloatAsState(if (actionsShown) 1f else 0f, ewmTween(EwmTheme.motion.durFast), label = "ewm-template-actions")
    Row(
        modifier
            .fillMaxWidth()
            .hoverable(rowHover)
            .onFocusChanged { focusWithin = it.hasFocus }
            .heightIn(min = density.row)
            .height(IntrinsicSize.Min)
            .background(ground, shape)
            .padding(end = endPadding),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (onContextMenu != null) {
                        Modifier.ewmContextMenuTrigger(enabled, inWindow = true, onOpen = onContextMenu)
                    } else {
                        Modifier
                    },
                )
                .ewmTooltipTrigger(tooltip, enabled && pointer && cut, touchLongPress = false)
                .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onApply)
                .ewmInteractionGuard(source)
                // The name is the whole template; the drawn text may be cut (two lines, "…").
                .semantics { contentDescription = text }
                // Inset: the list around the rows clips.
                .ewmFocusRing(source, shape, inset = true)
                .padding(
                    horizontal = EwmTheme.space.space8,
                    vertical = if (pointer) EwmTheme.space.space4 else EwmTheme.space.space12,
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            EwmText(
                display,
                Modifier.clearAndSetSemantics {},
                style = if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body,
                color = if (enabled) colors.ink else colors.ink3,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout ->
                    val last = layout.lineCount - 1
                    cut = display != text || layout.hasVisualOverflow || (last >= 0 && layout.isLineEllipsized(last))
                },
            )
            EwmTooltipPopup(tooltip, text, null)
        }
        Row(
            Modifier.alpha(actionsAlpha),
            horizontalArrangement = Arrangement.spacedBy(if (pointer) 0.dp else EwmTheme.space.space8),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/**
 * A TemplateRow while it is edited in place (the inspector; a new template is the same row placed first
 * with an empty [field]): [field] is the multi-line `EwmTextField` (ring on, Enter adds a
 * line), [actions] the "取消" and "完成" text Buttons (`--sm`, 完成 `--accent` and disabled while empty),
 * end-aligned under it. Esc should cancel: the host wires it on the field.
 */
@Composable
fun EwmTemplateRowEditor(
    field: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap = EwmTheme.space.space4
    Column(
        modifier.fillMaxWidth().padding(vertical = gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        field()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** The specified buttons of [EwmTemplateRow] and [EwmTemplateRowEditor] (TemplateRow page). */
object EwmTemplateRowDefaults {
    /** In [EwmTemplateRow.actions]: 编辑模板, `EwmIconButton(edit)`, `--small` on Pointer. */
    @Composable
    fun EditButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmIconButton(EwmIcons.Edit, label, onClick, modifier, size = EwmIconButtonSize.Small, enabled = enabled)
    }

    /** In [EwmTemplateRow.actions]: 删除模板, `EwmIconButton(delete)`, `--small` on Pointer. */
    @Composable
    fun DeleteButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmIconButton(EwmIcons.Delete, label, onClick, modifier, size = EwmIconButtonSize.Small, enabled = enabled)
    }

    /** In [EwmTemplateRowEditor.actions]: 取消, a `Text` sm Button (Esc does the same). */
    @Composable
    fun CancelButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.Text, size = EwmButtonSize.Sm)
    }

    /** In [EwmTemplateRowEditor.actions]: 完成, a `TextAccent` sm Button, disabled while the text is empty. */
    @Composable
    fun DoneButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.TextAccent, size = EwmButtonSize.Sm, enabled = enabled)
    }
}

/**
 * The template text as the row draws it: kept line breaks, at most [maxLines] of them; when the text
 * has more lines, the last kept one ends in "…" (a hard break alone never triggers the text ellipsis,
 * which only marks a line cut by wrapping). Wrapped lines are cut by the text's own ellipsis.
 */
internal fun templateDisplayText(text: String, maxLines: Int): String {
    val lines = text.lines()
    if (maxLines <= 0 || lines.size <= maxLines) return text
    return lines.take(maxLines).joinToString("\n").trimEnd() + "\u2026"
}
