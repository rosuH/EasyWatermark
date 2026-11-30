package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * The font list's retired "style unsupported" hint stays gone (the Font tool's notice replaced it).
 * Source-level: no device, no screenshot.
 */
class FontPanelMotionSeamsTest {

    @Test
    fun style_unsupported_hint_is_gone() {
        val session = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/FontPanelSession.kt",
        )
        val panel = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/editor/tools/font/FontLibraryPanel.kt",
        )
        val ui = read(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/FontPanelUi.kt",
        )
        val sharedStrings = read(
            "shared/src/commonMain/composeResources/values/strings.xml",
        )
        val appStrings = read("app/src/main/res/values/strings.xml")
        assertFalse(session.contains("This font does not support every bold/italic style."))
        assertFalse(panel.contains("styleHint") || panel.contains("editorFontStyleHint"))
        assertFalse(ui.contains("styleHint"))
        assertFalse(sharedStrings.contains("font_style_unsupported"))
        assertFalse(appStrings.contains("font_style_unsupported"))
    }

    private fun resolveRepoFile(relative: String): File {
        val cwd = File(System.getProperty("user.dir")!!)
        val candidates = listOf(
            File(cwd, relative),
            File(cwd.parentFile, relative),
            File(cwd, "../$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from user.dir=$cwd")
    }

    private fun read(path: String): String = resolveRepoFile(path).readText()
}
