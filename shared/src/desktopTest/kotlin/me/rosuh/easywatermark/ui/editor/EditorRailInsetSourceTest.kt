package me.rosuh.easywatermark.ui.editor

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The short window's side panes take a side safe-area inset (a landscape cutout, a 3-button bar on
 * the start edge) outside their designed width (#350). The Skiko test host has no way to set window
 * insets, so this reads the modifier order: an inset padded inside a fixed width squeezed the rail's
 * strip into slivers on the device.
 */
class EditorRailInsetSourceTest {

    private val source by lazy { read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/editor/EditorInspectorScreen.kt") }

    @Test
    fun railPadsTheStartInsetOutsideItsWidth() {
        val rail = source.substringAfter("private fun EditorRail(").substringBefore("EditorPhoneFilmstrip(")
        val inset = rail.indexOf(".windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start")
        val width = rail.indexOf(".width(editorFilmstripHeight())")
        assertTrue(inset >= 0 && width >= 0, "the rail pads the start inset and keeps the strip's width")
        assertTrue(inset < width, "the start inset is added outside the rail's width, not taken from it")
    }

    @Test
    fun tabbedInspectorPadsTheEndInsetOutsideItsWidth() {
        val shell = source.substringAfter("if (rail) Box(").substringBefore("EwmInspectorTabbed(")
        val pane = shell.substringAfterLast("Box(")
        assertTrue(".windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End" in pane, "the inspector pane pads the end inset")
        assertFalse(".width(" in pane, "the pane wraps the inspector's own width, so the end inset adds to it")
    }

    /** The test window has no insets to draw beside, so the order is checked in the source. */
    @Test
    fun theInspectorsStartLineIsDrawnOutsideTheInsets() {
        val panes = listOf(
            source.substringAfter("if (rail) Box(").substringBefore("EwmInspectorTabbed("),
            source.substringBefore(".testTag(\"editorExpandedControlsPane\")").substringAfterLast("Column("),
        )
        panes.forEach { pane ->
            val line = pane.indexOf(".ewmHairline(EwmEdge.Start")
            val inset = pane.lastIndexOf(".windowInsetsPadding(")
            assertTrue(line in 0 until inset, "the pane draws its start line before it pads the insets")
        }
    }

    private fun read(path: String): String {
        val cwd = File("").absoluteFile
        return listOf(File(path), File(cwd, path), File(cwd.parentFile, path)).first { it.isFile }.readText()
    }
}
