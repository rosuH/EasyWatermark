package me.rosuh.easywatermark.ui

import kotlin.test.Test
import me.rosuh.easywatermark.ui.editor.EditorLayoutSpec
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.theme.EwmTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR-0026 layout class fixtures — Compact / Medium stack, Expanded@800 dual-pane
 * (amended 2026-08-16 from 840 so 11" iPads reach dual-pane in portrait),
 * Wide@1440 classified but same dual-pane chrome (no left session rail).
 *
 * UI refresh phase 5: the height counts (design system guide 04): under 560 high is short
 * (CompactShort below 600 wide, Short from 600 at any width), and a 600–799 window taller than 1.3 ×
 * its width is MediumTall. An unknown height (≤ 0, not finite) counts as tall.
 */
class EditorLayoutClassTest {

    @Test
    fun fixtures_requiredBreakpoints() {
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(360f, 640f))
        assertEquals(EditorLayoutClass.MediumTall, editorLayoutClass(600f, 800f), "800 > 1.3 × 600: tall-medium (the dock either way)")
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(799f, 800f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(800f, 800f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1024f, 768f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1439f, 900f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1440f, 900f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1600f, 900f))
    }

    /** The width thresholds, at a height that is neither short nor tall (and with no height at all). */
    @Test
    fun thresholds_widthPrimary_adr0026() {
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(599.9f, 700f))
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(600f, 700f))
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(799.9f, 700f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(800f, 700f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1439.9f, 700f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1440f, 700f))
        // Hosts that only know the width (Android's export presentation before phase 5) keep the width bands.
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(599.9f))
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(700f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(800f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1440f, Float.NaN))
    }

    /** ADR-0026-A2 / A3: under 560 high is short at every width, and short wins over the width bands. */
    @Test
    fun shortWindows_heightUnder560() {
        assertEquals(EditorLayoutClass.CompactShort, editorLayoutClass(390f, 420f), "phone split screen")
        assertEquals(EditorLayoutClass.CompactShort, editorLayoutClass(599.9f, 559.9f))
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(390f, 560f), "560 is not short")
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(600f, 100f))
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(799.9f, 100f))
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(800f, 360f), "landscape phone (design system example)")
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(900f, 480f), "short desktop window")
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(1280f, 500f))
        assertEquals(EditorLayoutClass.Short, editorLayoutClass(1920f, 540f))
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1280f, 560f))
    }

    /** 600–799: taller than 1.3 × the width is MediumTall (the phone dock either way while ADR-0026-A1 is unsigned). */
    @Test
    fun mediumWindows_tallRatio() {
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(700f, 820f), "desktop narrow window / foldable inner screen")
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(673f, 841f), "foldable inner screen portrait (1.25)")
        assertEquals(EditorLayoutClass.Medium, editorLayoutClass(700f, 909f), "just under 1.3 stays Medium")
        assertEquals(EditorLayoutClass.MediumTall, editorLayoutClass(700f, 911f))
        assertEquals(EditorLayoutClass.MediumTall, editorLayoutClass(744f, 1133f), "iPad mini portrait")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(841f, 673f), "foldable inner screen landscape")
    }

    /**
     * iPad portrait logical widths (points == Dp on iOS). Guards the ADR-0026 amendment:
     * every iPad except mini must reach dual-pane without relying on landscape.
     */
    @Test
    fun ipadPortraitWidths_reachDualPane() {
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(820f, 1180f), "iPad Air 11\"")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(834f, 1210f), "iPad Pro 11\"")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1024f, 1366f), "iPad Air 13\"")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1032f, 1376f), "iPad Pro 13\"")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(834f, 1194f), "iPad 11\" portrait (EditorTablet)")
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1024f, 1366f), "iPad 13\" portrait")
        // iPad mini stays on the stack — 744dp is too narrow for an inspector; it is tall-medium.
        assertEquals(EditorLayoutClass.MediumTall, editorLayoutClass(744f, 1133f), "iPad mini")
    }

    /** At the new floor the preview pane must still be wider than the phones Compact serves. */
    @Test
    fun expandedFloor_leavesUsablePreviewPane() {
        val inspector = EditorLayoutSpec.of(EditorLayoutClass.Expanded, EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP).inspectorWidth
        assertEquals(EwmInspectorWidth.S, inspector)
        val previewPaneDp = EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP - EwmTheme.size.inspectorS.value
        assertTrue(
            previewPaneDp >= 400f,
            "preview pane at the Expanded floor is ${previewPaneDp}dp, narrower than a large phone",
        )
    }

    @Test
    fun invalidWidth_isCompact() {
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(0f, 640f))
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(-1f, 640f))
        assertEquals(EditorLayoutClass.Compact, editorLayoutClass(Float.NaN, 640f))
    }

    @Test
    fun galleryMinCell_yieldsFourColumnsOnPhoneWidth() {
        val phoneWidth = 360f
        val cols = (phoneWidth / GALLERY_ADAPTIVE_MIN_CELL_DP).toInt()
        assertEquals(4, cols, "min cell $GALLERY_ADAPTIVE_MIN_CELL_DP should allow ~4 cols at 360dp")
        val tabletWidth = 1024f
        val more = (tabletWidth / GALLERY_ADAPTIVE_MIN_CELL_DP).toInt()
        assertTrue(more > 4, "expanded width must yield more than 4 columns")
    }

    @Test
    fun expandedAndWide_useSupportingPaneTokens() {
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(800f, 768f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1440f, 900f))
        assertEquals(800f, EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP)
        assertEquals(1440f, EDITOR_LAYOUT_WIDE_MIN_WIDTH_DP)
    }

    @Test
    fun wideBand_stillClassifiedAt1440_dualPaneChrome() {
        // Wide remains a width band; chrome matches Expanded (no three-zone left rail).
        assertEquals(EditorLayoutClass.Expanded, editorLayoutClass(1439f, 900f))
        assertEquals(EditorLayoutClass.Wide, editorLayoutClass(1440f, 900f))
    }
}
