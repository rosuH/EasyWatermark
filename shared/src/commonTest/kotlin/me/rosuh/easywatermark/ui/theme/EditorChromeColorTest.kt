@file:Suppress("DEPRECATION")

package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Compat helpers (delete with ThemeCompat.kt). Guide 12: editor chrome → `surface`, accent →
 * `accent-text`, selected container → `selected`, and the editor no longer reads the photo scheme.
 */
class EditorChromeColorTest {
    @Test
    fun resolve_nullScheme_isDarkSurfaceTokens() {
        assertEquals(EwmDarkColors.surface, EditorChromeColor.brand)
        assertEquals(EwmDarkColors.surface, EditorChromeColor.resolve(null))
        assertEquals(EwmDarkColors.accentText, EditorChromeColor.resolveAccent(null))
        assertEquals(EwmDarkColors.selected, EditorChromeColor.resolveSelectedContainer(null))
    }

    @Test
    fun resolve_contentScheme_isIgnored() {
        val scheme = ContentEditorTheme.darkSchemeFromSeed(Color(0xFF1565C0))
        assertEquals(EwmDarkColors.surface, EditorChromeColor.resolve(scheme))
        assertEquals(EwmDarkColors.accentText, EditorChromeColor.resolveAccent(scheme))
        assertEquals(EwmDarkColors.selected, EditorChromeColor.resolveSelectedContainer(scheme))
    }
}
