package me.rosuh.easywatermark.ui

import android.app.Application
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.resolveEwmColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ADR-0042-D4 on Android: status and navigation bar icons follow the screen on top, the bars
 * stay transparent edge-to-edge, and API 23–25 (no dark navigation-bar icons) keeps a dark
 * navigation-bar scrim under a light screen (open point c). Every product screen is dark
 * whatever the system setting (ADR-0042-D3 as amended); the light screen here is synthetic and
 * keeps the host's light path covered.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ActivitySystemBarsTest {

    private val dark = ScreenChrome.of(EwmColorMode.Dark, EwmDarkColors)
    /** A FollowSystem screen under a light system: no product screen reports this today. */
    private val light = ScreenChrome.of(EwmColorMode.FollowSystem, EwmLightColors)

    private fun activity(): ComponentActivity =
        Robolectric.buildActivity(ComponentActivity::class.java).create().get()

    private fun ComponentActivity.lightStatusIcons(): Boolean =
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars

    private fun ComponentActivity.lightNavIcons(): Boolean =
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars

    @Test
    @Config(sdk = [30])
    fun darkScreen_lightIconsOnTransparentBars() {
        val a = activity()
        ActivitySystemBars(a).apply(dark)
        assertFalse("dark screen: light status icons", a.lightStatusIcons())
        assertFalse("dark screen: light navigation icons", a.lightNavIcons())
        @Suppress("DEPRECATION")
        assertEquals(Color.TRANSPARENT, a.window.statusBarColor)
    }

    @Test
    @Config(sdk = [30])
    fun productScreen_underALightSystem_lightIcons() {
        // What Launch, About, the gallery and the rest report under a light system: Dark mode
        // resolves the dark set, so the bars keep light icons.
        val chrome = ScreenChrome.of(
            EwmColorMode.Dark,
            resolveEwmColors(EwmColorMode.Dark, systemIsDark = false),
        )
        val a = activity()
        ActivitySystemBars(a).apply(chrome)
        assertFalse("light system, dark screen: light status icons", a.lightStatusIcons())
        assertFalse("light system, dark screen: light navigation icons", a.lightNavIcons())
    }

    @Test
    @Config(sdk = [30])
    fun lightScreen_darkIcons_andBackWhenTheEditorReturns() {
        val a = activity()
        val bars = ActivitySystemBars(a)
        bars.apply(light)
        assertTrue("light screen: dark status icons", a.lightStatusIcons())
        assertTrue("light screen: dark navigation icons (API 26+)", a.lightNavIcons())
        @Suppress("DEPRECATION")
        assertEquals(Color.TRANSPARENT, a.window.statusBarColor)
        bars.apply(dark)
        assertFalse(a.lightStatusIcons())
        assertFalse(a.lightNavIcons())
    }

    @Test
    @Config(sdk = [25])
    fun api25_lightScreen_keepsADarkNavigationBarScrim() {
        val a = activity()
        ActivitySystemBars(a).apply(light)
        assertTrue("status icons can turn dark from API 23", a.lightStatusIcons())
        @Suppress("DEPRECATION")
        assertEquals(
            "navigation bar is the dark stage under a light screen",
            ActivitySystemBars.LightScreenDarkScrim,
            a.window.navigationBarColor,
        )
        assertEquals(0xFF151515.toInt(), ActivitySystemBars.LightScreenDarkScrim)
    }
}
