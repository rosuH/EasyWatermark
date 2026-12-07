package me.rosuh.easywatermark.ui

import android.app.Application
import android.app.Dialog
import android.graphics.Color
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import me.rosuh.easywatermark.ui.kit.overlays.applyEwmModalBars
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ADR-0042-D4 for the kit's full-window modal layers (Dialog, Sheet): the dialog window's own bars
 * follow the layer's colour set, not the light-status flag it inherits from a light Activity
 * (e.g. the dark exit confirmation under a light system on API 29–30).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ModalWindowBarsTest {

    private fun dialogWindow(lightActivity: Boolean): Window {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightActivity
            isAppearanceLightNavigationBars = lightActivity
        }
        val dialog = Dialog(activity)
        dialog.show()
        return dialog.window!!
    }

    private fun Window.lightStatus() = WindowCompat.getInsetsController(this, decorView).isAppearanceLightStatusBars
    private fun Window.lightNav() = WindowCompat.getInsetsController(this, decorView).isAppearanceLightNavigationBars

    @Test
    @Config(sdk = [29])
    fun darkLayer_overLightActivity_getsLightIcons() {
        val w = dialogWindow(lightActivity = true)
        applyEwmModalBars(w, light = false)
        assertFalse("dark dialog: light status icons", w.lightStatus())
        assertFalse("dark dialog: light navigation icons", w.lightNav())
        @Suppress("DEPRECATION")
        assertEquals(Color.TRANSPARENT, w.statusBarColor)
    }

    @Test
    @Config(sdk = [30])
    fun lightLayer_getsDarkIcons() {
        val w = dialogWindow(lightActivity = false)
        applyEwmModalBars(w, light = true)
        assertTrue(w.lightStatus())
        assertTrue(w.lightNav())
    }

    @Test
    @Config(sdk = [25])
    fun api25_lightLayer_keepsADarkNavigationScrim() {
        val w = dialogWindow(lightActivity = false)
        applyEwmModalBars(w, light = true)
        assertTrue("status icons can turn dark from API 23", w.lightStatus())
        @Suppress("DEPRECATION")
        assertEquals(EwmDarkColors.stage.toArgb(), w.navigationBarColor)
    }
}
