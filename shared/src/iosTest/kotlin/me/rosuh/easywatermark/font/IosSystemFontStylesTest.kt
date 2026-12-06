package me.rosuh.easywatermark.font

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Typeface
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.IosTextRasterEnv
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import platform.Foundation.NSTemporaryDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The owner's iPhone: with an installed system font chosen (Galvji), the Font tool's Bold / Italic /
 * Bold italic segments were disabled and could not be tapped. A system family that has those faces
 * must offer them, and the watermark must render each with its own face (preview and export share
 * [CommonWatermarkPipeline]): no style is offered that the pipeline would draw as the regular face.
 */
class IosSystemFontStylesTest {
    private val AllTypefaces = listOf(TextTypeface.Normal, TextTypeface.Bold, TextTypeface.Italic, TextTypeface.BoldItalic)
    private val access = IosWatermarkFontAccess(rootPath = NSTemporaryDirectory() + "ewm-font-styles-test")
    private val env = IosTextRasterEnv.textRasterEnv()

    private fun raster(family: FontFamily, typeface: TextTypeface): List<Int> {
        val config = WaterMark.default.copy(text = "Hamburgefonstiv", textSize = 40f, degree = 0f, textTypeface = typeface)
        val map = CommonWatermarkPipeline.composeTextCellRaster(1000, config, env, family).bitmap.toPixelMap()
        return List(map.width * map.height) { i -> (map[i % map.width, i / map.width].alpha * 255).toInt() }
    }

    /** The faces the family really has, read straight from the system font manager. */
    private fun realFaces(family: String): Set<TextTypeface> = AllTypefaces.filter { t ->
        val face = FontMgr.default.matchFamilyStyle(family, t.skStyle()) ?: return@filter false
        val bold = face.fontStyle.weight >= 600
        val italic = face.fontStyle.slant != org.jetbrains.skia.FontSlant.UPRIGHT
        face.close()
        bold == (t == TextTypeface.Bold || t == TextTypeface.BoldItalic) &&
            italic == (t == TextTypeface.Italic || t == TextTypeface.BoldItalic)
    }.toSet()

    private fun TextTypeface.skStyle(): FontStyle = when (this) {
        TextTypeface.Normal -> FontStyle.NORMAL
        TextTypeface.Bold -> FontStyle.BOLD
        TextTypeface.Italic -> FontStyle.ITALIC
        TextTypeface.BoldItalic -> FontStyle.BOLD_ITALIC
    }

    @Test
    fun familyWithRealFaces_offersEveryFace_andRendersEachWithItsOwnFace() = runBlocking {
        // Georgia ships Regular, Bold, Italic and Bold Italic on every iOS.
        val family = "Georgia"
        assertEquals(AllTypefaces.toSet(), realFaces(family), "precondition: $family has four faces")
        val resolved = access.resolve(WatermarkFontRef.System(IosWatermarkFontAccess.PLATFORM, family))
        assertIs<FontResolution.Success>(resolved)
        assertEquals(realFaces(family), resolved.supportedStyles.styles, "$family offers exactly the faces it has")
        val rasters = AllTypefaces.associateWith { raster(resolved.family, it) }
        AllTypefaces.forEach { a ->
            AllTypefaces.filter { it != a }.forEach { b ->
                assertNotEquals(rasters[a], rasters[b], "$family: $a and $b render the same pixels (one face drawn for both)")
            }
        }
        // The regular face is the one the single-face family drew before: Normal does not change.
        val regular = FontMgr.default.matchFamilyStyle(family, FontStyle.NORMAL)!!
        val before = raster(FontFamily(Typeface(regular, family)), TextTypeface.Normal)
        assertEquals(before, rasters[TextTypeface.Normal], "$family Normal renders as it did before")
    }

    /** Whatever a family offers, each offered style renders with a face of its own (no regular face posing as bold). */
    @Test
    fun everyOfferedStyle_rendersDistinctly_forTheOwnersFontAndOthers() = runBlocking {
        for (family in listOf("Galvji", "Helvetica Neue", "Avenir Next", "Courier New", "Zapfino")) {
            val resolved = access.resolve(WatermarkFontRef.System(IosWatermarkFontAccess.PLATFORM, family))
            if (resolved !is FontResolution.Success) continue
            val offered = resolved.supportedStyles.styles
            println("IosSystemFontStylesTest: $family offers $offered; real faces ${realFaces(family)}")
            assertEquals(realFaces(family).ifEmpty { offered }, offered, "$family offers exactly its real faces")
            assertTrue(offered.isNotEmpty())
            val rasters = offered.associateWith { raster(resolved.family, it) }
            offered.forEach { a ->
                offered.filter { it != a }.forEach { b ->
                    assertNotEquals(rasters[a], rasters[b], "$family: offered $a and $b render the same pixels")
                }
            }
        }
    }
}
