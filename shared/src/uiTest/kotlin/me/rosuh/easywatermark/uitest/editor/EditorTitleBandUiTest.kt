@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * Fix 8: the phone shell takes a window title band (macOS full-window content) the way the
 * inspector's toolbar does: its top bar sits on the traffic-light row, starts after
 * [EditorTitleBarInsets.toolbarStart], and nothing else moves into the band. With
 * [EditorTitleBarInsets.None] (Android, iOS, Windows, Linux) the shell lays out as before.
 */
class EditorTitleBandUiTest {
    private val windowTag = "titleBandWindow"
    private val photo = ImageInfoUi(MediaRef("/tmp/title-band.jpg"), width = 4000, height = 3000)
    private val mac = EditorTitleBarInsets(top = 52.dp, toolbarStart = 76.dp)
    private val narrow = DpSize(620.dp, 800.dp)
    private val phone = DpSize(390.dp, 844.dp)

    private fun run(size: DpSize, theme: KitTheme, titleBar: EditorTitleBarInsets, block: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
            setContent {
                KitTestHost(theme, size, MotionPolicy.Off) {
                    // The window: the host's padding (if any) would sit inside `sharedComposeEditorScreen`.
                    Box(Modifier.fillMaxSize().testTag(windowTag)) {
                        EditorScreen(
                            imageList = listOf(photo),
                            waterMark = WaterMark.default,
                            selectedImage = photo,
                            templates = emptyList(),
                            preview = { modifier -> Box(modifier.testTag("testPreview")) },
                            thumbnail = { _, _, modifier -> Box(modifier) },
                            onBack = {},
                            onAddMoreImages = {},
                            onShowSaveDialog = {},
                            onGoAboutScreen = null,
                            onImageSelected = {},
                            onConfigChange = {},
                            onUseTemplate = {},
                            onAddTemplate = {},
                            onUpdateTemplate = {},
                            onDeleteTemplate = {},
                            layoutClass = editorLayoutClass(size.width.value, size.height.value),
                            titleBar = titleBar,
                        )
                    }
                }
            }
            waitForIdle()
            block()
        }

    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true)

    /** [rect] relative to the window's top start corner. */
    private fun ComposeUiTest.local(rect: DpRect): DpRect {
        val screen = node(windowTag).getBoundsInRoot()
        return DpRect(rect.left - screen.left, rect.top - screen.top, rect.right - screen.left, rect.bottom - screen.top)
    }

    private fun ComposeUiTest.bounds(tag: String) = local(node(tag).getBoundsInRoot())

    /** The phone shell's Back (its top bar's navigation slot). */
    private fun ComposeUiTest.phoneBack() =
        local(onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag(EditorTestTags.Shell)), useUnmergedTree = true).getBoundsInRoot())

    private val DpRect.centerY: Dp get() = (top + bottom) / 2

    private class Layout(val back: DpRect, val export: DpRect, val stage: DpRect, val dock: DpRect)

    private fun ComposeUiTest.layout() = Layout(
        back = phoneBack(),
        export = bounds("sharedComposeSaveButton"),
        stage = bounds("sharedComposeWatermarkPreview"),
        dock = bounds(EditorTestTags.Dock),
    )

    @Test
    fun macBand_phoneTopBarSitsOnTheTrafficLightRow_afterToolbarStart() {
        var none: Layout? = null
        run(narrow, KitTheme.DarkPointer, EditorTitleBarInsets.None) { none = layout() }
        var inspectorBack: DpRect? = null
        run(DpSize(1280.dp, 800.dp), KitTheme.DarkPointer, mac) { inspectorBack = bounds(EditorTestTags.Back) }
        run(narrow, KitTheme.DarkPointer, mac) {
            node(EditorTestTags.Shell).assertExists()
            val band = layout()
            val before = none!!
            assertTrue(band.back.top < mac.top, "Back sits in the title band: ${band.back}")
            assertTrue(band.export.top < mac.top, "Export sits in the title band: ${band.export}")
            assertTrue(band.back.left >= mac.toolbarStart, "Back starts after the traffic lights: ${band.back}")
            // The inspector's rule: the bar from the window's top, its content centred on the same row.
            assertEquals(inspectorBack!!.centerY, band.back.centerY, "the phone bar's row is the inspector toolbar's")
            assertEquals(before.back.top, band.back.top)
            assertEquals(before.back.left + mac.toolbarStart, band.back.left, "only the start moves, by toolbarStart")
            assertEquals(before.export, band.export, "the end of the bar does not move")
            // Nothing else moves into (or below) the band: the stage and dock are where they are without one.
            assertEquals(before.stage, band.stage)
            assertEquals(before.dock, band.dock)
            assertTrue(band.stage.top >= band.back.bottom)
        }
    }

    @Test
    fun macBand_typingAndTheExpandedListStayOutOfTheTrafficLights() = run(narrow, KitTheme.DarkPointer, mac) {
        val barBottom = phoneBack().bottom
        node(EditorTestTags.panelControl(EditorTool.Content, "templateList")).performClick()
        waitForIdle()
        val list = bounds(EditorTestTags.library(EditorDockList.Templates))
        assertTrue(list.top >= barBottom, "the expanded list stays under the top bar: $list")
        assertTrue(bounds(EditorTestTags.LibraryClose).top >= barBottom)
        node(EditorTestTags.LibraryClose).performClick()
        waitForIdle()

        node(EditorTestTags.panelControl(EditorTool.Content, "text")).performClick()
        waitForIdle()
        val cancel = bounds(EditorTestTags.TypingCancel)
        val done = bounds(EditorTestTags.TypingDone)
        assertTrue(cancel.left >= mac.toolbarStart, "Cancel starts after the traffic lights: $cancel")
        assertTrue(cancel.top < mac.top && done.top < mac.top, "the typing bar takes the band too")
        assertTrue(bounds("sharedComposeWatermarkPreview").top >= cancel.bottom)
        assertTrue(bounds(EditorTestTags.TypingInput).top >= cancel.bottom)
    }

    /**
     * Fix 9f: on macOS the traffic lights sit centred in a 52 row (FlatLaf's large spacing), so the
     * host lowers the band's bar by [EditorTitleBarInsets.toolbarTop] (2 = (52 - 48) / 2): the phone
     * bar and the inspector toolbar move down together, their rows on the lights' (centre 26), and
     * only the start and that offset change.
     */
    @Test
    fun macBand_toolbarTop_lowersBothBarsOntoTheLightsRow() {
        val lowered = mac.copy(toolbarStart = 90.dp, toolbarTop = 2.dp)
        var inspectorBack: DpRect? = null
        run(DpSize(1280.dp, 800.dp), KitTheme.DarkPointer, lowered) { inspectorBack = bounds(EditorTestTags.Back) }
        var before: Layout? = null
        run(narrow, KitTheme.DarkPointer, mac) { before = layout() }
        run(narrow, KitTheme.DarkPointer, lowered) {
            val band = layout()
            assertEquals(26.dp, band.back.centerY, "the phone bar's row is the lights' row")
            assertEquals(26.dp, inspectorBack!!.centerY, "the inspector toolbar's row is the lights' row")
            assertEquals(before!!.back.left + 14.dp, band.back.left, "the start follows toolbarStart")
            assertEquals(before!!.back.top + 2.dp, band.back.top)
            assertTrue(band.back.top < lowered.top && band.export.top < lowered.top, "the bar stays in the band")
            assertTrue(band.stage.top >= band.back.bottom, "the stage stays under the bar")
        }
    }

    /** The placed node tagged [tag] (a slot's unplaced form is still composed), relative to the window, or null. */
    private fun ComposeUiTest.placed(tag: String): DpRect? =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            .firstOrNull { it.layoutInfo.isPlaced }
            ?.let { node -> with(Density(1f)) { local(node.boundsInRoot.let { DpRect(it.left.toDp(), it.top.toDp(), it.right.toDp(), it.bottom.toDp()) }) } }

    /**
     * Fix 9h: a very narrow macOS window (the Desktop window has no minimum size). After the
     * traffic lights' start inset the phone bar cannot hold Back, Add more images and the full
     * Export, so Export keeps only its icon, the rule the bar already has beside the filmstrip
     * counter; nothing runs past the bar's end. Without the band the same width keeps the full Export.
     */
    @Test
    fun macBand_narrowWindow_exportKeepsOnlyItsIcon() {
        val large = EditorTitleBarInsets(top = 52.dp, toolbarStart = 82.dp, toolbarTop = 2.dp)
        val tiny = DpSize(220.dp, 620.dp)
        run(tiny, KitTheme.DarkPointer, large) {
            val back = phoneBack()
            val add = bounds("sharedComposeAddMoreButton")
            assertEquals(null, placed("sharedComposeSaveButton"), "the full Export is not placed")
            val export = assertNotNull(placed("sharedComposeSaveButtonIconOnly"), "the icon-only Export is placed")
            assertTrue(back.left >= large.toolbarStart, "Back starts after the traffic lights: $back")
            assertTrue(back.right <= add.left && add.right <= export.left, "no overlap: $back $add $export")
            assertTrue(export.right <= tiny.width - 8.dp, "Export ends inside the bar's end padding: $export")
        }
        run(tiny, KitTheme.DarkPointer, EditorTitleBarInsets.None) {
            val export = assertNotNull(placed("sharedComposeSaveButton"), "without the band the full Export is placed")
            assertTrue(export.right <= tiny.width - 8.dp, "and fits: $export")
            assertEquals(null, placed("sharedComposeSaveButtonIconOnly"))
        }
        // At a normal width the band keeps the full Export.
        run(narrow, KitTheme.DarkPointer, large) {
            assertTrue(placed("sharedComposeSaveButton") != null)
            assertEquals(null, placed("sharedComposeSaveButtonIconOnly"))
        }
    }

    /**
     * None (Android, iOS, Windows, Linux): the bar from the window's top and `space-8` from its start,
     * one bar height (touch 52, pointer 48), the stage right under it. The rects are the layout at
     * fb7ef782, before the band change (the semantics bounds include the touch targets), except the
     * touch Back: the phone editor bar starts its box 4 earlier so the arrow's tip sits on the gutter.
     */
    @Test
    fun none_phoneShellLaysOutAsBefore() {
        run(phone, KitTheme.DarkTouch, EditorTitleBarInsets.None) {
            val l = layout()
            assertEquals(DpRect(0.dp, 2.dp, 48.dp, 50.dp), l.back)
            assertExportAtTheEnd(l, top = 2.dp, right = 374.dp, bottom = 50.dp)
            assertEquals(DpRect(0.dp, 52.dp, 390.dp, 559.dp), l.stage)
            assertEquals(DpRect(0.dp, 623.dp, 390.dp, 844.dp), l.dock)
        }
        run(narrow, KitTheme.DarkPointer, EditorTitleBarInsets.None) {
            val l = layout()
            assertEquals(DpRect(8.dp, 8.dp, 40.dp, 40.dp), l.back)
            assertExportAtTheEnd(l, top = 8.dp, right = 604.dp, bottom = 40.dp)
            assertEquals(DpRect(0.dp, 48.dp, 620.dp, 515.dp), l.stage)
            assertEquals(DpRect(0.dp, 591.dp, 620.dp, 800.dp), l.dock)
        }
    }

    /**
     * Export's row and end exactly. Its start is the end minus the "Export" label's width, which the
     * platform's default UI font sets (macOS and the Linux CI runner differ), so only its order:
     * after Add more images, which follows Back, with a width of its own.
     */
    private fun ComposeUiTest.assertExportAtTheEnd(l: Layout, top: Dp, right: Dp, bottom: Dp) {
        val export = l.export
        val add = bounds("sharedComposeAddMoreButton")
        assertEquals(top, export.top, "Export's top: $export")
        assertEquals(bottom, export.bottom, "Export's bottom: $export")
        assertEquals(right, export.right, "Export's end: $export")
        assertTrue(l.back.right <= add.left && add.right <= export.left, "Back, Add, Export in order: ${l.back} $add $export")
        assertTrue(export.left < export.right, "Export has a width: $export")
    }
}
