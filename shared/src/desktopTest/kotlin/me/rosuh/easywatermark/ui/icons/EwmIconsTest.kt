package me.rosuh.easywatermark.ui.icons

import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EwmIconsTest {

    @Test
    fun everySourceGlyphHasThreeMastersWithItsOwnViewport() {
        val sourceNames = EwmIconSources.glyphNames()
        assertEquals(60, sourceNames.size, "design system v21 ships 60 glyphs")
        assertEquals(sourceNames, EwmIcons.all.map { it.name }, "EwmIcons.all vs docs/design/icons")

        for (glyph in EwmIcons.all) {
            for (master in EwmIconMaster.entries) {
                assertTrue(EwmIconSources.file(glyph.name, master).isFile, "${glyph.name} ${master.px} source")
                val vector = glyph[master]
                val label = "${glyph.name} @${master.px}"
                assertEquals(master.px.toFloat(), vector.viewportWidth, "$label viewportWidth")
                assertEquals(master.px.toFloat(), vector.viewportHeight, "$label viewportHeight")
                assertEquals(master.px.dp, vector.defaultWidth, "$label defaultWidth")
                assertEquals(master.px.dp, vector.defaultHeight, "$label defaultHeight")
                val paths = vector.root.toList()
                assertTrue(paths.isNotEmpty(), "$label has no paths")
                for (node in paths) {
                    val path = assertIs<VectorPath>(node, "$label: only paths, no groups")
                    assertTrue(path.pathData.isNotEmpty(), "$label: empty path")
                }
            }
        }
    }

    /** Guide 06 "从右到左": the eight glyphs that point in the reading direction. */
    @Test
    fun autoMirrorSetIsTheGuidesList() {
        val guide = setOf(
            "back", "caret-left", "caret-right", "template-list",
            "changelog", "content-text", "external", "feedback",
        )
        assertEquals(guide, EwmIcons.all.filter { it.autoMirror }.map { it.name }.toSet())
        for (glyph in EwmIcons.all) {
            for (master in EwmIconMaster.entries) {
                assertEquals(glyph.autoMirror, glyph[master].autoMirror, "${glyph.name} @${master.px}")
            }
        }
    }

    @Test
    fun propertyNamesArePascalCaseOfTheFileName() {
        assertEquals("add-photos", EwmIcons.AddPhotos.name)
        assertEquals("share-ios", EwmIcons.ShareIos.name)
        assertEquals("content-text", EwmIcons.ContentText.name)
        assertEquals("none", EwmIcons.None.name)
    }

    @Test
    fun sizePicksTheMasterByTheGuidesThresholds() {
        assertEquals(EwmIconMaster.Size16, EwmIconMaster.forSize(12.dp))
        assertEquals(EwmIconMaster.Size16, EwmIconMaster.forSize(16.dp))
        assertEquals(EwmIconMaster.Size20, EwmIconMaster.forSize(18.dp))
        assertEquals(EwmIconMaster.Size20, EwmIconMaster.forSize(20.dp))
        assertEquals(EwmIconMaster.Size24, EwmIconMaster.forSize(24.dp))
        assertEquals(EwmIconMaster.Size24, EwmIconMaster.forSize(32.dp))
        assertSame(EwmIcons.Close[EwmIconMaster.Size20], EwmIcons.Close.forSize(20.dp))
    }

    @Test
    fun mastersAreBuiltOnceAndCached() {
        for (master in EwmIconMaster.entries) {
            assertSame(EwmIcons.Delete[master], EwmIcons.Delete[master])
        }
    }
}
