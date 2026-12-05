package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabFillTag
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabIconTag
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTabs
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmToolTabsUiTest {

    private val five = listOf(
        EwmToolTab("content", "Content", EwmIcons.ContentText),
        EwmToolTab("font", "Font", EwmIcons.Font),
        EwmToolTab("color", "Color", EwmIcons.Color),
        EwmToolTab("adjust", "Adjust", EwmIcons.Adjust),
        EwmToolTab("tile", "Tile", EwmIcons.Tile),
    )

    // region geometry harness

    /**
     * The bar [width] wide, tagged `bar`, each slot `tab-<value>`, laid out at 2 px per dp so
     * fractional fills (68.4 at 390) are measured to a quarter dp, not rounded to whole dp. Run it in
     * [BarHost], which has the pixels for it.
     */
    @Composable
    private fun Bar(width: Dp, tabs: List<EwmToolTab<String>>, selected: String?, onSelect: (String) -> Unit = {}) {
        CompositionLocalProvider(LocalDensity provides Density(BarDensity, LocalDensity.current.fontScale)) {
            Box(Modifier.width(width).testTag("bar")) {
                EwmToolTabs(tabs, selected, onSelect, itemTestTag = { "tab-$it" })
            }
        }
    }

    private fun ComposeUiTest.bar(): DpRect = onNodeWithTag("bar").getBoundsInRoot()

    private fun ComposeUiTest.fill(value: String): DpRect =
        onNode(hasTestTag(EwmToolTabFillTag) and hasAnyAncestor(hasTestTag("tab-$value")), useUnmergedTree = true).getBoundsInRoot()

    private fun ComposeUiTest.icon(value: String): DpRect =
        onNode(hasTestTag(EwmToolTabIconTag) and hasAnyAncestor(hasTestTag("tab-$value")), useUnmergedTree = true).getBoundsInRoot()

    private fun ComposeUiTest.label(text: String): DpRect = onNode(hasText(text), useUnmergedTree = true).getBoundsInRoot()

    private fun near(expected: Float, actual: Dp, what: String, tolerance: Float = 0.5f) =
        assertEquals(expected, actual.value, tolerance, "$what: expected $expected dp, got $actual")

    /** Mouse click at [x] dp from the bar's left edge, half-way down (a mouse: no touch slop widens the hit). */
    private fun ComposeUiTest.clickBarAt(x: Float) {
        val node = onNodeWithTag("bar").fetchSemanticsNode()
        val pxPerDp = node.size.width / bar().width.value
        onNodeWithTag("bar").performMouseInput { click(Offset(x * pxPerDp, node.size.height / 2f)) }
    }

    // endregion

    @Test
    fun tabs_areSelectableTabs_withTarget_andClickSelects_inEveryTheme() {
        var selected by mutableStateOf("adjust")
        runKitTestInEveryTheme(content = {
            Box(Modifier.width(400.dp)) { EwmToolTabs(five, selected, { selected = it }) }
        }) { theme ->
            onNodeWithText("Adjust").assertRole(Role.Tab).assertIsSelected().assertMinimumTarget(theme.density)
            onNodeWithText("Font").assertRole(Role.Tab).assertIsNotSelected().performClick()
            assertEquals("font", selected)
            onNodeWithText("Font").assertIsSelected()
            onNodeWithText("Adjust").assertIsNotSelected()
            runOnIdle { selected = "adjust" }
        }
    }

    /** Touch, 390: fills on the 16 gutters, 68.4 × 52, 4 apart, 4 clear of the bar's top and bottom. */
    @Test
    fun touch390_fillsSitOnTheGutters_aFifthEach_fourApart() = runKitTest(size = BarHost, content = { Bar(390.dp, five, "font") }) {
        val bar = bar()
        near(60f, bar.height, "bar height")
        val fills = five.map { fill(it.value) }
        near(16f, fills.first().left - bar.left, "first fill from the bar's start")
        near(16f, bar.right - fills.last().right, "last fill from the bar's end")
        fills.forEachIndexed { i, f ->
            near(68.4f, f.width, "fill $i width")
            near(52f, f.height, "fill $i height")
            near(4f, f.top - bar.top, "fill $i from the bar's top")
            near(4f, bar.bottom - f.bottom, "fill $i from the bar's bottom")
        }
        fills.zipWithNext().forEachIndexed { i, (a, b) -> near(4f, b.left - a.right, "gap $i") }
    }

    /** The per-width table of the ToolTabs page: 320 → 54.4, 360 → 62.4 (touch). */
    @Test
    fun touch_fillWidthFollowsTheBar() {
        listOf(320 to 54.4f, 360 to 62.4f).forEach { (width, expected) ->
            runKitTest(size = BarHost, content = { Bar(width.dp, five, "content") }) {
                val bar = bar()
                five.forEach { near(expected, fill(it.value).width, "fill width at $width") }
                near(16f, fill("content").left - bar.left, "first fill at $width")
                near(16f, bar.right - fill("tile").right, "last fill at $width")
            }
        }
    }

    @Test
    fun threeTabs_keepTheFillWidth_andSitCentred() = runKitTest(size = BarHost, content = {
        Bar(390.dp, listOf(five[0], five[3], five[4]), "content")
    }) {
        val bar = bar()
        val fills = listOf("content", "adjust", "tile").map { fill(it) }
        fills.forEach { near(68.4f, it.width, "fill width with three") }
        fills.zipWithNext().forEach { (a, b) -> near(4f, b.left - a.right, "gap with three") }
        // (390 - (3 × 68.4 + 2 × 4)) / 2 = 88.4 on each side.
        near(88.4f, fills.first().left - bar.left, "group start")
        near(88.4f, bar.right - fills.last().right, "group end")
        onAllNodes(hasText("Font")).assertCountEquals(0)
    }

    /** The selected fill holds its icon and name; a name too long even at 10 sp is cut inside the fill, never drawn past it. */
    @Test
    fun selectedFill_holdsIconAndLabel_andALongNameIsCutInside() {
        val longName = "Налаштування Налаштування"
        val tabs = listOf(five[0], EwmToolTab("long", longName, EwmIcons.Adjust), five[2], five[3], five[4])
        listOf("color" to "Color", "long" to longName).forEach { (value, text) ->
            runKitTest(size = BarHost, content = { Bar(320.dp, tabs, value) }) {
                onNodeWithTag("tab-$value").assertIsSelected()
                val fill = fill(value)
                val icon = icon(value)
                val label = label(text)
                assertTrue(icon.left >= fill.left && icon.right <= fill.right && icon.top >= fill.top && icon.bottom <= fill.bottom, "icon $icon inside fill $fill")
                assertTrue(label.top >= fill.top && label.bottom <= fill.bottom, "label $label inside fill $fill vertically")
                assertTrue(label.left - fill.left >= 2.dp - 0.5.dp, "label ${label.left} at least 2 inside the fill's start ${fill.left}")
                assertTrue(fill.right - label.right >= 2.dp - 0.5.dp, "label ${label.right} at least 2 inside the fill's end ${fill.right}")
                // Nothing of the name is drawn in the gaps beside its fill (a name left to overflow, as
                // before, ran across them into the neighbours): it is cut inside the fill.
                val map = onRoot().captureToImage().toPixelMap()
                val surface = KitTheme.DarkTouch.colors.surface
                fun px(dp: Dp) = (dp.value * BarDensity).roundToInt()
                val gaps = listOf(fill.left - 3.5.dp to fill.left - 0.5.dp, fill.right + 0.5.dp to fill.right + 3.5.dp)
                gaps.forEach { (from, to) ->
                    for (x in px(from)..px(to)) for (y in px(label.top)..px(label.bottom)) {
                        assertEquals(surface, map[x, y], "gap pixel ($x, $y) beside the $value fill is drawn on")
                    }
                }
            }
        }
    }

    /** The whole slot is the hit area: the gutter outside the first fill, and the gap between two fills. */
    @Test
    fun hitArea_coversTheGutterAndTheGaps() {
        var selected by mutableStateOf("adjust")
        runKitTest(size = BarHost, content = { Bar(390.dp, five, selected, { selected = it }) }) {
            clickBarAt(2f)
            waitForIdle()
            assertEquals("content", selected, "a click in the gutter, 2 from the bar's edge, selects the first tab")
            val bar = bar()
            val gapMiddle = (fill("font").right - bar.left).value + 2f
            clickBarAt(gapMiddle)
            waitForIdle()
            assertTrue(selected == "font" || selected == "color", "a click in the gap between two fills selects one of them (got $selected)")
            clickBarAt((bar.width).value - 2f)
            waitForIdle()
            assertEquals("tile", selected, "a click in the end gutter selects the last tab")
        }
    }

    /** Pointer, 400: fills on the 12 gutters, 72 × 40, 4 clear of the 48 bar's top and bottom. */
    @Test
    fun pointer400_fillsSitOnTheInspectorGutters() = runKitTest(theme = KitTheme.DarkPointer, size = BarHost, content = { Bar(400.dp, five, "font") }) {
        val bar = bar()
        near(48f, bar.height, "bar height")
        val fills = five.map { fill(it.value) }
        near(12f, fills.first().left - bar.left, "first fill from the bar's start")
        near(12f, bar.right - fills.last().right, "last fill from the bar's end")
        fills.forEach {
            near(72f, it.width, "fill width")
            near(40f, it.height, "fill height")
            near(4f, it.top - bar.top, "fill from the bar's top")
        }
        fills.zipWithNext().forEach { (a, b) -> near(4f, b.left - a.right, "gap") }
    }

    @Test
    fun rtl_firstFillEndsOnTheRightGutter() = runKitTest(layoutDirection = LayoutDirection.Rtl, size = BarHost, content = { Bar(390.dp, five, "content") }) {
        val bar = bar()
        near(16f, bar.right - fill("content").right, "first fill from the bar's right edge")
        near(16f, fill("tile").left - bar.left, "last fill from the bar's left edge")
        assertTrue(fill("font").right <= fill("content").left, "the second tab stands left of the first")
    }

    @Test
    fun tabs_exposeCollectionPosition() = runKitTest(content = {
        Box(Modifier.width(400.dp)) { EwmToolTabs(five, "adjust", {}) }
    }) {
        onNodeWithText("Adjust").assert(
            SemanticsMatcher("collection item 3") { it.config.getOrNull(SemanticsProperties.CollectionItemInfo)?.columnIndex == 3 },
        )
    }

    @Test
    fun arrows_selectInReadingDirection_homeAndEndJump() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            var selected by mutableStateOf("adjust")
            runKitTest(layoutDirection = direction, content = {
                Box(Modifier.width(400.dp)) { EwmToolTabs(five, selected, { selected = it }) }
            }) {
                onNodeWithText("Adjust").requestFocus()
                onNodeWithText("Adjust").performKeyInput { pressKey(Key.DirectionRight) }
                assertEquals(if (direction == LayoutDirection.Ltr) "tile" else "color", selected)
                onNodeWithText(if (direction == LayoutDirection.Ltr) "Tile" else "Color").performKeyInput { pressKey(Key.MoveHome) }
                assertEquals("content", selected)
                onNodeWithText("Content").performKeyInput { pressKey(Key.MoveEnd) }
                assertEquals("tile", selected)
            }
        }
    }

    @Test
    fun noSelection_selectsNothing() = runKitTest(content = {
        Box(Modifier.width(400.dp)) { EwmToolTabs(five, null, {}) }
    }) {
        five.forEach { onNodeWithText(it.label).assertIsNotSelected() }
    }

    private companion object {
        /** Pixels per dp inside [Bar]. */
        const val BarDensity = 2f

        /** The test box (at the host's 1 px per dp) that holds a [Bar] up to 400 dp at [BarDensity]. */
        val BarHost = DpSize(880.dp, 240.dp)
    }
}
