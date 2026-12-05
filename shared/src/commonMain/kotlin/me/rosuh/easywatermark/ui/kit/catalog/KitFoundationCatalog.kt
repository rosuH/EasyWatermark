package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import me.rosuh.easywatermark.ui.kit.foundation.EwmAnchoredPopup
import me.rosuh.easywatermark.ui.kit.foundation.EwmPopupAlign
import me.rosuh.easywatermark.ui.kit.foundation.EwmPopupSide
import me.rosuh.easywatermark.ui.kit.foundation.EwmPreviewState
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.kit.foundation.ewmShadow
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource
import me.rosuh.easywatermark.ui.theme.EwmShadowSpec
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/** The foundation's own sections: what the component sections are built from. */
val kitFoundationCatalog: List<EwmCatalogSection> = listOf(
    EwmCatalogSection("Foundation · type (EwmText)") { TypeSample() },
    EwmCatalogSection("Foundation · press, hover, focus (EwmIndication, ewmFocusRing)") { StatesSample() },
    EwmCatalogSection("Foundation · shadows (ewmShadow)") { ShadowSample() },
    EwmCatalogSection("Foundation · anchored popup (EwmAnchoredPopup)") { PopupSample() },
)

@Composable
private fun TypeSample() {
    val t = EwmTheme.type
    val styles: List<Pair<String, TextStyle>> = listOf(
        "display" to t.display, "title" to t.title, "body" to t.body, "body-sm" to t.bodySm,
        "action" to t.action, "action-sm" to t.actionSm, "label" to t.label, "label-sm" to t.labelSm,
        "caption" to t.caption, "value 0123456789" to t.value, "value-sm 0123456789" to t.valueSm,
    )
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space4)) {
        styles.forEach { (name, style) -> EwmText("$name  简单水印 Aa", style = style) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatesSample() {
    val colors = EwmTheme.colors
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            StateBox("field", colors.field, EwmStateLayer.Neutral, shape)
            StateBox("hover", colors.field, EwmStateLayer.Neutral, shape, EwmPreviewState.Hovered)
            StateBox("pressed", colors.field, EwmStateLayer.Neutral, shape, EwmPreviewState.Pressed)
            StateBox("focus", colors.field, EwmStateLayer.Neutral, shape, EwmPreviewState.Focused)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            StateBox("accent", colors.accent, EwmStateLayer.Accent, shape, ink = colors.onAccent)
            StateBox("hover", colors.accent, EwmStateLayer.Accent, shape, EwmPreviewState.Hovered, ink = colors.onAccent)
            StateBox("pressed", colors.accent, EwmStateLayer.Accent, shape, EwmPreviewState.Pressed, ink = colors.onAccent)
            StateBox("selected", colors.selected, EwmStateLayer.None, shape, EwmPreviewState.Hovered, ink = colors.accentText)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
            StateBox("inset ring", colors.field, EwmStateLayer.Neutral, shape, EwmPreviewState.Focused, inset = true)
            StateBox("full", colors.field, EwmStateLayer.Neutral, CircleShape, EwmPreviewState.Focused)
            StateBox("live", colors.field, EwmStateLayer.Neutral, shape)
        }
    }
}

@Composable
private fun StateBox(
    label: String,
    ground: Color,
    layer: EwmStateLayer,
    shape: RoundedCornerShape,
    vararg states: EwmPreviewState,
    ink: Color = EwmTheme.colors.ink,
    inset: Boolean = false,
) {
    val source = if (states.isEmpty()) remember { MutableInteractionSource() } else rememberEwmPreviewInteractionSource(*states)
    Box(
        Modifier
            .clickable(source, indication = null, role = Role.Button) {}
            .ewmMinimumTarget()
            .ewmFocusRing(source, shape, inset = inset)
            .background(ground, shape)
            .indication(source, rememberEwmIndication(shape, layer))
            .padding(horizontal = EwmTheme.space.space16, vertical = EwmTheme.space.space8),
        contentAlignment = Alignment.Center,
    ) {
        EwmText(label, style = EwmTheme.type.actionSm, color = ink)
    }
}

@Composable
private fun ShadowSample() {
    val shadows = EwmTheme.shadow
    val shape = RoundedCornerShape(EwmTheme.radius.radiusLg)
    Row(
        Modifier.background(EwmTheme.colors.stage).padding(EwmTheme.space.space48),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space48),
    ) {
        ShadowBox("shadow-popover", shadows.shadowPopover, shape)
        ShadowBox("shadow-sheet", shadows.shadowSheet, RoundedCornerShape(topStart = EwmTheme.radius.radiusXl, topEnd = EwmTheme.radius.radiusXl))
        ShadowBox("shadow-dialog", shadows.shadowDialog, RoundedCornerShape(EwmTheme.radius.radiusXl))
    }
}

@Composable
private fun ShadowBox(label: String, spec: EwmShadowSpec, shape: RoundedCornerShape) {
    Box(
        Modifier
            .size(EwmTheme.size.dockPanel)
            .ewmShadow(spec, shape)
            .background(EwmTheme.colors.surface, shape)
            .padding(EwmTheme.space.space12),
    ) { EwmText(label, style = EwmTheme.type.labelSm) }
}

@Composable
private fun PopupSample() {
    Row(horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space12)) {
        PopupTrigger("Below, start", EwmPopupSide.Below, EwmPopupAlign.Start)
        PopupTrigger("Above, centre", EwmPopupSide.Above, EwmPopupAlign.Center)
    }
}

@Composable
private fun PopupTrigger(label: String, side: EwmPopupSide, align: EwmPopupAlign) {
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LocalEwmDensity.current.radius)
    Box {
        Box(
            Modifier
                .clickable(source, indication = null, role = Role.Button) { open = !open }
                .ewmMinimumTarget()
                .ewmFocusRing(source, shape)
                .background(EwmTheme.colors.field, shape)
                .indication(source, rememberEwmIndication(shape))
                .padding(horizontal = EwmTheme.space.space16, vertical = EwmTheme.space.space8),
        ) { EwmText(label, style = EwmTheme.type.actionSm) }
        EwmAnchoredPopup(
            visible = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(EwmTheme.radius.radiusLg),
            color = EwmTheme.colors.surface,
            modifier = Modifier.widthIn(max = EwmTheme.size.popoverMax),
            side = side,
            align = align,
        ) {
            EwmText(
                "Anchored layer: space-4 from the trigger, flips when there is no room, stays space-8 inside the window.",
                Modifier.padding(EwmTheme.space.space16),
                style = EwmTheme.type.bodySm,
            )
        }
    }
}
