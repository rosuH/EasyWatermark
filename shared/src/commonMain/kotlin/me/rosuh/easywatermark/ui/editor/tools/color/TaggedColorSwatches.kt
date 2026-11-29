package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_custom
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatch_custom_value
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_swatches_label
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchFill
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.kit.content.ewmHexOf
import me.rosuh.easywatermark.ui.kit.foundation.EwmGridPos
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingAnchor
import me.rosuh.easywatermark.ui.kit.foundation.ewmRovingItem
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmRovingFocus
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * `EwmColorSwatches` laid out cell by cell with the kit's public `EwmColorSwatch`, for one reason:
 * every cell must carry a test tag (`colorSwatch-<ARGB>`, `colorSwatch-custom`, which L1, the iOS UI
 * tests, agent scripts and `docs/testmap/map.yaml` name) and the kit group has no per-cell tag hook.
 * Same arrangement, names, roving focus and selection as the kit group (Touch 4 × 2 of 48 targets,
 * Pointer one row `space-4` apart). Drop this for the kit group once it takes an `itemTestTag`.
 */
@Composable
internal fun TaggedColorSwatches(
    selected: EwmSwatch?,
    customColor: Color?,
    onSelect: (EwmSwatch) -> Unit,
    cellTag: (EwmSwatch) -> String,
    modifier: Modifier = Modifier,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val count = EwmSwatchPresets.Count + 1
    val selectedIndex = when (selected) {
        is EwmSwatch.Preset -> selected.index.coerceIn(0, EwmSwatchPresets.Count - 1)
        EwmSwatch.Custom -> EwmSwatchPresets.Count
        null -> -1
    }
    val columns = if (pointer) count else TouchColumns
    val positions = remember(columns) { List(count) { EwmGridPos(it / columns, it % columns) } }
    val roving = rememberEwmRovingFocus(count, ewmRovingAnchor(selectedIndex, count))
    val customName = if (customColor != null) {
        stringResource(Res.string.ewm_content_swatch_custom_value, "#" + ewmHexOf(customColor))
    } else {
        stringResource(Res.string.ewm_content_swatch_custom)
    }
    val names = EwmSwatchPresets.names.map { stringResource(it) } + customName
    val groupLabel = stringResource(Res.string.ewm_content_swatches_label)
    val colors = EwmTheme.colors
    val swatchAt: (Int) -> EwmSwatch = { if (it < EwmSwatchPresets.Count) EwmSwatch.Preset(it) else EwmSwatch.Custom }

    @Composable
    fun cell(index: Int) {
        val swatch = swatchAt(index)
        EwmColorSwatch(
            fill = if (swatch is EwmSwatch.Preset) EwmSwatchFill.Solid(EwmSwatchPresets.color(colors, index)) else EwmSwatchFill.Custom(customColor),
            selected = index == selectedIndex,
            onClick = { onSelect(swatch) },
            contentDescription = names[index],
            modifier = Modifier.testTag(cellTag(swatch)).ewmRovingItem(roving, index, positions, onMove = { onSelect(swatchAt(it)) }),
        )
    }

    val group = modifier.selectableGroup().semantics { contentDescription = groupLabel }
    if (pointer) {
        Row(group, horizontalArrangement = Arrangement.spacedBy(EwmTheme.space.space4), verticalAlignment = Alignment.CenterVertically) {
            repeat(count) { cell(it) }
        }
    } else {
        Column(group) {
            repeat(count / TouchColumns) { row ->
                Row(Modifier.height(density.row), verticalAlignment = Alignment.CenterVertically) {
                    repeat(TouchColumns) { col ->
                        Box(Modifier.width(density.target), contentAlignment = Alignment.Center) { cell(row * TouchColumns + col) }
                    }
                }
            }
        }
    }
}

private const val TouchColumns = 4
