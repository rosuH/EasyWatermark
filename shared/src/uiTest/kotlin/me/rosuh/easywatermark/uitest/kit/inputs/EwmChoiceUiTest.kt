package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChipsLayout
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentGlyph
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmSize
import me.rosuh.easywatermark.ui.theme.EwmSpace
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmChoiceUiTest {

    private val tag: (Int) -> String = { "seg$it" }

    @Test
    fun segmented_everyContentKind_rendersInEveryTheme() {
        runKitTestInEveryTheme(content = {
            Column(Modifier.width(EwmTheme.size.inspectorS)) {
                EwmSegmentedControl(listOf(EwmSegment(0, "重复"), EwmSegment(1, "单个")), 0, {}, "平铺格式")
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "文字", icon = EwmIcons.ContentText), EwmSegment(1, "贴纸", icon = EwmIcons.ContentSticker)),
                    1, {}, "模式",
                )
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "填充", glyph = EwmSegmentGlyph(bold = true)), EwmSegment(1, "描边", glyph = EwmSegmentGlyph(outline = true))),
                    0, {}, "填充与描边",
                )
                EwmSegmentedControl(
                    listOf(
                        EwmSegment(0, "正常", glyph = EwmSegmentGlyph(), showLabel = false),
                        EwmSegment(1, "斜体加粗", glyph = EwmSegmentGlyph(bold = true, italic = true), showLabel = false),
                    ),
                    0, {}, "字重", enabled = false,
                )
            }
        }) {
            onNodeWithText("重复").assertIsSelected()
        }
    }

    @Test
    fun segmented_clickChooses_roleAndTarget_inEveryTheme() {
        var chosen = 0
        var clicks = 0
        runKitTestInEveryTheme(content = {
            EwmSegmentedControl(
                listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG")),
                selected = 0,
                onSelect = { chosen = it; clicks++ },
                contentDescription = "格式",
                modifier = Modifier.width(EwmTheme.size.inspectorS),
                itemTestTag = tag,
            )
        }) { theme ->
            onNodeWithTag(tag(0)).assertIsSelected().assertRole(Role.RadioButton)
            onNodeWithTag(tag(1)).assertIsNotSelected().assertMinimumTarget(theme.density).assertClickFires { clicks }
            assertEquals(1, chosen)
        }
    }

    @Test
    fun segmented_disabledSegmentAndGroup_ignoreClicks() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Column(Modifier.width(EwmTheme.size.inspectorS)) {
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "a"), EwmSegment(1, "b", enabled = false)),
                    0, { clicks++ }, "one", itemTestTag = tag,
                )
                EwmSegmentedControl(
                    listOf(EwmSegment(10, "c"), EwmSegment(11, "d")),
                    10, { clicks++ }, "group", enabled = false, itemTestTag = tag,
                )
            }
        }) {
            onNodeWithTag(tag(1)).assertClickIgnored { clicks }
            onNodeWithTag(tag(11)).assertClickIgnored { clicks }
        }
    }

    @Test
    fun segmented_arrowKeys_chooseTheNextSegment() = runKitTest(content = {
        var chosen by remember { mutableStateOf(0) }
        EwmSegmentedControl(
            listOf(EwmSegment(0, "a"), EwmSegment(1, "b"), EwmSegment(2, "c")),
            chosen, { chosen = it }, "keys",
            modifier = Modifier.width(EwmTheme.size.inspectorS),
            itemTestTag = tag,
        )
    }) {
        onNodeWithTag(tag(0)).requestFocus()
        onNodeWithTag(tag(0)).performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag(tag(1)).assertIsSelected()
        // Focus followed the choice, so the next key moves on from there.
        onNodeWithTag(tag(1)).performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithTag(tag(2)).assertIsSelected()
    }

    /** ADR-0043-A1: side by side, neighbouring segments stand the track's inset (`space-2`) apart, on Touch and Pointer. */
    @Test
    fun segmented_sideBySide_neighboursStandTheInsetApart() {
        listOf(KitTheme.DarkTouch, KitTheme.DarkPointer).forEach { theme ->
            runKitTest(theme, motion = MotionPolicy.Off, content = {
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "a"), EwmSegment(1, "b"), EwmSegment(2, "c"), EwmSegment(3, "d")),
                    0, {}, "gaps",
                    modifier = Modifier.width(EwmTheme.size.inspectorS),
                    itemTestTag = tag,
                )
            }) {
                val bounds = (0..3).map { onNodeWithTag(tag(it)).getBoundsInRoot() }
                bounds.zipWithNext().forEach { (a, b) ->
                    assertEquals(EwmSpace.Default.space2.value, (b.left - a.right).value, 0.5f, "$theme: gap between $a and $b")
                }
                // The shares stay equal with the gaps taken out first.
                val widths = bounds.map { (it.right - it.left).value }
                assertTrue(widths.max() - widths.min() <= 1f, "$theme: equal shares, got $widths")
            }
        }
    }

    /**
     * ADR-0043-A1: on Touch the visible track is `control-sm-touch` 32 with a 28 selected block,
     * centred in a 48 hit area; Pointer keeps its 28 track (24 block) in a 28 target. Read from the
     * pixels at the segment's leading edge (clear of the label): not `surface` = the track, neither
     * `surface` nor `field` = the selected block.
     */
    @Test
    fun segmented_trackIs32OnTouch_blockIs28_hitAreaStays48() {
        listOf(
            Triple(KitTheme.DarkTouch, EwmSize.Default.controlSmTouch, EwmSize.Default.targetTouch),
            Triple(KitTheme.DarkPointer, EwmSize.Default.controlSmPointer, EwmSize.Default.targetPointer),
        ).forEach { (theme, track, target) ->
            runKitTest(theme, motion = MotionPolicy.Off, content = {
                EwmSegmentedControl(
                    listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG")),
                    0, {}, "format",
                    modifier = Modifier.width(EwmTheme.size.inspectorS),
                    itemTestTag = tag,
                )
            }) {
                waitForIdle()
                val node = onNodeWithTag(tag(0)).fetchSemanticsNode()
                val px = node.layoutInfo.density.density
                assertEquals(target.value * px, node.size.height.toFloat(), 0.5f, "$theme: hit height")
                onNodeWithTag(tag(1)).assertMinimumTarget(theme.density)
                val colors = theme.colors
                listOf(0, 1).forEach { index ->
                    val map = onNodeWithTag(tag(index)).captureToImage().toPixelMap()
                    val x = (12 * px).toInt()
                    val column = (0 until map.height).map { map[x, it] }
                    val trackRows = column.count { it != colors.surface }
                    assertEquals(track.value * px, trackRows.toFloat(), 1f, "$theme segment $index: track height")
                    val blockRows = column.count { it != colors.surface && it != colors.field }
                    val block = if (index == 0) track - EwmSpace.Default.space2 * 2 else 0.dp
                    assertEquals(block.value * px, blockRows.toFloat(), 1f, "$theme segment $index: selected block height")
                }
            }
        }
    }

    /**
     * Guide 10: `ink-3` is under 3:1 on `selected`, so the chosen segment of a locked group reads in
     * `ink-2`. Anti-aliased text never gets brighter than its ink (dark set): only `ink-2` can pass
     * `ink-3`'s luminance.
     */
    @Test
    fun segmented_disabled_theChosenLabelIsBrighterThanTheOthers() = runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
        // 3 px per dp: strokes wide enough to show their full ink.
        CompositionLocalProvider(LocalDensity provides Density(3f)) {
            EwmSegmentedControl(
                listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG")),
                0, {}, "format",
                modifier = Modifier.width(150.dp),
                enabled = false,
                itemTestTag = tag,
            )
        }
    }) {
        waitForIdle()
        fun brightest(index: Int): Float {
            val map = onNodeWithTag(tag(index)).captureToImage().toPixelMap()
            var max = 0f
            for (y in 0 until map.height) for (x in 0 until map.width) max = maxOf(max, map[x, y].luminance())
            return max
        }
        val ink3 = EwmDarkColors.ink3.luminance()
        assertTrue(brightest(0) > ink3 * 1.2f, "the chosen label is ink-2, got ${brightest(0)} against ink-3's $ink3")
        assertTrue(brightest(1) <= ink3 * 1.05f, "the other label stays ink-3, got ${brightest(1)}")
    }

    /** At 200 % the label steps down only as far as the 28 block needs, not to the 10 sp floor. */
    @Test
    fun segmented_largeFont_labelFitsTheBlock_withoutFallingToTheFloor() = runKitTest(content = {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
            EwmSegmentedControl(
                listOf(EwmSegment(0, "JPEG"), EwmSegment(1, "PNG")),
                0, {}, "format",
                modifier = Modifier.width(EwmTheme.size.inspectorM),
            )
        }
    }) {
        val results = mutableListOf<TextLayoutResult>()
        val node = onNodeWithText("JPEG", useUnmergedTree = true).fetchSemanticsNode()
        runOnIdle { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) }
        val size = results.single().layoutInput.style.fontSize
        assertTrue(size.value > 10f, "the label fell to $size")
        assertTrue(!results.single().hasVisualOverflow, "the label is cut")
    }

    @Test
    fun segmented_longLabelsInANarrowTrack_stack() = runKitTest(content = {
        EwmSegmentedControl(
            listOf(EwmSegment(0, "Wiederholen lassen"), EwmSegment(1, "Einzeln platzieren")),
            0, {}, "Kachelmodus",
            modifier = Modifier.width(120.dp),
            itemTestTag = tag,
        )
    }) {
        val first = onNodeWithTag(tag(0)).fetchSemanticsNode().boundsInRoot
        val second = onNodeWithTag(tag(1)).fetchSemanticsNode().boundsInRoot
        assertTrue(second.top >= first.bottom, "stacked segments sit one under the other: $first / $second")
    }

    @Test
    fun chips_clickChooses_addFires_roleAndTarget_inEveryTheme() {
        var chosen: Int? = null
        var clicks = 0
        var adds = 0
        runKitTestInEveryTheme(content = {
            Column {
                EwmChoiceChips(
                    listOf(EwmChoiceChip(1, "仅限本次投递"), EwmChoiceChip(2, "图片仅供测试\n请勿作其他用途")),
                    selected = 1,
                    onSelect = { chosen = it; clicks++ },
                    contentDescription = "模板",
                    onAdd = { adds++ },
                    addLabel = "添加",
                    itemTestTag = { "chip$it" },
                )
                EwmChoiceChips(listOf(EwmChoiceChip(3, "wrap")), null, {}, "模板", layout = EwmChoiceChipsLayout.Wrap)
            }
        }) { theme ->
            onNodeWithTag("chip1").assertIsSelected().assertRole(Role.RadioButton)
            onNodeWithTag("chip2").assertMinimumTarget(theme.density).assertClickFires { clicks }
            assertEquals(2, chosen)
            onNodeWithText("添加").assertClickFires { adds }
        }
    }

    @Test
    fun chips_disabled_ignoreClicks() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            EwmChoiceChips(listOf(EwmChoiceChip(1, "a")), null, { clicks++ }, "模板", enabled = false, itemTestTag = { "chip$it" })
        }) {
            onNodeWithTag("chip1").assertClickIgnored { clicks }
        }
    }

    /**
     * The cap holds about 16 characters at every font scale: 240 at 1, wider with the text at 1.3.
     * Skiko scales fonts linearly; Android does not, so the growth itself is checked on a device.
     */
    @Test
    fun chips_longTemplate_theCapGrowsWithTheFontScale() {
        val long = "仅供测试使用请勿作其他用途".repeat(4)
        listOf(1f to 240f, 1.3f to 312f).forEach { (fontScale, expected) ->
            runKitTest(content = {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    EwmChoiceChips(listOf(EwmChoiceChip(1, long)), null, {}, "模板", itemTestTag = { "chip$it" })
                }
            }) {
                val chip = onNodeWithTag("chip1").getBoundsInRoot()
                assertEquals(expected, (chip.right - chip.left).value, 1f, "chip width at font scale $fontScale")
            }
        }
    }
}
