package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR-0042-D2: the native fills that exist before Compose draws hold the dark `stage` value, so
 * cold start does not jump from a native colour to the first Compose frame (Launch paints
 * `stage`). Each copy is read from its source file and compared with the vendored token table
 * and [EwmDarkColors]. The light value arrives with the Launch rebuild (phase 3).
 */
class NativeLaunchFillTest {

    private val root: File by lazy { repoRoot() }

    private val stageRgb: Int by lazy {
        val tokens = Json.parseToJsonElement(File(root, "docs/design/tokens.json").readText())
            .jsonObject.getValue("color").jsonObject.getValue("tokens").jsonArray
        val stage = tokens.map { it.jsonObject }
            .single { (it.getValue("name") as JsonPrimitive).content == "stage" }
        val dark = (stage.getValue("value").jsonObject.getValue("dark") as JsonPrimitive).content
        val rgb = dark.removePrefix("#").toInt(16)
        assertEquals(EwmDarkColors.stage.toArgb() and 0xFFFFFF, rgb, "EwmDarkColors.stage vs table")
        rgb
    }

    @Test
    fun android_splashScreenBackground_isStage() {
        val xml = File(root, "app/src/main/res/values/colors.xml").readText()
        val hex = Regex("""<color name="splash_screen_background">#([0-9A-Fa-f]{6})</color>""")
            .find(xml)?.groupValues?.get(1)
            ?: fail("splash_screen_background missing or not #RRGGBB")
        assertEquals(hex(stageRgb), hex.uppercase(), "Android starting-window / OS splash fill")
    }

    @Test
    fun android_launchThemes_useTheStageColour() {
        // The value is pinned above; the themes must reference it, not a literal.
        val themes = mapOf(
            "values/themes.xml" to "android:windowBackground",
            "values-v31/themes.xml" to "android:windowSplashScreenBackground",
            "values-night-v31/themes.xml" to "android:windowSplashScreenBackground",
        )
        for ((path, attr) in themes) {
            val xml = File(root, "app/src/main/res/$path").readText()
            assertTrue(
                xml.contains("""<item name="$attr">@color/splash_screen_background</item>"""),
                "$path: $attr must be @color/splash_screen_background",
            )
        }
    }

    @Test
    fun ios_launchBackgroundColorSet_isStage() {
        val json = Json.parseToJsonElement(
            File(root, "iosApp/iosApp/Assets.xcassets/LaunchBackground.colorset/Contents.json")
                .readText(),
        ).jsonObject
        val colors = json.getValue("colors").jsonArray
        assertEquals(1, colors.size, "LaunchBackground has one (universal, any-appearance) entry")
        val color = colors[0].jsonObject.getValue("color").jsonObject
        assertEquals("srgb", (color.getValue("color-space") as JsonPrimitive).content)
        val c = color.getValue("components").jsonObject
        fun channel(name: String): Int = parseChannel((c.getValue(name) as JsonPrimitive).content)
        assertEquals(stageRgb, (channel("red") shl 16) or (channel("green") shl 8) or channel("blue"))
        assertEquals("1.000", (c.getValue("alpha") as JsonPrimitive).content)
    }

    @Test
    fun ios_swiftUiRootBackground_isStage() {
        val swift = File(root, "iosApp/iosApp/ContentView.swift").readText()
        val m = Regex(
            """private var productBackground: Color \{\s*Color\(red: 0x([0-9A-Fa-f]{2}) / 255\.0, green: 0x([0-9A-Fa-f]{2}) / 255\.0, blue: 0x([0-9A-Fa-f]{2}) / 255\.0\)""",
        ).find(swift) ?: fail("ContentView.productBackground not found in the expected form")
        val (r, g, b) = m.destructured
        assertEquals(stageRgb, (r.toInt(16) shl 16) or (g.toInt(16) shl 8) or b.toInt(16))
    }

    @Test
    fun desktop_windowBackground_isStageToken() {
        // Desktop reads the token directly; pin that the pre-paint and root fill use it.
        val window = File(
            root,
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        ).readText()
        assertTrue(
            window.contains("applyProductWindowChrome(composeWindow, EwmDarkColors.stage)"),
            "AWT pre-paint in SwingWindow init must be EwmDarkColors.stage",
        )
        assertTrue(
            window.contains("val windowChromeColor = EwmDarkColors.stage"),
            "window root fill must be EwmDarkColors.stage",
        )
        assertEquals(stageRgb, EwmDarkColors.stage.toArgb() and 0xFFFFFF)
        assertEquals(Color(0xFF000000.toInt() or stageRgb), EwmDarkColors.stage)
    }

    private fun parseChannel(raw: String): Int = when {
        raw.startsWith("0x", ignoreCase = true) -> raw.substring(2).toInt(16)
        raw.contains('.') -> Math.round(raw.toFloat() * 255f)
        else -> raw.toInt()
    }

    private fun hex(rgb: Int): String = "%06X".format(rgb)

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
}
