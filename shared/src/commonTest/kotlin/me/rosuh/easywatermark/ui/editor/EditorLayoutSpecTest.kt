package me.rosuh.easywatermark.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.EDITOR_A1_MEDIUM_USES_INSPECTOR
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.editor.tools.EditorInspectorListPresentation
import me.rosuh.easywatermark.ui.inspectorCaptureTool
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarFile

/**
 * The layout description both editor shells read (UI refresh phase 5; guide 04, Inspector,
 * EditorDesktop, EditorWide, EditorLandscape, EditorPhoneShort; ADR-0026 amendment as ruled:
 * A1 off, A2 / A3 / A4 / A5 on), on real device and window sizes.
 */
class EditorLayoutSpecTest {
    private data class Row(
        val name: String,
        val w: Float,
        val h: Float,
        val shell: EditorShellKind,
        val width: EwmInspectorWidth?,
        val collapsible: Boolean,
        val filmstrip: EditorFilmstripPlacement,
        val dock: EditorDockPlacement?,
    )

    private val table = listOf(
        Row("phone 390 × 844", 390f, 844f, EditorShellKind.Dock, null, false, EditorFilmstripPlacement.UnderStage, EditorDockPlacement.Fixed),
        Row("phone split 390 × 420", 390f, 420f, EditorShellKind.Dock, null, false, EditorFilmstripPlacement.TopBarCounter, EditorDockPlacement.Floating),
        Row("foldable inner 673 × 841 (A1 off)", 673f, 841f, EditorShellKind.Dock, null, false, EditorFilmstripPlacement.UnderStage, EditorDockPlacement.Fixed),
        Row("iPad mini 744 × 1133", 744f, 1133f, EditorShellKind.Dock, null, false, EditorFilmstripPlacement.UnderStage, EditorDockPlacement.Fixed),
        Row("iPad 11\" 820 × 1180", 820f, 1180f, EditorShellKind.Inspector, EwmInspectorWidth.S, true, EditorFilmstripPlacement.UnderStage, null),
        Row("iPad 11\" 834 × 1194", 834f, 1194f, EditorShellKind.Inspector, EwmInspectorWidth.S, true, EditorFilmstripPlacement.UnderStage, null),
        Row("foldable inner landscape 841 × 673", 841f, 673f, EditorShellKind.Inspector, EwmInspectorWidth.S, true, EditorFilmstripPlacement.UnderStage, null),
        Row("iPad 13\" 1024 × 1366", 1024f, 1366f, EditorShellKind.Inspector, EwmInspectorWidth.S, true, EditorFilmstripPlacement.UnderStage, null),
        Row("iPad 13\" 1032 × 1376", 1032f, 1376f, EditorShellKind.Inspector, EwmInspectorWidth.S, true, EditorFilmstripPlacement.UnderStage, null),
        Row("desktop 1280 × 800", 1280f, 800f, EditorShellKind.Inspector, EwmInspectorWidth.M, true, EditorFilmstripPlacement.UnderStage, null),
        Row("desktop 1440 × 900", 1440f, 900f, EditorShellKind.Inspector, EwmInspectorWidth.M, false, EditorFilmstripPlacement.UnderStage, null),
        Row("desktop 1920 × 1080", 1920f, 1080f, EditorShellKind.Inspector, EwmInspectorWidth.L, false, EditorFilmstripPlacement.UnderStage, null),
        Row("landscape phone 800 × 360", 800f, 360f, EditorShellKind.Rail, EwmInspectorWidth.S, false, EditorFilmstripPlacement.VerticalRail, null),
        Row("short desktop 900 × 480", 900f, 480f, EditorShellKind.Rail, EwmInspectorWidth.S, false, EditorFilmstripPlacement.VerticalRail, null),
        Row("short wide desktop 1920 × 500", 1920f, 500f, EditorShellKind.Rail, EwmInspectorWidth.S, false, EditorFilmstripPlacement.VerticalRail, null),
        Row("short desktop 1280 × 640", 1280f, 640f, EditorShellKind.Inspector, EwmInspectorWidth.M, true, EditorFilmstripPlacement.UnderStage, null),
    )

    @Test
    fun deviceTable() {
        table.forEach { row ->
            val spec = editorLayoutSpec(row.w, row.h)
            assertEquals(row.shell, spec.shell, "${row.name}: shell")
            assertEquals(row.width, spec.inspectorWidth, "${row.name}: inspector width")
            assertEquals(row.collapsible, spec.inspectorCollapsible, "${row.name}: collapsible")
            assertEquals(row.filmstrip, spec.filmstrip, "${row.name}: filmstrip")
            assertEquals(row.dock, spec.dock, "${row.name}: dock")
            assertEquals(row.shell != EditorShellKind.Dock, spec.usesInspector, "${row.name}: uses inspector")
        }
    }

    /** guide 04: S 600–1279, M 1280–1919 (`bp-inspector-m`), L ≥ 1920 (`bp-inspector-l`); folding stops at `bp-wide` 1440. */
    @Test
    fun inspectorWidthAndFoldingThresholds() {
        assertEquals(EwmInspectorWidth.S, editorLayoutSpec(1279f, 800f).inspectorWidth)
        assertEquals(EwmInspectorWidth.M, editorLayoutSpec(1280f, 800f).inspectorWidth)
        assertEquals(EwmInspectorWidth.M, editorLayoutSpec(1919f, 800f).inspectorWidth)
        assertEquals(EwmInspectorWidth.L, editorLayoutSpec(1920f, 800f).inspectorWidth)
        assertTrue(editorLayoutSpec(1439f, 900f).inspectorCollapsible)
        assertFalse(editorLayoutSpec(1440f, 900f).inspectorCollapsible)
    }

    /** ADR-0026-A1 is one constant: today Medium keeps the dock; signed, it gets the narrow, folding inspector. */
    @Test
    fun a1IsOneConstant() {
        val medium = EditorLayoutSpec.of(EditorLayoutClass.Medium, 700f)
        if (EDITOR_A1_MEDIUM_USES_INSPECTOR) {
            assertEquals(EditorShellKind.Inspector, medium.shell)
            assertEquals(EwmInspectorWidth.S, medium.inspectorWidth)
            assertTrue(medium.inspectorCollapsible)
        } else {
            assertEquals(EditorShellKind.Dock, medium.shell)
            assertNull(medium.inspectorWidth)
        }
        assertEquals(EditorShellKind.Dock, EditorLayoutSpec.of(EditorLayoutClass.MediumTall, 744f).shell)
    }

    @Test
    fun pageFollowsTypingExportAndTheGroupsListPresentation() {
        val rest = EditorDockState()
        val fonts = rest.reduce(EditorDockEvent.Expand(EditorDockList.Fonts))
        val typing = rest.reduce(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"))
        val page = { _: EditorDockList -> EditorInspectorListPresentation.Page }
        val popover = { _: EditorDockList -> EditorInspectorListPresentation.Popover }
        val inline = { _: EditorDockList -> EditorInspectorListPresentation.Inline }
        assertNull(editorInspectorPage(rest, tabbed = false, exportOpen = false, presentation = page))
        assertEquals(EditorInspectorPageKey.Library(EditorDockList.Fonts), editorInspectorPage(fonts, tabbed = false, exportOpen = false, presentation = page))
        assertNull(editorInspectorPage(fonts, tabbed = false, exportOpen = false, presentation = popover), "a popover is the group's")
        assertNull(editorInspectorPage(fonts, tabbed = false, exportOpen = false, presentation = inline), "an inline list is the group's")
        assertEquals(EditorInspectorPageKey.Library(EditorDockList.Fonts), editorInspectorPage(fonts, tabbed = true, exportOpen = false, presentation = popover), "tabs: every list is a page")
        assertEquals(EditorInspectorPageKey.Export, editorInspectorPage(fonts, tabbed = false, exportOpen = true, presentation = page))
        assertEquals(EditorInspectorPageKey.Typing, editorInspectorPage(typing, tabbed = false, exportOpen = true, presentation = page))
    }

    /** EditorFold: the tool stays while its group shows; otherwise the topmost group in view takes over. */
    @Test
    fun toolInViewAfterScrolling() {
        val order = EditorTool.entries
        val spans = mapOf(
            EditorTool.Content to InspectorGroupSpan(0, 200),
            EditorTool.Font to InspectorGroupSpan(200, 320),
            EditorTool.Color to InspectorGroupSpan(320, 440),
            EditorTool.Adjust to InspectorGroupSpan(440, 600),
            EditorTool.Tile to InspectorGroupSpan(600, 720),
        )
        assertEquals(EditorTool.Adjust, inspectorToolInView(spans, order, scroll = 0, viewport = 500, current = EditorTool.Adjust))
        assertEquals(EditorTool.Content, inspectorToolInView(spans, order, scroll = 0, viewport = 300, current = EditorTool.Tile))
        assertEquals(EditorTool.Color, inspectorToolInView(spans, order, scroll = 330, viewport = 300, current = EditorTool.Content))
        assertEquals(EditorTool.Font, inspectorToolInView(emptyMap(), order, scroll = 0, viewport = 300, current = EditorTool.Font))
    }

    /** ADR-0040-A3: 1% per press, ⇧ 10%; other keys are not the stage's. */
    @Test
    fun arrowStep() {
        assertEquals(Offset(-0.01f, 0f), stageNudgeFor(Key.DirectionLeft, shift = false))
        assertEquals(Offset(0.1f, 0f), stageNudgeFor(Key.DirectionRight, shift = true))
        assertEquals(Offset(0f, -0.01f), stageNudgeFor(Key.DirectionUp, shift = false))
        assertEquals(Offset(0f, 0.1f), stageNudgeFor(Key.DirectionDown, shift = true))
        assertNull(stageNudgeFor(Key.Enter, shift = false))
    }

    @Test
    fun toolbarFileName() {
        assertEquals("DSC_0412" to ".jpg", editorFileNameParts(MediaRef("/Users/a/Pictures/DSC_0412.jpg")))
        assertEquals("tower portrait" to ".jpeg", editorFileNameParts(MediaRef("file:///tmp/tower portrait.jpeg")))
        assertEquals("README" to null, editorFileNameParts(MediaRef("/tmp/README")))
        assertEquals(null to null, editorFileNameParts(MediaRef("content://media/external/images/media/1000023")), "no usable name: size only")
        assertEquals(null to null, editorFileNameParts(MediaRef("")))
        // iOS working copies (IosSourceStager): the user never saw these names; the import keeps none.
        assertEquals(null to null, editorFileNameParts(MediaRef("/private/var/tmp/ewm_src_77F7CFDA-0B90-4F86-B1A2-0123456789AB")))
        assertEquals(null to null, editorFileNameParts(MediaRef("file:///tmp/ewm_src_77F7CFDA.jpg")))
        assertEquals(null to null, editorFileNameParts(MediaRef("/tmp/ewm_import_provisional_77F7CFDA")))
        // Only the prefix marks a working copy: a user's file that merely mentions it keeps its name.
        assertEquals("my_ewm_src_notes" to ".png", editorFileNameParts(MediaRef("/Users/a/my_ewm_src_notes.png")))
    }

    /** ImageInfo's 1 × 1 start (an import that read no header) is "size not known", never a size. */
    @Test
    fun toolbarSizeKnown() {
        assertFalse(editorPixelSizeKnown(1, 1))
        assertFalse(editorPixelSizeKnown(0, 0))
        assertFalse(editorPixelSizeKnown(4000, 0))
        assertTrue(editorPixelSizeKnown(4000, 6000))
        assertTrue(editorPixelSizeKnown(2, 1))
        assertNull(editorTopBarFile(ImageInfoUi(MediaRef("/tmp/a.jpg"), width = 1, height = 1)))
        assertEquals(
            EwmTopBarFile(null, null, 4000, 6000),
            editorTopBarFile(ImageInfoUi(MediaRef("/tmp/ewm_src_77F7CFDA"), width = 4000, height = 6000)),
        )
    }

    @Test
    fun oldInspectorTabHookMapsToATool() {
        assertNull(inspectorCaptureTool(0))
        assertEquals(EditorTool.Adjust, inspectorCaptureTool(1))
        assertEquals(EditorTool.Tile, inspectorCaptureTool(2))
    }
}
