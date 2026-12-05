package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR-0042-D2 / ADR-0032-A1–A3: the native fills that exist before Compose draws hold the `stage`
 * value of the system's light or dark set, so cold start does not jump from a native colour to the
 * first Compose frame (Launch follows the system and paints `stage`, ADR-0042-D3). Each copy is
 * read from its source file and compared with the vendored token table and [EwmDarkColors] /
 * [EwmLightColors].
 */
class NativeLaunchFillTest {

    private val root: File by lazy { repoRoot() }

    private val stage: JsonObject by lazy {
        val tokens = Json.parseToJsonElement(File(root, "docs/design/tokens.json").readText())
            .jsonObject.getValue("color").jsonObject.getValue("tokens").jsonArray
        tokens.map { it.jsonObject }
            .single { (it.getValue("name") as JsonPrimitive).content == "stage" }
            .getValue("value").jsonObject
    }

    private fun stageRgb(mode: String): Int =
        (stage.getValue(mode) as JsonPrimitive).content.removePrefix("#").toInt(16)

    private val darkRgb: Int by lazy {
        stageRgb("dark").also { assertEquals(EwmDarkColors.stage.toArgb() and 0xFFFFFF, it, "EwmDarkColors.stage vs table") }
    }

    private val lightRgb: Int by lazy {
        stageRgb("light").also { assertEquals(EwmLightColors.stage.toArgb() and 0xFFFFFF, it, "EwmLightColors.stage vs table") }
    }

    @Test
    fun android_splashScreenBackground_isStage_inBothModes() {
        assertEquals(hex(lightRgb), splashColor("values/colors.xml"), "Android starting-window fill, light (default)")
        assertEquals(hex(darkRgb), splashColor("values-night/colors.xml"), "Android starting-window fill, night")
    }

    @Test
    fun android_launchThemes_useTheStageColour() {
        // The values are pinned above; the themes must reference them, not a literal.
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
    fun android_startingWindowStatusBar_readsOnTheFill() {
        // API 23–30: the bar is the fill, its icons dark on the light fill and light on the dark one.
        for (path in listOf("values-v23/themes.xml", "values-v29/themes.xml")) {
            val xml = File(root, "app/src/main/res/$path").readText()
            assertTrue(
                xml.contains("""<item name="android:statusBarColor">@color/splash_screen_background</item>"""),
                "$path: the starting window's status bar is the launch fill",
            )
            assertTrue(
                xml.contains("""<item name="android:windowLightStatusBar">@bool/launch_light_status_bar</item>"""),
                "$path: status-bar icons follow the fill",
            )
        }
        assertEquals("true", launchLightStatusBar("values/bools.xml"))
        assertEquals("false", launchLightStatusBar("values-night/bools.xml"))
        // API 31+: the v31 themes already pair the mode with the icons.
        assertTrue(File(root, "app/src/main/res/values-v31/themes.xml").readText()
            .contains("""<item name="android:windowLightStatusBar">true</item>"""))
        assertTrue(File(root, "app/src/main/res/values-night-v31/themes.xml").readText()
            .contains("""<item name="android:windowLightStatusBar">false</item>"""))
    }

    @Test
    fun ios_launchBackgroundColorSet_isStage_inBothAppearances() {
        val json = Json.parseToJsonElement(
            File(root, "iosApp/iosApp/Assets.xcassets/LaunchBackground.colorset/Contents.json")
                .readText(),
        ).jsonObject
        val colors = json.getValue("colors").jsonArray.map { it.jsonObject }
        assertEquals(2, colors.size, "LaunchBackground has an Any (light) and a Dark entry")
        fun appearance(entry: JsonObject): String? = entry["appearances"]?.jsonArray
            ?.map { it.jsonObject }
            ?.singleOrNull { (it.getValue("appearance") as JsonPrimitive).content == "luminosity" }
            ?.let { (it.getValue("value") as JsonPrimitive).content }
        fun rgb(entry: JsonObject): Int {
            val color = entry.getValue("color").jsonObject
            assertEquals("srgb", (color.getValue("color-space") as JsonPrimitive).content)
            val c = color.getValue("components").jsonObject
            fun channel(name: String): Int = parseChannel((c.getValue(name) as JsonPrimitive).content)
            assertEquals("1.000", (c.getValue("alpha") as JsonPrimitive).content)
            return (channel("red") shl 16) or (channel("green") shl 8) or channel("blue")
        }
        assertEquals(lightRgb, rgb(colors.single { appearance(it) == null }), "Any appearance = light stage")
        assertEquals(darkRgb, rgb(colors.single { appearance(it) == "dark" }), "Dark appearance = dark stage")
    }

    @Test
    fun ios_swiftUiRootBackground_isStage_inBothAppearances() {
        val swift = File(root, "iosApp/iosApp/ContentView.swift").readText()
        val body = swift.substringAfter("private var productBackground: Color {", "")
            .substringBefore("\n    }\n", "")
        if (body.isEmpty()) fail("ContentView.productBackground not found")
        val colors = Regex(
            """UIColor\(red: 0x([0-9A-Fa-f]{2}) / 255\.0, green: 0x([0-9A-Fa-f]{2}) / 255\.0, blue: 0x([0-9A-Fa-f]{2}) / 255\.0, alpha: 1\)""",
        ).findAll(body).map { m ->
            val (r, g, b) = m.destructured
            (r.toInt(16) shl 16) or (g.toInt(16) shl 8) or b.toInt(16)
        }.toList()
        assertTrue(body.contains("userInterfaceStyle == .dark"), "productBackground follows the window's appearance")
        assertEquals(listOf(darkRgb, lightRgb), colors, "productBackground: dark stage, then light stage")
    }

    @Test
    fun desktop_windowBackground_isLaunchStage_forTheSystemMode() {
        // Desktop reads the tokens directly; pin that the pre-paint and the root fill use them.
        val window = File(
            root,
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt",
        ).readText()
        val chrome = File(
            root,
            "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindowChrome.kt",
        ).readText()
        assertTrue(
            chrome.contains("if (systemIsDark) EwmDarkColors.stage else EwmLightColors.stage"),
            "launchWindowFill is the stage of the system's set",
        )
        assertTrue(
            window.contains("val windowChromeColor = launchWindowFill(androidx.compose.foundation.isSystemInDarkTheme())"),
            "window root fill is Launch's stage for the system mode",
        )
        assertTrue(
            window.contains("applyProductWindowChrome(composeWindow, windowChromeColor)"),
            "AWT pre-paint in SwingWindow init is the same fill",
        )
        assertEquals(Color(0xFF000000.toInt() or darkRgb), EwmDarkColors.stage)
        assertEquals(Color(0xFF000000.toInt() or lightRgb), EwmLightColors.stage)
    }

    private fun splashColor(path: String): String {
        val xml = File(root, "app/src/main/res/$path").readText()
        return Regex("""<color name="splash_screen_background">#([0-9A-Fa-f]{6})</color>""")
            .find(xml)?.groupValues?.get(1)?.uppercase()
            ?: fail("$path: splash_screen_background missing or not #RRGGBB")
    }

    private fun launchLightStatusBar(path: String): String {
        val xml = File(root, "app/src/main/res/$path").readText()
        return Regex("""<bool name="launch_light_status_bar">(true|false)</bool>""")
            .find(xml)?.groupValues?.get(1)
            ?: fail("$path: launch_light_status_bar missing")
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
