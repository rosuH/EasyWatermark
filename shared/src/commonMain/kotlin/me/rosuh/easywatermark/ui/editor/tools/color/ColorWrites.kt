package me.rosuh.easywatermark.ui.editor.tools.color

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.ui.editor.tools.EditorToolPanelContext
import me.rosuh.easywatermark.ui.editor.tools.derived
import me.rosuh.easywatermark.ui.kit.content.EwmSwatchPresets
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * The colour tool's reading and writing, shared by the dock panel ([ColorToolPanel]) and the
 * inspector group ([ColorInspectorGroup]).
 *
 * Writes `WatermarkConfigChange.Color` with an opaque ARGB int, every drag frame included (the host
 * conflates persistence, as for sliders); a value equal to the last one asked for (or, with nothing
 * pending, to the stored colour) is not sent. A preset is the same int the old swatches wrote (the
 * `preset-*` tokens are `DefaultTextColorPalette`).
 *
 * ADR-0046-D6 (no alpha), lead's ruling on its open point: a stored colour with alpha below 255 is
 * shown and edited as its opaque colour and rewritten (opaque) only when the user changes the colour.
 */
@Stable
internal class ColorWrites(
    /** The stored colour made opaque: what the picker, the hex value and the selection show. */
    val shown: Color,
    /** The seven presets as opaque ARGB ints, in swatch order. */
    val presets: List<Int>,
    /** The preset equal to the shown colour, or -1 (a custom colour: no preset selected). */
    val presetIndex: Int,
    /** The custom well's colour: the shown colour when it is custom, else the last custom one this session, or null. */
    val customColor: Color?,
    private val writeColor: (argb: Int, custom: Boolean) -> Unit,
    private val applyCustom: () -> Unit,
) {
    /** Apply preset [index]. */
    fun preset(index: Int) = writeColor(presets[index], false)

    /** Apply a colour from the picker or the hex value; it becomes the custom well's colour. */
    fun custom(color: Color) = writeColor(color.toArgb(), true)

    /** Apply the custom well's remembered colour (nothing when the well is empty). */
    fun customWell() = applyCustom()

    /** The old swatch tag of preset [index]: `colorSwatch-<AARRGGBB>` (tests, testmap, the Maestro journeys in `e2e/flows/`). */
    fun presetTag(index: Int): String = "colorSwatch-" + argbTag(presets[index])

    companion object {
        /** The custom well's tag, kept from the old option. */
        const val CustomTag = "colorSwatch-custom"
    }
}

@Composable
internal fun rememberColorWrites(context: EditorToolPanelContext): ColorWrites {
    val stored = context.derived { waterMark.textColor }
    val shown = Color(opaque(stored))
    val colors = EwmTheme.colors
    val presets = remember(colors) { List(EwmSwatchPresets.Count) { opaque(EwmSwatchPresets.color(colors, it).toArgb()) } }
    val presetIndex = presets.indexOf(opaque(stored))
    // The custom well remembers the last custom colour for the editor session (shell memory), so
    // preset → another tool → back finds it again (ColorSwatches "自定义格"). A custom colour held
    // by the watermark is that colour.
    val memory = context.memory
    LaunchedEffect(stored, presetIndex < 0) { if (presetIndex < 0) memory.customColor = opaque(stored) }
    val customColor = if (presetIndex < 0) shown else memory.customColor?.let { Color(it) }
    val latestStored by rememberUpdatedState(stored)
    val onConfigChange by rememberUpdatedState(context.events.onConfigChange)
    val requests = remember { ColorRequests() }
    // The host publishes requests in order. Its colour reaching the last one, or a colour this
    // tool never asked for (another writer), ends the wait; an older request landing does not.
    LaunchedEffect(stored) { requests.published(stored) }
    val write: (Int, Boolean) -> Unit = { argb, custom ->
        val next = opaque(argb)
        if (custom) memory.customColor = next
        // Against the last colour asked for, not the host's: dragging A → B → A before B is
        // published must still send the final A.
        if (next != (requests.last ?: latestStored)) {
            requests.ask(next)
            onConfigChange(WatermarkConfigChange.Color(next))
        }
    }
    return ColorWrites(
        shown = shown,
        presets = presets,
        presetIndex = presetIndex,
        customColor = customColor,
        writeColor = write,
        applyCustom = { memory.customColor?.let { write(it, true) } },
    )
}

private fun opaque(argb: Int): Int = argb or OpaqueAlpha

/** The old swatch tag body: eight upper-case hex digits, alpha first (`FFFFB800`). */
private fun argbTag(argb: Int): String = (argb.toLong() and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0')

private const val OpaqueAlpha = 0xFF shl 24

/** The colours the tool asked the host for and has not seen published yet. */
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
