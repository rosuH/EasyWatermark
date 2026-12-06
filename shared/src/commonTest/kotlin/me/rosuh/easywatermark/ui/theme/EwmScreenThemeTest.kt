package me.rosuh.easywatermark.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * ADR-0042-D3 mode resolution and ADR-0042-D4 chrome stacking. Wallpaper seeds use typical
 * Android 12+ dynamic primaries: tone 80 for the dark scheme, tone 40 for the light one.
 */
class EwmScreenThemeTest {

    private val seed = EwmWallpaperSeed(
        darkPrimary = Color(0xFFADC6FF),
        lightPrimary = Color(0xFF415F91),
    )

    // region Mode resolution

    @Test
    fun dark_isTheDarkSetWhateverTheSystem() {
        assertSame(EwmDarkColors, resolveEwmColors(EwmColorMode.Dark, systemIsDark = true))
        assertSame(EwmDarkColors, resolveEwmColors(EwmColorMode.Dark, systemIsDark = false))
    }

    @Test
    fun followSystem_tracksTheSystem() {
        assertSame(EwmDarkColors, resolveEwmColors(EwmColorMode.FollowSystem, systemIsDark = true))
        assertSame(EwmLightColors, resolveEwmColors(EwmColorMode.FollowSystem, systemIsDark = false))
    }

    @Test
    fun dark_withSeed_isTheDarkWallpaperSet() {
        val expected = WallpaperAccent.colorsFor(seed.darkPrimary, EwmDarkColors)
        for (systemIsDark in listOf(true, false)) {
            val c = resolveEwmColors(EwmColorMode.Dark, systemIsDark, seed)
            assertEquals(expected.tokens(), c.tokens(), "system dark = $systemIsDark")
            assertEquals(EwmDarkColors.stage, c.stage)
            assertEquals(seed.darkPrimary, c.accent)
            assertEquals(seed.darkPrimary, c.accentText, "tone 80 already passes on dark surface")
        }
    }

    @Test
    fun followSystem_dark_withSeed_isTheDarkWallpaperSet() {
        assertEquals(
            resolveEwmColors(EwmColorMode.Dark, systemIsDark = true, seed = seed).tokens(),
            resolveEwmColors(EwmColorMode.FollowSystem, systemIsDark = true, seed = seed).tokens(),
        )
    }

    @Test
    fun followSystem_light_withSeed_takesAccentFromDarkPrimaryAndTextFromLightPrimary() {
        val c = resolveEwmColors(EwmColorMode.FollowSystem, systemIsDark = false, seed = seed)
        assertEquals(seed.darkPrimary, c.accent)
        assertEquals(WallpaperAccent.onAccentFor(seed.darkPrimary), c.onAccent)
        assertTrue(
            WallpaperAccent.contrastRatio(seed.lightPrimary, EwmLightColors.surface) >= 4.5f,
            "fixture: tone 40 passes on the light surface",
        )
        assertEquals(seed.lightPrimary, c.accentText)
        assertLightSetOutsideAccentGroup(c)
    }

    @Test
    fun lightSet_failingTextSeedIsDarkenedUntilReadable() {
        // A pale text seed on the light surface: stepped darker, never lighter.
        val pale = Color.hsl(140f, 0.6f, 0.75f)
        val surface = EwmLightColors.surface
        assertTrue(WallpaperAccent.contrastRatio(pale, surface) < 4.5f)
        val text = WallpaperAccent.accentTextFor(pale, surface)
        assertTrue(WallpaperAccent.contrastRatio(text, surface) >= WallpaperAccent.MIN_TEXT_CONTRAST)
        assertTrue(text.luminance() < pale.luminance(), "darkened on a light surface")
        assertNotEquals(Color.Black, text, "stops at the first passing step, not at black")

        val c = resolveEwmColors(
            EwmColorMode.FollowSystem,
            systemIsDark = false,
            seed = EwmWallpaperSeed(darkPrimary = seed.darkPrimary, lightPrimary = pale),
        )
        assertEquals(text, c.accentText)
    }

    @Test
    fun lightSet_whiteTextSeedReachesAReadableDarkStep() {
        val surface = EwmLightColors.surface
        val text = WallpaperAccent.accentTextFor(Color.White, surface)
        assertTrue(WallpaperAccent.contrastRatio(text, surface) >= WallpaperAccent.MIN_TEXT_CONTRAST)
    }

    @Test
    fun lightSet_withBaseAccentSeed_keepsTheBaseVariants() {
        val c = WallpaperAccent.colorsFor(EwmLightColors.accent, EwmLightColors, EwmLightColors.accentText)
        assertEquals(EwmLightColors.accentHover, c.accentHover)
        assertEquals(EwmLightColors.accentPressed, c.accentPressed)
        assertEquals(EwmLightColors.accentText, c.accentText)
        assertEquals(EwmLightColors.textSelection, c.textSelection)
    }

    /** [EwmColors] has identity equality; compare the surface and accent tokens by value. */
    private fun EwmColors.tokens(): List<Color> = listOf(
        stage, surface, field, selected, line, ink, ink2, danger,
        accent, accentHover, accentPressed, onAccent, accentText, textSelection,
    )

    private fun assertLightSetOutsideAccentGroup(c: EwmColors) {
        val base = EwmLightColors
        assertEquals(base.stage, c.stage)
        assertEquals(base.surface, c.surface)
        assertEquals(base.field, c.field)
        assertEquals(base.selected, c.selected)
        assertEquals(base.line, c.line)
        assertEquals(base.ink, c.ink)
        assertEquals(base.ink2, c.ink2)
        assertEquals(base.danger, c.danger)
        assertEquals(base.presetAmber, c.presetAmber)
        assertNotEquals(base.accent, c.accent)
    }

    // endregion

    // region Chrome stacking

    // Synthetic screens: no product screen declares FollowSystem any more (ADR-0042-D3 as
    // amended), but the stack must still order a light screen and a dark one correctly.
    private val followLight = ScreenChrome.of(EwmColorMode.FollowSystem, EwmLightColors)
    private val editorDark = ScreenChrome.of(EwmColorMode.Dark, EwmDarkColors)
    private val otherFollowLight = ScreenChrome.of(EwmColorMode.FollowSystem, EwmLightColors)

    @Test
    fun darkScreen_underALightSystem_reportsDarkChrome() {
        // What every product screen (Launch, About, the gallery, ...) reports under a light system.
        val chrome = ScreenChrome.of(EwmColorMode.Dark, resolveEwmColors(EwmColorMode.Dark, systemIsDark = false))
        assertTrue(chrome.isDark, "light system-bar icons, dark window appearance")
        assertEquals(EwmDarkColors.stage, chrome.stage)
        assertEquals(EwmColorMode.Dark, chrome.mode)
        val seeded = ScreenChrome.of(
            EwmColorMode.Dark,
            resolveEwmColors(EwmColorMode.Dark, systemIsDark = false, seed = seed),
        )
        assertTrue(seeded.isDark, "a wallpaper seed changes the accent, not the set")
        assertEquals(EwmDarkColors.stage, seeded.stage)
    }

    @Test
    fun chrome_emptyStackIsTheRootDefault() {
        val controller = SystemChromeController()
        assertEquals(ScreenChrome.Default, controller.top)
        assertTrue(controller.top.isDark)
        assertEquals(EwmDarkColors.stage, controller.top.stage)
        assertEquals(EwmColorMode.Dark, controller.top.mode)
    }

    @Test
    fun chrome_ofReflectsTheResolvedSet() {
        assertTrue(editorDark.isDark)
        assertEquals(EwmDarkColors.stage, editorDark.stage)
        assertTrue(!followLight.isDark)
        assertEquals(EwmLightColors.stage, followLight.stage)
        assertEquals(EwmColorMode.FollowSystem, followLight.mode)
    }

    @Test
    fun chrome_lastToEnterWins_andLeavingRestoresTheOneBelow() {
        val controller = SystemChromeController()
        val launch = controller.enter(followLight)
        assertEquals(followLight, controller.top)
        val about = controller.enter(editorDark)
        assertEquals(editorDark, controller.top, "an overlay entering later is on top")
        about.leave()
        assertEquals(followLight, controller.top, "the screen under the overlay is back on top")
        launch.leave()
        assertEquals(ScreenChrome.Default, controller.top)
        assertEquals(0, controller.size)
    }

    @Test
    fun chrome_leavingAScreenBelowKeepsTheTop() {
        val controller = SystemChromeController()
        val editor = controller.enter(editorDark)
        controller.enter(followLight)
        editor.leave()
        assertEquals(followLight, controller.top, "an outgoing page leaving after the swap")
        assertEquals(1, controller.size)
    }

    @Test
    fun chrome_updateKeepsThePosition() {
        val controller = SystemChromeController()
        val launch = controller.enter(followLight)
        val about = controller.enter(otherFollowLight)
        launch.update(editorDark)
        assertEquals(otherFollowLight, controller.top, "an update below does not move it to the top")
        about.update(editorDark)
        assertEquals(editorDark, controller.top)
        about.leave()
        assertEquals(editorDark, controller.top)
    }

    @Test
    fun chrome_leaveIsIdempotent() {
        val controller = SystemChromeController()
        val launch = controller.enter(followLight)
        val editor = controller.enter(editorDark)
        editor.leave()
        editor.leave()
        assertEquals(followLight, controller.top)
        assertEquals(1, controller.size)
        launch.leave()
    }

    // endregion
}
