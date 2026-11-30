package me.rosuh.easywatermark.ui.icons

import androidx.compose.ui.graphics.vector.VectorPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Fails when `docs/design/icons/<name>.svg` and the generated `EwmIcons` are out of step: every
 * master's path commands, coordinates and stroke must equal what its SVG says.
 * Fix by running `python3 -I tools/ewm-icons/generate.py` from the repository root.
 */
class EwmIconsSourceSyncTest {

    @Test
    fun generatedVectorsMatchTheSvgSources() {
        val byName = EwmIcons.all.associateBy { it.name }
        val problems = mutableListOf<String>()
        for (file in EwmIconSources.svgFiles()) {
            val stem = file.nameWithoutExtension
            val master = when {
                stem.endsWith("-20") -> EwmIconMaster.Size20
                stem.endsWith("-16") -> EwmIconMaster.Size16
                else -> EwmIconMaster.Size24
            }
            val name = stem.removeSuffix("-${master.px}")
            val glyph = byName[name]
            if (glyph == null) {
                problems += "${file.name}: no EwmIcons glyph '$name'"
                continue
            }
            val svg = EwmIconSources.read(file)
            if (svg.viewBox != "0 0 ${master.px} ${master.px}") problems += "${file.name}: viewBox ${svg.viewBox}"
            val paths = glyph[master].root.filterIsInstance<VectorPath>()
            if (paths.size != svg.paths.size) {
                problems += "${file.name}: ${svg.paths.size} <path> vs ${paths.size} generated"
                continue
            }
            paths.zip(svg.paths).forEachIndexed { index, (generated, source) ->
                val where = "${file.name} path $index"
                if (generated.pathData != source) {
                    val at = generated.pathData.zip(source).indexOfFirst { (g, s) -> g != s }
                    val detail = if (at >= 0) {
                        "at #$at (${generated.pathData[at]} vs ${source[at]})"
                    } else {
                        "in length (${generated.pathData.size} vs ${source.size})"
                    }
                    problems += "$where: commands differ $detail"
                }
                if (generated.strokeLineWidth != svg.stroke.width) problems += "$where: stroke width"
                if (generated.strokeLineCap != svg.stroke.cap) problems += "$where: stroke cap"
                if (generated.strokeLineJoin != svg.stroke.join) problems += "$where: stroke join"
                if (generated.strokeLineMiter != svg.stroke.miter) problems += "$where: miter limit"
                if (generated.fill != null) problems += "$where: generated path is filled"
            }
        }
        if (problems.isNotEmpty()) {
            fail(
                "EwmIcons is out of step with docs/design/icons (run python3 -I tools/ewm-icons/generate.py):\n" +
                    problems.joinToString("\n"),
            )
        }
        assertEquals(EwmIconSources.svgFiles().size, EwmIcons.all.size * EwmIconMaster.entries.size)
    }

    /**
     * ADR-0042-D5: UI icons come only from [EwmIcons]; the Phosphor credit is gone, so no vector
     * drawable (the old Phosphor `ic_*` icons were all vectors) may ship from composeResources.
     * Raster art (the window icon, the stickers) is not an icon and stays.
     */
    @Test
    fun noVectorIconShipsBesideTheIconSet() {
        val relative = "src/commonMain/composeResources/drawable"
        val cwd = java.io.File(System.getProperty("user.dir")!!)
        val dir = listOf(java.io.File(cwd, relative), java.io.File(cwd, "shared/$relative")).first { it.isDirectory }
        val vectors = dir.listFiles { file -> file.extension == "xml" || file.extension == "svg" }!!.map { it.name }.sorted()
        assertEquals(emptyList(), vectors, "vector drawables outside EwmIcons")
    }
}
