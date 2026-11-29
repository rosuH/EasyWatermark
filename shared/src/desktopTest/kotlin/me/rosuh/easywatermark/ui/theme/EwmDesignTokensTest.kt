package me.rosuh.easywatermark.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR-0042-D8: the vendored design-system token table (`docs/design/tokens.json`) is the
 * source; the Kotlin token layer must equal it. For each family: every token in the file has a
 * Kotlin property of the guide-12 name (`ink-2` → `ink2`) holding the same value (both colour
 * sets where the table has two), and the Kotlin class has no token property the file lacks
 * (public getters, read by JVM reflection, minus the listed compat members).
 */
class EwmDesignTokensTest {

    private val root: JsonObject by lazy {
        Json.parseToJsonElement(File(repoRoot(), "docs/design/tokens.json").readText()).jsonObject
    }

    // ---- colour ----------------------------------------------------------------------------

    @Test
    fun colors_equalTableInBothThemes() {
        val tokens = root.obj("color").arr("tokens").map { it.jsonObject }
        val byName = tokens.associateBy { it.str("name") }
        val themes = mapOf("dark" to EwmDarkColors, "light" to EwmLightColors)
        val problems = mutableListOf<String>()
        for ((theme, colors) in themes) {
            val kotlin = getterValues(colors)
            for (token in tokens) {
                val name = token.str("name")
                val expected = resolveColor(byName, name, theme)
                val actual = kotlin[camel(name)]
                if (actual != expected) problems += "$theme $name: table $expected, Kotlin $actual"
            }
        }
        assertNoProblems(problems)
        assertSameNames("color", tokens.map { it.str("name") }, EwmColors::class.java)
    }

    // ---- type ------------------------------------------------------------------------------

    @Test
    fun type_equalsTable() {
        val numFamily = FontFamily.Cursive // sentinel: proves value styles take the passed family
        val type = ewmType(numFamily)
        val kotlin = getterValues(type)
        val families = root.obj("type").obj("families")
        val problems = mutableListOf<String>()
        val names = mutableListOf<String>()
        for (group in root.obj("type").arr("groups").map { it.jsonObject }) {
            val familyKey = group.str("family")
            assertTrue(families.containsKey(familyKey), "unknown family $familyKey")
            for (style in group.arr("styles").map { it.jsonObject }) {
                val name = style.str("name")
                names += name
                val actual = kotlin[camel(name)] as? TextStyle
                if (actual == null) {
                    problems += "type $name: no Kotlin style"
                    continue
                }
                val expectedFamily = if (familyKey == "num") numFamily else FontFamily.Default
                val expectedTracking = style["letterSpacing"]?.jsonPrimitive?.content
                    ?.let { parseEm(it) } ?: 0.sp
                val checks = listOf(
                    "fontSize" to (px(style.str("fontSize")).sp to actual.fontSize),
                    "lineHeight" to (px(style.str("lineHeight")).sp to actual.lineHeight),
                    "fontWeight" to (FontWeight(style.getValue("fontWeight").jsonPrimitive.int) to actual.fontWeight),
                    "letterSpacing" to (expectedTracking to actual.letterSpacing),
                    "fontFamily" to (expectedFamily to actual.fontFamily),
                )
                for ((what, pair) in checks) {
                    if (pair.first != pair.second) {
                        problems += "type $name.$what: table ${pair.first}, Kotlin ${pair.second}"
                    }
                }
            }
        }
        assertNoProblems(problems)
        assertSameNames("type", names, EwmType::class.java)
    }

    @Test
    fun type_numericFontFilesAreBundled() {
        // `type.fonts` lists Geist Mono 400 / 500; the TTF subsets ship in composeResources/font.
        val fonts = root.obj("type").arr("fonts").map { it.jsonObject }
        assertEquals(setOf("400", "500"), fonts.map { it.str("weight") }.toSet())
        val dir = File(repoRoot(), "shared/src/commonMain/composeResources/font")
        for (file in listOf("geist_mono_regular.ttf", "geist_mono_medium.ttf")) {
            assertTrue(File(dir, file).length() > 0, "missing $file")
        }
    }

    // ---- dimension families ------------------------------------------------------------------

    @Test
    fun space_equalsTable() = checkScalarFamily("spacing", EwmSpace.Default)

    @Test
    fun radius_equalsTable() = checkScalarFamily("radius", EwmRadius.Default)

    @Test
    fun size_equalsTable() = checkScalarFamily("size", EwmSize.Default)

    @Test
    fun breakpoint_equalsTable() = checkScalarFamily("breakpoint", EwmBreakpoint.Default)

    @Test
    fun opacity_equalsTable() = checkScalarFamily("opacity", EwmOpacity.Default)

    // ---- shadow ------------------------------------------------------------------------------

    @Test
    fun shadow_equalsTableInBothThemes() {
        val tokens = root.obj("shadow").arr("tokens").map { it.jsonObject }
        val problems = mutableListOf<String>()
        for ((theme, shadows) in mapOf("dark" to EwmDarkShadows, "light" to EwmLightShadows)) {
            val kotlin = getterValues(shadows)
            for (token in tokens) {
                val name = token.str("name")
                val expected = parseShadow(token.obj("value").str(theme))
                val actual = kotlin[camel(name)]
                if (actual != expected) problems += "$theme $name: table $expected, Kotlin $actual"
            }
        }
        assertNoProblems(problems)
        assertSameNames("shadow", tokens.map { it.str("name") }, EwmShadow::class.java)
    }

    // ---- motion ------------------------------------------------------------------------------

    @Test
    fun motion_equalsTable() {
        val durations = root.obj("duration").arr("tokens").map { it.jsonObject }
        val easings = root.obj("easing").arr("tokens").map { it.jsonObject }
        val kotlin = getterValues(EwmMotion.Default)
        val problems = mutableListOf<String>()
        for (token in durations) {
            val name = token.str("name")
            val raw = token.str("value")
            require(raw.endsWith("ms")) { "$name: $raw" }
            val expected = raw.removeSuffix("ms").toInt()
            val actual = kotlin[camel(name)]
            if (actual != expected) problems += "$name: table $expected, Kotlin $actual"
        }
        for (token in easings) {
            val name = token.str("name")
            val actual = kotlin[camel(name)] as? Easing
            if (actual == null) {
                problems += "$name: no Kotlin easing"
                continue
            }
            val expected = parseEasing(token.str("value"))
            for (i in 0..20) {
                val x = i / 20f
                if (abs(expected.transform(x) - actual.transform(x)) > 1e-4f) {
                    problems += "$name differs at $x"
                    break
                }
            }
        }
        assertNoProblems(problems)
        assertSameNames(
            "motion",
            durations.map { it.str("name") } + easings.map { it.str("name") },
            EwmMotion::class.java,
            compat = MOTION_COMPAT,
        )
    }

    // ---- helpers -----------------------------------------------------------------------------

    private fun checkScalarFamily(category: String, instance: Any) {
        val tokens = root.obj(category).arr("tokens").map { it.jsonObject }
        val kotlin = getterValues(instance)
        val problems = mutableListOf<String>()
        for (token in tokens) {
            val name = token.str("name")
            val raw = token.str("value")
            val expected: Any = if (raw.endsWith("px")) px(raw).dp else raw.toFloat()
            val actual = kotlin[camel(name)]
            if (actual != expected) problems += "$category $name: table $expected, Kotlin $actual"
        }
        assertNoProblems(problems)
        assertSameNames(category, tokens.map { it.str("name") }, instance.javaClass)
    }

    /** Kotlin token names = public no-arg getters declared on the class (inline-class mangling stripped). */
    private fun tokenProperties(cls: Class<*>): Map<String, java.lang.reflect.Method> =
        cls.declaredMethods
            .filter { java.lang.reflect.Modifier.isPublic(it.modifiers) && it.parameterCount == 0 }
            .filter { it.name.startsWith("get") && it.name.length > 3 && !it.isSynthetic }
            .associateBy { it.name.removePrefix("get").substringBefore('-').replaceFirstChar(Char::lowercaseChar) }

    /** Values boxed back into their Compose types (Color / Dp getters return the raw backing value). */
    private fun getterValues(instance: Any): Map<String, Any?> =
        tokenProperties(instance.javaClass).mapValues { (_, method) ->
            val raw = method.invoke(instance)
            val mangled = method.name.contains('-')
            when {
                !mangled -> raw
                raw is Long -> Color(raw.toULong())
                raw is Float -> Dp(raw)
                else -> raw
            }
        }

    private fun assertSameNames(
        family: String,
        tableNames: List<String>,
        cls: Class<*>,
        compat: Set<String> = emptySet(),
    ) {
        val expected = tableNames.map(::camel).toSet()
        val actual = tokenProperties(cls).keys - compat
        val missing = expected - actual
        val extra = actual - expected
        assertTrue(missing.isEmpty() && extra.isEmpty(), "$family: missing in Kotlin $missing; not in table $extra")
    }

    private fun assertNoProblems(problems: List<String>) {
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    private fun resolveColor(byName: Map<String, JsonObject>, name: String, theme: String): Color {
        val raw = byName.getValue(name).obj("value").str(theme)
        if (raw.startsWith("{")) return resolveColor(byName, raw.trim('{', '}'), theme)
        return parseHex(raw)
    }

    private fun parseHex(raw: String): Color {
        val hex = raw.removePrefix("#")
        val rgb = hex.substring(0, 6).toLong(16)
        val alpha = if (hex.length == 8) hex.substring(6, 8).toLong(16) else 0xFF
        return Color(((alpha shl 24) or rgb).toInt())
    }

    private fun parseShadow(raw: String): EwmShadowSpec = EwmShadowSpec(
        raw.split(",").map { part ->
            val bits = part.trim().split(Regex("\\s+"))
            val color = parseHex(bits.last())
            val lengths = bits.dropLast(1).map { px(it).dp }
            EwmShadowLayer(
                offsetX = lengths[0],
                offsetY = lengths[1],
                blur = lengths.getOrElse(2) { 0.dp },
                spread = lengths.getOrElse(3) { 0.dp },
                color = color,
            )
        },
    )

    private fun parseEasing(raw: String): Easing {
        if (raw == "linear") return Easing { it }
        val args = raw.removePrefix("cubic-bezier(").removeSuffix(")").split(",").map { it.trim().toFloat() }
        return CubicBezierEasing(args[0], args[1], args[2], args[3])
    }

    private fun px(raw: String): Float = if (raw == "0") 0f else raw.removeSuffix("px").toFloat()

    private fun parseEm(raw: String) = raw.removeSuffix("em").toFloat().em

    /** Guide 12 naming: `control-sm-touch` → `controlSmTouch`, `ink-2` → `ink2`. */
    private fun camel(name: String): String =
        name.split('-').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar(Char::uppercaseChar) }
            .joinToString("")

    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
    private fun JsonObject.arr(key: String): JsonArray = getValue(key).jsonArray
    private fun JsonObject.str(key: String): String = (getValue(key) as JsonPrimitive).content

    private fun repoRoot(): File {
        val marker = "docs/design/tokens.json"
        val cwd = File("").absoluteFile
        listOf(cwd, cwd.parentFile).firstOrNull { it != null && File(it, marker).isFile }?.let { return it }
        var walk: File? = cwd
        while (walk != null) {
            if (File(walk, "settings.gradle.kts").isFile && File(walk, marker).isFile) return walk
            walk = walk.parentFile
        }
        fail("could not resolve repo root from ${cwd.absolutePath}")
    }

    private companion object {
        /** Pre-v21 names kept on [EwmMotion] by the compat region; empty once it is deleted. */
        val MOTION_COMPAT = setOf(
            "logoSweepMs", "shellMediumMs", "shellShortMs", "contentEnterScale", "exportWipeMs",
            "exportCheckAppearMs", "contentSizeMs", "optionPanelSlideMs", "optionPanelFadeMs",
            "dialogHostEnterDelayMs", "dialogHostExitMs", "gallerySelectMs", "gallerySelectScale",
            "previewCrossfadeMinMs", "previewCrossfadeMaxMs", "firstPreviewRevealMs",
            "textCaretBlinkMs", "contentThemeTransitionMs",
        )
    }
}
