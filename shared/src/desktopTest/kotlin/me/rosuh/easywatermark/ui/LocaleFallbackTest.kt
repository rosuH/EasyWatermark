package me.rosuh.easywatermark.ui

import androidx.compose.ui.ImageComposeScene
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.action_pick
import me.rosuh.easywatermark.shared.generated.resources.allStringResources
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.ResourceCaches
import org.jetbrains.compose.resources.clearBlocking
import org.jetbrains.compose.resources.stringResource

/**
 * Which translation each system locale gets. The extra folders come from `generateLocaleFallbacks`
 * in `shared/build.gradle.kts` (ADR-0019).
 */
@OptIn(ExperimentalResourceApi::class)
class LocaleFallbackTest {

    @Test
    fun every_region_and_script_gets_its_language() {
        val simplified = "选择图片"
        val traditional = "選擇圖片"
        val german = textFor("de-DE")
        val bokmal = textFor("nb-NO")
        val english = "Choose images"
        assertEquals(5, setOf(simplified, traditional, german, bokmal, english).size)

        val expected = mapOf(
            "zh" to simplified,
            "zh-CN" to simplified,
            "zh-SG" to simplified,
            "zh-MY" to simplified,
            "zh-Hans" to simplified,
            "zh-Hans-CN" to simplified,
            "zh-Hans-SG" to simplified,
            "zh-Hans-HK" to simplified,
            "zh-Hans-MO" to simplified,
            "zh-Hans-TW" to simplified,
            "zh-TW" to traditional,
            "zh-HK" to traditional,
            "zh-MO" to traditional,
            "zh-Hant" to traditional,
            "zh-Hant-TW" to traditional,
            "zh-Hant-HK" to traditional,
            "zh-Hant-MO" to traditional,
            "zh-Hant-SG" to traditional,
            "de" to german,
            "de-DE" to german,
            "de-AT" to german,
            "de-CH" to german,
            "de-LI" to german,
            "nb" to bokmal,
            "nb-NO" to bokmal,
            "nb-SJ" to bokmal,
            "no-NO" to bokmal,
            "en" to english,
            "en-GB" to english,
            "ko-KR" to english,
        )
        assertEquals(expected, expected.mapValues { (tag, _) -> textFor(tag) })
        assertEquals(expected, expected.mapValues { (tag, _) -> composedTextFor(tag) }, "inside composition")
    }

    /** A string without a Traditional translation stays English; it must not switch to Simplified. */
    @Test
    fun untranslated_strings_do_not_cross_chinese_scripts() {
        val names = { folder: String ->
            Regex("""<string name="([^"]+)"""").findAll(resourceFolders().getValue(folder).resolve("strings.xml").readText())
                .map { it.groupValues[1] }.toSet()
        }
        val simplifiedOnly = names("values-zh-rCN") - names("values-zh-rTW")
        val texts = { tag: String ->
            withLocale(tag) { simplifiedOnly.associateWith { sharedString(Res.allStringResources.getValue(it)) } }
        }
        val english = texts("en-US")
        listOf("zh-TW", "zh-HK", "zh-Hant", "zh-Hant-HK").forEach { assertEquals(english, texts(it), it) }
    }

    /** Fails when Weblate adds a region-only folder that has no entry in the fallback table. */
    @Test
    fun every_translated_language_covers_a_region_we_do_not_ship() {
        val languages = resourceFolders().keys.filter { it != "values" }.map { it.removePrefix("values-").substringBefore('-') }
        assertTrue(languages.size >= 15, "found only $languages")
        val english = textFor("en-US")
        languages.toSet().forEach { language ->
            assertTrue(textFor("$language-AQ") != english, "$language has no fallback for other regions")
        }
    }

    private fun textFor(tag: String): String = withLocale(tag) { sharedString(Res.string.action_pick) }

    private fun composedTextFor(tag: String): String = withLocale(tag) {
        var text = ""
        val scene = ImageComposeScene(width = 1, height = 1) { text = stringResource(Res.string.action_pick) }
        try {
            scene.render()
        } finally {
            scene.close()
        }
        text
    }

    private fun <T> withLocale(tag: String, block: () -> T): T {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag(tag))
            ResourceCaches.clearBlocking()
            return block()
        } finally {
            Locale.setDefault(previous)
            ResourceCaches.clearBlocking()
        }
    }

    private fun resourceFolders(): Map<String, File> {
        val path = "src/commonMain/composeResources"
        val root = listOf(File(path), File("shared/$path")).first { it.isDirectory }
        return root.listFiles().orEmpty().filter { it.name.startsWith("values") }.associateBy { it.name }
    }
}
