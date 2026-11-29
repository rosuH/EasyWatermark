package me.rosuh.easywatermark.ui.kit.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.ui.kit.foundation.EwmStateLayer
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.kit.foundation.animateEwmColorAsState
import me.rosuh.easywatermark.ui.kit.foundation.ewmFocusRing
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmIndication
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * One entry of the kit catalog: a component's variants and states, drawn statically so they can
 * be screenshotted beside the design-system card. Show hovered / pressed / focused with
 * [me.rosuh.easywatermark.ui.kit.foundation.rememberEwmPreviewInteractionSource].
 */
@Immutable
class EwmCatalogSection(val title: String, val content: @Composable () -> Unit)

/** Every registered section: the foundation's, then the four component groups' own lists. */
val ewmCatalogSections: List<EwmCatalogSection>
    get() = kitFoundationCatalog + kitInputsCatalog + kitOverlaysCatalog + kitContainersCatalog + kitContentCatalog

/**
 * Debug component catalog (not a product screen): the registered sections in a scrolling list,
 * with switches for the colour set, the input density and the reading direction. Desktop opens
 * it instead of the app with `-Dewm.catalog=true` or `EWM_CATALOG=1`.
 */
@Composable
fun EwmCatalogScreen(
    modifier: Modifier = Modifier,
    initialDensity: EwmDensity = EwmDensity.Touch,
    sections: List<EwmCatalogSection> = ewmCatalogSections,
) {
    var dark by rememberSaveable { mutableStateOf(true) }
    var pointer by rememberSaveable { mutableStateOf(initialDensity == EwmDensity.Pointer) }
    var rtl by rememberSaveable { mutableStateOf(false) }
    EwmTheme(
        colors = if (dark) EwmDarkColors else EwmLightColors,
        density = if (pointer) EwmDensity.Pointer else EwmDensity.Touch,
    ) {
        val colors = EwmTheme.colors
        val gutter = LocalEwmDensity.current.gutter
        CompositionLocalProvider(
            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            LocalEwmContentColor provides colors.ink,
        ) {
            Column(modifier.fillMaxSize().background(colors.stage)) {
                Row(
                    Modifier.fillMaxWidth().background(colors.surface).padding(gutter),
                    horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space16),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EwmText("Kit catalog", Modifier.weight(1f), style = EwmTheme.type.title)
                    CatalogChoice(listOf("Dark", "Light"), if (dark) 0 else 1) { dark = it == 0 }
                    CatalogChoice(listOf("Touch", "Pointer"), if (pointer) 1 else 0) { pointer = it == 1 }
                    CatalogChoice(listOf("LTR", "RTL"), if (rtl) 1 else 0) { rtl = it == 1 }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(gutter),
                    verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space24),
                ) {
                    items(sections, key = { it.title }) { section ->
                        Column(verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space8)) {
                            EwmText(section.title, style = EwmTheme.type.label, color = colors.ink2)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(colors.surface, RoundedCornerShape(EwmTheme.radius.radiusLg))
                                    .padding(gutter),
                            ) { section.content() }
                        }
                    }
                }
            }
        }
    }
}

/** The catalog's own switch: a plain segmented choice on the foundation (the kit's SegmentedControl may not exist yet). */
@Composable
private fun CatalogChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = EwmTheme.colors
    val track = RoundedCornerShape(LocalEwmDensity.current.radius)
    val segment = RoundedCornerShape(EwmTheme.radius.radiusSm)
    Row(
        Modifier.background(colors.field, track).padding(EwmTheme.space.space2).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space2),
    ) {
        options.forEachIndexed { index, label ->
            val source = remember { MutableInteractionSource() }
            val isSelected = index == selected
            val ground by animateEwmColorAsState(if (isSelected) colors.selected else colors.field, EwmTheme.motion.durQuick)
            val ink by animateEwmColorAsState(if (isSelected) colors.accentText else colors.ink2, EwmTheme.motion.durQuick)
            Box(
                Modifier
                    .selectable(isSelected, source, indication = null, role = Role.Tab) { onSelect(index) }
                    .heightIn(min = EwmTheme.size.controlSmPointer)
                    .ewmFocusRing(source, segment)
                    .background(ground, segment)
                    .indication(source, rememberEwmIndication(segment, if (isSelected) EwmStateLayer.None else EwmStateLayer.Neutral))
                    .padding(horizontal = EwmTheme.space.space12),
                contentAlignment = Alignment.Center,
            ) {
                EwmText(label, style = EwmTheme.type.labelSm, color = ink)
            }
        }
    }
}
