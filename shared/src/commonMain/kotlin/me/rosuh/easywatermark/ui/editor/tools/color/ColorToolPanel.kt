package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_color_hex
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanel
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRowSpan
import me.rosuh.easywatermark.ui.kit.content.EwmColorPicker
import me.rosuh.easywatermark.ui.kit.content.EwmColorPickerLayout
import me.rosuh.easywatermark.ui.kit.content.EwmColorSwatches
import me.rosuh.easywatermark.ui.kit.content.EwmSwatch
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.kit.inputs.EwmHexField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/**
 * Color panel (EditorPhoneStyle "颜色", guide 07): the ColorPicker's dock layout filling the three
 * rows: the 4 × 2 swatches (seven presets, the custom well last) beside the saturation × value field,
 * the hue strip with the hex value (no chip: the colour already shows in the knob and the swatch).
 * Pointer has a single 28 swatch row that cannot stand beside the field, so there the swatches take
 * the first row and the picker (32 rows) the other two.
 *
 * Writes `WatermarkConfigChange.Color` with an opaque ARGB int, every drag frame included (the host
 * conflates persistence, as for sliders); a value equal to the last one asked for (or, with nothing
 * pending, to the stored colour) is not sent. A preset is
 * the same int the old swatches wrote (the `preset-*` tokens are `DefaultTextColorPalette`).
 *
 * ADR-0046-D6 (no alpha), lead's ruling on its open point: a stored colour with alpha below 255 is
 * shown and edited as its opaque colour and rewritten (opaque) only when the user changes the colour.
 *
 * Tags: `editorPanel-color-picker`, `editorPanel-color-swatches`, `editorPanel-color-hex`; each cell
 * keeps the old `colorSwatch-<AARRGGBB>` / `colorSwatch-custom`.
 */
object ColorToolPanel : EditorToolPanel {
    @Composable
    override fun ColumnScope.Rows(context: EditorToolPanelContext) {
        val stored = context.waterMark.textColor
        val shown = Color(opaque(stored))
        val presets = List(EwmSwatchPresets.Count) { opaque(EwmSwatchPresets.color(EwmTheme.colors, it).toArgb()) }
        val presetIndex = presets.indexOf(opaque(stored))
        // The custom well remembers the last custom colour for the editor session (shell memory), so
        // preset → another tool → back finds it again (ColorSwatches "自定义格"). A custom colour
        // held by the watermark is that colour.
        val memory = context.memory
        LaunchedEffect(stored, presetIndex < 0) { if (presetIndex < 0) memory.customColor = opaque(stored) }
        val customColor = if (presetIndex < 0) shown else memory.customColor?.let { Color(it) }
        val latestStored by rememberUpdatedState(stored)
        val onConfigChange by rememberUpdatedState(context.events.onConfigChange)
        val requests = remember { ColorRequests() }
        // The host publishes requests in order. Its colour reaching the last one, or a colour this
        // panel never asked for (another writer), ends the wait; an older request landing does not.
        LaunchedEffect(stored) { requests.published(stored) }
        fun write(argb: Int, custom: Boolean) {
            val next = opaque(argb)
            if (custom) memory.customColor = next
            // Against the last colour asked for, not the host's: dragging A → B → A before B is
            // published must still send the final A.
            if (next != (requests.last ?: latestStored)) {
                requests.ask(next)
                onConfigChange(WatermarkConfigChange.Color(next))
            }
        }

        val swatches: @Composable () -> Unit = {
            EwmColorSwatches(
                selected = if (presetIndex >= 0) EwmSwatch.Preset(presetIndex) else EwmSwatch.Custom,
                customColor = customColor,
                onSelect = { swatch ->
                    when (swatch) {
                        is EwmSwatch.Preset -> write(presets[swatch.index], custom = false)
                        // An empty well has nothing to apply; the picker beside it is the way in.
                        EwmSwatch.Custom -> memory.customColor?.let { write(it, custom = true) }
                    }
                },
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "swatches")),
                itemTestTag = { swatch ->
                    when (swatch) {
                        is EwmSwatch.Preset -> "colorSwatch-" + argbTag(presets[swatch.index])
                        EwmSwatch.Custom -> "colorSwatch-custom"
                    }
                },
            )
        }
        val hexLabel = stringResource(Res.string.editor_color_hex)
        val hex: @Composable () -> Unit = {
            EwmHexField(
                color = shown,
                onCommit = { write(it.toArgb(), custom = true) },
                contentDescription = hexLabel,
                modifier = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "hex")),
            )
        }
        val pickerTag = Modifier.testTag(EditorTestTags.panelControl(EditorTool.Color, "picker"))
        if (context.density == EwmDensity.Pointer) {
            EwmDockRow { swatches() }
            EwmDockRow(span = EwmDockRowSpan.Double) {
                EwmColorPicker(
                    color = shown,
                    onColorChange = { write(it.toArgb(), custom = true) },
                    onColorChangeFinished = {},
                    modifier = pickerTag.weight(1f),
                    layout = EwmColorPickerLayout.Dock,
                    hex = hex,
                )
            }
        } else {
            // One row holding all three: the picker's dock layout is two rows of field and a hue row.
            EwmDockRow {
                EwmColorPicker(
                    color = shown,
                    onColorChange = { write(it.toArgb(), custom = true) },
                    onColorChangeFinished = {},
                    modifier = pickerTag.weight(1f),
                    layout = EwmColorPickerLayout.Dock,
                    swatches = swatches,
                    hex = hex,
                )
            }
        }
    }

    private fun opaque(argb: Int): Int = argb or OpaqueAlpha

    /** The colours this panel asked the host for and has not seen published yet. */
    private class ColorRequests {
        /** The last colour asked for, or null when the host has caught up (then the host's colour is the baseline). */
        var last: Int? = null
        private val pending = mutableSetOf<Int>()

        fun ask(color: Int) {
            last = color
            pending += color
        }

        fun published(stored: Int) {
            val caughtUp = stored == last
            val foreign = stored !in pending
            if (caughtUp || foreign) {
                last = null
                pending.clear()
            }
        }
    }

    /** The old swatch tag body: eight upper-case hex digits, alpha first (`FFFFB800`). */
    private fun argbTag(argb: Int): String = (argb.toLong() and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0')

    private const val OpaqueAlpha = 0xFF shl 24
}
