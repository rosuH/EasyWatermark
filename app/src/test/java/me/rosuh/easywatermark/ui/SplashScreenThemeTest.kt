package me.rosuh.easywatermark.ui

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import me.rosuh.easywatermark.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Android launch is Theme.MyApp (2.x). No core-splashscreen inflate.
 * Starting window / API 31+ OS splash fill is the dark `stage` token `#151515` under either
 * system mode — the colour the first Compose frame (Launch, always dark; ADR-0042-D3 as amended)
 * paints (ADR-0042-D2, ADR-0032-A1). The shared NativeLaunchFillTest pins the resource values to
 * docs/design/tokens.json.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SplashScreenThemeTest {

    @Test
    fun mainActivity_usesProductTheme() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getActivityInfo(
            ComponentName(app, "me.rosuh.easywatermark.ui.MainActivity"),
            0,
        )
        val launchTheme = if (info.theme != 0) info.theme else app.applicationInfo.theme
        assertEquals(R.style.Theme_MyApp, launchTheme)
    }

    @Test
    fun productTheme_windowBackgroundIsStageLaunchFill() {
        val app = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(app, R.style.Theme_MyApp)
        val ta = themed.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
        try {
            assertEquals(
                "windowBackground must be the stage launch fill",
                R.color.splash_screen_background,
                ta.getResourceId(0, 0),
            )
        } finally {
            ta.recycle()
        }
    }

    @Test
    fun launchFill_resolvesToDarkStage_underALightSystem() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(
            "splash_screen_background must equal the dark stage token under a light system too",
            0xFF151515.toInt(),
            app.getColor(R.color.splash_screen_background),
        )
        assertEquals(false, app.resources.getBoolean(R.bool.launch_light_status_bar))
    }

    @Test
    @Config(qualifiers = "night")
    fun launchFill_resolvesToDarkStage_atNight() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(
            "splash_screen_background must equal the dark stage token at night",
            0xFF151515.toInt(),
            app.getColor(R.color.splash_screen_background),
        )
        assertEquals(false, app.resources.getBoolean(R.bool.launch_light_status_bar))
    }

    @Test
    fun startingWindow_statusBarIconsFollowTheFill() {
        val app = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(app, R.style.Theme_MyApp)
        val ta = themed.obtainStyledAttributes(
            intArrayOf(android.R.attr.statusBarColor, android.R.attr.windowLightStatusBar),
        )
        try {
            assertEquals(app.getColor(R.color.splash_screen_background), ta.getColor(0, 0))
            assertEquals("light icons on the dark fill", false, ta.getBoolean(1, true))
        } finally {
            ta.recycle()
        }
    }

    @Test
    @Config(sdk = [31])
    fun api31_osSplashBackgroundIsStage() {
        val app = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(app, R.style.Theme_MyApp)
        val ta = themed.obtainStyledAttributes(
            intArrayOf(android.R.attr.windowSplashScreenBackground),
        )
        try {
            assertEquals(
                "windowSplashScreenBackground must be the stage launch fill",
                R.color.splash_screen_background,
                ta.getResourceId(0, 0),
            )
        } finally {
            ta.recycle()
        }
    }
}
