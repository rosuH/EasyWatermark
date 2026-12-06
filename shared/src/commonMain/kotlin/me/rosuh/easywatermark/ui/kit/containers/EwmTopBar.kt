package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.cd_back
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.kit.foundation.ewmPixelSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/** The four bars of TopBar. */
enum class EwmTopBarVariant {
    /** Phone editor: back, (the filmstrip counter in compact short windows), add photos, export. On the stage, no ground. */
    Editor,

    /** Typing (phone): 取消 · centred title · 完成; the title wraps and the bar grows. */
    Typing,

    /** Desktop toolbar (inspector windows): back, add photos, the photo's file name and size, export. `surface`, hairline below. */
    Toolbar,

    /** A page (About, Licenses, gallery): back and title, or the title alone on the gutter. No ground. */
    Page,
}

/**
 * The photo in focus on the [EwmTopBarVariant.Toolbar]: its file name split into [stem] and
 * [extension] (the stem gives way, the extension stays; both null when the name is unknown, then
 * only the size shows) and its pixel size.
 */
@Immutable
data class EwmTopBarFile(
    val stem: String?,
    val extension: String?,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * The bar across the top of a view (design system v21, TopBar). One height per bar: `bar-touch`
 * 52 (touch) or `bar-pointer` 48 (pointer, and the toolbar always); it grows only when a title
 * wraps. Padding `space-8` at both ends plus [startInset] at the start (macOS traffic lights,
 * given by the window); gaps `space-8` touch, `space-4` pointer. The phone Editor bar (touch) lines
 * up by ink: the back button starts 4 earlier so the arrow's tip sits on the gutter like the
 * export fill, and 10 more stand before [primaryAction] so its fill is as far from the last
 * icon's ink as icon inks are apart. The bar has no state, no shadow and never changes ground on
 * scroll.
 *
 * Slots, each with its specified button in [EwmTopBarDefaults] (use those: they get the variant,
 * the size and the one-line label right):
 * - [navigation]: `EwmIconButton(Back, Strong)` (Typing: the `取消` text Button md).
 * - [action]: Editor `EwmIconButton(AddPhotos, Strong)`, then `EwmIconButton(About, Strong)` where the
 *   host keeps About; Toolbar the `添加图片` text Button md with its icon, asked for `iconOnly = true`
 *   when the toolbar gives way (the name then lives in its Tooltip and content description), then
 *   the same About.
 * - [primaryAction]: the one primary Button md `导出` with the export icon (Typing: `完成`, text
 *   accent, disabled while the text is empty). On an Editor bar with a [counter] it is asked for
 *   `iconOnly = true` in long languages at 320 (a 40 square, name kept for screen readers); so it
 *   is on an Editor bar with a [startInset] when what is left after the inset cannot hold it.
 * - [counter]: Editor in compact short windows, the Filmstrip counter `‹ 2 / 3 ›`, asked for
 *   `showCount = false` when the bar is short (the count stays for screen readers).
 *
 * Buttons in the bar never shrink, wrap or ellipsize: their labels must be one line
 * (`maxLines = 1, softWrap = false`). What gives way, in order: Toolbar ① the file stem shortens
 * to 80 ② [action] icon only ③ the pixel size goes ④ the stem shortens to nothing (the
 * extension stays); Editor with a counter ① the count ② [primaryAction] icon only; Editor with a
 * [startInset] and no counter: [primaryAction] icon only.
 *
 * A slot composed in both of its forms (full and compact) has only the chosen one measured and
 * placed; the other stays composed but unplaced, so tests should tag the forms apart.
 *
 * [title]: Typing (centred, wraps), Page (after back), and Toolbar (after back, as AboutDesktop's
 * merged title bar shows: then the [file] block is not drawn).
 */
@Composable
fun EwmTopBar(
    variant: EwmTopBarVariant,
    modifier: Modifier = Modifier,
    title: String? = null,
    file: EwmTopBarFile? = null,
    startInset: Dp = 0.dp,
    navigation: (@Composable () -> Unit)? = null,
    counter: (@Composable (showCount: Boolean) -> Unit)? = null,
    action: (@Composable (iconOnly: Boolean) -> Unit)? = null,
    primaryAction: (@Composable (iconOnly: Boolean) -> Unit)? = null,
) {
    val density = LocalEwmDensity.current
    val pointer = density == EwmDensity.Pointer
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val minHeight = if (variant == EwmTopBarVariant.Toolbar || pointer) EwmTheme.size.barPointer else EwmTheme.size.barTouch
    val gap = if (pointer) space.space4 else space.space8
    val ground = if (variant == EwmTopBarVariant.Toolbar) {
        Modifier
            .background(colors.surface)
            .ewmHairline(EwmEdge.Bottom, colors.line)
    } else {
        Modifier
    }
    val titleContent: (@Composable () -> Unit)? = title?.let {
        {
            val pad = when {
                variant == EwmTopBarVariant.Typing -> 0.dp
                navigation == null && action == null && primaryAction == null -> density.gutter - space.space8
                else -> space.space4
            }
            EwmText(
                it,
                Modifier.padding(horizontal = pad).semantics { heading() },
                style = EwmTheme.type.title,
                textAlign = if (variant == EwmTopBarVariant.Typing) TextAlign.Center else null,
            )
        }
    }
    // The phone editor bar lines up by ink, not by box: the back arrow's tip and the export fill
    // both on the gutter, and the export fill as far from the last icon's ink as icons are apart.
    val inkAligned = variant == EwmTopBarVariant.Editor && !pointer
    val spec = TopBarSpec(
        variant = variant,
        minHeight = minHeight,
        gap = gap,
        startInset = startInset,
        padding = space.space8,
        primaryMargin = if (variant == EwmTopBarVariant.Editor || variant == EwmTopBarVariant.Toolbar) space.space8 else 0.dp,
        fileGap = space.space8,
        stemMin = ToolbarStemMin,
        navPull = if (inkAligned && navigation != null) EditorBackInkInset else 0.dp,
        primaryLead = if (inkAligned) EditorIconInkInset else 0.dp,
    )
    // Switching bars (the editor bar ↔ typing) fades the new content in over dur-quick; the old
    // one gives way at once. The bar itself does not move.
    val enter = ewmFadeIn()
    val settled = rememberEwmSettled()
    key(variant) {
        EwmEnterOnSwitch(enter, animate = settled, modifier = modifier.fillMaxWidth()) {
            Layout(
                modifier = Modifier.fillMaxWidth().then(ground),
                content = {
                    navigation?.let { Box(Modifier.layoutId(Slot.Nav)) { it() } }
                    if (variant == EwmTopBarVariant.Editor && counter != null) {
                        Box(Modifier.layoutId(Slot.Counter)) { counter(true) }
                        Box(Modifier.layoutId(Slot.CounterCompact)) { counter(false) }
                    }
                    titleContent?.let { Box(Modifier.layoutId(Slot.Title)) { it() } }
                    action?.let {
                        Box(Modifier.layoutId(Slot.Action)) { it(false) }
                        if (variant == EwmTopBarVariant.Toolbar) Box(Modifier.layoutId(Slot.ActionCompact)) { it(true) }
                    }
                    if (variant == EwmTopBarVariant.Toolbar && file != null) FileParts(file)
                    primaryAction?.let {
                        Box(Modifier.layoutId(Slot.Primary)) { it(false) }
                        // Beside the counter, and after a window's start inset (a narrow macOS
                        // window leaves the bar too little width for the full button).
                        if (variant == EwmTopBarVariant.Editor && (counter != null || startInset > 0.dp)) {
                            Box(Modifier.layoutId(Slot.PrimaryCompact)) { it(true) }
                        }
                    }
                },
            ) { measurables, constraints ->
                val parts = measurables.associateBy { it.layoutId as Slot }
                val result = if (spec.variant == EwmTopBarVariant.Typing) {
                    measureTyping(parts, constraints, spec)
                } else {
                    measureRow(parts, constraints, spec)
                }
                val rtl = layoutDirection == LayoutDirection.Rtl
                layout(result.width, result.height) {
                    result.items.forEach { item ->
                        if (item.ltrOnly && rtl) {
                            // A file name reads left to right in RTL too: the block mirrors, its pieces keep their order.
                            item.placeable.place(result.width - item.blockX - item.blockWidth + (item.x - item.blockX), item.y)
                        } else {
                            item.placeable.placeRelative(item.x, item.y)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The specified buttons of [EwmTopBar]'s slots (TopBar page "变体与尺寸"): one height per bar
 * (Button md beside IconButton), labels on one line, 导出 always with its icon. Texts come from the
 * caller (`stringResource`); the back button's name defaults to `cd_back`. [shortcut]s are display
 * text for the Pointer tooltip (`⌘O`, `Ctrl+S`). The editor bars' icon buttons (back, add photos,
 * About) are all `Strong`, so their glyphs share back's `ink` (the toolbar's 添加图片 text button is
 * `ink` too); `Plain`'s `ink-2` stays for toolbars, row ends and sheets.
 */
object EwmTopBarDefaults {
    /** [EwmTopBar.navigation]: ‹ back, `EwmIconButton(Back, Strong)`. */
    @Composable
    fun BackButton(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        label: String = stringResource(Res.string.cd_back),
        enabled: Boolean = true,
    ) {
        EwmIconButton(EwmIcons.Back, label, onClick, modifier, variant = EwmIconButtonVariant.Strong, enabled = enabled)
    }

    /** Editor bar [EwmTopBar.action]: 添加图片 as an `EwmIconButton(AddPhotos, Strong)` (phone bars use the icon). */
    @Composable
    fun AddPhotosIconButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, shortcut: String? = null) {
        EwmIconButton(EwmIcons.AddPhotos, label, onClick, modifier, variant = EwmIconButtonVariant.Strong, shortcut = shortcut)
    }

    /** Editor and Toolbar [EwmTopBar.action], after 添加图片 where the host keeps About: `EwmIconButton(About, Strong)`. */
    @Composable
    fun AboutIconButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmIconButton(EwmIcons.About, label, onClick, modifier, variant = EwmIconButtonVariant.Strong, enabled = enabled)
    }

    /**
     * Toolbar [EwmTopBar.action]: 添加图片 as a `Text` Button md with its icon; [iconOnly] is the
     * slot's argument (the toolbar gives way).
     */
    @Composable
    fun AddPhotosButton(
        text: String,
        onClick: () -> Unit,
        iconOnly: Boolean,
        modifier: Modifier = Modifier,
        shortcut: String? = null,
        enabled: Boolean = true,
    ) {
        EwmButton(
            text,
            onClick,
            modifier,
            variant = EwmButtonVariant.Text,
            size = EwmButtonSize.Md,
            icon = EwmIcons.AddPhotos,
            singleLine = true,
            iconOnly = iconOnly,
            shortcut = shortcut,
            enabled = enabled,
        )
    }

    /**
     * [EwmTopBar.primaryAction]: 导出, the bar's one primary Button md with the export icon.
     * [expanded] while the export sheet or page is open; [iconOnly] is the slot's argument.
     */
    @Composable
    fun ExportButton(
        text: String,
        onClick: () -> Unit,
        iconOnly: Boolean,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        expanded: Boolean = false,
        shortcut: String? = null,
    ) {
        EwmButton(
            text,
            onClick,
            modifier,
            variant = EwmButtonVariant.Primary,
            size = EwmButtonSize.Md,
            icon = EwmIcons.Export,
            enabled = enabled,
            expanded = expanded,
            singleLine = true,
            iconOnly = iconOnly,
            shortcut = shortcut,
        )
    }

    /** Typing bar [EwmTopBar.navigation]: 取消, a `Text` Button md (restores the text). */
    @Composable
    fun CancelButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.Text, size = EwmButtonSize.Md, singleLine = true)
    }

    /** Typing bar [EwmTopBar.primaryAction]: 完成, a `TextAccent` Button md, disabled while the text is empty. */
    @Composable
    fun DoneButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        EwmButton(text, onClick, modifier, variant = EwmButtonVariant.TextAccent, size = EwmButtonSize.Md, enabled = enabled, singleLine = true)
    }
}

/**
 * The file stem, cut to the width it is given with a trailing "…" (TopBar: the stem gives way,
 * the extension stays right after it). The cut is computed here rather than by the text's own
 * ellipsis, whose line is laid out at the full given width (a gap before the extension) and whose
 * ellipsis glyph platforms report differently. Screen readers get the whole stem.
 */
@Composable
private fun EllipsizedStem(text: String, style: TextStyle, color: Color) {
    val measurer = rememberTextMeasurer()
    val styled = remember(style, color) { style.copy(color = color) }
    val holder = remember { arrayOfNulls<TextLayoutResult>(1) }
    Layout(
        modifier = Modifier
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind { holder[0]?.let { drawText(it) } },
        measurePolicy = object : MeasurePolicy {
            override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
                val result = ewmEllipsize(text, constraints.maxWidth) { candidate ->
                    measurer.measure(candidate, styled, maxLines = 1, softWrap = false)
                }
                holder[0] = result
                val baseline = result.firstBaseline.roundToInt()
                return layout(
                    result.size.width.coerceAtMost(constraints.maxWidth),
                    result.size.height,
                    mapOf(FirstBaseline to baseline, LastBaseline to baseline),
                ) {}
            }

            override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
                measurer.measure(text, styled, maxLines = 1, softWrap = false).size.width

            override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = 0

            override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
                measurer.measure(text, styled, maxLines = 1, softWrap = false).size.height

            override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
                maxIntrinsicHeight(measurables, width)
        },
    )
}

/**
 * [text] as laid out by [measure] when it fits [maxWidth]; otherwise the longest prefix followed
 * by "…" that fits (just "…" when nothing else does). Never splits a surrogate pair.
 */
internal fun ewmEllipsize(text: String, maxWidth: Int, measure: (String) -> TextLayoutResult): TextLayoutResult {
    val full = measure(text)
    if (full.size.width <= maxWidth) return full
    var low = 0
    var high = text.length
    var best = measure(Ellipsis)
    while (low < high) {
        var mid = (low + high + 1) / 2
        if (mid in 1 until text.length && text[mid - 1].isHighSurrogate()) mid -= 1
        if (mid <= low) break
        val candidate = measure(text.substring(0, mid) + Ellipsis)
        if (candidate.size.width <= maxWidth) {
            best = candidate
            low = mid
        } else {
            high = mid - 1
        }
    }
    return best
}

private const val Ellipsis = "\u2026"

/** The toolbar's file pieces: stem (ellipsized), extension and size, all left to right. */
@Composable
private fun FileParts(file: EwmTopBarFile) {
    val ink2 = EwmTheme.colors.ink2
    val caption = EwmTheme.type.caption.copy(textDirection = TextDirection.Ltr)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        if (file.stem != null) {
            Box(Modifier.layoutId(Slot.Stem)) { EllipsizedStem(file.stem, caption, ink2) }
        }
        if (file.extension != null) {
            Box(Modifier.layoutId(Slot.Ext)) {
                EwmText(file.extension, style = caption, color = ink2, maxLines = 1, softWrap = false)
            }
        }
        Box(Modifier.layoutId(Slot.Size)) {
            EwmText(
                ewmPixelSize(file.widthPx, file.heightPx),
                style = EwmTheme.type.valueSm.copy(textDirection = TextDirection.Ltr),
                color = ink2,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private enum class Slot { Nav, Counter, CounterCompact, Title, Action, ActionCompact, Stem, Ext, Size, Primary, PrimaryCompact }

/** TopBar page: `--ewm-top-bar-stem-min`, private (about 12 characters of caption). */
private val ToolbarStemMin = 80.dp

/**
 * Phone editor bar (Touch): the back arrow's ink is 16 wide, centred in its 24 glyph, so its tip
 * stands this far inside the glyph box. The bar starts the back button that much earlier, which
 * puts the tip (not the glyph box) on the gutter, where the export fill ends at the other side and
 * the panels below start. The 40 box keeps its 48 target (it still clears the window's edge).
 */
private val EditorBackInkInset = 4.dp

/**
 * Phone editor bar (Touch): a bar icon's ink (about 20 of its 24 glyph, centred in the 40 box)
 * stands this far inside its box, while the export fill starts at its own edge. The bar adds it
 * before the primary, so the last icon's ink is as far from the fill as icon inks are from each
 * other (10 + `space-8` + 10).
 */
private val EditorIconInkInset = 10.dp

private class TopBarSpec(
    val variant: EwmTopBarVariant,
    val minHeight: Dp,
    val gap: Dp,
    val startInset: Dp,
    val padding: Dp,
    val primaryMargin: Dp,
    val fileGap: Dp,
    val stemMin: Dp,
    /** Taken off the start padding, before the navigation ([EditorBackInkInset]). */
    val navPull: Dp = 0.dp,
    /** Added before the primary action ([EditorIconInkInset]). */
    val primaryLead: Dp = 0.dp,
)

private class Placed(
    val placeable: Placeable,
    val x: Int,
    val y: Int,
    val ltrOnly: Boolean = false,
    val blockX: Int = 0,
    val blockWidth: Int = 0,
)

private class Measured(val width: Int, val height: Int, val items: List<Placed>)

private fun Measurable?.width(): Int = this?.maxIntrinsicWidth(Constraints.Infinity) ?: 0

/** An entry of a row: a measured piece, or a grow that takes an equal share of the free width. */
private sealed interface RowEntry {
    class Piece(val placeable: Placeable, val endMargin: Int = 0, val startMargin: Int = 0) : RowEntry
    object Grow : RowEntry
    class File(val stem: Placeable?, val stemWidth: Int, val ext: Placeable?, val size: Placeable?, val startMargin: Int, val gap: Int) : RowEntry
}

private fun androidx.compose.ui.layout.MeasureScope.measureRow(
    parts: Map<Slot, Measurable>,
    constraints: Constraints,
    spec: TopBarSpec,
): Measured {
    val padStart = spec.padding.roundToPx() + spec.startInset.roundToPx() - spec.navPull.roundToPx()
    val padEnd = spec.padding.roundToPx()
    val gap = spec.gap.roundToPx()
    val primaryMargin = if (parts[Slot.Primary] != null) spec.primaryMargin.roundToPx() else 0
    val primaryLead = if (parts[Slot.Primary] != null) spec.primaryLead.roundToPx() else 0
    val width = constraints.maxWidth.takeIf { it != Constraints.Infinity }
        ?: (padStart + padEnd + parts.values.sumOf { it.width() } + gap * parts.size + primaryLead)
    val available = (width - padStart - padEnd).coerceAtLeast(0)
    val loose = Constraints(maxWidth = available, maxHeight = constraints.maxHeight)
    val nav = parts[Slot.Nav]
    val action = parts[Slot.Action]
    val primary = parts[Slot.Primary]
    val entries = mutableListOf<RowEntry>()
    when (spec.variant) {
        EwmTopBarVariant.Editor -> {
            val counter = parts[Slot.Counter]
            val count = listOfNotNull(nav, action, primary).size + 1 + (if (counter != null) 2 else 0)
            val fixed = nav.width() + action.width() + gap * (count - 1) + primaryMargin + primaryLead
            val fit = ewmEditorBarFit(
                available = available,
                fixed = fixed,
                counterFull = counter.width(),
                counterCompact = parts[Slot.CounterCompact].width(),
                primaryFull = primary.width(),
                primaryIcon = (parts[Slot.PrimaryCompact] ?: primary).width(),
            )
            nav?.let { entries += RowEntry.Piece(it.measure(loose)) }
            entries += RowEntry.Grow
            if (counter != null) {
                val chosen = if (fit.showCount) counter else parts.getValue(Slot.CounterCompact)
                entries += RowEntry.Piece(chosen.measure(loose))
                entries += RowEntry.Grow
            }
            action?.let { entries += RowEntry.Piece(it.measure(loose)) }
            primary?.let {
                val chosen = if (fit.primaryIconOnly) parts[Slot.PrimaryCompact] ?: it else it
                entries += RowEntry.Piece(chosen.measure(loose), primaryMargin, startMargin = primaryLead)
            }
        }
        EwmTopBarVariant.Toolbar -> if (parts[Slot.Title] != null) {
            // A toolbar with a title (AboutDesktop: back + 「关于」 in the merged title bar): the
            // title follows the back button as on a page; the file block is not shown beside it.
            titledEntries(parts, constraints, available, gap, primaryMargin, loose, entries)
        } else {
            val stem = parts[Slot.Stem]
            val ext = parts[Slot.Ext]
            val size = parts[Slot.Size]
            val hasFile = size != null
            val hasName = stem != null || ext != null
            val fileGap = spec.fileGap.roundToPx()
            val count = listOfNotNull(nav, action, primary).size + 1 + (if (hasFile) 1 else 0)
            val fixed = nav.width() + primary.width() + primaryMargin + gap * (count - 1) + (if (hasFile) fileGap else 0)
            val fit = ewmToolbarFit(
                available = available,
                fixed = fixed,
                actionFull = action.width(),
                actionIcon = parts[Slot.ActionCompact].width(),
                stemNatural = stem.width(),
                stemMin = spec.stemMin.roundToPx(),
                extension = ext.width(),
                sizeWithGap = if (hasFile) size.width() + (if (hasName) fileGap else 0) else 0,
            )
            nav?.let { entries += RowEntry.Piece(it.measure(loose)) }
            action?.let {
                val chosen = if (fit.actionIconOnly) parts[Slot.ActionCompact] ?: it else it
                entries += RowEntry.Piece(chosen.measure(loose))
            }
            if (hasFile) {
                val stemPlaceable = stem?.measure(Constraints(maxWidth = fit.stemWidth, maxHeight = constraints.maxHeight))
                entries += RowEntry.File(
                    stem = stemPlaceable,
                    stemWidth = stemPlaceable?.width ?: 0,
                    ext = ext?.measure(loose),
                    size = if (fit.showSize) size.measure(loose) else null,
                    startMargin = fileGap,
                    gap = if (hasName) fileGap else 0,
                )
            }
            entries += RowEntry.Grow
            primary?.let { entries += RowEntry.Piece(it.measure(loose), primaryMargin) }
        }
        else -> titledEntries(parts, constraints, available, gap, primaryMargin, loose, entries) // Page
    }
    return placeRow(entries, width, constraints, spec, padStart, available, gap)
}

/** Page bars, and toolbars with a title: back, the title taking the free width, then action and primary. */
private fun androidx.compose.ui.layout.MeasureScope.titledEntries(
    parts: Map<Slot, Measurable>,
    constraints: Constraints,
    available: Int,
    gap: Int,
    primaryMargin: Int,
    loose: Constraints,
    entries: MutableList<RowEntry>,
) {
    val nav = parts[Slot.Nav]
    val action = parts[Slot.Action]
    val primary = parts[Slot.Primary]
    val title = parts[Slot.Title]
    val count = listOfNotNull(nav, title, action, primary).size
    val fixed = nav.width() + action.width() + primary.width() + primaryMargin + gap * (count - 1).coerceAtLeast(0)
    nav?.let { entries += RowEntry.Piece(it.measure(loose)) }
    if (title != null) {
        val titleWidth = (available - fixed).coerceAtLeast(0)
        entries += RowEntry.Piece(title.measure(Constraints.fixedWidth(titleWidth).copy(maxHeight = constraints.maxHeight)))
    } else {
        entries += RowEntry.Grow
    }
    action?.let { entries += RowEntry.Piece(it.measure(loose)) }
    primary?.let { entries += RowEntry.Piece(it.measure(loose), primaryMargin) }
}

private fun androidx.compose.ui.layout.MeasureScope.placeRow(
    entries: List<RowEntry>,
    width: Int,
    constraints: Constraints,
    spec: TopBarSpec,
    padStart: Int,
    available: Int,
    gap: Int,
): Measured {
    fun RowEntry.entryWidth(): Int = when (this) {
        is RowEntry.Piece -> startMargin + placeable.width + endMargin
        RowEntry.Grow -> 0
        is RowEntry.File -> startMargin + stemWidth + (ext?.width ?: 0) + (size?.let { gap + it.width } ?: 0)
    }
    fun RowEntry.entryHeight(): Int = when (this) {
        is RowEntry.Piece -> placeable.height
        RowEntry.Grow -> 0
        is RowEntry.File -> fileAscent() + fileDescent()
    }
    val used = entries.sumOf { it.entryWidth() } + gap * (entries.size - 1).coerceAtLeast(0)
    val grows = entries.count { it == RowEntry.Grow }
    val free = (available - used).coerceAtLeast(0)
    val height = maxOf(spec.minHeight.roundToPx(), entries.maxOfOrNull { it.entryHeight() } ?: 0)
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val items = mutableListOf<Placed>()
    var x = padStart
    var growIndex = 0
    entries.forEachIndexed { index, entry ->
        if (index > 0) x += gap
        when (entry) {
            is RowEntry.Piece -> {
                items += Placed(entry.placeable, x + entry.startMargin, (height - entry.placeable.height) / 2)
                x += entry.entryWidth()
            }
            RowEntry.Grow -> {
                // Spread the remainder evenly; the last grow takes the rounding.
                val share = if (growIndex == grows - 1) free - (free / grows) * (grows - 1) else free / grows
                x += share
                growIndex++
            }
            is RowEntry.File -> {
                val ascent = entry.fileAscent()
                val top = (height - (ascent + entry.fileDescent())) / 2
                val blockX = x + entry.startMargin
                val nameWidth = entry.stemWidth + (entry.ext?.width ?: 0)
                entry.stem?.let { p ->
                    items += Placed(p, blockX, top + ascent - p.baseline(), ltrOnly = true, blockX = blockX, blockWidth = nameWidth)
                }
                entry.ext?.let { p ->
                    items += Placed(p, blockX + entry.stemWidth, top + ascent - p.baseline(), ltrOnly = true, blockX = blockX, blockWidth = nameWidth)
                }
                entry.size?.let { p ->
                    items += Placed(p, blockX + nameWidth + entry.gap, top + ascent - p.baseline())
                }
                x += entry.entryWidth()
            }
        }
    }
    return Measured(width, height, items)
}

private fun Placeable.baseline(): Int = this[FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: height

private fun RowEntry.File.fileAscent(): Int = listOfNotNull(stem, ext, size).maxOfOrNull { it.baseline() } ?: 0

private fun RowEntry.File.fileDescent(): Int = listOfNotNull(stem, ext, size).maxOfOrNull { it.height - it.baseline() } ?: 0

/** Typing: the two ends take equal columns (the wider one's width), so the title is truly centred; it wraps. */
private fun androidx.compose.ui.layout.MeasureScope.measureTyping(
    parts: Map<Slot, Measurable>,
    constraints: Constraints,
    spec: TopBarSpec,
): Measured {
    val padStart = spec.padding.roundToPx() + spec.startInset.roundToPx()
    val padEnd = spec.padding.roundToPx()
    val columnGap = EwmTheme.space.space4.roundToPx()
    val nav = parts[Slot.Nav]
    val primary = parts[Slot.Primary]
    val title = parts[Slot.Title]
    val width = constraints.maxWidth.takeIf { it != Constraints.Infinity }
        ?: (padStart + padEnd + 2 * maxOf(nav.width(), primary.width()) + title.width() + 2 * columnGap)
    val available = (width - padStart - padEnd).coerceAtLeast(0)
    val loose = Constraints(maxWidth = available, maxHeight = constraints.maxHeight)
    val side = maxOf(nav.width(), primary.width())
    val titleMax = (available - 2 * side - 2 * columnGap).coerceAtLeast(0)
    val titleWidth = minOf(title.width(), titleMax)
    val navP = nav?.measure(loose)
    val primaryP = primary?.measure(loose)
    val titleP = title?.measure(Constraints(maxWidth = titleWidth, maxHeight = constraints.maxHeight))
    val height = maxOf(spec.minHeight.roundToPx(), navP?.height ?: 0, primaryP?.height ?: 0, titleP?.height ?: 0)
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val items = buildList {
        navP?.let { add(Placed(it, padStart, (height - it.height) / 2)) }
        titleP?.let { add(Placed(it, padStart + (available - it.width) / 2, (height - it.height) / 2)) }
        primaryP?.let { add(Placed(it, width - padEnd - it.width, (height - it.height) / 2)) }
    }
    return Measured(width, height, items)
}

/** What the phone bar with the filmstrip counter keeps. */
internal data class EwmEditorBarFit(val showCount: Boolean, val primaryIconOnly: Boolean)

/**
 * TopBar "放不下时", phone bar with the counter: everything fits → all; otherwise the count goes
 * first, then the primary action keeps only its icon. [fixed] is everything that never gives way
 * (back, add photos, gaps, the primary's end margin); widths are intrinsic.
 */
internal fun ewmEditorBarFit(
    available: Int,
    fixed: Int,
    counterFull: Int,
    counterCompact: Int,
    primaryFull: Int,
    primaryIcon: Int,
): EwmEditorBarFit = when {
    fixed + counterFull + primaryFull <= available -> EwmEditorBarFit(showCount = true, primaryIconOnly = false)
    fixed + counterCompact + primaryFull <= available -> EwmEditorBarFit(showCount = false, primaryIconOnly = false)
    else -> EwmEditorBarFit(showCount = false, primaryIconOnly = primaryIcon < primaryFull)
}

/** What the desktop toolbar keeps, and how wide the file stem may be. */
internal data class EwmToolbarFit(val actionIconOnly: Boolean, val showSize: Boolean, val stemWidth: Int)

/**
 * TopBar "放不下时", toolbar: ① the stem shortens down to [stemMin] ② the action keeps only its
 * icon ③ the pixel size goes ④ the stem shortens to nothing. [fixed] is everything that never
 * gives way (back, export and its margin, gaps, the file block's start margin); [sizeWithGap] is
 * the size plus the gap before it (0 without a file).
 */
internal fun ewmToolbarFit(
    available: Int,
    fixed: Int,
    actionFull: Int,
    actionIcon: Int,
    stemNatural: Int,
    stemMin: Int,
    extension: Int,
    sizeWithGap: Int,
): EwmToolbarFit {
    val stemFloor = minOf(stemNatural, stemMin)
    fun rest(action: Int, size: Int) = available - fixed - action - extension - size
    return when {
        rest(actionFull, sizeWithGap) >= stemNatural -> EwmToolbarFit(false, true, stemNatural)
        rest(actionFull, sizeWithGap) >= stemFloor -> EwmToolbarFit(false, true, rest(actionFull, sizeWithGap))
        rest(actionIcon, sizeWithGap) >= stemFloor -> EwmToolbarFit(true, true, rest(actionIcon, sizeWithGap).coerceAtMost(stemNatural))
        else -> EwmToolbarFit(true, false, rest(actionIcon, 0).coerceIn(0, stemNatural))
    }
}
